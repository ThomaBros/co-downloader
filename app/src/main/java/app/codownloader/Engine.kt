package app.codownloader

import android.app.Application
import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.util.concurrent.locks.ReentrantReadWriteLock

class App : Application() {
    override fun onCreate() { super.onCreate(); if (Old.processName() == packageName) Jobs.load(this) } // the web process has no list
}

/** yt-dlp + ffmpeg. The write lock keeps an engine update away from a running download. */
object Engine {
    val lock = ReentrantReadWriteLock()
    private var ok = false

    @Synchronized fun ready(c: Context) {
        if (ok) return
        YoutubeDL.getInstance().init(c.applicationContext)
        FFmpeg.getInstance().init(c.applicationContext)
        ok = true
    }

    fun version(c: Context): String = YoutubeDL.getInstance().version(c) ?: "built in, Nov 2025"

    /** Runs in the background. Returns a line for the user. */
    fun update(c: Context): String {
        if (!lock.writeLock().tryLock()) return "Pause the running download first, then update."
        try {
            ready(c)
            if (android.os.Build.VERSION.SDK_INT < 26) javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(Old.roots(c)) // the library downloads yt-dlp from GitHub itself
            val r = YoutubeDL.getInstance().updateYoutubeDL(c.applicationContext, YoutubeDL.UpdateChannel._STABLE)
            c.prefs().edit().putLong("engineCheck", System.currentTimeMillis()).apply()
            return if (r == YoutubeDL.UpdateStatus.DONE) "Engine updated to ${version(c)}" else "Engine is up to date (${version(c)})"
        } finally { lock.writeLock().unlock() }
    }

    fun checkDue(c: Context) = System.currentTimeMillis() - c.prefs().getLong("engineCheck", 0) > 3 * 86_400_000L
}

fun Context.prefs(): android.content.SharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
