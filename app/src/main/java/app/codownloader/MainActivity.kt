package app.codownloader

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

class MainActivity : Screen() {
    companion object { @SuppressLint("StaticFieldLeak") var here: MainActivity? = null }
    private lateinit var scroll: ScrollView
    private var tab = BROWSE
    private var webOpen = false // a web page is open in BrowseActivity
    private var link = ""
    private var typed: EditText? = null // the link field on the screen
    private var title = ""
    private var author = ""
    private var cover: Bitmap? = null
    private var whole = false
    private var engineLine = ""
    private val bars = HashMap<String, Pair<ProgressBar, TextView>>()
    private var picking = "" // which folder the open folder screen is for; kept when Android closes this app behind that screen
    private val folderPick = registerForActivityResult(object : ActivityResultContracts.OpenDocumentTree() {
        // older Androids hide the phone's own storage in this screen unless they are asked to show it
        override fun createIntent(context: android.content.Context, input: Uri?) = super.createIntent(context, input).putExtra("android.content.extra.SHOW_ADVANCED", true).putExtra("android.provider.extra.SHOW_ADVANCED", true)
    }) { u -> val w = picking; picking = ""; if (u != null) picked(w, u); draw() }
    private fun picked(what: String, u: Uri) = when (what) {
        "audio", "video" -> if (Folders.set(this, what == "audio", u)) toast("Saved: " + Folders.label(this, what == "audio")) else toast("This folder cannot be written to. Choose another one.")
        "update" -> takeUpdateFolder(u)
        else -> Unit
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        here = this
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(16)) }
        scroll = ScrollView(this).apply { addView(body); if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false } // no grey shade after the Back key
        frame(scroll) { go(it) }
        if (b != null) { picking = b.getString("picking", ""); tab = b.getInt("tab"); link = b.getString("link", ""); } else take(intent)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { moveTaskToBack(true) } // an open web page may lie under this screen
        })
        draw()
        if (link.isNotEmpty()) look()
        if (Engine.checkDue(this)) updateEngine(true)
        checkForUpdate(true)
    }

    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putString("picking", picking); o.putInt("tab", tab); o.putString("link", link) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent); draw(); if (link.isNotEmpty()) look() }

    override fun onStart() {
        super.onStart()
        Jobs.listener = { full -> if (tab == JOBS) { if (full) draw() else progress() } }
        draw()
        if (Jobs.waiting()) Start.now(this)
    }
    override fun onResume() { super.onResume(); resumeUpdate(); if (tab == BROWSE && webOpen) { webOpen = false; draw() } } // the page was closed, or it crashed
    override fun onDestroy() { if (here === this) here = null; super.onDestroy() }
    override fun onStop() { Jobs.listener = null; super.onStop() }

    private fun take(i: Intent) {
        if (i.hasExtra("tab")) tab = i.getIntExtra("tab", BROWSE).coerceIn(BROWSE, SETTINGS)
        i.getStringExtra(Intent.EXTRA_TEXT)?.let { tab = GET; setLink(it) }
    }

    private fun setLink(s: String) {
        typed = null
        link = Regex("https?://\\S+").find(s)?.value ?: ""
        title = ""; author = ""; cover = null
        whole = link.contains("/playlist?")
        if (link.isEmpty() && s.isNotBlank()) toast("There is no link in that text.")
    }

    /** Quick title and picture from YouTube's public preview service. Downloading works without it. */
    private fun look() {
        val l = link
        if (!Regex("^https?://([a-z0-9-]+\\.)*(youtube\\.com|youtu\\.be)/", RegexOption.IGNORE_CASE).containsMatchIn(l)) return
        thread {
            try {
                val o = JSONObject(String(fetch("https://www.youtube.com/oembed?format=json&url=" + URLEncoder.encode(l, "UTF-8"))))
                val pic = try { fetch(o.getString("thumbnail_url")).let { BitmapFactory.decodeByteArray(it, 0, it.size) } } catch (_: Exception) { null }
                runOnUiThread { if (l == link) { title = o.optString("title"); author = o.optString("author_name"); cover = pic; if (tab == GET) draw() } }
            } catch (_: Exception) { }
        }
    }

    private fun fetch(u: String): ByteArray {
        val c = Old.connect(this, u)
        c.connectTimeout = 8000; c.readTimeout = 8000
        try { return c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
    }

    private fun go(i: Int) {
        val page = i == BROWSE && tab != BROWSE && webOpen
        tab = i; scroll.scrollTo(0, 0); draw()
        if (page) web("")
    }

    /** Shows the web screen, with a new address or with the page that is still open there. */
    private fun web(u: String) {
        webOpen = true
        startActivity(Intent(this, BrowseActivity::class.java).putExtra("url", u).putExtra("audio", prefs().getBoolean("audio", true)).putExtra("qa", prefs().getString("qa", "320")).putExtra("qv", prefs().getString("qv", "1080"))
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION))
    }

    // ---------- drawing ----------

    override fun draw() {
        typed?.text?.toString()?.trim()?.let { if (it.isNotEmpty() && it != link) setLink(it) } // a typed link stays when MP3, Video or the quality is tapped
        typed = null
        mark(tab)
        body.removeAllViews(); bars.clear()
        when (tab) { BROWSE -> drawBrowse(); GET -> drawGet(); JOBS -> drawJobs(); else -> drawSettings() }
    }

    private fun drawBrowse() {
        body.addView(head("Browse"))
        row(field("", "Site address or YouTube search") { s -> Browse.address(s)?.let { web(it) } })
        Browse.SITES.chunked(2).forEach { two -> body.addView(LinearLayout(this).apply {
            two.forEachIndexed { i, (n, u) -> addView(button(n) { web(u) }, LinearLayout.LayoutParams(0, dp(76), 1f).apply { if (i > 0) marginStart = dp(8) }) }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }) }
        body.addView(text("Open a site, find a video, then press Download. You can also type any other address above.", 13f, .75f))
    }

    private fun drawGet() {
        body.addView(head("CO-Downloader").apply { setPadding(0, 0, 0, dp(2)) })
        body.addView(text("Version ${currentVersion()} · needs Android 5.1 or newer", 11f, 0.55f).apply { setPadding(0, 0, 0, dp(12)) })
        val f = field(link, "Paste a link") { setLink(it); draw(); look() }
        typed = f
        row(f, button("Paste") {
            setLink(sys(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""); draw(); look()
        }, lastFixed = true)
        if (link.isEmpty()) body.addView(text("Paste a link, or use Share in the YouTube app.", 13f, .75f).apply { setPadding(0, 0, 0, dp(10)) })
        else if (title.isNotEmpty()) body.addView(card().apply {
            cover?.let { addView(ImageView(context).apply { setImageBitmap(it); scaleType = ImageView.ScaleType.CENTER_CROP }, LinearLayout.LayoutParams(-1, dp(170))) }
            addView(text(title, 15f).apply { setTypeface(null, Typeface.BOLD); setPadding(0, dp(6), 0, 0) })
            addView(text(author, 13f, .75f))
        })
        val (audio, now) = choice(body)
        if (link.contains("list=") && !link.contains("/playlist?")) {
            label("Playlist")
            row(pick("This one", !whole) { whole = false }, pick("Whole playlist", whole) { whole = true })
        }
        row(button("Download", true) {
            if (f.text.toString().trim() != link) setLink(f.text.toString())
            if (link.isEmpty()) toast("Paste a link first.")
            else {
                askPermissions()
                Jobs.add(link, audio, now, whole, title.ifEmpty { link }); Start.now(this)
                setLink(""); go(JOBS)
            }
        })
    }

    private fun line(j: Job) = when (j.st) {
        St.RUN -> if (j.pct <= 0f) j.note.ifEmpty { "Getting ready" } else "Downloading ${j.pct.toInt()}%" + if (j.note.isEmpty()) "" else ", " + j.note
        St.PAUSE -> "Paused at ${j.pct.toInt()}%"
        St.WAIT -> j.note.ifEmpty { "Waiting" }
        St.FAIL -> j.note.ifEmpty { "Failed" } + "\nIf YouTube links keep failing: Settings, Update engine, then Retry."
        St.DONE -> j.note
    }

    private fun progress() { Jobs.all().forEach { j -> bars[j.id]?.let { (b, t) -> b.progress = j.pct.toInt(); t.text = line(j) } } }

    private fun drawJobs() {
        body.addView(head("Downloads"))
        val all = Jobs.all()
        if (all.isEmpty()) body.addView(text("No downloads yet.", 13f, .75f))
        for (j in all) body.addView(card().apply {
            addView(text(j.title, 15f).apply { setTypeface(null, Typeface.BOLD); maxLines = 2 })
            addView(text(j.kind, 12f, .75f))
            val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100; progress = j.pct.toInt(); progressTintList = ColorStateList.valueOf(Color.WHITE); progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF)
                visibility = if (j.st == St.FAIL || j.st == St.DONE) View.GONE else View.VISIBLE
            }
            addView(bar)
            val t = text(line(j), 13f); addView(t)
            bars[j.id] = bar to t
            val bs = ArrayList<View>()
            fun again() { askPermissions(); j.tries = 0; j.nextAt = 0; Jobs.set(j, St.WAIT); Start.now(this@MainActivity) }
            when (j.st) {
                St.RUN, St.WAIT -> bs += button("Pause") { Jobs.set(j, St.PAUSE); if (Worker.current === j) Worker.stopCurrent(j) }
                St.PAUSE -> bs += button("Resume", true) { again() }
                St.FAIL -> bs += button("Retry", true) { again() }
                St.DONE -> bs += button("Open") { open(j) }
            }
            bs += button(if (j.st == St.DONE) "Hide" else "Cancel") { Jobs.remove(this@MainActivity, j) }
            val r = LinearLayout(context).apply { setPadding(0, dp(8), 0, 0) }
            bs.forEach { r.addView(it, LinearLayout.LayoutParams(-2, dp(46)).apply { marginEnd = dp(8) }) }
            addView(r)
        })
    }

    private fun open(j: Job) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(j.uri), if (j.audio) "audio/mpeg" else "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) { toast("No app could open it. Look in ${Folders.label(this, j.audio)}.") }
    }

    private fun drawSettings() {
        body.addView(head("Settings"))
        item("How to use it", "What the app can do, step by step", button("Open", true) { HowToUse.show(this) })
        val wifi = prefs().getBoolean("wifi", true)
        item("Download on Wi-Fi only", "", button(if (wifi) "On" else "Off", wifi) { prefs().edit().putBoolean("wifi", !wifi).apply(); if (Jobs.waiting() || Worker.busy()) Start.now(this, true); draw() })
        item("Download engine (yt-dlp)", engineLine.ifEmpty { "Version " + Engine.version(this) }, button("Update engine", true) { updateEngine(false) })
        item("App version ${currentVersion()}", "Needs Android 5.1 or newer. Looks online and in your update folder", button("Check", true) { checkForUpdate(false) })
        item("Online update address", Updater.address(this).ifEmpty { "Off" }, button("Change") { askAddress() })
        item("App update folder", Updater.folder(this)?.lastPathSegment?.substringAfter(':') ?: "Only for new versions of this app. Not chosen yet", button("Choose") { pickFolder("update") })
        item("MP3 files", Folders.label(this, true), button("Change") { askFolder(true) })
        item("Video files", Folders.label(this, false), button("Change") { askFolder(false) })
        item("Open source", "Uses yt-dlp, youtubedl-android (GPL-3.0), FFmpeg, Python and QuickJS", null)
        body.addView(text("CO-Downloader · Version ${currentVersion()} · needs Android 5.1 or newer", 12f, .75f).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) })
        body.addView(text("developed, licensed & copyright @ thomabros.co.uk", 12f, .75f).apply { gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) })
        body.addView(contactLine(text("", 15f)))
    }

    // The same last lines in every app: version, copyright, contact (RULES/APP_FOOTER_RULE.md)
    private val contact = "hello@thomabros.co.uk"
    private fun copyContact() {
        sys(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Email", contact))
        android.widget.Toast.makeText(this, "Email address copied", android.widget.Toast.LENGTH_LONG).show()
    }
    private fun writeEmail() { // only the address and the subject go along, nothing else from the app
        try { startActivity(android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:$contact?subject=" + android.net.Uri.encode("CO-Downloader ${currentVersion()}")))) }
        catch (_: android.content.ActivityNotFoundException) { copyContact() }
    }
    private fun <T : android.widget.TextView> contactLine(t: T) = t.apply {
        text = "$contact"; gravity = android.view.Gravity.CENTER; minHeight = (48 * resources.displayMetrics.density).toInt()
        paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
        contentDescription = "$contact. Tap to write an email, hold to copy the address."
        setOnClickListener { writeEmail() }
        setOnLongClickListener { copyContact(); true }
    }

    private fun askFolder(audio: Boolean) {
        val pick = {
            toast("Open or make a folder, then use it. Android does not allow the main Download folder itself.")
            pickFolder(if (audio) "audio" else "video")
        }
        if (Folders.chosen(this, audio) == null) pick()
        else dialog {
            setTitle(if (audio) "MP3 files" else "Video files")
            setItems(arrayOf("Choose another folder", "Back to ${Folders.standard(audio)}")) { _, i -> if (i == 0) pick() else { Folders.set(this@MainActivity, audio, null); draw() } }
        }
    }

    private fun askAddress() {
        val e = EditText(this).apply { setText(Updater.address(this@MainActivity)); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI }
        dialog {
            setTitle("Online update address"); setView(e)
            setPositiveButton("Save") { _, _ ->
                val s = e.text.toString().trim()
                if (s.isEmpty() || s.startsWith("https://")) { prefs().edit().putString("updateUrl", s).apply(); draw() } else toast("The address must start with https://")
            }
            setNegativeButton("Cancel", null)
        }
    }

    private fun updateEngine(quiet: Boolean) {
        if (engineLine == "Updating") return
        engineLine = "Updating"; if (tab == SETTINGS) draw()
        bg({ Engine.update(this) }, { engineLine = ""; if (!quiet) toast("Update failed: ${it.cause?.message ?: it.message}"); if (tab == SETTINGS) draw() }) { engineLine = ""; if (!quiet) toast(it); if (tab == SETTINGS) draw() }
    }

    // ---------- small helpers ----------

    private fun item(a: String, b: String, act: View?) {
        body.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(58); setPadding(0, dp(5), 0, dp(5))
            addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(text(a, 14f)); if (b.isNotEmpty()) addView(text(b, 12f, .75f)) }, LinearLayout.LayoutParams(0, -2, 1f))
            act?.let { addView(it, LinearLayout.LayoutParams(-2, dp(46)).apply { marginStart = dp(8) }) }
        })
        body.addView(View(this).apply { setBackgroundColor(0x33FFFFFF) }, LinearLayout.LayoutParams(-1, 1))
    }

    private fun pickFolder(what: String) {
        // starts in Music or Movies: there "Use this folder" works at once
        val at = Folders.chosen(this, what == "audio").takeIf { what != "update" } ?: android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:" + when (what) { "audio" -> "Music"; "video" -> "Movies"; else -> "" })
        picking = what
        try { folderPick.launch(at) } catch (_: Exception) { try { folderPick.launch(null) } catch (_: Exception) { picking = ""; toast("This phone has no folder screen. The standard folder is used.") } }
    }
    fun <T> bg(work: () -> T, fail: (Throwable) -> Unit = { toast(it.message ?: "Something went wrong") }, done: (T) -> Unit) {
        thread { try { val r = work(); runOnUiThread { if (!isDestroyed) done(r) } } catch (e: Throwable) { runOnUiThread { if (!isDestroyed) fail(e) } } }
    }
}
