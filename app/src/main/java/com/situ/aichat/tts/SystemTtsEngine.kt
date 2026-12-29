package com.situ.aichat.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** A selectable on-device system voice (Android [Voice]) for the system-TTS picker (1:1 iOS `availableChineseVoices`). */
enum class VoiceGender { MALE, FEMALE, UNKNOWN }

data class SystemVoiceOption(
    /** Stable identifier = [Voice.getName]，或变调预设 `preset:<pitch>:<Voice.getName>`（存入 voiceIdentifier，零迁移）。 */
    val id: String,
    val name: String,
    val quality: Int,
    val localeTag: String,
    val gender: VoiceGender = VoiceGender.UNKNOWN,
    /** 变调预设的音调倍率；null=原声。 */
    val pitch: Float? = null,
) {
    /** 男女标注显示名：女声/男声/系统音色 + 变调诚实标注。 */
    val displayName: String
        get() = when {
            pitch != null && pitch < 1f -> "变调·低沉男声"
            pitch != null -> "变调·清亮女声"
            gender == VoiceGender.FEMALE -> "女声 · $name"
            gender == VoiceGender.MALE -> "男声 · $name"
            else -> name
        }
}

/** Android Voice 无性别字段：从 name/features 标记推断，推不出=UNKNOWN 不猜。 */
internal fun inferVoiceGender(name: String, features: Set<String>?): VoiceGender {
    val hay = (name + " " + (features?.joinToString(" ") ?: "")).lowercase()
    val female = listOf("female", "woman", "girl", "xiaoxiao", "xiaoyi", "xiaomo", "xiaoxuan", "xiaohan", "xiaorui", "xiaoshuang", "xiaoyan", "xiaoyou", "xiaozhen", "tingting", "meijia", "sinji", "女")
    val male = listOf("male", "man", "boy", "yunyang", "yunxi", "yunfeng", "yunhao", "yunze", "yunjian", "kangkang", "zhiwei", "男")
    // female 先判：female 含 male 子串
    if (female.any { it in hay }) return VoiceGender.FEMALE
    if (male.any { it in hay }) return VoiceGender.MALE
    return VoiceGender.UNKNOWN
}

/**
 * On-device system TTS byte synthesis (1:1 iOS `TTSService+SystemTTS.swift`). Wraps Android
 * [TextToSpeech.synthesizeToFile] → a WAV file → bytes, with rate = engine default, pitch = 1.0, a
 * 10s timeout, and zh-CN as the default voice. The HyperOS system engine quality varies (the TTS
 * settings UI recommends MiniMax instead — a deliberate iOS divergence), so any init/synthesis
 * failure degrades gracefully to `null` (callers fall back to a toast / text delivery).
 *
 * The [TextToSpeech] engine is expensive to create, so it's initialized once and reused (a singleton);
 * synthesis is serialized with a mutex since one engine handles one utterance at a time.
 */
@Singleton
class SystemTtsEngine @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val appContext = context.applicationContext

    @Volatile
    private var engine: TextToSpeech? = null

    /** In-flight utterance result, keyed by id; only one at a time thanks to [synthMutex]. */
    @Volatile
    private var pending: CompletableDeferred<Boolean>? = null

    @Volatile
    private var pendingId: String? = null

    private val initMutex = Mutex()
    private val synthMutex = Mutex()

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(utteranceId: String?) {
            if (utteranceId == pendingId) pending?.complete(true)
        }

        // Kotlin 2.2 新增 OVERRIDE_DEPRECATION 诊断：@Deprecated 本身不再消音（覆写框架已弃用的单参 onError）。
        @Deprecated("Deprecated in Java")
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onError(utteranceId: String?) {
            if (utteranceId == pendingId) pending?.complete(false)
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            if (utteranceId == pendingId) pending?.complete(false)
        }
    }

    /** Lazily create + initialize the engine once. Returns null if the device has no usable TTS engine. */
    private suspend fun ensureEngine(): TextToSpeech? {
        engine?.let { return it }
        return initMutex.withLock {
            engine?.let { return@withLock it }
            val ready = CompletableDeferred<Boolean>()
            val tts = TextToSpeech(appContext) { status -> ready.complete(status == TextToSpeech.SUCCESS) }
            val ok = withTimeoutOrNull(ENGINE_INIT_TIMEOUT_MS) { ready.await() } ?: false
            if (!ok) {
                Log.w(TAG, "system TTS engine init failed/timed out")
                runCatching { tts.shutdown() }
                return@withLock null
            }
            tts.setOnUtteranceProgressListener(progressListener)
            engine = tts
            tts
        }
    }

    /**
     * Synthesize [text] to WAV bytes (1:1 iOS `synthesizeSystem`). Picks [voiceIdentifier] when set;
     * otherwise falls back to the zh-CN default only if [allowDefaultVoice] (chat path passes false so
     * an unconfigured character stays silent; preview passes true). Returns null on any failure.
     */
    suspend fun synthesize(text: String, voiceIdentifier: String, allowDefaultVoice: Boolean): ByteArray? {
        if (text.isBlank()) return null
        val tts = ensureEngine() ?: return null
        return synthMutex.withLock { runSynthesis(tts, text, voiceIdentifier, allowDefaultVoice) }
    }

    private suspend fun runSynthesis(
        tts: TextToSpeech,
        text: String,
        voiceIdentifier: String,
        allowDefaultVoice: Boolean,
    ): ByteArray? {
        // Voice selection mirrors iOS: explicit identifier → that voice; else default zh-CN; else nothing.
        val rawId = voiceIdentifier.trim()
        // 变调预设 preset:<pitch>:<voiceName>：引擎层解析，聊天/试听同路
        val presetPitch = rawId.removePrefix("preset:").takeIf { rawId.startsWith("preset:") }
            ?.substringBefore(':')?.toFloatOrNull()
        val trimmedId = if (presetPitch != null) rawId.substringAfter("preset:").substringAfter(':') else rawId
        if (trimmedId.isNotEmpty()) {
            val match = runCatching { tts.voices }.getOrNull()?.firstOrNull { it.name == trimmedId }
            if (match != null) {
                if (tts.setVoice(match) == TextToSpeech.ERROR) {
                    Log.w(TAG, "系统 TTS 合成失败·setVoice 失败 voice=$trimmedId")
                    return null
                }
            } else if (allowDefaultVoice) {
                if (tts.setLanguage(Locale.SIMPLIFIED_CHINESE) == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Log.w(TAG, "系统 TTS 合成失败·语言不支持(zh-CN) voice=$trimmedId")
                    return null
                }
            } else {
                return null
            }
        } else if (allowDefaultVoice) {
            if (tts.setLanguage(Locale.SIMPLIFIED_CHINESE) == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.w(TAG, "系统 TTS 合成失败·语言不支持(zh-CN) voice=默认zh-CN")
                return null
            }
        } else {
            return null
        }

        tts.setSpeechRate(1.0f) // engine default rate (= iOS AVSpeechUtteranceDefaultSpeechRate)
        tts.setPitch(presetPitch ?: 1.0f) // 变调预设音调，原声 1.0

        val id = UUID.randomUUID().toString()
        val outFile = File(appContext.cacheDir, "sys_tts_$id.wav")
        val done = CompletableDeferred<Boolean>()
        pending = done
        pendingId = id

        Log.d(TAG, "system TTS synth start: len=${text.length} voice=${trimmedId.ifEmpty { "默认zh-CN" }}")

        val queued = runCatching { tts.synthesizeToFile(text, Bundle(), outFile, id) }.getOrDefault(TextToSpeech.ERROR)
        if (queued != TextToSpeech.SUCCESS) {
            Log.w(TAG, "系统 TTS 合成失败·合成写文件失败 rc=$queued voice=${trimmedId.ifEmpty { "默认zh-CN" }}")
            cleanup(outFile)
            return null
        }

        val ok = withTimeoutOrNull(SYNTH_TIMEOUT_MS) { done.await() } ?: run {
            Log.w(TAG, "system TTS synth timed out (10s)")
            false
        }
        pending = null
        pendingId = null

        if (!ok) {
            cleanup(outFile)
            return null
        }
        return withContext(Dispatchers.IO) {
            val bytes = runCatching { outFile.takeIf { it.exists() && it.length() > 0 }?.readBytes() }.getOrNull()
            cleanup(outFile)
            bytes
        }
    }

    /** Enumerate installed Chinese system voices, best quality first (1:1 iOS `availableChineseVoices`). */
    suspend fun availableChineseVoices(): List<SystemVoiceOption> {
        val tts = ensureEngine() ?: return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                val real = tts.voices.orEmpty()
                    .filter { it.locale.language.startsWith("zh", ignoreCase = true) }
                    .filterNot { it.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true }
                    .sortedByDescending { it.quality }
                    .map { v ->
                        SystemVoiceOption(
                            id = v.name,
                            name = v.name,
                            quality = v.quality,
                            localeTag = v.locale.toLanguageTag(),
                            gender = inferVoiceGender(v.name, v.features),
                        )
                    }
                // 男女多选保底：每个真实音色展开低沉男声/清亮女声变调预设（诚实标注变调）
                val presets = real.flatMap { v ->
                    listOf(
                        v.copy(id = "preset:0.8:${v.id}", gender = VoiceGender.MALE, pitch = 0.8f),
                        v.copy(id = "preset:1.2:${v.id}", gender = VoiceGender.FEMALE, pitch = 1.2f),
                    )
                }
                (real + presets).sortedWith(
                    compareBy<SystemVoiceOption> { it.gender.ordinal }.thenByDescending { it.quality },
                )
            }.getOrDefault(emptyList())
        }
    }

    private fun cleanup(file: File) {
        runCatching { if (file.exists()) file.delete() }
    }

    private companion object {
        const val TAG = "SystemTtsEngine"
        const val ENGINE_INIT_TIMEOUT_MS = 5_000L
        const val SYNTH_TIMEOUT_MS = 10_000L // 1:1 iOS 10s timeout
    }
}
