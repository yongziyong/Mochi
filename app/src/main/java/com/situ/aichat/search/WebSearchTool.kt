package com.situ.aichat.search

import com.situ.aichat.data.remote.llm.FunctionDefinitionDto
import com.situ.aichat.data.remote.llm.FunctionParametersDto
import com.situ.aichat.data.remote.llm.ParameterPropertyDto
import com.situ.aichat.data.remote.llm.ToolDefinitionDto
import com.situ.aichat.tooling.ChatTool
import com.situ.aichat.tooling.ChatToolContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 聊天查资料（爸爸 2026-12-29）：免费免Key联网搜索，搜后带来源答。开关在设置，关则不下发工具。 */
internal object WebSearchChatTool : ChatTool {
    const val TOOL_NAME = "web_search"
    fun isWebSearchTool(name: String) = name == TOOL_NAME
    override fun toolDefinitions(ctx: ChatToolContext): List<ToolDefinitionDto> =
        if (!ctx.includeWebSearch || ctx.voiceCall) emptyList() else listOf(
            ToolDefinitionDto(
                type = "function",
                function = FunctionDefinitionDto(
                    name = TOOL_NAME,
                    description = "Search the web for current or factual information the user asks about (news, prices, versions, how-to, comparisons). Use when the answer may be outdated or needs sources. After results return, answer in your own voice and cite sources as [title](url). Light tasks only: reminders/notes/todos are handled by calendar/promise tools, do not use search for heavy work.",
                    parameters = FunctionParametersDto(
                        type = "object",
                        properties = linkedMapOf(
                            "query" to ParameterPropertyDto("string", "Search query, concise keywords in the user's language."),
                        ),
                        required = listOf("query"),
                    ),
                ),
            ),
        )
    override fun stepFiveGuardPrompt(ctx: ChatToolContext): String? =
        if (ctx.includeWebSearch && ctx.toolCallingEnabled && !ctx.voiceCall)
            "需要查最新资料时调用 web_search，拿到结果后带来源链接回答；查不到就直说，不编造。提醒/记事/待办用日历与约定工具。"
        else null
}

internal object WebSearchExecutor {
    suspend fun search(argumentsJson: String): String = withContext(Dispatchers.IO) {
        val query = runCatching { JSONObject(argumentsJson).optString("query") }.getOrDefault("").trim()
        if (query.isEmpty()) return@withContext "搜索失败：查询词为空。"
        val results = runCatching { duckDuckGo(query) }.getOrDefault(emptyList())
            .ifEmpty { runCatching { bing(query) }.getOrDefault(emptyList()) }
        if (results.isEmpty()) "联网搜索无结果（免费搜索源暂时不可用），请据实告诉用户没查到，不要编造。"
        else buildString {
            appendLine("联网搜索结果（回答时带来源链接，区分已证实与未证实）：")
            results.take(5).forEachIndexed { i, r ->
                appendLine("${i + 1}. [${r.first}](${r.third}) ${r.second}")
            }
        }
    }

    private fun fetch(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000; conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun strip(html: String) = html.replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">").trim()

    private fun duckDuckGo(q: String): List<Triple<String, String, String>> {
        val html = fetch("https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(q, "UTF-8"))
        val out = mutableListOf<Triple<String, String, String>>()
        val linkRe = Regex("""<a[^>]+class="result__a"[^>]+href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
        val snipRe = Regex("""<a[^>]+class="result__snippet"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
        val snips = snipRe.findAll(html).map { strip(it.groupValues[1]) }.toList()
        linkRe.findAll(html).forEachIndexed { i, m ->
            var url = m.groupValues[1]
            if (url.contains("uddg=")) url = java.net.URLDecoder.decode(url.substringAfter("uddg=").substringBefore("&"), "UTF-8")
            out.add(Triple(strip(m.groupValues[2]), snips.getOrElse(i) { "" }, url))
        }
        return out
    }

    private fun bing(q: String): List<Triple<String, String, String>> {
        val html = fetch("https://www.bing.com/search?q=" + URLEncoder.encode(q, "UTF-8"))
        val out = mutableListOf<Triple<String, String, String>>()
        val re = Regex("""<li class="b_algo".*?<h2[^>]*><a[^>]+href="([^"]+)"[^>]*>(.*?)</a>.*?(?:<p[^>]*>(.*?)</p>)?""", RegexOption.DOT_MATCHES_ALL)
        re.findAll(html).forEach { m ->
            out.add(Triple(strip(m.groupValues[2]), strip(m.groupValues.getOrElse(3) { "" }), m.groupValues[1]))
        }
        return out
    }
}
