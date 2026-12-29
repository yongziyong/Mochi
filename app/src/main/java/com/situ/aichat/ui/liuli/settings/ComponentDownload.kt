package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** v8.75瘦身版组件单独下载:离线模型不随包,界面内按键下载,多加速通道自动选最快,断点续传。 */
private data class ComponentSpec(val id: String, val title: String, val desc: String, val files: List<String>)

private val COMPONENTS = listOf(
    ComponentSpec(
        "stt", "语音识别组件（约73MB）", "下载后语音通话/语音输入可用",
        listOf("models/stt/encoder.int8.onnx", "models/stt/decoder.onnx", "models/stt/joiner.int8.onnx", "models/stt/tokens.txt", "models/stt/silero_vad.onnx"),
    ),
    ComponentSpec(
        "bge", "向量记忆组件（约23MB）", "下载后长期记忆检索更准",
        listOf("models/bge-small-zh-v1.5/model_quantized.onnx", "models/bge-small-zh-v1.5/vocab.txt"),
    ),
)

private val CHANNELS = listOf(
    "自动最快" to "",
    "gh-proxy加速" to "https://gh-proxy.com/",
    "直连GitHub" to "",
    "镜像ghfast" to "https://ghfast.top/",
)
private const val RAW_BASE = "https://github.com/yongziyong/Mochi/releases/download/v0.1.5/"

private fun channelUrl(channel: String, path: String): String {
    val asset = path.substringAfterLast('/')
    return when (channel) {
        "gh-proxy加速" -> "https://gh-proxy.com/$RAW_BASE$asset"
        "镜像ghfast" -> "https://ghfast.top/$RAW_BASE$asset"
        else -> "$RAW_BASE$asset"
    }
}

@Composable
fun ComponentDownloadSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AppTheme.colors
    var channel by remember { mutableStateOf("自动最快") }
    var status by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var progress by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var jobs by remember { mutableStateOf<Map<String, Job>>(emptyMap()) }

    fun downloaded(spec: ComponentSpec): Boolean =
        spec.files.all { File(context.filesDir, it).let { f -> f.exists() && f.length() > 0 } }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = LiuliPageGeometry.gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LiuliGroup(header = "组件下载", footer = "瘦身版不带离线模型，在这里单独下载。自动最快会测速 gh-proxy/直连/镜像三通道选最快的；断了再点继续下载会断点续传。下载完重启 App 生效。") {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("加速通道", style = AppTypography.body, color = colors.text.primary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CHANNELS.forEach { (name, _) ->
                        LiuliButton(
                            onClick = { channel = name },
                            style = if (channel == name) LiuliButtonStyle.Prominent else LiuliButtonStyle.Text,
                        ) { Text(name) }
                    }
                }
                COMPONENTS.forEach { spec ->
                    val done = downloaded(spec)
                    val running = jobs[spec.id]?.isActive == true
                    Text(spec.title, style = AppTypography.body, color = colors.text.primary)
                    Text(
                        status[spec.id] ?: if (done) "已下载" else spec.desc,
                        style = AppTypography.secondary, color = colors.text.secondary,
                    )
                    progress[spec.id]?.let { p ->
                        if (running || (p in 0f..1f && !done)) {
                            LinearProgressIndicator(progress = { p.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!done && !running) {
                            LiuliButton(
                                onClick = {
                                    val job = scope.launch {
                                        downloadComponent(
                                            context.filesDir, spec, channel,
                                            onStatus = { s -> status = status + (spec.id to s) },
                                            onProgress = { p -> progress = progress + (spec.id to p) },
                                        )
                                    }
                                    jobs = jobs + (spec.id to job)
                                },
                                style = LiuliButtonStyle.Prominent,
                            ) { Text(if (status[spec.id]?.contains("失败") == true) "继续下载" else "下载") }
                        }
                        if (running) {
                            LiuliButton(
                                onClick = {
                                    jobs[spec.id]?.cancel()
                                    status = status + (spec.id to "已暂停，点继续下载断点续传")
                                },
                                style = LiuliButtonStyle.Text,
                            ) { Text("暂停") }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun probeFastest(firstPath: String): String = withContext(Dispatchers.IO) {
    var best = "gh-proxy加速"; var bestMs = Long.MAX_VALUE
    for (name in listOf("gh-proxy加速", "直连GitHub", "镜像ghfast")) {
        try {
            val t0 = System.currentTimeMillis()
            val c = URL(channelUrl(name, firstPath)).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000
            c.setRequestProperty("Range", "bytes=0-65535")
            c.inputStream.use { it.readBytes() }
            val ms = System.currentTimeMillis() - t0
            if (c.responseCode in 200..299 && ms < bestMs) { bestMs = ms; best = name }
            c.disconnect()
        } catch (_: Throwable) { }
    }
    best
}

private suspend fun downloadComponent(
    filesDir: File, spec: ComponentSpec, channelSel: String,
    onStatus: (String) -> Unit, onProgress: (Float) -> Unit,
) {
    try {
        val channel = if (channelSel == "自动最快") {
            onStatus("测速中（gh-proxy/直连/镜像）…")
            probeFastest(spec.files.first()).also { onStatus("已选最快通道：$it，下载中…") }
        } else channelSel
        var doneBytes = 0L
        // 先估总大小:已下载文件+待下文件HEAD长度,估不到按已下进度显示
        val sizes = spec.files.map { path ->
            val f = File(filesDir, path)
            if (f.exists() && f.length() > 0) f.length() else -1L
        }
        var totalKnown = sizes.filter { it > 0 }.sum()
        spec.files.forEachIndexed { idx, path ->
            val dest = File(filesDir, path)
            if (dest.exists() && dest.length() > 0) { doneBytes += dest.length(); return@forEachIndexed }
            dest.parentFile?.mkdirs()
            val part = File(dest.parentFile, dest.name + ".part")
            var existing = if (part.exists()) part.length() else 0L
            withContext(Dispatchers.IO) {
                val c = URL(channelUrl(channel, path)).openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 30000
                if (existing > 0) c.setRequestProperty("Range", "bytes=$existing-")
                val code = c.responseCode
                if (code == 416) { part.renameTo(dest); return@withContext }
                if (code !in 200..299) throw RuntimeException("HTTP $code")
                if (code == 200) existing = 0 // 服务器不支持续传,从头下
                val len = c.contentLengthLong
                if (len > 0 && sizes[idx] < 0) totalKnown += existing + len
                FileOutputStream(part, existing > 0).use { out ->
                    c.inputStream.use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            out.write(buf, 0, n); existing += n
                            val total = maxOf(totalKnown, doneBytes + existing)
                            onProgress(((doneBytes + existing).toFloat() / total).coerceIn(0f, 1f))
                            onStatus("下载中 ${(doneBytes + existing) / 1048576}MB（$channel）")
                        }
                    }
                }
                c.disconnect()
            }
            if (!part.renameTo(dest)) { part.copyTo(dest, overwrite = true); part.delete() }
            doneBytes += dest.length()
        }
        onProgress(1f)
        onStatus("已下载，重启 App 生效")
    } catch (t: Throwable) {
        if (t is kotlinx.coroutines.CancellationException) throw t
        onStatus("下载失败：${t.message ?: t.javaClass.simpleName}，点继续下载断点续传")
    }
}
