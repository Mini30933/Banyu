package com.roubao.autopilot.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

/** 一条联网搜索结果 */
data class SearchResult(val title: String, val url: String, val snippet: String)

/** 搜索区域：国际版必应（默认）/ 中国版必应（兜底，查国内内容时由模型指定） */
enum class SearchRegion(val label: String) {
    CN("中国版必应"),
    INTL("国际版必应");

    companion object {
        fun fromName(name: String?): SearchRegion =
            if (name?.lowercase() in listOf("cn", "china", "zh", "domestic")) CN else INTL
    }
}

/** 搜索结果 + 实际使用的版本（主通道失败自动用另一版兜底时 usedFallback=true） */
data class SearchOutcome(
    val results: List<SearchResult>,
    val regionUsed: SearchRegion,
    val usedFallback: Boolean
)

/** 带诊断类别的搜索失败，message 可直接展示给用户截图定位 */
class BingSearchException(message: String) : Exception(message)

/**
 * 联网搜索：必应网页搜索，免费、无需 API Key。
 *
 * 区域策略（用户真机实测后翻转）：默认全国际版（www.bing.com）；中国版（cn.bing.com）只做兜底——
 * 模型判断查国内内容更适合中国版时指定 CN，国际版失败时自动用中国版兜底重试一次。
 *
 * 通道（借鉴开源项目 godchen520/dsh-web-search-bing 的双通道思路，MIT）：
 * 中国版先走 RSS（cn.bing.com/search?ensearch=0&format=rss，结构化 XML、国内直连稳定），
 * 无结果再走 HTML 解析；国际版先走 HTML（www.bing.com/search），再走 cn 入口 ensearch=1 的 RSS。
 * 旧实现只抓 cn HTML 且带 setlang/mkt 参数——实测该组合会被 301 到必应首页（丢 /search 路径、无结果块），
 * 这是真机搜不到结果的最可能原因。
 */
object BingSearch {

    @Volatile
    private var activeCall: Call? = null

    /** 停止按钮：中断正在进行的搜索请求 */
    fun cancelActive() {
        activeCall?.cancel()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    // 桌面 Chrome UA：开源实现普遍用桌面 UA，移动 UA 返回的结果块更少且结构多变
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    suspend fun search(
        query: String,
        region: SearchRegion = SearchRegion.INTL,
        maxResults: Int = 6
    ): SearchOutcome = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) throw BingSearchException("联网搜索失败：搜索词为空")
        val enc = URLEncoder.encode(q, "UTF-8")

        // 主通道按区域排：默认国际版在前，中国版仅作兜底
        val cnAttempts = listOf(
            Attempt("中国版 RSS", "https://cn.bing.com/search?q=$enc&ensearch=0&format=rss", ::parseBingRss, "zh-CN,zh;q=0.9,en;q=0.8"),
            Attempt("中国版网页", "https://cn.bing.com/search?q=$enc&ensearch=0", ::parseBingHtml, "zh-CN,zh;q=0.9,en;q=0.8")
        )
        // 国际版明确带市场参数（借鉴 SearXNG：cc/ui 参数会污染结果，只用 mkt + Accept-Language 对齐）
        val intlAttempts = listOf(
            Attempt("国际版 RSS", "https://www.bing.com/search?q=$enc&format=rss&mkt=en-US", ::parseBingRss, "en-US,en;q=0.9"),
            Attempt("国际版网页", "https://www.bing.com/search?q=$enc&mkt=en-US", ::parseBingHtml, "en-US,en;q=0.9"),
            Attempt("国际版 RSS(中国入口)", "https://cn.bing.com/search?q=$enc&ensearch=1&format=rss", ::parseBingRss, "en-US,en;q=0.9")
        )
        val plan: List<Pair<SearchRegion, Attempt>> = when (region) {
            SearchRegion.CN ->
                cnAttempts.map { SearchRegion.CN to it } + intlAttempts.map { SearchRegion.INTL to it }
            SearchRegion.INTL ->
                intlAttempts.map { SearchRegion.INTL to it } + cnAttempts.map { SearchRegion.CN to it }
        }

        val failures = mutableListOf<String>()
        for ((attemptRegion, attempt) in plan) {
            currentCoroutineContext().ensureActive()
            try {
                val body = fetch(attempt.url, attempt.acceptLanguage)
                val parsed = attempt.parser(body)
                // 相关性过滤：必应偶尔返回与查询完全无关的降级结果（真机实测日语购物页），
                // 与查询关键词毫无交集的结果一律丢弃；整批都不相关就换下一通道
                val results = parsed.filter { isRelevant(q, it) }.take(maxResults)
                if (results.isNotEmpty()) {
                    return@withContext SearchOutcome(
                        results = results,
                        regionUsed = attemptRegion,
                        usedFallback = attemptRegion != region
                    )
                }
                failures += if (parsed.isNotEmpty()) {
                    "${attempt.name}：返回 ${parsed.size} 条但与查询不相关（必应降级结果，已丢弃）"
                } else {
                    "${attempt.name}：${diagnoseEmpty(body)}"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BingSearchException) {
                failures += "${attempt.name}：${e.message}"
            } catch (e: Exception) {
                failures += "${attempt.name}：网络错误（${e.javaClass.simpleName}）"
            }
        }
        throw BingSearchException(
            "联网搜索失败（${failures.joinToString("；")}）"
        )
    }

    private data class Attempt(
        val name: String,
        val url: String,
        val parser: (String) -> List<SearchResult>,
        val acceptLanguage: String
    )

    /**
     * 结果与查询是否相关：英文词（>=3 字母）或中文双字词组任一命中标题/摘要即算相关。
     * 查询提不出关键词时不过滤。
     */
    fun isRelevant(query: String, result: SearchResult): Boolean {
        val haystack = (result.title + " " + result.snippet).lowercase()
        val englishWords = Regex("[a-zA-Z][a-zA-Z0-9]{2,}").findAll(query)
            .map { it.value.lowercase() }.toList()
        if (englishWords.any { haystack.contains(it) }) return true
        val cjkRuns = Regex("[\u4e00-\u9fff]+").findAll(query).map { it.value }.toList()
        val bigrams = cjkRuns.flatMap { run ->
            if (run.length == 1) listOf(run)
            else (0 until run.length - 1).map { run.substring(it, it + 2) }
        }
        if (bigrams.any { haystack.contains(it) }) return true
        return englishWords.isEmpty() && bigrams.isEmpty()
    }

    private fun fetch(url: String, acceptLanguage: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", acceptLanguage)
            .header(
                "Accept",
                "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            )
            .header("Referer", if (url.contains("www.bing.com")) "https://www.bing.com/" else "https://cn.bing.com/")
            .build()
        val call = client.newCall(request)
        activeCall = call
        try {
        call.execute().use { resp ->
            if (!resp.isSuccessful) {
                throw BingSearchException("HTTP ${resp.code}")
            }
            return resp.body?.string()
                ?: throw BingSearchException("返回内容为空")
        }
        } finally {
            if (activeCall === call) activeCall = null
        }
    }

    /** 解析为空时给诊断类别：验证码 / 被跳到首页无结果块 / 页面无结果 */
    private fun diagnoseEmpty(body: String): String = when {
        body.contains("captcha", ignoreCase = true) ||
            body.contains("验证码") || body.contains("人机验证") ||
            body.contains("异常流量") -> "触发人机验证"
        !body.contains("b_algo") && !body.contains("<item>") ->
            "页面无结果块（可能被重定向到首页，返回 ${body.length} 字符）"
        else -> "页面有结果块但解析为空（返回 ${body.length} 字符）"
    }

    /** 解析必应 RSS（format=rss）：<item><title>/<link>/<description> */
    fun parseBingRss(xml: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seenUrls = HashSet<String>()
        val itemRegex = Regex("""<item>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
        fun tag(block: String, name: String): String =
            Regex("""<$name>(.*?)</$name>""", RegexOption.DOT_MATCHES_ALL)
                .find(block)?.groupValues?.get(1)?.let { cleanText(it) } ?: ""
        for (m in itemRegex.findAll(xml)) {
            val block = m.groupValues[1]
            val title = tag(block, "title")
            val url = resolveBingRedirect(tag(block, "link"))
            if (title.isEmpty() || !url.startsWith("http")) continue
            if (!seenUrls.add(url)) continue
            results.add(SearchResult(title, url, tag(block, "description")))
        }
        return results
    }

    /**
     * 解析必应结果页 HTML。兼容：
     * - 新版：<div class="b_algoheader"><a href="URL"><h2>标题</h2></a></div><div class="b_caption"><p>摘要</p>
     * - 经典：<h2><a href="URL">标题</a></h2> ... <div class="b_caption"><p>摘要</p>
     * 结果块切分兼容 class 属性不在首位、带额外 class 的写法。
     * 必应跳转链接（/ck/a?...&u=a1<base64>）会解码还原真实地址。
     */
    fun parseBingHtml(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seenUrls = HashSet<String>()

        val blocks = html.split(Regex("""<li[^>]*class="[^"]*\bb_algo\b""")).drop(1)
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
        decodeHtmlEntities(
            html.replace(Regex("""<!\[CDATA\[(.*?)]]>""", RegexOption.DOT_MATCHES_ALL), "$1")
                .replace(Regex("<[^>]+>"), " ")
        )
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
