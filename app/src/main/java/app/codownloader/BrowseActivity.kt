package app.codownloader

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback

/**
 * The web page of the Browse tab. It runs in its own process (":web"), so a website or Android's web part that crashes
 * can only close this page, never the downloads. It must not touch Jobs or Worker: those live in the main process.
 */
class BrowseActivity : Screen() {
    private lateinit var browse: Browse
    private lateinit var address: EditText
    private var ask = ""          // link in the open Download panel, or empty
    private var askPage = false   // the panel belongs to the open page, and follows it to the next video
    private var askWhole = false
    override val chosen get() = getSharedPreferences("web", Context.MODE_PRIVATE)!!

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val page = FrameLayout(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), 0) }
        address = field("", "Site address or YouTube search") { s -> ask = ""; hideKeys(); Browse.address(s)?.let { browse.open(it) } }
        val top = LinearLayout(this).apply {
            setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(button("Back") { back() }, LinearLayout.LayoutParams(-2, dp(40)).apply { marginEnd = dp(6) }); addView(address, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
        frame(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(top); addView(page, LinearLayout.LayoutParams(-1, 0, 1f)); addView(body) }) { if (it != BROWSE) main(it) }
        browse = Browse(this, page) { draw() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() = back() })
        take(intent)
        b?.getString("page")?.let { if (it.isNotEmpty()) browse.open(it) }
        if (browse.url.isEmpty()) close()
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putString("page", browse.url) }
    override fun onStart() { super.onStart(); browse.resume() }
    override fun onStop() { browse.pause(); super.onStop() }
    override fun onDestroy() { browse.destroy(); super.onDestroy() }

    private fun take(i: Intent) {
        if (i.hasExtra("audio")) chosen.edit().putBoolean("audio", i.getBooleanExtra("audio", true)).putString("qa", i.getStringExtra("qa")).putString("qv", i.getStringExtra("qv")).apply()
        val u = i.getStringExtra("url") ?: ""
        if (u.isNotEmpty()) { ask = ""; browse.open(u) } else if (browse.url.isNotEmpty()) draw()
    }

    private fun main(tab: Int) = startActivity(Intent(this, MainActivity::class.java).putExtra("tab", tab).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION))
    /** Back to the start page with the site buttons. */
    fun close() { if (!isFinishing) { main(BROWSE); finish() } }
    private fun back() { if (ask.isNotEmpty()) { ask = ""; draw() } else if (!browse.back()) close() }
    private fun hideKeys() { address.clearFocus(); sys(InputMethodManager::class.java).hideSoftInputFromWindow(address.windowToken, 0) }

    /** Opens the MP3 / Video choice for this link, under the web page. */
    fun askDownload(u: String, page: Boolean = false) { ask = u; askPage = page; askWhole = u.contains("/playlist?"); draw() }

    override fun draw() {
        mark(BROWSE)
        val u = browse.url
        if (!address.hasFocus()) u.removePrefix("https://").removePrefix("www.").let { if (address.text.toString() != it) address.setText(it) }
        body.removeAllViews()
        if (ask.isNotEmpty() && askPage) ask = if (Browse.problem(u) == null) u.substringBefore('#') else ""
        if (ask.isEmpty()) { row(button("Download", true) { Browse.problem(browse.url)?.let(::toast) ?: askDownload(browse.url.substringBefore('#'), true) }, high = 40, gap = 4); return }
        val (audio, q) = choice(body)
        if (ask.contains("list=") && !ask.contains("/playlist?")) {
            label("Playlist")
            row(pick("This one", !askWhole) { askWhole = false }, pick("Whole playlist", askWhole) { askWhole = true })
        }
        row(button("Close") { ask = ""; draw() }, button("Start download", true) {
            askPermissions()
            sendBroadcast(Intent(this, AddReceiver::class.java).putExtra("url", ask).putExtra("audio", audio).putExtra("q", q).putExtra("whole", askWhole)
                .putExtra("title", if (askPage && !askWhole) browse.title.ifEmpty { ask } else ask).addFlags(Intent.FLAG_RECEIVER_FOREGROUND))
            ask = ""; draw(); toast("Added. See Downloads.")
        })
    }
}

/** Takes a download from the web process into the list of the main process. Only this app can call it. */
class AddReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val audio = i.getBooleanExtra("audio", true); val q = i.getStringExtra("q") ?: return; val u = i.getStringExtra("url") ?: return
        c.prefs().edit().putBoolean("audio", audio).putString(if (audio) "qa" else "qv", q).apply()
        Jobs.add(u, audio, q, i.getBooleanExtra("whole", false), i.getStringExtra("title") ?: u)
        Start.now(c)
    }
}

/** Takes a shared link or a tapped notification to the one main screen, also when a web page is on top of it. */
class OpenActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val go = Intent(this, MainActivity::class.java)
        if (intent.action == Intent.ACTION_SEND) go.putExtra(Intent.EXTRA_TEXT, intent.getStringExtra(Intent.EXTRA_TEXT) ?: "") else go.putExtra("tab", intent.getIntExtra("tab", Screen.JOBS))
        val m = MainActivity.here
        if (m != null) {
            sys(android.app.ActivityManager::class.java).appTasks.firstOrNull { (if (Build.VERSION.SDK_INT >= 29) it.taskInfo?.taskId else @Suppress("DEPRECATION") it.taskInfo?.id) == m.taskId }?.moveToFront()
            m.startActivity(go.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        } else startActivity(go.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
