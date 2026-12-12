package com.roubao.autopilot.data

import java.net.URLDecoder
import java.util.Base64

/** 一条联网搜索结果 */
data class SearchResult(val title: String, val url: String, val snippet: String)

/**
 * 各搜索引擎结果页解析器（纯函数，无网络依赖，可独立自测）。
 * 选择器借鉴开源项目公开的事实性信息（SearXNG 引擎文档、Cherry Studio 本地搜索、
 * 国内四源并行实现 search.rs 的结构描述），代码为自行实现，未复制 AGPL 代码。
 */
object SearchParsers {

    // ---------- 必应 ----------

    /** 必应 RSS（format=rss）：<item><title>/<link>/<description> */
    fun parseBingRss(xml: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seen = HashSet<String>()
        val itemRegex = Regex("""<item>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
        fun tag(block: String, name: String): String =
            Regex("""<$name>(.*?)</$name>""", RegexOption.DOT_MATCHES_ALL)
                .find(block)?.groupValues?.get(1)?.let { cleanText(it) } ?: ""
        for (m in itemRegex.findAll(xml)) {
            val block = m.groupValues[1]
            val title = tag(block, "title")
            val url = resolveBingRedirect(tag(block, "link"))
            if (title.isEmpty() || !url.startsWith("http") || !seen.add(url)) continue
            results.add(SearchResult(title, url, tag(block, "description")))
        }
        return results
    }

    /** 必应结果页 HTML：li.b_algo 块，b_algoheader 或经典 h2>a，摘要 b_caption p */
    fun parseBingHtml(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seen = HashSet<String>()
        val blocks = html.split(Regex("""<li[^>]*class="[^"]*\bb_algo\b""")).drop(1)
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
        for (chunk in blocks) {
            val m = headerRegex.find(chunk) ?: classicRegex.find(chunk) ?: continue
            val title = cleanText(m.groupValues[2])
            val url = resolveBingRedirect(decodeHtmlEntities(m.groupValues[1]).trim())
            if (title.isEmpty() || !url.startsWith("http") || !seen.add(url)) continue
            val snippet = cleanText(
                captionRegex.find(chunk)?.groupValues?.get(1)
                    ?: anyPRegex.find(chunk)?.groupValues?.get(1) ?: ""
            )
            results.add(SearchResult(title, url, snippet))
        }
        return results
    }

    private fun resolveBingRedirect(url: String): String {
        if (!url.contains("/ck/a")) return url
        val u = Regex("""[?&]u=([^&]+)""").find(url)?.groupValues?.get(1) ?: return url
        val encoded = u.removePrefix("a1")
        return try {
            val rem = encoded.length % 4
            val padded = if (rem == 0) encoded else encoded + "=".repeat(4 - rem)
            val decoded = String(Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
            if (decoded.startsWith("http")) decoded else url
        } catch (e: Exception) {
            url
        }
    }

    // ---------- 百度 PC ----------

    /**
     * 百度 PC 结果页：div.result.c-container 块，真实 URL 在块的 mu 属性
     * （标题链接是 baidu.com/link? 跳转不可直接用），标题 h3，摘要 summary-text/c-abstract。
     */
    fun parseBaiduHtml(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seen = HashSet<String>()
        val blocks = html.split(Regex("""<div class="result c-container""")).drop(1)
        val muRegex = Regex("""\bmu="(https?://[^"]+)"""")
        val h3Regex = Regex("""<h3[^>]*>(.*?)</h3>""", RegexOption.DOT_MATCHES_ALL)
        val titleClassRegex = Regex(
            """class="[^"]*cosc-title[^"]*"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL
        )
        val snippetRegexes = listOf(
            Regex("""class="[^"]*summary-text[^"]*"[^>]*>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL),
            Regex("""class="[^"]*c-abstract[^"]*"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL),
            Regex("""class="[^"]*cos-line-clamp-2[^"]*"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
        )
        for (chunk in blocks) {
            val url = muRegex.find(chunk.take(600))?.groupValues?.get(1)
                ?.let { decodeHtmlEntities(it) } ?: continue
            val title = cleanText(
                h3Regex.find(chunk)?.groupValues?.get(1)
                    ?: titleClassRegex.find(chunk)?.groupValues?.get(1) ?: ""
            )
            if (title.isEmpty() || !seen.add(url)) continue
            val snippet = snippetRegexes.firstNotNullOfOrNull { r ->
                r.find(chunk)?.groupValues?.get(1)?.let { cleanText(it) }
                    ?.takeIf { it.isNotEmpty() }
            } ?: ""
            results.add(SearchResult(title, url, snippet))
        }
        return results
    }

    /** 百度 tn=json 隐藏接口：feed.entry[] 的 title/link/content（未公开接口，仅兜底） */
    fun parseBaiduJson(json: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seen = HashSet<String>()
        val entryRegex = Regex(
            """"title"\s*:\s*"(.*?)"\s*,\s*"link"\s*:\s*"(https?://[^"]+)"(?:\s*,\s*"content"\s*:\s*"(.*?)")?""",
            RegexOption.DOT_MATCHES_ALL
        )
        for (m in entryRegex.findAll(json)) {
            val title = cleanText(unescapeJson(m.groupValues[1]))
            val url = unescapeJson(m.groupValues[2])
            if (title.isEmpty() || !seen.add(url)) continue
            results.add(SearchResult(title, url, cleanText(unescapeJson(m.groupValues[3]))))
        }
        return results
    }

    // ---------- 360 搜索 ----------

    /** 360 结果页：li.res-list，标题 h3.res-title a，真实 URL 在 data-mdurl，摘要 res-list-summary/res-desc */
    fun parseSo360Html(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seen = HashSet<String>()
        val blocks = html.split(Regex("""<li[^>]*class="[^"]*\bres-list\b""")).drop(1)
        val titleRegex = Regex(
            """<h3[^>]*class="[^"]*res-title[^"]*"[^>]*>\s*<a[^>]*>(.*?)</a>""",
            RegexOption.DOT_MATCHES_ALL
        )
        val mdurlRegex = Regex("""data-mdurl="(https?://[^"]+)"""")
        val hrefRegex = Regex("""<h3[^>]*>\s*<a[^>]*href="([^"]+)"""")
        val snippetRegexes = listOf(
            Regex("""class="[^"]*res-list-summary[^"]*"[^>]*>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL),
            Regex("""class="[^"]*res-desc[^"]*"[^>]*>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
        )
        for (chunk in blocks) {
            val title = cleanText(titleRegex.find(chunk)?.groupValues?.get(1) ?: "")
            val url = (mdurlRegex.find(chunk)?.groupValues?.get(1)
                ?: hrefRegex.find(chunk)?.groupValues?.get(1))
                ?.let { decodeHtmlEntities(it) } ?: continue
            if (title.isEmpty() || !url.startsWith("http") || url.contains("so.com/link")) continue
            if (!seen.add(url)) continue
            val snippet = snippetRegexes.firstNotNullOfOrNull { r ->
                r.find(chunk)?.groupValues?.get(1)?.let { cleanText(it) }
                    ?.takeIf { it.isNotEmpty() }
            } ?: ""
            results.add(SearchResult(title, url, snippet))
        }
        return results
    }

    // ---------- 搜狗 ----------

    /** 搜狗结果页：div.rb / div.vrwrap 卡片，标题 h3.pt a / .vr-title a，摘要 div.ft/.str-text */
    fun parseSogouHtml(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seen = HashSet<String>()
        val blocks = html.split(Regex("""<div class="(?:rb|vrwrap)[ "]""")).drop(1)
        val titleRegexes = listOf(
            Regex("""<h3[^>]*class="[^"]*\bpt\b[^"]*"[^>]*>\s*<a[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL),
            Regex("""class="[^"]*vr-title[^"]*"[^>]*>\s*<a[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL),
            Regex("""<h3[^>]*>\s*<a[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
        )
        val snippetRegexes = listOf(
            Regex("""<div class="ft"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL),
            Regex("""class="[^"]*str-text[^"]*"[^>]*>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
        )
        for (chunk in blocks) {
            val m = titleRegexes.firstNotNullOfOrNull { it.find(chunk) } ?: continue
            var url = decodeHtmlEntities(m.groupValues[1]).trim()
            if (url.startsWith("/")) url = "https://www.sogou.com$url"
            val title = cleanText(m.groupValues[2])
            if (title.isEmpty() || !url.startsWith("http") || !seen.add(url)) continue
            val snippet = snippetRegexes.firstNotNullOfOrNull { r ->
                r.find(chunk)?.groupValues?.get(1)?.let { cleanText(it) }
                    ?.takeIf { it.isNotEmpty() }
            } ?: ""
            results.add(SearchResult(title, url, snippet))
        }
        return results
    }

    // ---------- 神马搜索 ----------

    /**
     * 神马移动版结果页：sc_structure_template_normal 卡片，标题 qk-title-text，
     * 链接为真实地址，摘要 summary-section。中文查询时热榜在前、自然结果在后，
     * 只解析自然结果卡片天然跳过热榜。
     */
    fun parseShenmaHtml(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seen = HashSet<String>()
        val blocks = html.split("sc_structure_template_normal").drop(1)
        val titleRegex = Regex(
            """class="[^"]*qk-title-text[^"]*"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL
        )
        val hrefRegex = Regex("""<a[^>]*href="(https?://[^"]+)"""")
        val snippetRegex = Regex(
            """class="summary-section"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL
        )
        for (chunk in blocks) {
            val title = cleanText(titleRegex.find(chunk)?.groupValues?.get(1) ?: "")
            val url = hrefRegex.find(chunk)?.groupValues?.get(1)
                ?.let { decodeHtmlEntities(it) } ?: continue
            if (title.isEmpty() || url.contains("m.sm.cn/s?") || !seen.add(url)) continue
            val snippet = snippetRegex.find(chunk)?.groupValues?.get(1)
                ?.let { cleanText(it) } ?: ""
            results.add(SearchResult(title, url, snippet))
        }
        return results
    }

    // ---------- DuckDuckGo Lite ----------

    /** DDG Lite 表格页：a.result-link（href 为 //duckduckgo.com/l/?uddg=<编码真实URL>），td.result-snippet */
    fun parseDdgLiteHtml(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seen = HashSet<String>()
        val linkRegex = Regex(
            """<a[^>]*href="([^"]+)"[^>]*class=['"]result-link['"][^>]*>(.*?)</a>""",
            RegexOption.DOT_MATCHES_ALL
        )
        val snippetRegex = Regex(
            """class=['"]result-snippet['"][^>]*>(.*?)</td>""", RegexOption.DOT_MATCHES_ALL
        )
        val links = linkRegex.findAll(html).toList()
        val snippets = snippetRegex.findAll(html).map { cleanText(it.groupValues[1]) }.toList()
        links.forEachIndexed { i, m ->
            val raw = decodeHtmlEntities(m.groupValues[1])
            val url = Regex("""[?&]uddg=([^&]+)""").find(raw)?.groupValues?.get(1)
                ?.let { try { URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { null } }
                ?: raw
            val title = cleanText(m.groupValues[2])
            if (title.isEmpty() || !url.startsWith("http") || !seen.add(url)) return@forEachIndexed
            results.add(SearchResult(title, url, snippets.getOrElse(i) { "" }))
        }
        return results
    }

    // ---------- Mojeek / Brave / Ecosia（境外兜底，国内多半连不上，能连上才用） ----------

    /** Mojeek：ul.results-standard > li，标题 a.title/h2 a，摘要 p.s */
    fun parseMojeekHtml(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seen = HashSet<String>()
        val blocks = html.split(Regex("""<li[^>]*>""")).drop(1)
        val titleRegex = Regex(
            """<a[^>]*class="[^"]*\btitle\b[^"]*"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""",
            RegexOption.DOT_MATCHES_ALL
        )
        val titleRegex2 = Regex(
            """<h2[^>]*>\s*<a[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL
        )
        val snippetRegex = Regex(
            """<p[^>]*class="[^"]*\bs\b[^"]*"[^>]*>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL
        )
        for (chunk in blocks) {
            val m = titleRegex.find(chunk) ?: titleRegex2.find(chunk) ?: continue
            val url = decodeHtmlEntities(m.groupValues[1]).trim()
            val title = cleanText(m.groupValues[2])
            if (title.isEmpty() || !url.startsWith("http") || !seen.add(url)) continue
            val snippet = snippetRegex.find(chunk)?.groupValues?.get(1)
                ?.let { cleanText(it) } ?: ""
            results.add(SearchResult(title, url, snippet))
        }
        return results
    }

    /** Brave：div.snippet[data-type=web]，标题 a.result-header .snippet-title，摘要 .snippet-description */
    fun parseBraveHtml(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seen = HashSet<String>()
        val blocks = html.split(Regex("""<div[^>]*class="[^"]*\bsnippet\b[^"]*"[^>]*data-type="web""""))
            .drop(1)
        val linkRegex = Regex(
            """<a[^>]*class="[^"]*result-header[^"]*"[^>]*href="([^"]+)""""
        )
        val titleRegex = Regex(
            """class="[^"]*snippet-title[^"]*"[^>]*>(.*?)</""", RegexOption.DOT_MATCHES_ALL
        )
        val snippetRegex = Regex(
            """class="[^"]*snippet-description[^"]*"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL
        )
        for (chunk in blocks) {
            val url = linkRegex.find(chunk)?.groupValues?.get(1)
                ?.let { decodeHtmlEntities(it) } ?: continue
            val title = cleanText(titleRegex.find(chunk)?.groupValues?.get(1) ?: "")
            if (title.isEmpty() || !url.startsWith("http") || !seen.add(url)) continue
            val snippet = snippetRegex.find(chunk)?.groupValues?.get(1)
                ?.let { cleanText(it) } ?: ""
            results.add(SearchResult(title, url, snippet))
        }
        return results
    }

    /** Ecosia：article[data-test-id=organic-result]，标题 .result-title，摘要 .web-result-description */
    fun parseEcosiaHtml(html: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val seen = HashSet<String>()
        val blocks = html.split(Regex("""<article[^>]*data-test-id="organic-result"""")).drop(1)
        val linkRegex = Regex(
            """<a[^>]*class="[^"]*result-title[^"]*"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""",
            RegexOption.DOT_MATCHES_ALL
        )
        val linkRegex2 = Regex(
            """<a[^>]*href="([^"]+)"[^>]*class="[^"]*result-title[^"]*"[^>]*>(.*?)</a>""",
            RegexOption.DOT_MATCHES_ALL
        )
        val snippetRegex = Regex(
            """class="[^"]*web-result-description[^"]*"[^>]*>(.*?)</""", RegexOption.DOT_MATCHES_ALL
        )
        for (chunk in blocks) {
            val m = linkRegex.find(chunk) ?: linkRegex2.find(chunk) ?: continue
            val url = decodeHtmlEntities(m.groupValues[1]).trim()
            val title = cleanText(m.groupValues[2])
            if (title.isEmpty() || !url.startsWith("http") || !seen.add(url)) continue
            val snippet = snippetRegex.find(chunk)?.groupValues?.get(1)
                ?.let { cleanText(it) } ?: ""
            results.add(SearchResult(title, url, snippet))
        }
        return results
    }

    // ---------- 通用 ----------

    /**
     * 结果与查询是否相关：英文词（>=3 字母）或中文双字词组任一命中标题/摘要即算相关。
     * 查询提不出关键词时不过滤。必应降级结果（与查询完全无关）靠这个丢弃。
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

    /** 页面是否像验证码/质询页（检测到就降级跳过，不硬闯） */
    fun looksLikeCaptcha(body: String): Boolean {
        val lower = body.lowercase()
        return listOf(
            "安全验证", "请输入验证码", "人机验证", "异常流量", "访问异常页面",
            "antispider", "seccodeform", "showcaptcha", "sourceverifycode",
            "confirm you're not a robot", "confirm you’re not a robot",
            "bots use duckduckgo", "schedule a captcha", "javascript is required to complete this challenge"
        ).any { lower.contains(it.lowercase()) }
    }

    fun cleanText(html: String): String =
        decodeHtmlEntities(
            html.replace(Regex("""<!\[CDATA\[(.*?)]]>""", RegexOption.DOT_MATCHES_ALL), "$1")
                .replace(Regex("<[^>]+>"), " ")
        )
            .replace(Regex("\\s+"), " ")
            .trim()

    fun decodeHtmlEntities(s: String): String = s
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
        .replace(Regex("""&#(\d+);""")) { m ->
            m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
        }

    private fun unescapeJson(s: String): String = s
        .replace("\\/", "/")
        .replace("\\\"", "\"")
        .replace("\\n", " ")
        .replace(Regex("""\\u([0-9a-fA-F]{4})""")) { m ->
            m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
        }
}
