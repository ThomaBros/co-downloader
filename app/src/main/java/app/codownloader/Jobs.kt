package app.codownloader

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class St { WAIT, RUN, PAUSE, FAIL, DONE }

class Job(val id: String, val url: String, val audio: Boolean, val q: String, val list: Boolean, @Volatile var title: String) {
    @Volatile var st = St.WAIT
    @Volatile var pct = 0f
    @Volatile var note = ""
    @Volatile var uri = ""
    @Volatile var saved = 0
    @Volatile var where = ""    // set when the chosen folder failed
    @Volatile var tries = 0      // failed attempts in a row
    @Volatile var nextAt = 0L    // do not try again before this time
    val kind get() = (if (audio) "MP3 $q kbps" else if (q == "Best") "Video, best" else "Video ${q}p") + if (list) ", playlist" else ""
    fun dir(c: Context) = File(c.getExternalFilesDir(null) ?: c.filesDir, "work/$id")
}

/** The download list. Kept in a small file so it survives a restart. */
object Jobs {
    private val list = ArrayList<Job>()
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var file: File
    /** full = the list or a state changed; otherwise only progress. */
    var listener: ((full: Boolean) -> Unit)? = null

    @Synchronized fun all(): List<Job> = list.toList()
    @Synchronized fun next(): Job? = list.lastOrNull { it.st == St.WAIT && it.nextAt <= System.currentTimeMillis() }
    @Synchronized fun waiting() = list.any { it.st == St.WAIT }
    @Synchronized fun has(j: Job) = j in list

    @Synchronized fun load(c: Context) {
        file = File(c.filesDir, "jobs.json")
        try {
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                list += Job(o.getString("id"), o.getString("url"), o.getBoolean("audio"), o.getString("q"), o.getBoolean("list"), o.getString("title")).apply {
                    st = St.valueOf(o.getString("st")).let { if (it == St.RUN) St.WAIT else it }
                    pct = o.optDouble("pct", 0.0).toFloat(); note = o.optString("note"); uri = o.optString("uri"); saved = o.optInt("saved"); nextAt = o.optLong("nextAt")
                }
            }
        } catch (_: Exception) { }
    }

    @Synchronized private fun save() {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("url", it.url).put("audio", it.audio).put("q", it.q).put("list", it.list)
            .put("title", it.title).put("st", it.st.name).put("pct", it.pct.toDouble()).put("note", it.note).put("uri", it.uri).put("saved", it.saved).put("nextAt", it.nextAt)) }
        try {
            val t = File(file.path + ".new"); t.writeText(a.toString()); t.renameTo(file)
        } catch (_: Exception) { }
    }

    fun changed() { save(); ui.post { listener?.invoke(true) } }
    fun progress() { ui.post { listener?.invoke(false) } }

    fun add(url: String, audio: Boolean, q: String, whole: Boolean, title: String) {
        synchronized(this) { list.add(0, Job(UUID.randomUUID().toString(), url, audio, q, whole, title)) }
        changed()
    }

    fun set(j: Job, s: St, note: String = "") { j.st = s; j.note = note; changed() }

    fun remove(c: Context, j: Job) {
        synchronized(this) { list.remove(j) }
        changed()
        if (Worker.current !== j) j.dir(c).deleteRecursively() else Worker.stopCurrent(j)
    }
}
