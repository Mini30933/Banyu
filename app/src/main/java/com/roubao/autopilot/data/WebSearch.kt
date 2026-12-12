package com.roubao.autopilot.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** 搜索区域偏好：模型指定查国内内容填 CN，否则 INTL（只影响引擎链顺序，不限制可用引擎） */
enum class SearchRegion(val label: String) {
    CN("国内"),
    INTL("国际");

    companion object {
        fun fromName(name: String?): SearchRegion =
            if (name?.lowercase() in listOf("cn", "china", "zh", "domestic")) CN else INTL
    }
}

/** 搜索结果 + 实际贡献结果的引擎名（如「百度、必应国际版」） */
data class SearchOutcome(
    val results: List<SearchResult>,
    val engineLabel: String
)

/** 带简洁诊断的搜索失败，message 可直接展示给用户截图定位 */
class WebSearchException(message: String) : Exception(message)

/**
 * 联网搜索：多引擎兜底链，免费、无需 API Key。
 *
 * 背景：只用必应时用户真机（国内网络）全通道失败——国际版返回与查询无关的降级结果、
 * 中国版疑似重定向首页。调研开源实现（SearXNG 引擎、Cherry Studio 本地搜索、DDGS、
 * 国内四源并行 search.rs）后改多引擎：安卓端是用户自己的住宅/移动 IP、低频、用户主动
 * 触发，国内引擎对这种流量宽容得多。
 *
 * 链路：第一层四源并行（百度 / 必应国际版 / 360 / 搜狗，区域偏好只调顺序），
 * 合并去重 + 相关性过滤，够 3 条就返回；不够再逐个试第二层
 * （必应中国版 / 必应国际版网页 / 百度 JSON / DuckDuckGo Lite / Mojeek / Brave / Ecosia）。
 * 境外引擎国内多半连不上，短超时静默跳过；验证码页检测到立刻降级，不硬闯、不重试。
 * 头条/神马页面 JS 重且无开源验证过的选择器，未纳入；Google/Startpage/Yandex
 * 验证码墙 + 国内不可达，未纳入。
 */
object WebSearch {

    @Volatile
    private var activeCalls: MutableSet<Call> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var appContext: Context? = null

    /** 必应 WebView 通道需要 Context 建 WebView，App 启动/定时任务执行前注入 */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** 停止按钮：中断正在进行的搜索请求 */
    fun cancelActive() {
        activeCalls.forEach { it.cancel() }
        BingWebViewSearch.cancelActive()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    // 桌面 Chrome UA：开源实现普遍用桌面 UA，移动 UA 结果块更少且结构多变
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    // 每引擎独立的内存 Cookie（会话型反爬靠它，进程内有效即可）
    private val cookieJar = ConcurrentHashMap<String, String>()

    private class Engine(
        val name: String,
        val warmupUrl: String? = null,
        val webViewBing: Boolean = false,
        val buildRequest: (encQuery: String) -> RequestSpec
    )

    private data class RequestSpec(
        val url: String,
        val parser: (String) -> List<SearchResult>,
        val acceptLanguage: String = "zh-CN,zh;q=0.9,en;q=0.8",
        val referer: String,
        val formBody: Map<String, String>? = null
    )

    private fun engines(region: SearchRegion): Pair<List<Engine>, List<Engine>> {
        val baidu = Engine("百度", warmupUrl = "https://www.baidu.com/") { enc ->
            RequestSpec(
                url = "https://www.baidu.com/s?wd=$enc&rn=10",
                parser = SearchParsers::parseBaiduHtml,
                referer = "https://www.baidu.com/"
            )
        }
        val bingIntl = Engine("必应国际版") { enc ->
            RequestSpec(
                url = "https://www.bing.com/search?q=$enc&format=rss&mkt=en-US",
                parser = SearchParsers::parseBingRss,
                acceptLanguage = "en-US,en;q=0.9",
                referer = "https://www.bing.com/"
            )
        }
        val so360 = Engine("360搜索", warmupUrl = "https://www.so.com/") { enc ->
            RequestSpec(
                url = "https://www.so.com/s?q=$enc",
                parser = SearchParsers::parseSo360Html,
                referer = "https://www.so.com/"
            )
        }
        val sogou = Engine("搜狗", warmupUrl = "https://www.sogou.com/") { enc ->
            RequestSpec(
                url = "https://www.sogou.com/web?query=$enc",
                parser = SearchParsers::parseSogouHtml,
                referer = "https://www.sogou.com/"
            )
        }
        val shenma = Engine("神马") { enc ->
            RequestSpec(
                url = "https://m.sm.cn/s?q=$enc&from=wm899993",
                parser = SearchParsers::parseShenmaHtml,
                referer = "https://m.sm.cn/"
            )
        }
        val bingCn = Engine("必应中国版") { enc ->
            RequestSpec(
                url = "https://cn.bing.com/search?q=$enc&ensearch=0&format=rss",
                parser = SearchParsers::parseBingRss,
                referer = "https://cn.bing.com/"
            )
        }
        val bingIntlHtml = Engine("必应国际版网页") { enc ->
            RequestSpec(
                url = "https://www.bing.com/search?q=$enc&mkt=en-US",
                parser = SearchParsers::parseBingHtml,
                acceptLanguage = "en-US,en;q=0.9",
                referer = "https://www.bing.com/"
            )
        }
        val baiduJson = Engine("百度JSON") { enc ->
            RequestSpec(
                url = "https://www.baidu.com/s?wd=$enc&tn=json&rn=10",
                parser = SearchParsers::parseBaiduJson,
                referer = "https://www.baidu.com/"
            )
        }
        val ddgLite = Engine("DuckDuckGo") { enc ->
            RequestSpec(
                url = "https://lite.duckduckgo.com/lite/",
                parser = SearchParsers::parseDdgLiteHtml,
                acceptLanguage = "en-US,en;q=0.9",
                referer = "https://lite.duckduckgo.com/",
                formBody = mapOf("q" to enc, "kl" to "wt-wt")
            )
        }
        val mojeek = Engine("Mojeek") { enc ->
            RequestSpec(
                url = "https://www.mojeek.com/search?q=$enc",
                parser = SearchParsers::parseMojeekHtml,
                acceptLanguage = "en-US,en;q=0.9",
                referer = "https://www.mojeek.com/"
            )
        }
        val brave = Engine("Brave") { enc ->
            RequestSpec(
                url = "https://search.brave.com/search?q=$enc&source=web",
                parser = SearchParsers::parseBraveHtml,
                acceptLanguage = "en-US,en;q=0.9",
                referer = "https://search.brave.com/"
            )
        }
        val ecosia = Engine("Ecosia") { enc ->
            RequestSpec(
                url = "https://www.ecosia.org/search?q=$enc",
                parser = SearchParsers::parseEcosiaHtml,
                acceptLanguage = "en-US,en;q=0.9",
                referer = "https://www.ecosia.org/"
            )
        }

        val bingWebView = Engine("必应", webViewBing = true) { enc ->
            RequestSpec(
                url = "https://cn.bing.com/search?q=$enc&ensearch=0",
                parser = SearchParsers::parseBingHtml,
                referer = "https://cn.bing.com/"
            )
        }

        // 第一层只放真机验证国内能通的引擎并行（360 已验证兜底成功），
        // 必应直连国内降级已证实，降到第二层且先走 WebView 通道，不拖慢正常搜索
        val tier1 = when (region) {
            SearchRegion.CN -> listOf(so360, shenma, baidu, sogou)
            SearchRegion.INTL -> listOf(so360, baidu, shenma, sogou)
        }
        val tier2 = when (region) {
            SearchRegion.CN -> listOf(bingWebView, bingCn, bingIntl, bingIntlHtml, baiduJson, ddgLite, mojeek, brave, ecosia)
            SearchRegion.INTL -> listOf(bingWebView, bingIntl, bingCn, bingIntlHtml, baiduJson, ddgLite, mojeek, brave, ecosia)
        }
        return tier1 to tier2
    }

    private data class EngineResult(
        val engine: String,
        val results: List<SearchResult>,
        val failure: String?
    )

    suspend fun search(
        query: String,
        region: SearchRegion = SearchRegion.INTL,
        maxResults: Int = 6
    ): SearchOutcome = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) throw WebSearchException("联网搜索失败：搜索词为空")
        val enc = URLEncoder.encode(q, "UTF-8")
        val (tier1, tier2) = engines(region)

        val failures = mutableListOf<String>()
        val collected = mutableListOf<Pair<String, SearchResult>>()
        val seenUrls = HashSet<String>()

        fun absorb(er: EngineResult) {
            if (er.failure != null) {
                failures += "${er.engine}：${er.failure}"
                return
            }
            var added = 0
            for (r in er.results) {
                if (!SearchParsers.isRelevant(q, r)) continue
                val key = r.url.substringBefore('?').trimEnd('/')
                if (seenUrls.add(key)) {
                    collected += er.engine to r
                    added++
                }
            }
            if (added == 0) {
                failures += "${er.engine}：" +
                    if (er.results.isEmpty()) "无结果" else "结果不相关"
            }
        }

        fun outcome(): SearchOutcome {
            val picked = collected.take(maxResults)
            val contributors = picked.map { it.first }.distinct()
            return SearchOutcome(picked.map { it.second }, contributors.joinToString("、"))
        }

        // 第一层并行：国内可达的四源一起问，单源被反爬不影响其他源
        val tier1Results = coroutineScope {
            tier1.map { engine -> async { runEngine(engine, q, enc, region) } }.awaitAll()
        }
        currentCoroutineContext().ensureActive()
        tier1Results.forEach { absorb(it) }
        if (collected.size >= 3) return@withContext outcome()

        // 第二层逐个兜底，够数即停
        for (engine in tier2) {
            currentCoroutineContext().ensureActive()
            absorb(runEngine(engine, q, enc, region))
            if (collected.size >= 3) break
        }
        if (collected.isNotEmpty()) return@withContext outcome()

        throw WebSearchException("联网搜索失败（${failures.joinToString("；")}）")
    }

    private suspend fun runEngine(engine: Engine, query: String, enc: String, region: SearchRegion): EngineResult {
        return try {
            if (engine.webViewBing) {
                val ctx = appContext
                    ?: return EngineResult(engine.name, emptyList(), "未初始化")
                val results = BingWebViewSearch.search(ctx, query, region)
                return EngineResult(
                    engine.name, results,
                    if (results.isEmpty()) "无结果" else null
                )
            }
            engine.warmupUrl?.let { warmup(it) }
            val spec = engine.buildRequest(
                // DDG Lite 走表单 POST，q 要传原文由 FormBody 编码；其余引擎 URL 里用已编码的
                if (engine.name == "DuckDuckGo") query else enc
            )
            val body = fetch(spec)
            if (SearchParsers.looksLikeCaptcha(body)) {
                return EngineResult(engine.name, emptyList(), "验证码")
            }
            EngineResult(engine.name, spec.parser(body), null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: WebSearchException) {
            EngineResult(engine.name, emptyList(), e.message ?: "失败")
        } catch (e: Exception) {
            val code = when (e.javaClass.simpleName) {
                "SocketTimeoutException" -> "超时"
                "UnknownHostException" -> "连不上"
                "ConnectException" -> "连不上"
                else -> "网络错误"
            }
            EngineResult(engine.name, emptyList(), code)
        }
    }

    /** 先访问引擎首页拿会话 Cookie（百度/360/搜狗的会话型反爬靠它），失败不阻断搜索 */
    private fun warmup(url: String) {
        val host = hostOf(url)
        if (cookieJar.containsKey(host)) return
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .build()
            val call = client.newCall(request)
            activeCalls.add(call)
            try {
                call.execute().use { resp -> storeCookies(host, resp.headers("Set-Cookie")) }
            } finally {
                activeCalls.remove(call)
            }
        } catch (e: Exception) {
            // 预热失败照常搜，搜索请求自己再带 Cookie
        }
    }

    private fun fetch(spec: RequestSpec): String {
        val host = hostOf(spec.url)
        val builder = Request.Builder()
            .url(spec.url)
            .header("User-Agent", UA)
            .header("Accept-Language", spec.acceptLanguage)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", spec.referer)
        cookieJar[host]?.let { builder.header("Cookie", it) }
        spec.formBody?.let { fields ->
            val form = FormBody.Builder()
            fields.forEach { (k, v) -> form.add(k, v) }
            builder.post(form.build())
        }
        val call = client.newCall(builder.build())
        activeCalls.add(call)
        try {
            call.execute().use { resp ->
                storeCookies(host, resp.headers("Set-Cookie"))
                if (!resp.isSuccessful) throw WebSearchException("HTTP ${resp.code}")
                return resp.body?.string() ?: throw WebSearchException("返回为空")
            }
        } finally {
            activeCalls.remove(call)
        }
    }

    private fun storeCookies(host: String, setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        val pairs = setCookies.mapNotNull { it.substringBefore(';').trim().takeIf { p -> p.contains('=') } }
        if (pairs.isEmpty()) return
        val existing = cookieJar[host]?.split("; ")?.associate {
            it.substringBefore('=') to it
        }?.toMutableMap() ?: mutableMapOf()
        pairs.forEach { existing[it.substringBefore('=')] = it }
        cookieJar[host] = existing.values.joinToString("; ")
    }

    private fun hostOf(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore(':')
}
