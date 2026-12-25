package app.codownloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import kotlin.concurrent.thread

/** Works through the list one by one and keeps trying until each download is complete. */
object Worker {
    class Run(val c: Context, val end: () -> Unit) { @Volatile var stop = false }

    @Volatile var current: Job? = null
    private const val CH = "downloads"
    private val gate = Any()
    private val one = Any() // only one worker at a time, also while an old one is still stopping
    private var active: Run? = null
    private var lastNote = 0L

    fun busy() = synchronized(gate) { active != null }

    fun begin(c: Context, end: () -> Unit): Run {
        val r = Run(c.applicationContext, end)
        synchronized(gate) { active?.stop = true; active = r }
        thread(name = "downloads") { synchronized(one) { loop(r) } }
        return r
    }

    /** Android wants this stopped for now; the download goes back in the queue and keeps its part file. */
    fun halt(r: Run, why: String) {
        r.stop = true
        if (!synchronized(gate) { (active === r).also { if (it) active = null } }) return // another run already took over
        current?.let { if (it.st == St.RUN) Jobs.set(it, St.WAIT, why); stopCurrent(it) }
    }

    /** Stops the engine for this job; tries again for a while in case the engine was only just starting. */
    fun stopCurrent(j: Job) = thread {
        repeat(40) {
            if (current !== j || (j.st == St.RUN && Jobs.has(j))) return@thread
            val kids = if (Build.VERSION.SDK_INT < 26) Old.children() else emptyList()
            if (YoutubeDL.getInstance().destroyProcessById(j.id)) Old.kill(kids)
            Thread.sleep(250)
        }
    }

    fun wifiOnly(c: Context) = c.prefs().getBoolean("wifi", true)

    /** Null when the network is fine, otherwise what we are waiting for. */
    fun blocked(c: Context): String? {
        val cm = c.sys(ConnectivityManager::class.java)
        if (Build.VERSION.SDK_INT < 23) @Suppress("DEPRECATION") return when {
            cm.activeNetworkInfo?.isConnected != true -> if (wifiOnly(c)) "Waiting for Wi-Fi" else "Waiting for internet"
            wifiOnly(c) && cm.isActiveNetworkMetered -> "Waiting for Wi-Fi"
            else -> null
        }
        val n = cm.getNetworkCapabilities(cm.activeNetwork)
        return when {
            wifiOnly(c) && n?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true -> "Waiting for Wi-Fi"
            n?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true -> "Waiting for internet"
            else -> null
        }
    }

    fun note(c: Context, text: String, pct: Int): Notification {
        if (Build.VERSION.SDK_INT >= 26) c.sys(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CH, "Downloads", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(c, 0, Intent(c, OpenActivity::class.java).putExtra("tab", Screen.JOBS), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CH) else @Suppress("DEPRECATION") Notification.Builder(c).setPriority(Notification.PRIORITY_LOW)).setSmallIcon(R.drawable.ic_note).setContentTitle("CO-Downloader").setContentText(text)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).apply { if (pct >= 0) setProgress(100, pct, false) }.build()
    }
    private fun show(r: Run, text: String, pct: Int) { if (!r.stop) r.c.sys(NotificationManager::class.java).notify(1, note(r.c, text, pct)) }

    private fun loop(r: Run) {
        val c = r.c
        val wake = c.sys(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "codownloader:work")
        try {
            while (!r.stop) {
                val j = Jobs.next()
                if (j == null) {
                    val over = synchronized(gate) { if (!Jobs.waiting()) { if (active === r) active = null; true } else false }
                    if (over) break
                    Thread.sleep(1000); continue // something is waiting for its next try
                }
                val b = blocked(c)
                if (b != null) {
                    if (j.note != b) { j.note = b; Jobs.changed(); show(r, b, -1) }
                    Thread.sleep(3000); continue
                }
                wake.acquire(6 * 3600_000L)
                try { run(r, j) } finally { if (wake.isHeld) wake.release() }
            }
        } finally {
            synchronized(gate) { if (active === r) active = null }
            r.end()
        }
    }

    private fun run(r: Run, j: Job) {
        val c = r.c
        current = j
        Jobs.set(j, St.RUN)
        j.where = ""
        show(r, j.title, 0)
        var fresh = false
        val out = File(j.dir(c), "out").apply { mkdirs() }
        Engine.lock.readLock().lock()
        try {
            Engine.ready(c)
            publish(c, j, out) // finished before a crash, but not saved yet
            var lastCheck = 0L
            var live = false
            YoutubeDL.getInstance().execute(request(c, j, out), j.id) { p, _, line ->
                if (line.contains("Destination: ") && !j.list) titleFrom(j, line)
                if (line.contains("Downloading item ")) { publish(c, j, out); j.note = line.substringAfter("[download] ").trim() }
                if (line.contains("does not pass filter")) live = true
                if (line.startsWith("[ExtractAudio]")) j.note = "Making the MP3"
                if (line.startsWith("[Merger]")) j.note = "Joining picture and sound"
                if (p >= 0) j.pct = p
                Jobs.progress()
                val now = System.currentTimeMillis()
                if (now - lastNote > 1000) { lastNote = now; if (j.st == St.RUN) show(r, j.title, j.pct.toInt()) }
                if (now - lastCheck > 4000) {
                    lastCheck = now
                    if (j.st == St.RUN) blocked(c)?.let { Jobs.set(j, St.WAIT, it); stopCurrent(j) }
                }
            }
            publish(c, j, out)
            if (j.st == St.RUN) { if (j.saved > 0) done(j, "") else Jobs.set(j, St.FAIL, if (live) "This is live now. Retry after the stream ends." else "Nothing was downloaded. Check the link.") }
        } catch (_: YoutubeDL.CanceledException) {
            if (j.st == St.RUN) Jobs.set(j, St.WAIT)
        } catch (e: Throwable) {
            Log.w("CO-Downloader", "attempt failed", e)
            try { publish(c, j, out) } catch (_: Throwable) { }
            if (j.st == St.RUN) fresh = failed(c, j, e.message ?: e.toString())
        } finally {
            Engine.lock.readLock().unlock()
            current = null
            if (j.st == St.DONE || !Jobs.has(j)) j.dir(c).deleteRecursively()
        }
        // YouTube may have changed: a newer engine often fixes it, so get one before the next try.
        if (fresh) try { Engine.update(c) } catch (_: Throwable) { }
    }

    private fun done(j: Job, extra: String) { j.pct = 100f; Jobs.set(j, St.DONE, (if (j.saved > 1) "${j.saved} files saved" else "Saved") + extra + if (j.where.isEmpty()) "" else ": " + j.where) }

    private val HOPELESS = Regex("unavailable|recording is not available|is private|private video|removed|not exist|unsupported url|not a valid url|members|terminated|copyright|premium|your country|confirm your age", RegexOption.IGNORE_CASE)
    private val NETWORK = Regex("timed out|timeout|resolve|connection|unreachable|network|reset|errno|ssl|incomplete|http error 5|try again later|remote end|bytes read", RegexOption.IGNORE_CASE)

    private val LOGIN = Regex("logged-in|login required|log in to|account credentials", RegexOption.IGNORE_CASE)
    private val SLOWER = Regex("not a bot|http error 429|too many requests|rate.?limit", RegexOption.IGNORE_CASE)

    /** Decides what happens after a failed attempt. Returns true if the engine should be updated first. */
    private fun failed(c: Context, j: Job, text: String): Boolean {
        val errors = text.lines().filter { it.startsWith("ERROR:") }.map { it.removePrefix("ERROR:").trim() }.ifEmpty { listOf(text.trim().takeLast(300)) }
        val last = errors.last().take(300)
        if (text.contains("No space left")) { Jobs.set(j, St.FAIL, "The phone is full. Free some space, then Retry."); return false }
        if (LOGIN.containsMatchIn(last)) { Jobs.set(j, St.FAIL, "This site only allows downloads with an account, so it does not work here."); return false }
        if (Old.mustAskStorage(c)) { // Android 6 to 9: the file is ready, only the permission is missing. It saves by itself once allowed.
            j.tries++; j.nextAt = System.currentTimeMillis() + 8000
            if (j.tries >= 75) { j.tries = 0; Jobs.set(j, St.FAIL, "Not saved: allow storage for CO-Downloader, then Retry.") } else Jobs.set(j, St.WAIT, "Allow storage for CO-Downloader, then it is saved by itself")
            return false
        }
        val net = blocked(c) != null || errors.any { NETWORK.containsMatchIn(it) }
        if (!net && errors.all { HOPELESS.containsMatchIn(it) }) {
            if (j.saved > 0) done(j, ", ${errors.size} not available on YouTube") else Jobs.set(j, St.FAIL, last)
            return false
        }
        j.tries++
        if (!net && errors.any { SLOWER.containsMatchIn(it) }) { // respect it: wait long, do not hammer
            if (j.tries >= 12) Jobs.set(j, St.FAIL, "YouTube does not allow more downloads right now. Retry later.")
            else { j.nextAt = System.currentTimeMillis() + 30 * 60_000L; Jobs.set(j, St.WAIT, "YouTube asks for a pause (too many downloads). Next try in 30 minutes, by itself") }
            return false
        }
        if (!net && j.tries >= 5) { Jobs.set(j, St.FAIL, (if (j.saved > 0) "${j.saved} saved, some failed. " else "") + last); return false }
        val wait = when (j.tries) { 1 -> 5; 2 -> 15; 3 -> 60; else -> 180 }
        j.nextAt = System.currentTimeMillis() + wait * 1000L
        Jobs.set(j, St.WAIT, (if (net) "Connection problem" else "Download stopped") + ", trying again by itself")
        return !net && j.tries == 2
    }

    private fun titleFrom(j: Job, line: String) {
        val n = File(line.substringAfter("Destination: ").trim()).name.replace(Regex("(\\.f[0-9][0-9A-Za-z-]*)?\\.[A-Za-z0-9]{2,5}$"), "")
        if (n.isNotBlank() && j.title == j.url) { j.title = n; Jobs.changed() }
    }

    private fun request(c: Context, j: Job, out: File) = YoutubeDLRequest(j.url).apply {
        val work = j.dir(c)
        addOption("--newline"); addOption("--no-mtime"); addOption("--windows-filenames")
        addOption("--paths", "home:${out.path}"); addOption("--paths", "temp:${File(work, "tmp").path}")
        addOption("-o", "%(title).120B.%(ext)s")
        addOption("--download-archive", File(work, "done.txt").path) // a retried playlist skips what is already saved
        if (j.list) { addOption("--yes-playlist"); addOption("--playlist-end", if (j.url.contains("list=RD")) 50 else 500) } else addOption("--no-playlist")
        addOption("--match-filters", "!is_live") // a live stream would record without an end
        addOption("--embed-metadata"); addOption("--embed-thumbnail"); addOption("--convert-thumbnails", "jpg")
        if (j.audio) {
            addOption("-f", "ba/b"); addOption("-x"); addOption("--audio-format", "mp3"); addOption("--audio-quality", "${j.q}K")
        } else {
            addOption("-f", "bv*+ba/b")
            addOption("-S", if (j.q == "Best") "res,fps" else "res:${j.q},vcodec:h264,acodec:aac")
            addOption("--merge-output-format", "mp4/mkv")
            addOption("--remux-video", "mp4>mp4/m4v>mp4/mov>mp4/mkv") // other sites: older formats go into mkv, without losing quality
        }
    }

    /** Finished files go to the phone's Music or Movies folder, visible to every player. */
    private fun publish(c: Context, j: Job, out: File) {
        for (f in out.walk().filter { it.isFile }.toList()) {
            val mime = when (f.extension.lowercase()) {
                "mp3" -> "audio/mpeg"; "mp4" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; else -> continue
            }
            val audio = mime.startsWith("audio")
            val own = Folders.save(c, audio, f, mime)
            if (own != null) { f.delete(); j.uri = own.toString(); j.saved++; j.tries = 0; Jobs.changed(); continue }
            if (Folders.chosen(c, audio) != null) j.where = "your folder could not be used, saved in " + Folders.standard(audio)
            if (Build.VERSION.SDK_INT < 29) { val u = Old.save(c, audio, f, mime); f.delete(); j.uri = u; j.saved++; j.tries = 0; Jobs.changed(); continue }
            val where = if (audio) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, f.name); put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, (if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES) + "/CO-Downloader")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = c.contentResolver.insert(where, v) ?: throw IllegalStateException("The phone refused to save the file")
            try {
                Folders.write(c, uri, f)
                c.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) { c.contentResolver.delete(uri, null, null); throw e }
            f.delete()
            j.uri = uri.toString(); j.saved++; j.tries = 0
            Jobs.changed()
        }
    }
}
