package com.situ.aichat.ui.liuli.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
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
import com.situ.aichat.BuildConfig
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.page.LiuliGroup
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 关于页检测更新：查 GitHub 最新 Release，下载走所选加速通道（实体按钮，真逻辑）。 */
private const val LATEST_API = "https://api.github.com/repos/yongziyong/Mochi/releases/latest"

private data class UpdateInfo(val tag: String, val apkUrl: String?)

private suspend fun fetchLatest(): UpdateInfo = withContext(Dispatchers.IO) {
    val c = URL(LATEST_API).openConnection() as HttpURLConnection
    c.connectTimeout = 15000; c.readTimeout = 15000
    c.setRequestProperty("Accept", "application/vnd.github+json")
    c.setRequestProperty("User-Agent", "Mochi-Android")
    try {
        if (c.responseCode !in 200..299) throw RuntimeException("HTTP ${c.responseCode}")
        val body = c.inputStream.bufferedReader().use { it.readText() }
        val tag = Regex(""""tag_name"\s*:\s*"([^"]+)"""").find(body)?.groupValues?.get(1)
            ?: throw RuntimeException("未解析到版本号")
        val apks = Regex(""""browser_download_url"\s*:\s*"([^"]+\.apk)"""").findAll(body).map { it.groupValues[1] }.toList()
        val apk = apks.firstOrNull { it.contains("Mochi-slim") } ?: apks.firstOrNull()
        UpdateInfo(tag, apk)
    } finally { c.disconnect() }
}

private fun isNewer(tag: String, current: String): Boolean {
    fun parts(v: String) = v.trim().removePrefix("v").substringBefore(' ').split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    val a = parts(tag); val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

@Composable
fun UpdateCheckSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AppTheme.colors
    var channel by remember { mutableStateOf("自动最快") }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }

    LiuliGroup(header = "版本更新", footer = "检测走 GitHub 最新版，下载按所选加速通道打开浏览器下载，下载完点开覆盖安装、数据保留。") {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("加速通道", style = AppTypography.body, color = colors.text.primary)
            ChannelChips(channel) { channel = it }
            status?.let { Text(it, style = AppTypography.secondary, color = colors.text.secondary) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiuliButton(
                    onClick = {
                        if (checking) return@LiuliButton
                        checking = true; status = "检测中…"; update = null
                        scope.launch {
                            try {
                                val info = fetchLatest()
                                if (isNewer(info.tag, BuildConfig.VERSION_NAME)) {
                                    update = info
                                    status = "发现新版 ${info.tag}，点下载更新"
                                } else {
                                    status = "已是最新版 ${info.tag}"
                                }
                            } catch (t: Throwable) {
                                status = "检测失败：${t.message ?: t.javaClass.simpleName}，连上网络/神秘盒再试"
                            } finally { checking = false }
                        }
                    },
                    style = if (update == null) LiuliButtonStyle.Prominent else LiuliButtonStyle.Text,
                    enabled = !checking,
                ) { Text(if (checking) "检测中…" else "检测版本更新") }
                update?.apkUrl?.let { apk ->
                    LiuliButton(
                        onClick = {
                            scope.launch {
                                val chosen = if (channel == "自动最快") {
                                    status = "测速选最快通道…"
                                    probeChannel(apk).also { status = "已选最快通道：$it，打开下载…" }
                                } else channel
                                val url = when (chosen) {
                                    "gh-proxy加速" -> "https://gh-proxy.com/$apk"
                                    "镜像ghfast" -> "https://ghfast.top/$apk"
                                    else -> apk
                                }
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                } catch (t: Throwable) {
                                    status = "打不开浏览器：${t.message ?: t.javaClass.simpleName}"
                                }
                            }
                        },
                        style = LiuliButtonStyle.Prominent,
                    ) { Text("下载更新") }
                }
            }
        }
    }
}

/** 自动最快真测速：三通道 Range 小请求计时，选最快（与组件下载同口径）。 */
private suspend fun probeChannel(apkUrl: String): String = withContext(Dispatchers.IO) {
    var best = "gh-proxy加速"; var bestMs = Long.MAX_VALUE
    for ((name, url) in listOf(
        "gh-proxy加速" to "https://gh-proxy.com/$apkUrl",
        "直连GitHub" to apkUrl,
        "镜像ghfast" to "https://ghfast.top/$apkUrl",
    )) {
        try {
            val t0 = System.currentTimeMillis()
            val c = URL(url).openConnection() as HttpURLConnection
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

/** 崩溃/错误日志：查看、复制（发作者定位）、清空。日志已脱敏，不含 Key。 */
@Composable
fun CrashLogSection() {
    val context = LocalContext.current
    val colors = AppTheme.colors
    var expanded by remember { mutableStateOf(false) }
    var logText by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }
    LiuliGroup(header = "崩溃/错误日志", footer = "闪退或报错后点开复制，发给作者更快定位修复。日志已脱敏，不记 Key。") {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiuliButton(
                    onClick = {
                        expanded = !expanded
                        if (expanded) logText = com.situ.aichat.diagnostics.CrashLog.read(context)
                    },
                    style = LiuliButtonStyle.Prominent,
                ) { Text(if (expanded) "收起日志" else "查看日志") }
                if (expanded && logText.isNotBlank()) {
                    LiuliButton(
                        onClick = {
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("Mochi日志", logText))
                            copied = true
                        },
                        style = LiuliButtonStyle.Text,
                    ) { Text(if (copied) "已复制" else "复制日志") }
                    LiuliButton(
                        onClick = {
                            com.situ.aichat.diagnostics.CrashLog.clear(context)
                            logText = ""; copied = false
                        },
                        style = LiuliButtonStyle.Text,
                    ) { Text("清空") }
                }
            }
            if (expanded) {
                // 固定高度内滚动，日志再长不拉长页面；复制仍是全文。
                Text(
                    if (logText.isBlank()) "暂无崩溃/错误日志" else logText.takeLast(8000),
                    style = AppTypography.secondary,
                    color = colors.text.secondary,
                    modifier = Modifier.fillMaxWidth().height(240.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
        }
    }
}
