package com.roubao.autopilot.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

/** 一条联网搜索结果 */
data class SearchResult(val title: String, val url: String, val snippet: String)

/**
 * 联网搜索：走必应网页搜索（cn.bing.com），免费、无需 API Key。
 * 带正常浏览器 UA 请求结果页，解析标题/摘要/链接。
 * 失败时抛带人话说明的异常，调用方负责提示并让对话继续（不能卡死）。
 */
object BingSearch {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun search(query: String, maxResults: Int = 6): List<SearchResult> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.isEmpty()) throw IllegalStateException("搜索词为空")
            val url = "https://cn.bing.com/search?q=" +
                URLEncoder.encode(q, "UTF-8") + "&setlang=zh-CN&mkt=zh-CN"
            val request = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            val html = try {
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("必应搜索暂时不可用（HTTP ${resp.code}）")
                    }
                    resp.body?.string() ?: throw IllegalStateException("必应搜索返回为空")
                }
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: Exception) {
                throw IllegalStateException("联网搜索失败：${e.message ?: "网络异常"}")
            }
            val results = parseBingHtml(html).take(maxResults)
            if (results.isEmpty()) {
                throw IllegalStateException("必应没有返回可用的搜索结果")
            }
            results
        }

    /**
     * 解析必应结果页 HTML。兼容两种结构：
     * - 新版：<div class="b_algoheader"><a href="URL"><h2>标题</h2></a></div><div class="b_caption"><p>摘要</p>
     * - 经典：<h2><a href="URL">标题</a></h2> ... <div class="b_caption"><p>摘要</p>
     * 必应跳转链接（/ck/a?...&u=a1<base64>）会解码还原真实地址。
     */
    fun parseBingHtml(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seenUrls = HashSet<String>()

        // 以每个结果块为单位切分，避免标题与摘要错配
        val blocks = html.split(Regex("""<li class="b_algo"""")).drop(1)
        val chunks = if (blocks.isNotEmpty()) blocks else listOf(html)

        val headerRegex = Regex(
            """class="b_algoheader"[^>]*>\s*<a[^>]*href="([^"]+)"[^>]*>\s*<h2[^>]*>(.*?)</h2>""",
            RegexOption.DOT_MATCHES_ALL
        )
        val classicRegex = Regex(
            """<h2[^>]*>\s*<a[^>]*href="([^"]+)"[^>]*>(.*?)</a>""",
            RegexOption.DOT_MATCHES_ALL
        )
        val captionRegex = Regex(
            """class="b_caption"[^>]*>\s*<p[^>]*>(.*?)</p>""",
            RegexOption.DOT_MATCHES_ALL
        )
        val anyPRegex = Regex("""<p[^>]*>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)

        for (chunk in chunks) {
            val titleMatch = headerRegex.find(chunk) ?: classicRegex.find(chunk) ?: continue
            val rawUrl = decodeHtmlEntities(titleMatch.groupValues[1]).trim()
            val title = cleanText(titleMatch.groupValues[2])
            if (title.isEmpty() || rawUrl.isEmpty()) continue
            val url = resolveBingRedirect(rawUrl)
            if (!url.startsWith("http")) continue
            if (!seenUrls.add(url)) continue
            val snippet = cleanText(
                captionRegex.find(chunk)?.groupValues?.get(1)
                    ?: anyPRegex.find(chunk)?.groupValues?.get(1)
                    ?: ""
            )
            results.add(SearchResult(title = title, url = url, snippet = snippet))
        }
        return results
    }

    /** 必应 /ck/a 跳转链接里 u=a1 后面是 base64url 编码的真实地址 */
    private fun resolveBingRedirect(url: String): String {
        if (!url.contains("/ck/a")) return url
        val u = Regex("""[?&]u=([^&]+)""").find(url)?.groupValues?.get(1) ?: return url
        val encoded = u.removePrefix("a1")
        return try {
            val decoded = String(
                Base64.getUrlDecoder().decode(encoded.padBase64()),
                Charsets.UTF_8
            )
            if (decoded.startsWith("http")) decoded else url
        } catch (e: Exception) {
            url
        }
    }

    private fun String.padBase64(): String {
        val rem = length % 4
        return if (rem == 0) this else this + "=".repeat(4 - rem)
    }

    private fun cleanText(html: String): String =
        decodeHtmlEntities(html.replace(Regex("<[^>]+>"), " "))
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun decodeHtmlEntities(s: String): String = s
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
}
