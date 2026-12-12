package com.roubao.autopilot.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.coroutines.resume

/**
 * 必应隐藏 WebView 抓取通道（借鉴 Cherry Studio 本地搜索的隐藏窗口方案）。
 *
 * 背景：用户真机（国内网络）直连请求必应全通道失败——国际版返回与查询无关的降级结果、
 * 中国版疑似重定向首页，海外 VM 实测却都正常。国内必应对非浏览器流量（无 JS、无真实
 * Cookie 链）降级，WebView 里加载搜索页最接近真实浏览器，是必应通道最后的救法。
 *
 * 做法：主线程建一个不挂到界面的 WebView 加载必应搜索页，页面完成后用 JS 提取
 * #b_results .b_algo 结果（标题/链接/摘要），超时或出错返回空由引擎链继续兜底。
 * 只在多引擎第一层（360/神马/百度/搜狗）凑不够结果时才走这里，不拖慢正常搜索。
 */
object BingWebViewSearch {

    @Volatile
    private var activeWebView: WebView? = null

    /** 停止按钮：中断正在进行的 WebView 抓取 */
    fun cancelActive() {
        val wv = activeWebView ?: return
        Handler(Looper.getMainLooper()).post {
            try {
                wv.stopLoading()
                wv.destroy()
            } catch (e: Exception) {
                // 已销毁则忽略
            }
            if (activeWebView === wv) activeWebView = null
        }
    }

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private const val EXTRACT_JS = """
(function(){
  var out=[];
  var items=document.querySelectorAll('#b_results .b_algo, li.b_algo');
  for(var i=0;i<items.length && out.length<10;i++){
    var a=items[i].querySelector('h2 a');
    if(!a) continue;
    var cap=items[i].querySelector('.b_caption p, .b_snippet, p');
    out.push({title:(a.innerText||'').trim(), url:a.href||'',
      snippet:cap?(cap.innerText||'').trim():''});
  }
  return JSON.stringify(out);
})()
"""

    /**
     * 在隐藏 WebView 里搜必应。region 决定先试哪个域名（国内内容先 cn、国际内容先 www），
     * 第一个域名拿不到结果自动换另一个。失败/超时返回空列表，不抛异常。
     */
    suspend fun search(context: Context, query: String, region: SearchRegion): List<SearchResult> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val urls = when (region) {
            SearchRegion.CN -> listOf(
                "https://cn.bing.com/search?q=$enc&ensearch=0",
                "https://www.bing.com/search?q=$enc&ensearch=1"
            )
            SearchRegion.INTL -> listOf(
                "https://www.bing.com/search?q=$enc&ensearch=1",
                "https://cn.bing.com/search?q=$enc&ensearch=0"
            )
        }
        for (url in urls) {
            val results = withTimeoutOrNull(12_000) { loadAndExtract(context, url) }
            if (!results.isNullOrEmpty()) return results
        }
        return emptyList()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun loadAndExtract(context: Context, url: String): List<SearchResult> =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val webView = WebView(context.applicationContext)
                activeWebView = webView
                var finished = false
                fun finish(results: List<SearchResult>) {
                    if (finished) return
                    finished = true
                    try {
                        webView.stopLoading()
                        webView.destroy()
                    } catch (e: Exception) {
                        // 忽略销毁异常
                    }
                    if (activeWebView === webView) activeWebView = null
                    if (cont.isActive) cont.resume(results)
                }
                cont.invokeOnCancellation {
                    Handler(Looper.getMainLooper()).post { finish(emptyList()) }
                }
                webView.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    userAgentString = DESKTOP_UA
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                }
                var extractAttempts = 0
                fun tryExtract() {
                    if (finished) return
                    webView.evaluateJavascript(EXTRACT_JS) { value ->
                        val results = parseExtracted(value)
                        extractAttempts++
                        if (results.isNotEmpty() || extractAttempts >= 3) {
                            finish(results)
                        } else {
                            // 结果区可能还没渲染完，稍等再提一次
                            Handler(Looper.getMainLooper()).postDelayed({ tryExtract() }, 900)
                        }
                    }
                }
                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                        Handler(Looper.getMainLooper()).postDelayed({ tryExtract() }, 600)
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) finish(emptyList())
                    }
                }
                webView.loadUrl(url)
            }
        }

    /** evaluateJavascript 回调是 JSON 编码的字符串，解两层拿到结果数组 */
    private fun parseExtracted(value: String?): List<SearchResult> {
        if (value.isNullOrBlank() || value == "null") return emptyList()
        return try {
            val jsonText = JSONObject("{\"v\":$value}").optString("v")
            val array = JSONArray(jsonText)
            val results = mutableListOf<SearchResult>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val title = item.optString("title").trim()
                val rawUrl = item.optString("url").trim()
                if (title.isBlank() || rawUrl.isBlank()) continue
                results += SearchResult(
                    title = title,
                    snippet = item.optString("snippet").trim(),
                    url = SearchParsers.resolveBingRedirect(rawUrl)
                )
            }
            results
        } catch (e: Exception) {
            emptyList()
        }
    }
}
