package app.codownloader

import android.content.SharedPreferences
import android.Manifest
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

/** Look and parts shared by the app's screen and the web screen. */
abstract class Screen : ComponentActivity() {
    companion object { const val BROWSE = 0; const val GET = 1; const val JOBS = 2; const val SETTINGS = 3 }
    protected lateinit var body: LinearLayout
    private val tabs = ArrayList<TextView>()
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    /** Where the last MP3 / Video choice is kept. */
    protected open val chosen: SharedPreferences get() = prefs()
    abstract fun draw()

    protected fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    /** The page above, the four tabs below. */
    protected fun frame(page: View, go: (Int) -> Unit) {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        root.setOnApplyWindowInsetsListener { v, w ->
            if (Build.VERSION.SDK_INT >= 30) w.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()).let { v.setPadding(it.left, it.top, it.right, it.bottom) }
            else @Suppress("DEPRECATION") v.setPadding(w.systemWindowInsetLeft, w.systemWindowInsetTop, w.systemWindowInsetRight, w.systemWindowInsetBottom)
            // Used up here. Passing it on made web pages (YouTube) leave the same space empty a second time.
            if (Build.VERSION.SDK_INT >= 30) WindowInsets.CONSUMED else @Suppress("DEPRECATION") w.consumeSystemWindowInsets()
        }
        root.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
        val nav = LinearLayout(this)
        listOf("Browse", "Get", "Downloads", "Settings").forEachIndexed { i, n ->
            val t = text(n, 13f).apply { gravity = Gravity.CENTER; maxLines = 1; minHeight = dp(42); setOnClickListener { go(i) } }
            tabs += t; nav.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(View(this).apply { setBackgroundColor(0x44FFFFFF) }, LinearLayout.LayoutParams(-1, 1))
        root.addView(nav)
        // Before Android 9 the first text field takes the focus by itself, and the keyboard covers half of a small screen.
        if (Build.VERSION.SDK_INT < 28) { root.isFocusableInTouchMode = true; body.isFocusableInTouchMode = true }
        setContentView(root)
    }

    protected fun mark(tab: Int) = tabs.forEachIndexed { i, t ->
        t.alpha = if (i == tab) 1f else .6f; t.setTypeface(null, if (i == tab) Typeface.BOLD else Typeface.NORMAL); t.isSelected = i == tab
        if (Build.VERSION.SDK_INT < 23) t.background = if (i == tab) Old.TopLine(dp(2)) else null
        else t.foreground = if (i == tab) android.graphics.drawable.LayerDrawable(arrayOf(android.graphics.drawable.ColorDrawable(Color.WHITE))).apply { setLayerGravity(0, Gravity.TOP or Gravity.FILL_HORIZONTAL); setLayerHeight(0, dp(2)) } else null
    }

    /** Notifications (Android 13+), or the storage permission (Android 6 to 9). */
    protected fun askPermissions() {
        if (Old.mustAskStorage(this)) askNotify.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != 0) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }

    /** The MP3 / Video and quality buttons. Returns what is chosen now. */
    protected fun choice(into: LinearLayout): Pair<Boolean, String> {
        val audio = chosen.getBoolean("audio", true)
        label("Save as", into)
        row(pick("MP3", audio) { chosen.edit().putBoolean("audio", true).apply() }, pick("Video", !audio) { chosen.edit().putBoolean("audio", false).apply() }, into = into)
        label("Quality", into)
        val key = if (audio) "qa" else "qv"
        val now = if (audio) chosen.getString("qa", "320")!! else chosen.getString("qv", "1080")!!
        row(*(if (audio) listOf("192", "320") else listOf("720", "1080", "Best")).map { q ->
            pick(if (audio) "$q kbps" else if (q == "Best") q else "${q}p", q == now) { chosen.edit().putString(key, q).apply() }
        }.toTypedArray(), into = into)
        return audio to now
    }

    protected fun field(s: String, hintText: String, done: (String) -> Unit) = EditText(this).apply {
        setText(s); hint = hintText; setHintTextColor(0xFFAAAAAA.toInt()); setTextColor(Color.WHITE); textSize = 15f
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; imeOptions = EditorInfo.IME_ACTION_DONE; setSingleLine(); setSelectAllOnFocus(true)
        background = box(Color.BLACK, 12); setPadding(dp(12), 0, dp(12), 0)
        setOnEditorActionListener { v, _, _ -> done(v.text.toString()); true }
    }

    protected fun text(s: String, size: Float, a: Float = 1f) = TextView(this).apply { text = s; textSize = size; setTextColor(Color.WHITE); alpha = a }
    protected fun head(s: String) = text(s, 22f).apply { setTypeface(null, Typeface.BOLD); setPadding(0, 0, 0, dp(12)) }
    protected fun label(s: String, into: LinearLayout = body) = into.addView(text(s, 13f).apply { setPadding(0, dp(4), 0, dp(5)) })
    protected fun box(fill: Int, r: Int, line: Int = Color.WHITE) = GradientDrawable().apply { setColor(fill); cornerRadius = dp(r).toFloat(); setStroke(dp(1), line) }
    protected fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = box(Color.BLACK, 14, 0x66FFFFFF); setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
    }
    protected fun button(s: String, on: Boolean = false, f: () -> Unit) = text(s, 14f).apply {
        gravity = Gravity.CENTER; setTextColor(if (on) Color.BLACK else Color.WHITE); setPadding(dp(15), 0, dp(15), 0); minWidth = dp(56)
        background = RippleDrawable(ColorStateList.valueOf(0x66888888), box(if (on) Color.WHITE else Color.BLACK, 23), null)
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(h: View, i: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(h, i); i.className = "android.widget.Button" }
        }
        setOnClickListener { f() }
    }
    protected fun pick(s: String, on: Boolean, f: () -> Unit) = button(s, on) { f(); draw() }.apply { isSelected = on }
    protected fun row(vararg v: View, lastFixed: Boolean = false, into: LinearLayout = body, high: Int = 48, gap: Int = 10) = into.addView(LinearLayout(this).apply {
        setPadding(0, 0, 0, dp(gap))
        v.forEachIndexed { i, x ->
            val fixed = lastFixed && i == v.size - 1
            addView(x, LinearLayout.LayoutParams(if (fixed) -2 else 0, dp(high), if (fixed) 0f else 1f).apply { if (i > 0) marginStart = dp(8) })
        }
    })
    fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    fun dialog(f: AlertDialog.Builder.() -> Unit) { if (!isFinishing && !isDestroyed) AlertDialog.Builder(this).apply(f).show() }
}
