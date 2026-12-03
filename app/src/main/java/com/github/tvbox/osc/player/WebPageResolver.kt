package com.github.tvbox.osc.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.KV
import com.github.tvbox.osc.util.LOG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

/**
 * 解析接口（网页解析）。移植 Yumilo 的「网页解析环境」思路：
 * 线路给的是一张网页而不是媒体地址时，用内置 WebView 真把页面打开，边加载边盯着网络请求，
 * 第一个 m3u8 / mp4 / mpd 之类的媒体地址就是我们要的直链。
 *
 * 只看、只拦截，不改页面内容；超时就当失败，调用方自己回退到别的线路。
 */
object WebPageResolver {

    private const val TIMEOUT_MS = 25000L

    private val mediaExt = listOf(".m3u8", ".mp4", ".flv", ".mpd", ".mkv", ".ts", ".mov", ".webm")

    fun enabled(): Boolean = KV.get(HawkConfig.WEB_PARSE_ENABLED, HawkConfig.WEB_PARSE_ENABLED_DEFAULT)

    /** 这个地址是不是「一张网页」而不是能直接播的媒体地址。 */
    fun looksLikeWebPage(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val low = url.lowercase()
        if (low.startsWith("data:") || low.startsWith("rtmp") || low.startsWith("rtsp")) return false
        if (!low.startsWith("http://") && !low.startsWith("https://")) return false
        if (mediaExt.any { low.contains(it) }) return false
        return true
    }

    fun shouldResolve(url: String?): Boolean = enabled() && looksLikeWebPage(url)

    private fun isMediaUrl(url: String): Boolean {
        val low = url.lowercase()
        if (mediaExt.any { low.contains(it) }) return true
        // 有些站点媒体地址藏在参数里
        return low.contains("m3u8") || low.contains("playlist") || low.contains("format=mp4")
    }

    suspend fun resolve(context: Context, url: String, userAgent: String? = null): String? =
        withContext(Dispatchers.Main) {
            var webView: WebView? = null
            try {
                kotlinx.coroutines.withTimeoutOrNull(TIMEOUT_MS) {
                    suspendCancellableCoroutine<String?> { cont ->
                        val view = createWebView(context, userAgent)
                        webView = view
                        var finished = false
                        val main = Handler(Looper.getMainLooper())

                        fun finish(result: String?) {
                            if (finished) return
                            finished = true
                            main.removeCallbacksAndMessages(null)
                            runCatching {
                                view.stopLoading()
                                view.loadUrl("about:blank")
                                (view.parent as? android.view.ViewGroup)?.removeView(view)
                                view.destroy()
                            }
                            if (cont.isActive) cont.resume(result)
                        }

                        view.webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                v: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                val u = request?.url?.toString() ?: return null
                                if (isMediaUrl(u) && !u.contains("ad") ) {
                                    LOG.i("echo-webparse: hit " + u.take(120))
                                    finish(u)
                                }
                                return null
                            }

                            override fun onPageStarted(v: WebView?, u: String?, favicon: Bitmap?) {
                                super.onPageStarted(v, u, favicon)
                                injectScan(v) { finish(it) }
                            }

                            override fun onPageFinished(v: WebView?, u: String?) {
                                super.onPageFinished(v, u)
                                injectScan(v) { finish(it) }
                            }
                        }
                        cont.invokeOnCancellation { finish(null) }
                        view.loadUrl(url)
                        // 有些站点媒体地址是 JS 拼出来的，隔一会儿再扫两遍
                        main.postDelayed({ injectScan(view) { finish(it) } }, 4000)
                        main.postDelayed({ injectScan(view) { finish(it) } }, 10000)
                    }
                }
            } catch (e: Throwable) {
                LOG.i("echo-webparse failed: " + e.message)
                null
            } finally {
                runCatching { webView?.destroy() }
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(context: Context, userAgent: String?): WebView {
        val view = WebView(context.applicationContext)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = userAgent ?: ("Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
        }
        view.setLayerType(android.view.View.LAYER_TYPE_NONE, null)
        return view
    }

    /** 扫页面里现成的 video / source 标签。 */
    private fun injectScan(view: WebView?, onMediaFound: (String) -> Unit = {}) {
        if (view == null) return
        val js = """
            (function(){
              var out = [];
              try {
                document.querySelectorAll('video,source').forEach(function(n){
                  var s = n.src || n.getAttribute('data-src') || '';
                  if (s) out.push(s);
                });
                document.querySelectorAll('iframe').forEach(function(n){
                  var s = n.src || '';
                  if (s) out.push(s);
                });
              } catch(e) {}
              return out.join('\n');
            })();
        """.trimIndent()
        runCatching {
            view.evaluateJavascript(js) { result ->
                val clean = result?.replace("\\n", "\n")?.replace("\"", "") ?: return@evaluateJavascript
                clean.split("\n").firstOrNull { isMediaUrl(it) }?.let {
                    LOG.i("echo-webparse: dom " + it.take(120))
                    onMediaFound(it)
                }
            }
        }
    }
}
