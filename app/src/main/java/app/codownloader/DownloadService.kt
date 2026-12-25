package app.codownloader

import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi

/** Starts the worker in the way this Android version allows. Call it while the app is on screen. */
object Start {
    fun now(c: Context, again: Boolean = false) {
        Watch.plan(c, 2)
        if (Worker.busy() && !again) return
        if (Build.VERSION.SDK_INT >= 34) {
            val job = JobInfo.Builder(1, ComponentName(c, DownloadJob::class.java)).setUserInitiated(true).setPersisted(true)
                .setRequiredNetworkType(if (Worker.wifiOnly(c)) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY).build()
            c.sys(JobScheduler::class.java).schedule(job)
        } else if (!Worker.busy()) Intent(c, DownloadService::class.java).let { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(it) else c.startService(it) }
    }
}

/** Android 14 and newer. Android itself starts this again after lost Wi-Fi, a crash or a phone restart. */
@RequiresApi(34)
class DownloadJob : JobService() {
    private var run: Worker.Run? = null
    override fun onStartJob(p: JobParameters): Boolean {
        setNotification(p, 1, Worker.note(this, "Starting", -1), JOB_END_NOTIFICATION_POLICY_REMOVE)
        if (!Jobs.waiting()) return false
        lateinit var r: Worker.Run
        r = Worker.begin(this) { if (!r.stop) jobFinished(p, Jobs.waiting()) }
        run = r
        return true
    }
    override fun onStopJob(p: JobParameters): Boolean {
        run?.let { Worker.halt(it, Worker.blocked(this) ?: "Continues by itself") }
        return Jobs.waiting()
    }
}

/**
 * Safety net: after several crashes in a row Android can leave the download waiting. While something is unfinished,
 * this looks about once a minute (every 15 minutes without a network) and starts the download again if it stopped.
 * Two job numbers take turns, because planning a job again under its own number would stop it.
 */
class Watch : JobService() {
    private val main = Handler(Looper.getMainLooper())
    private var run: Worker.Run? = null

    override fun onStartJob(p: JobParameters): Boolean {
        if (!Jobs.waiting()) return false
        plan(this, if (p.jobId == 2) 3 else 2)
        if (Worker.busy()) return false
        main.postDelayed({ // the normal job may start by itself now that the app is awake again
            if (Worker.busy() || !Jobs.waiting()) jobFinished(p, false)
            else {
                lateinit var r: Worker.Run
                r = Worker.begin(this) { if (!r.stop) jobFinished(p, false) }
                run = r
            }
        }, 5000)
        return true
    }
    override fun onStopJob(p: JobParameters): Boolean {
        main.removeCallbacksAndMessages(null)
        run?.let { Worker.halt(it, "Continues by itself") }
        return false // the next look is already planned
    }

    companion object {
        fun plan(c: Context, id: Int) {
            val wait = if (Worker.blocked(c) == null) 60_000L else 15 * 60_000L
            c.sys(JobScheduler::class.java).schedule(JobInfo.Builder(id, ComponentName(c, Watch::class.java))
                .setMinimumLatency(wait).setOverrideDeadline(wait * 2).setPersisted(true).build())
        }
    }
}

/** Android 5 to 13. */
class DownloadService : Service() {
    private var run: Worker.Run? = null
    override fun onBind(i: Intent?) = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        try { Worker.note(this, "Starting", -1).let { if (Build.VERSION.SDK_INT >= 29) startForeground(1, it, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(1, it) } } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        if (!Worker.busy()) run = Worker.begin(this) { if (!Worker.busy()) { if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true); stopSelf() } }
        return START_STICKY // comes back after a crash
    }
    override fun onDestroy() { run?.let { Worker.halt(it, "") }; super.onDestroy() }
}
