package app.codownloader

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory

/* What Android 5 to 9 cannot do by itself. Newer phones keep using Android's own way. */

/** getSystemService(Class) exists since Android 6. */
@Suppress("UNCHECKED_CAST")
fun <T> Context.sys(k: Class<T>): T = if (Build.VERSION.SDK_INT >= 23) getSystemService(k) else getSystemService(when (k) {
    android.app.NotificationManager::class.java -> Context.NOTIFICATION_SERVICE
    android.app.ActivityManager::class.java -> Context.ACTIVITY_SERVICE
    android.app.job.JobScheduler::class.java -> Context.JOB_SCHEDULER_SERVICE
    android.net.ConnectivityManager::class.java -> Context.CONNECTIVITY_SERVICE
    android.os.PowerManager::class.java -> Context.POWER_SERVICE
    android.content.ClipboardManager::class.java -> Context.CLIPBOARD_SERVICE
    android.view.inputmethod.InputMethodManager::class.java -> Context.INPUT_METHOD_SERVICE
    else -> throw IllegalArgumentException(k.name)
}) as T

object Old {
    /** The main process has the package name; the web page runs in "<package>:web". */
    fun processName(): String = if (Build.VERSION.SDK_INT >= 28) android.app.Application.getProcessName()
        else try { File("/proc/self/cmdline").readText().trim('\u0000', ' ') } catch (_: Exception) { "" }

    /** Before Android 10 the Music and Movies folders need the storage permission (Android 5 gives it at install). */
    fun mustAskStorage(c: Context) = Build.VERSION.SDK_INT in 23..28 && c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

    /** Android 5 to 9: a normal file in Music or Movies. A .part name first, so a half file never looks finished. */
    @Suppress("DEPRECATION")
    fun save(c: Context, audio: Boolean, f: File, mime: String): String {
        val dir = File(Environment.getExternalStoragePublicDirectory(if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES), "CO-Downloader")
        if (!dir.isDirectory && !dir.mkdirs()) throw IllegalStateException("The phone refused to save the file. Allow storage for CO-Downloader in Android's settings.")
        val part = File(dir, f.name + ".part")
        try {
            java.io.FileOutputStream(part).use { o -> f.inputStream().use { it.copyTo(o, 1 shl 18) }; o.flush(); o.fd.sync() }
            if (part.length() != f.length()) throw java.io.IOException("The file was not saved completely")
            var to = File(dir, f.name); var n = 1
            while (to.exists()) to = File(dir, "${f.nameWithoutExtension} (${n++}).${f.extension}")
            if (!part.renameTo(to)) throw java.io.IOException("The file was not saved completely")
            // Tell music and video players about it, and get the address that they can open.
            val done = CountDownLatch(1); var uri: Uri? = null
            MediaScannerConnection.scanFile(c, arrayOf(to.path), arrayOf(mime)) { _, u -> uri = u; done.countDown() }
            done.await(15, TimeUnit.SECONDS)
            return (uri ?: Uri.fromFile(to)).toString()
        } catch (e: Exception) { part.delete(); throw e }
    }

    /** The white line on top of the open tab (View.foreground exists since Android 6). */
    class TopLine(private val high: Int) : Drawable() {
        private val p = Paint().apply { color = 0xFFFFFFFF.toInt() }
        override fun draw(c: Canvas) = c.drawRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), (bounds.top + high).toFloat(), p)
        override fun setAlpha(a: Int) { p.alpha = a }
        override fun setColorFilter(f: ColorFilter?) { p.colorFilter = f }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Old Androids have no "pstree", so the library leaves ffmpeg or QuickJS running after a pause. Stop what our stopped python had started. */
    fun children(): List<Int> {
        val parent = HashMap<Int, Int>()
        File("/proc").listFiles()?.forEach { d -> d.name.toIntOrNull()?.let { id -> try { parent[id] = File(d, "stat").readText().substringAfterLast(')').trim().split(' ')[1].toInt() } catch (_: Exception) { } } }
        val out = ArrayList<Int>(); var level = listOf(android.os.Process.myPid())
        while (level.isNotEmpty()) { level = parent.filter { it.value in level }.keys.toList(); out += level }
        return out
    }
    fun kill(ids: List<Int>) = ids.forEach { android.os.Process.killProcess(it) }

    @Volatile private var factory: SSLSocketFactory? = null

    /** Androids before 8 miss newer root certificates that GitHub uses. They are added to the phone's own list; no check is switched off. */
    fun roots(c: Context): SSLSocketFactory {
        factory?.let { return it }
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        val sys = KeyStore.getInstance("AndroidCAStore").apply { load(null, null) }
        for (a in sys.aliases()) if (a.startsWith("system:")) sys.getCertificate(a)?.let { ks.setCertificateEntry(a, it) }
        c.resources.openRawResource(R.raw.extra_roots).use { s ->
            CertificateFactory.getInstance("X.509").generateCertificates(s).forEachIndexed { i, x -> ks.setCertificateEntry("extra$i", x as X509Certificate) }
        }
        val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(ks) }
        return SSLContext.getInstance("TLS").apply { init(null, tm.trustManagers, null) }.socketFactory.also { factory = it }
    }

    fun connect(c: Context, u: String): HttpURLConnection = (URL(u).openConnection() as HttpURLConnection).also { if (Build.VERSION.SDK_INT < 26) { it.setRequestProperty("Connection", "close"); if (it is HttpsURLConnection) it.sslSocketFactory = roots(c) } } // old Androids trip over a reused connection
}
