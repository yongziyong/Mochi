package com.situ.aichat.ui.liuli.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.situ.aichat.BuildConfig
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.page.LiuliGroup
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 关于页更新：查 GitHub 最新 Release，App 内下载（进度/暂停/断点续传）后调系统安装器覆盖安装。 */
private const val LATEST_API = "https://api.github.com/repos/yongziyong/Mochi/releases/latest"

private data class UpdateInfo(val tag: String, val apkUrl: String?, val apkSize: Long)

private suspend fun fetchLatest(): UpdateInfo = withContext(Dispatchers.IO) {
    val c = URL(LATEST_API).openConnection() as HttpURLConnection
    c.connectTimeout = 15000; c.readTimeout = 15000
    c.setRequestProperty("Accept", "application/vnd.github+json")
    c.setRequestProperty("User-Agent", "Mochi-Android")
    try {
        if (c.responseCode !in 200..299) throw RuntimeException("HTTP ${c.responseCode}")
        val root = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        val tag = root.optString("tag_name").ifBlank { throw RuntimeException("未解析到版本号") }
        val assets = root.optJSONArray("assets")
        var apkUrl: String? = null; var apkSize = -1L; var fallbackUrl: String? = null; var fallbackSize = -1L
        if (assets != null) for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name"); val url = a.optString("browser_download_url")
            if (!name.endsWith(".apk") || url.isBlank()) continue
            if (fallbackUrl == null) { fallbackUrl = url; fallbackSize = a.optLong("size", -1L) }
            if (name.contains("Mochi-slim")) { apkUrl = url; apkSize = a.optLong("size", -1L); break }
        }
        UpdateInfo(tag, apkUrl ?: fallbackUrl, if (apkUrl != null) apkSize else fallbackSize)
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

private fun channelApkUrl(channel: String, apk: String): String = when (channel) {
    "gh-proxy加速" -> "https://gh-proxy.com/$apk"
    "镜像ghfast" -> "https://ghfast.top/$apk"
    else -> apk
}

/** 更新下载单飞 + 状态跨页面保留：离开关于页下载不丢，回来进度还在。 */
private object UpdateJobs {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var job: Job? = null
    var status by mutableStateOf<String?>(null)
    var progress by mutableFloatStateOf(-1f)
    var downloading by mutableStateOf(false)
    var downloadedTag by mutableStateOf<String?>(null)
    var pendingInstall by mutableStateOf(false)
}

private fun updateApkFile(context: Context, tag: String): File =
    File(File(context.cacheDir, "updates").apply { mkdirs() }, "Mochi-slim-$tag.apk")

private fun canInstall(context: Context): Boolean =
    Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

private fun launchInstaller(context: Context, file: File): String? = try {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    context.startActivity(Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    })
    null
} catch (t: Throwable) { t.message ?: t.javaClass.simpleName }

private fun openInstallPermission(context: Context): String? = try {
    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    null
} catch (t: Throwable) { t.message ?: t.javaClass.simpleName }

/** 校验下载包：大小、ZIP 头、包名与版本，防止下到半截/错包就调安装器。 */
private fun verifyApk(context: Context, file: File, expectedSize: Long): String? {
    if (expectedSize > 0 && file.length() != expectedSize) return "文件不完整 ${file.length()}/$expectedSize 字节"
    val magic = ByteArray(2)
    file.inputStream().use { if (it.read(magic) != 2) return "文件为空" }
    if (magic[0] != 'P'.code.toByte() || magic[1] != 'K'.code.toByte()) return "下载内容不是安装包"
    val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        ?: return "安装包无法解析"
    if (info.packageName != context.packageName) return "包名不符：${info.packageName}"
    @Suppress("DEPRECATION")
    val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    if (code <= BuildConfig.VERSION_CODE) return "下载包版本不高于当前版"
    return null
}

@Composable
fun UpdateCheckSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AppTheme.colors
    var channel by remember { mutableStateOf("自动最快") }
    var checking by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var installAllowed by remember { mutableStateOf(canInstall(context)) }

    // 从系统设置授权回来自动刷新；此前点了安装的，授权后直接拉起安装器。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, update) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                installAllowed = canInstall(context)
                val info = update
                if (installAllowed && UpdateJobs.pendingInstall && info != null &&
                    UpdateJobs.downloadedTag == info.tag) {
                    UpdateJobs.pendingInstall = false
                    val err = launchInstaller(context, updateApkFile(context, info.tag))
                    UpdateJobs.status = if (err == null) "已打开系统安装器，确认覆盖安装即可，数据保留"
                        else "打开安装器失败：$err"
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun startInstall(info: UpdateInfo) {
        val file = updateApkFile(context, info.tag)
        if (!file.exists()) { UpdateJobs.status = "安装包不在了，请重新下载"; UpdateJobs.downloadedTag = null; return }
        if (!canInstall(context)) {
            UpdateJobs.pendingInstall = true
            val err = openInstallPermission(context)
            UpdateJobs.status = if (err == null) "请在系统设置里允许 Mochi 安装应用，回来会自动继续安装"
                else "打开安装权限设置失败：$err"
            return
        }
        val err = launchInstaller(context, file)
        UpdateJobs.status = if (err == null) "已打开系统安装器，确认覆盖安装即可，数据保留"
            else "打开安装器失败：$err"
    }

    fun startDownload(info: UpdateInfo) {
        val apk = info.apkUrl ?: return
        if (UpdateJobs.job?.isActive == true) return
        UpdateJobs.downloading = true
        UpdateJobs.job = UpdateJobs.scope.launch {
            try {
                val chosen = if (channel == "自动最快") {
                    UpdateJobs.status = "测速选最快通道…"
                    probeChannel(apk)?.also { UpdateJobs.status = "已选最快通道：$it，下载中…" }
                        ?: throw RuntimeException("三通道都不通，连上网络/神秘盒再试")
                } else channel
                val dest = updateApkFile(context, info.tag)
                if (dest.exists() && verifyApk(context, dest, info.apkSize) == null) {
                    UpdateJobs.progress = 1f; UpdateJobs.downloadedTag = info.tag
                    UpdateJobs.status = "新版 ${info.tag} 已下载，点安装更新"
                    return@launch
                }
                val part = File(dest.parentFile, dest.name + ".part")
                var existing = if (part.exists()) part.length() else 0L
                if (info.apkSize > 0 && existing > info.apkSize) { part.delete(); existing = 0 }
                withContext(Dispatchers.IO) {
                    val c = URL(channelApkUrl(chosen, apk)).openConnection() as HttpURLConnection
                    val job = currentCoroutineContext()[Job]
                    job?.invokeOnCompletion { if (job.isCancelled) runCatching { c.disconnect() } }
                    c.connectTimeout = 15000; c.readTimeout = 30000
                    c.setRequestProperty("User-Agent", "Mochi-Android")
                    if (existing > 0) c.setRequestProperty("Range", "bytes=$existing-")
                    try {
                        val code = c.responseCode
                        if (code == 416 && info.apkSize > 0 && part.length() == info.apkSize) return@withContext
                        if (code !in 200..299) throw RuntimeException("HTTP $code")
                        if (code == 200) existing = 0
                        val total = when {
                            info.apkSize > 0 -> info.apkSize
                            c.contentLengthLong > 0 -> existing + c.contentLengthLong
                            else -> -1L
                        }
                        FileOutputStream(part, existing > 0).use { out ->
                            c.inputStream.use { input ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(buf); if (n < 0) break
                                    out.write(buf, 0, n); existing += n
                                    if (total > 0) {
                                        UpdateJobs.progress = (existing.toFloat() / total).coerceIn(0f, 1f)
                                        UpdateJobs.status = "下载中 ${existing / 1048576}/${total / 1048576}MB" +
                                            "（${(existing * 100 / total)}%，$chosen）"
                                    } else {
                                        UpdateJobs.progress = -1f
                                        UpdateJobs.status = "下载中 ${existing / 1048576}MB（$chosen）"
                                    }
                                }
                            }
                        }
                    } finally { c.disconnect() }
                }
                if (!part.renameTo(dest)) { part.copyTo(dest, overwrite = true); part.delete() }
                verifyApk(context, dest, info.apkSize)?.let { throw RuntimeException(it + "，点继续下载") }
                UpdateJobs.progress = 1f; UpdateJobs.downloadedTag = info.tag
                UpdateJobs.status = "新版 ${info.tag} 下载完成"
                startInstall(info)
            } catch (t: CancellationException) {
                UpdateJobs.status = "已暂停，点继续下载断点续传"
            } catch (t: Throwable) {
                UpdateJobs.status = "下载失败：${t.message ?: t.javaClass.simpleName}，点继续下载断点续传"
            } finally { UpdateJobs.downloading = false }
        }
    }

    LiuliGroup(header = "版本更新", footer = "在 App 内下载新版并调系统安装器覆盖安装，数据保留；首次安装需在系统设置允许 Mochi 安装应用。") {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("加速通道", style = AppTypography.body, color = colors.text.primary)
            ChannelChips(channel) { channel = it }
            UpdateJobs.status?.let { Text(it, style = AppTypography.secondary, color = colors.text.secondary) }
            if (UpdateJobs.downloading || (UpdateJobs.progress in 0f..1f && update != null &&
                    UpdateJobs.downloadedTag != update?.tag)) {
                if (UpdateJobs.progress >= 0f) {
                    LinearProgressIndicator(progress = { UpdateJobs.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth())
                } else if (UpdateJobs.downloading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiuliButton(
                    onClick = {
                        if (checking) return@LiuliButton
                        checking = true; UpdateJobs.status = "检测中…"; update = null
                        scope.launch {
                            try {
                                val info = fetchLatest()
                                if (isNewer(info.tag, BuildConfig.VERSION_NAME)) {
                                    update = info
                                    val done = updateApkFile(context, info.tag)
                                    if (done.exists() && verifyApk(context, done, info.apkSize) == null) {
                                        UpdateJobs.downloadedTag = info.tag; UpdateJobs.progress = 1f
                                        UpdateJobs.status = "发现新版 ${info.tag}，安装包已下载，点安装更新"
                                    } else {
                                        UpdateJobs.status = "发现新版 ${info.tag}，点下载并安装"
                                    }
                                } else {
                                    UpdateJobs.status = "已是最新版 ${info.tag}"
                                }
                            } catch (t: Throwable) {
                                UpdateJobs.status = "检测失败：${t.message ?: t.javaClass.simpleName}，连上网络/神秘盒再试"
                            } finally { checking = false }
                        }
                    },
                    style = if (update == null) LiuliButtonStyle.Prominent else LiuliButtonStyle.Text,
                    enabled = !checking && !UpdateJobs.downloading,
                ) { Text(if (checking) "检测中…" else "检测版本更新") }
                update?.let { info ->
                    when {
                        UpdateJobs.downloading -> LiuliButton(
                            onClick = { UpdateJobs.job?.cancel() },
                            style = LiuliButtonStyle.Text,
                        ) { Text("暂停下载") }
                        UpdateJobs.downloadedTag == info.tag -> LiuliButton(
                            onClick = { startInstall(info) },
                            style = LiuliButtonStyle.Prominent,
                        ) { Text(if (installAllowed) "安装更新" else "去开启安装权限") }
                        info.apkUrl != null -> LiuliButton(
                            onClick = { startDownload(info) },
                            style = LiuliButtonStyle.Prominent,
                        ) { Text(if (UpdateJobs.status?.contains("继续下载") == true) "继续下载" else "下载并安装") }
                    }
                }
            }
        }
    }
}

/** 自动最快真测速：三通道 Range 小请求计时，选最快；全不通返回 null 不谎报。 */
private suspend fun probeChannel(apkUrl: String): String? = withContext(Dispatchers.IO) {
    var best: String? = null; var bestMs = Long.MAX_VALUE
    for (name in listOf("gh-proxy加速", "直连GitHub", "镜像ghfast")) {
        try {
            val t0 = System.currentTimeMillis()
            val c = URL(channelApkUrl(name, apkUrl)).openConnection() as HttpURLConnection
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
