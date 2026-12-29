package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** v8.75瘦身版组件单独下载:离线模型不随包,界面内按键下载,多加速通道自动选最快,断点续传。 */
private data class ComponentSpec(val id: String, val title: String, val desc: String, val files: List<Pair<String, Long>>)

private val COMPONENTS = listOf(
    ComponentSpec(
        "stt", "语音识别组件（约73MB）", "下载后语音通话/语音输入可用",
        listOf("models/stt/encoder.int8.onnx" to 70109350L, "models/stt/decoder.onnx" to 5165083L, "models/stt/joiner.int8.onnx" to 1033416L, "models/stt/tokens.txt" to 18626L, "models/stt/silero_vad.onnx" to 643854L),
    ),
    ComponentSpec(
        "bge", "向量记忆组件（约23MB）", "下载后长期记忆检索更准",
        listOf("models/bge-small-zh-v1.5/model_quantized.onnx" to 24010842L, "models/bge-small-zh-v1.5/vocab.txt" to 109540L),
    ),
)

internal val CHANNELS = listOf(
    "自动最快" to "",
    "gh-proxy加速" to "https://gh-proxy.com/",
    "直连GitHub" to "",
    "镜像ghfast" to "https://ghfast.top/",
)
private const val RAW_BASE = "https://github.com/yongziyong/Mochi/releases/download/v0.1.8/"

internal fun channelUrl(channel: String, path: String): String {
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
    var tick by remember { mutableStateOf(0) }
    val jobs = ComponentJobs.jobs; tick // 读 tick 触发重组

    fun downloaded(spec: ComponentSpec): Boolean =
        spec.files.all { (path, size) -> File(context.filesDir, path).length() == size }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = LiuliPageGeometry.gutter),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LiuliGroup(header = "组件下载", footer = "离线模型单独下载，断点续传，下载完重启 App 生效。") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("加速通道", style = AppTypography.body, color = colors.text.primary)
                ChannelChips(channel) { channel = it }
                COMPONENTS.forEach { spec ->
                    val done = downloaded(spec)
                    val running = ComponentJobs.jobs[spec.id]?.isActive == true
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(spec.title, style = AppTypography.body, color = colors.text.primary, maxLines = 1)
                        Text(
                            status[spec.id] ?: if (done) "已下载，重启 App 生效" else spec.desc,
                            style = AppTypography.secondary, color = colors.text.secondary, maxLines = 2,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!done && !running) {
                            LiuliButton(
                                onClick = {
                                    if (ComponentJobs.jobs[spec.id]?.isActive != true) {
                                        val job = ComponentJobs.scope.launch {
                                            downloadComponent(
                                                context.filesDir, spec, channel,
                                                onStatus = { s -> status = status + (spec.id to s) },
                                                onProgress = { p -> progress = progress + (spec.id to p) },
                                            )
                                        }
                                        ComponentJobs.jobs[spec.id] = job
                                        job.invokeOnCompletion { tick++ }
                                        tick++
                                    }
                                },
                                style = LiuliButtonStyle.Prominent,
                            ) { Text(if (status[spec.id]?.contains("失败") == true) "继续下载" else "下载") }
                        }
                        if (done && !running) {
                            LiuliButton(
                                onClick = {
                                    spec.files.forEach { (path, _) -> File(context.filesDir, path).delete() }
                                    status = status + (spec.id to "已删除旧组件，点下载重新下载")
                                    tick++
                                },
                                style = LiuliButtonStyle.Text,
                            ) { Text("重新下载") }
                        }
                        if (running) {
                            LiuliButton(
                                onClick = {
                                    ComponentJobs.jobs[spec.id]?.cancel()
                                    status = status + (spec.id to "已暂停，点继续下载断点续传")
                                },
                                style = LiuliButtonStyle.Text,
                            ) { Text("暂停") }
                        }
                    }
                    }
                    progress[spec.id]?.let { p ->
                        if (running || (p in 0f..1f && !done)) {
                            LinearProgressIndicator(progress = { p.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

private suspend fun probeFastest(firstPath: String): String? = withContext(Dispatchers.IO) {
    var best: String? = null; var bestMs = Long.MAX_VALUE
    for (name in listOf("gh-proxy加速", "直连GitHub", "镜像ghfast")) {
        try {
            val t0 = System.currentTimeMillis()
            val c = URL(channelUrl(name, firstPath)).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000
            c.setRequestProperty("Range", "bytes=0-65535")
            val code = c.responseCode
            if (code in 200..299) c.inputStream.use { it.readBytes() }
            val ms = System.currentTimeMillis() - t0
            if (code in 200..299 && ms < bestMs) { bestMs = ms; best = name }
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
            probeFastest(spec.files.first().first)?.also { onStatus("已选最快通道：$it，下载中…") }
                ?: throw RuntimeException("三通道都不通，连上网络/神秘盒再试")
        } else channelSel
        var doneBytes = 0L
        // 先估总大小:已下载文件+待下文件HEAD长度,估不到按已下进度显示
        val sizes = spec.files.map { (path, _) ->
            val f = File(filesDir, path)
            if (f.exists() && f.length() > 0) f.length() else -1L
        }
        var totalKnown = sizes.filter { it > 0 }.sum()
        spec.files.forEachIndexed { idx, (path, expected) ->
            val dest = File(filesDir, path)
            if (dest.length() == expected) { doneBytes += dest.length(); return@forEachIndexed }
            dest.parentFile?.mkdirs()
            val part = File(dest.parentFile, dest.name + ".part")
            var existing = if (part.exists()) part.length() else 0L
            withContext(Dispatchers.IO) {
                val c = URL(channelUrl(channel, path)).openConnection() as HttpURLConnection
                val job = currentCoroutineContext()[Job]
                val cancelHandle = job?.invokeOnCompletion { if (job.isCancelled) runCatching { c.disconnect() } }
                c.connectTimeout = 15000; c.readTimeout = 30000
                if (existing > 0) c.setRequestProperty("Range", "bytes=$existing-")
                val code = c.responseCode
                if (code == 416) { if (part.length() == expected) part.renameTo(dest) else { part.delete(); throw RuntimeException("断点文件损坏，已清除请重新下载") }; return@withContext }
                if (code !in 200..299) throw RuntimeException("HTTP $code")
                if (code == 200) existing = 0 // 服务器不支持续传,从头下
                val len = c.contentLengthLong
                if (len > 0 && sizes[idx] < 0) totalKnown += existing + len
                FileOutputStream(part, existing > 0).use { out ->
                    c.inputStream.use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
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
            if (part.length() != expected) throw RuntimeException("文件不完整 ${part.length()}/$expected 字节，点继续下载断点续传")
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

/** 加速通道选择（组件下载与关于页检测更新共用）：FlowRow 自动换行，窄屏不挤压竖排。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChannelChips(selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CHANNELS.chunked(2).forEach { rowChannels ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowChannels.forEach { (name, _) ->
                    LiuliButton(
                        onClick = { onSelect(name) },
                        modifier = Modifier.weight(1f),
                        style = if (selected == name) LiuliButtonStyle.Prominent else LiuliButtonStyle.Glass,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text(name, maxLines = 1) }
                }
            }
        }
    }
}

/** 组件下载单飞：全局一组件一任务，离开页面不丢、两处入口不并发写同一 .part（v0.1.6 假暂停修复）。 */
private object ComponentJobs {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val jobs = mutableMapOf<String, Job>()
}
