package app.codownloader

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.os.Build

/** The web page inside the Browse tab. The real websites are shown as they are; nothing is added to or read from them. */
class Browse(private val a: BrowseActivity, private val holder: FrameLayout, private val changed: () -> Unit) {
    private var web: WebView? = null
    private var full: View? = null
    private var fullDone: WebChromeClient.CustomViewCallback? = null
    /** The page that is open, or empty for the start page with the site buttons. */
    var url = ""; private set
    var loading = false; private set
    val title get() = (web?.title ?: "").replace(Regex("^\\(\\d+\\) "), "").replace(Regex("( - YouTube| - Twitch| on Twitch| on Vimeo)$"), "").trim()

    fun open(u: String) {
        if (web == null) create()
        url = u; loading = true
        web!!.onResume(); web!!.loadUrl(u); changed()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create() {
        val w = WebView(a)
        w.setBackgroundColor(Color.BLACK)
        w.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false }
        w.webViewClient = object : WebViewClient() {
            // Websites may try to open other apps; stay here.
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme != "https" && r.url.scheme != "http"
            @Deprecated("Deprecated in Java") override fun shouldOverrideUrlLoading(v: WebView, u: String) = !u.startsWith("https:") && !u.startsWith("http:") // Android 5 and 6
            override fun onPageStarted(v: WebView, u: String, i: Bitmap?) { if (v === web) { loading = true; at(u) } }
            override fun onPageFinished(v: WebView, u: String) { if (v === web) { loading = false; at(v.url ?: u) } }
            override fun doUpdateVisitedHistory(v: WebView, u: String, again: Boolean) { if (v === web) at(u) }
            // A website that crashes must not stop the app and its downloads.
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
                if (v === web) { a.close(); a.toast("That website stopped working. Open it again.") }
                return true
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(v: View, c: CustomViewCallback) { leaveFull(); full = v; fullDone = c; bars(false); (a.window.decorView as ViewGroup).addView(v, FrameLayout.LayoutParams(-1, -1).also { v.setBackgroundColor(Color.BLACK) }) }
            override fun onHideCustomView() = leaveFull()
        }
        w.setDownloadListener { u, _, _, _, _ -> if (u.startsWith("http")) a.askDownload(u) }
        web = w; holder.addView(w, FrameLayout.LayoutParams(-1, -1))
    }

    private fun at(u: String) { if (url.isNotEmpty() && u.startsWith("http")) { url = u; changed() } }

    private fun bars(show: Boolean) {
        a.requestedOrientation = if (show) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (Build.VERSION.SDK_INT >= 30) a.window.insetsController?.let {
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (show) it.show(WindowInsets.Type.systemBars()) else it.hide(WindowInsets.Type.systemBars())
        } else @Suppress("DEPRECATION") { a.window.decorView.systemUiVisibility = if (show) 0 else View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY }
    }
    private fun leaveFull() {
        val v = full ?: return
        full = null; (v.parent as? ViewGroup)?.removeView(v); bars(true); fullDone?.onCustomViewHidden(); fullDone = null
    }

    /** Returns false when there is nothing to go back to. */
    fun back(): Boolean {
        if (full != null) { leaveFull(); return true }
        if (web?.canGoBack() != true) return false
        web!!.goBack(); return true
    }

    fun pause() { leaveFull(); web?.let { it.onPause(); android.webkit.CookieManager.getInstance().flush() } } // keep choices such as "reject cookies"
    fun resume() { web?.onResume() }
    fun destroy() { web?.let { holder.removeView(it); it.destroy() }; web = null }

    companion object {
        /** Turns what was typed into an address; plain words become a YouTube search. */
        fun address(s: String): String? {
            val t = s.trim()
            return when {
                t.isEmpty() -> null
                Regex("^https?://\\S+$", RegexOption.IGNORE_CASE).matches(t) -> t
                Regex("^[^\\s/]+\\.[a-zA-Z]{2,}(/\\S*)?$").matches(t) -> "https://$t"
                else -> "https://m.youtube.com/results?search_query=" + Uri.encode(t)
            }
        }

        val SITES = listOf("YouTube" to "https://m.youtube.com/", "Twitch" to "https://m.twitch.tv/", "Dailymotion" to "https://www.dailymotion.com/", "Internet Archive" to "https://archive.org/details/movies")

        /** Null when this page can be downloaded, otherwise what to do first. Unknown sites are always allowed to try. */
        fun problem(u: String): String? {
            val x = Uri.parse(u); val h = (x.host ?: "").lowercase(); val p = x.path ?: ""
            fun on(d: String) = h == d || h.endsWith(".$d")
            return when {
                on("youtube.com") -> if (Regex("^/(watch|shorts/.+|live/.+|playlist|clip/.+)").containsMatchIn(p)) null else "Open a video first."
                on("twitch.tv") -> if (h.startsWith("clips.") && p.length > 1 || Regex("/(videos?|v|clip)/").containsMatchIn(p)) null else "Open a finished stream or a clip first. A live stream can be saved after it ends."
                on("vimeo.com") -> if (Regex("/\\d{5,}").containsMatchIn(p)) null else "Open a video first."
                on("dailymotion.com") -> if (Regex("/(video|playlist)/").containsMatchIn(p)) null else "Press the title of a video first, then Download."
                on("archive.org") -> if (Regex("^/details/(?!movies$|tv$|audio$|texts$).+").containsMatchIn(p)) null else "Open a video first."
                else -> null
            }
        }
    }
}
