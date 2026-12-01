package io.github.bags156.dailyfacts.food

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * Opens a page in an off-screen browser on the phone and reads its text once its scripts have built the
 * menu. Used for ordering sites that send an empty page and fill it in with JavaScript. Nothing from the
 * page can reach the app: no JavaScript bridge, no file access, and only http(s) navigation.
 */
object PageRenderer {
    private const val READ_TEXT =
        "(function(){try{window.scrollTo(0,document.body?document.body.scrollHeight:0);}catch(e){}" +
            "return (document.title||'')+'\\u0001'+(document.body?document.body.innerText:'');})()"

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun render(context: Context, url: String, timeoutMs: Long = 40_000): RenderedPage? = withContext(Dispatchers.Main) {
        var view: WebView? = null
        // What the page showed at the last read, kept in case it never settles before the time is up.
        var last: RenderedPage? = null
        try {
            withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine { cont ->
                    val wv = WebView(context.applicationContext)
                    view = wv
                    wv.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        blockNetworkImage = true
                        userAgentString = userAgentString.replace("; wv", "")
                    }
                    // A phone-sized page, so layouts that only build what's on screen still build the menu.
                    wv.measure(
                        android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY),
                    )
                    wv.layout(0, 0, 1080, 2400)
                    val handler = Handler(Looper.getMainLooper())
                    var lastLength = -1
                    var stable = 0
                    var polls = 0
                    var started = false

                    fun poll() {
                        if (!cont.isActive) return
                        wv.evaluateJavascript(READ_TEXT) { raw ->
                            if (!cont.isActive) return@evaluateJavascript
                            val s = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull().orEmpty()
                            val title = s.substringBefore('\u0001')
                            val text = s.substringAfter('\u0001', "")
                            polls++
                            stable = if (text.length == lastLength) stable + 1 else 0
                            lastLength = text.length
                            last = RenderedPage(wv.url ?: url, title, text)
                            android.util.Log.i("DailyFacts", "render ${MenuSearch.host(url)} read $polls: ${text.length} chars, title \"${title.take(60)}\"")
                            // Done when the text has stopped growing for two reads, or after ~20 s of reading.
                            if ((text.length > 400 && stable >= 2) || polls >= 14) {
                                cont.resume(RenderedPage(wv.url ?: url, title, text))
                            } else {
                                handler.postDelayed({ poll() }, 1500)
                            }
                        }
                    }

                    wv.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            request.url.scheme !in setOf("http", "https")

                        override fun onPageFinished(view: WebView, finishedUrl: String) {
                            android.util.Log.i("DailyFacts", "render: finished ${MenuSearch.host(finishedUrl)}")
                            if (!started) {
                                started = true
                                handler.postDelayed({ poll() }, 2000)
                            }
                        }
                    }
                    cont.invokeOnCancellation { handler.removeCallbacksAndMessages(null) }
                    android.util.Log.i("DailyFacts", "render ${MenuSearch.host(url)}: opening")
                    // Some pages never report finishing (a request that hangs); read them anyway.
                    handler.postDelayed({ if (!started) { started = true; poll() } }, 8000)
                    wv.loadUrl(url)
                }
            } ?: last
        } catch (e: Throwable) {
            android.util.Log.w("DailyFacts", "render failed for $url", e)
            null
        } finally {
            view?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
        }
    }
}
