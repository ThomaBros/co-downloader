package app.codownloader

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * App updates from two places: an online address and an "update folder" on the phone.
 * Either way a file is only accepted if it is CO-Downloader, newer, and signed with the same key.
 * The online address serves a small text file: {"code": 2, "name": "1.0.1", "apk": "https://.../CO-Downloader-1.0.1.apk"}
 */
object Updater {
    class Found(val file: File, val versionName: String, val versionCode: Long)
    private const val ADDRESS = "https://thomabros.co.uk/codownloader/update.json"
    private const val MAX = 300_000_000L

    fun address(c: Context): String = c.prefs().getString("updateUrl", ADDRESS) ?: ""
    fun folder(c: Context): Uri? = c.prefs().getString("updateTree", null)?.let(Uri::parse)?.takeIf { u -> c.contentResolver.persistedUriPermissions.any { it.uri == u && it.isReadPermission } }

    private fun me(c: Context) = c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    private fun certs(p: PackageInfo?): Set<String> {
        val s = p?.signingInfo ?: return emptySet()
        val list = if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory
        return list.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } }.toSet()
    }

    private fun open(u: String): HttpURLConnection {
        require(u.startsWith("https://")) { "Only https addresses are allowed" }
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 20000
        if (c.responseCode != 200) { c.disconnect(); throw IllegalStateException("The update address answered ${c.responseCode}") }
        return c
    }

    private fun copy(i: InputStream, f: File) = f.outputStream().use { o ->
        val b = ByteArray(1 shl 16); var n = 0L
        while (true) { val r = i.read(b); if (r < 0) break; n += r; check(n <= MAX) { "The update file is too big" }; o.write(b, 0, r) }
    }

    /** Runs in the background. Returns the newest acceptable update, or null. problem gets a line if a place could not be read. */
    @Synchronized fun find(c: Context, problem: (String) -> Unit): Found? {
        val mine = me(c)
        val dir = File(c.cacheDir, "update").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, "candidate.apk")
        var best: Found? = null
        fun consider() {
            val p = c.packageManager.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNING_CERTIFICATES)
            val ok = p != null && p.packageName == c.packageName && p.longVersionCode > (best?.versionCode ?: mine.longVersionCode) &&
                certs(p).isNotEmpty() && certs(p).all { it in certs(mine) }
            if (ok) {
                best?.file?.delete()
                val keep = File(dir, "update-${p.longVersionCode}.apk")
                f.renameTo(keep)
                best = Found(keep, p.versionName ?: "${p.longVersionCode}", p.longVersionCode)
            } else f.delete()
        }
        folder(c)?.let { tree ->
            try {
                val list = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                c.contentResolver.query(list, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cur ->
                    while (cur.moveToNext()) {
                        if (cur.getString(1)?.lowercase()?.endsWith(".apk") != true) continue
                        c.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, cur.getString(0)))?.use { copy(it, f) } ?: continue
                        consider()
                    }
                }
            } catch (e: Exception) { problem("Could not read the update folder: ${e.message}") }
        }
        val a = address(c)
        if (a.isNotEmpty()) try {
            val o = open(a).let { h -> try { JSONObject(h.inputStream.use { String(it.readBytes()) }) } finally { h.disconnect() } }
            if (o.getLong("code") > (best?.versionCode ?: mine.longVersionCode) && Worker.blocked(c) == null) {
                open(o.getString("apk")).let { h -> try { h.inputStream.use { copy(it, f) } } finally { h.disconnect() } }
                consider()
            }
        } catch (e: Exception) { f.delete(); problem("Online update: ${e.message}") }
        return best
    }

    /** Hands the update to Android. On Android 12 and newer it usually installs without another question. */
    fun install(a: MainActivity, u: Found, result: (String) -> Unit) {
        val pi = a.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(a.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("update.apk", 0, u.file.length()).use { o -> u.file.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            val action = a.packageName + ".UPDATE_RESULT"
            a.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            @Suppress("DEPRECATION") val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                            if (confirm != null) a.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        PackageInstaller.STATUS_SUCCESS -> { u.file.delete(); result("Updated") }
                        else -> { u.file.delete(); a.unregisterReceiver(this); result("The update did not install: " + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown reason")) }
                    }
                }
            }, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(a, id, Intent(action).setPackage(a.packageName), flags).intentSender)
        }
    }
}

/** Called at start (quiet) and from Settings (not quiet). */
fun MainActivity.checkForUpdate(quiet: Boolean) {
    var trouble = ""
    if (!quiet) toast("Looking for a newer version")
    bg({ Updater.find(this) { trouble = it } }) { u ->
        if (u == null) { if (!quiet) toast(if (trouble.isEmpty()) "CO-Downloader is up to date (${currentVersion()})." else "No newer version found. $trouble"); return@bg }
        if (quiet && prefs().getBoolean("updateWaiting", false) && packageManager.canRequestPackageInstalls()) { installUpdate(u); return@bg } // came back after the permission (Android may restart the app)
        dialog {
            setTitle("Update ready: ${u.versionName}")
            setMessage("A newer CO-Downloader was found and checked: same app, newer version, signed with your key.\n\nYour files and list stay. The app restarts, and a running download continues when you open it again.")
            setPositiveButton("Install now") { _, _ -> installUpdate(u) }
            setNegativeButton("Later") { _, _ -> u.file.delete() }
        }
    }
}

/** The update that waits for the one-time Android permission; installs by itself when the user comes back. */
private var waitingUpdate: Updater.Found? = null

private fun MainActivity.installUpdate(u: Updater.Found) {
    if (!packageManager.canRequestPackageInstalls()) {
        waitingUpdate = u
        prefs().edit().putBoolean("updateWaiting", true).apply()
        toast("Switch on \"Allow from this source\", then go back. The update installs by itself.")
        startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        return
    }
    waitingUpdate = null
    prefs().edit().remove("updateWaiting").apply()
    toast("Installing ${u.versionName}")
    bg({ Updater.install(this, u) { msg -> runOnUiThread { toast(msg) } } }) {}
}

/** Called from onResume: back from the permission screen. */
fun MainActivity.resumeUpdate() {
    val u = waitingUpdate ?: return
    if (packageManager.canRequestPackageInstalls()) { installUpdate(u); return }
    waitingUpdate = null
    dialog {
        setTitle("Update ready: ${u.versionName}")
        setMessage("To install it, Android needs \"Allow from this source\" switched on once.")
        setPositiveButton("Switch it on") { _, _ -> installUpdate(u) }
        setNegativeButton("Later") { _, _ -> prefs().edit().remove("updateWaiting").apply(); u.file.delete() }
    }
}

fun MainActivity.currentVersion(): String = packageManager.getPackageInfo(packageName, 0).versionName ?: "?"

fun MainActivity.chooseUpdateFolder(done: () -> Unit) = pickFolder { uri ->
    if (uri != null) try {
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        prefs().edit().putString("updateTree", uri.toString()).apply()
    } catch (_: Exception) { toast("That folder cannot be used.") }
    done()
}
