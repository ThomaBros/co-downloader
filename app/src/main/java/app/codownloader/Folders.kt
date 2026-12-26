package app.codownloader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/** Where finished files go: the standard folders, or a folder that the user chose (also on an SD card). */
object Folders {
    private const val RW = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private fun key(audio: Boolean) = if (audio) "dirAudio" else "dirVideo"
    fun standard(audio: Boolean) = if (audio) "Music/CO-Downloader" else "Movies/CO-Downloader"

    /** The chosen folder, or null for the standard one. */
    fun chosen(c: Context, audio: Boolean): Uri? = c.prefs().getString(key(audio), null)?.let(Uri::parse)
    private fun usable(c: Context, u: Uri) = c.contentResolver.persistedUriPermissions.any { it.uri == u && it.isWritePermission }

    fun label(c: Context, audio: Boolean): String {
        val u = chosen(c, audio) ?: return standard(audio)
        val id = DocumentsContract.getTreeDocumentId(u)
        val name = (if (id.startsWith("primary:")) "" else "SD card/") + id.substringAfter(':')
        return if (usable(c, u)) name else "$name (no access, choose it again)"
    }

    /** false = the folder cannot be written to; then the old choice stays. */
    fun set(c: Context, audio: Boolean, u: Uri?): Boolean {
        if (u != null) try {
            c.contentResolver.takePersistableUriPermission(u, RW)
            val r = c.contentResolver
            val t = DocumentsContract.createDocument(r, DocumentsContract.buildDocumentUriUsingTree(u, DocumentsContract.getTreeDocumentId(u)), "application/octet-stream", "co-downloader-test.tmp") ?: return false
            DocumentsContract.deleteDocument(r, t)
        } catch (e: Exception) { android.util.Log.w("CO-Downloader", "folder", e); return false }
        c.prefs().edit().apply { if (u == null) remove(key(audio)) else putString(key(audio), u.toString()) }.apply()
        return true
    }

    /** Copies and waits until it is really on the storage, so a phone that loses power right after "Saved" keeps the file. */
    fun write(c: Context, to: Uri, f: File) = c.contentResolver.openFileDescriptor(to, "w")!!.use { d ->
        java.io.FileOutputStream(d.fileDescriptor).let { o -> f.inputStream().use { it.copyTo(o, 1 shl 18) }; o.flush(); d.fileDescriptor.sync() }
        if (d.statSize != f.length()) throw java.io.IOException("The file was not saved completely")
    }

    /** Copies under a .part name first, so a half file never looks finished. Returns null if the folder cannot be used. */
    fun save(c: Context, audio: Boolean, f: File, mime: String): Uri? {
        val tree = chosen(c, audio) ?: return null
        val r = c.contentResolver
        var doc: Uri? = null
        try {
            val id = DocumentsContract.getTreeDocumentId(tree)
            val part = f.name + ".part"
            try { DocumentsContract.deleteDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, "$id/$part")) } catch (_: Exception) { } // left by a crash
            doc = DocumentsContract.createDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, id), "application/octet-stream", part) ?: return null
            write(c, doc, f)
            return DocumentsContract.renameDocument(r, doc, f.name) ?: doc
        } catch (e: Exception) {
            android.util.Log.w("CO-Downloader", "own folder failed", e)
            if (doc != null) try { DocumentsContract.deleteDocument(r, doc) } catch (_: Exception) { }
            return null
        }
    }
}
