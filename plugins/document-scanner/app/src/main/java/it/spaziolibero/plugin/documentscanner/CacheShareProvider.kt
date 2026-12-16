package it.spaziolibero.plugin.documentscanner

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/** Provider minimale: solo la cache del plugin (foto fotocamera). */
class CacheShareProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun fileFor(uri: Uri): File {
        val cache = context?.cacheDir?.canonicalPath
            ?: throw FileNotFoundException("cache")
        val f = File(uri.path ?: throw FileNotFoundException("uri"))
        val canon = try { f.canonicalPath } catch (e: Exception) { f.absolutePath }
        if (!canon.startsWith(cache + "/")) throw FileNotFoundException("fuori cache")
        return f
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = fileFor(uri)
        if (mode.contains("w") || mode.contains("+")) {
            f.parentFile?.mkdirs()
            if (!f.exists()) f.createNewFile()
            return ParcelFileDescriptor.open(f,
                ParcelFileDescriptor.MODE_READ_WRITE or
                    ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_TRUNCATE)
        }
        if (!f.exists()) throw FileNotFoundException(f.absolutePath)
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "image/jpeg"
    override fun query(uri: Uri, p: Array<out String>?, s: String?,
                       a: Array<out String>?, o: String?): Cursor? {
        val f = fileFor(uri)
        val c = android.database.MatrixCursor(arrayOf(
            android.provider.OpenableColumns.DISPLAY_NAME,
            android.provider.OpenableColumns.SIZE))
        c.addRow(arrayOf(f.name, f.length()))
        return c
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?,
                        a: Array<out String>?): Int = 0

    companion object {
        fun uriFor(file: File): Uri = Uri.Builder().scheme("content")
            .authority("it.spaziolibero.plugin.documentscanner.cache")
            .path(file.absolutePath).build()
    }
}
