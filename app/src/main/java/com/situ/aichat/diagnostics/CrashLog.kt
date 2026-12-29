package com.situ.aichat.diagnostics

import android.content.Context
import android.os.Build
import com.situ.aichat.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃/错误日志（v0.1.6）：未捕获异常落盘 filesDir/crash-log.txt，关于页可查看/复制/清空，
 * 发给儿子更快定位修复。写入前脱敏：Key/令牌/长串一律打码，绝不记 Key。
 */
object CrashLog {
    private const val FILE_NAME = "crash-log.txt"
    private const val MAX_BYTES = 200_000

    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { append(appContext, "崩溃 thread=${thread.name}", throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** 主动记录已捕获错误（供各处 catch 调用）。 */
    fun record(context: Context, tag: String, throwable: Throwable) {
        runCatching { append(context.applicationContext, tag, throwable) }
    }

    fun read(context: Context): String {
        val f = File(context.filesDir, FILE_NAME)
        return if (f.exists()) runCatching { f.readText() }.getOrDefault("") else ""
    }

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
    }

    private fun append(context: Context, tag: String, throwable: Throwable) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        val header = "\n==== $time [$tag] Mochi ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) " +
            "${Build.MANUFACTURER} ${Build.MODEL} Android ${Build.VERSION.RELEASE} ====\n"
        val body = redact(throwable.stackTraceToString())
        val f = File(context.filesDir, FILE_NAME)
        val old = if (f.exists()) f.readText() else ""
        var next = old + header + body
        if (next.length > MAX_BYTES) next = next.takeLast(MAX_BYTES)
        f.writeText(next)
    }

    /** 脱敏：常见 Key/令牌形态与长串打码，只留类型不留原值。 */
    internal fun redact(text: String): String {
        var out = text
        out = out.replace(Regex("(?i)(api[_-]?key|apikey|authorization|bearer|token|secret|password)\\s*[:=]?\\s*\\S+"), "$1=***")
        out = out.replace(Regex("sk-[A-Za-z0-9_-]{8,}"), "sk-***")
        out = out.replace(Regex("gh[pousr]_[A-Za-z0-9]{8,}"), "gh*_***")
        out = out.replace(Regex("[A-Fa-f0-9]{32,}"), "***")
        out = out.replace(Regex("[A-Za-z0-9+/=_-]{48,}"), "***")
        return out
    }
}
