package it.spaziolibero.app

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale

/** Provider minimale per aprire i file con altre app, senza dipendenze esterne. */
class FileShareProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun fileFor(uri: Uri): File {
        val path = uri.path?.removePrefix("/") ?: throw FileNotFoundException("URI non valida")
        return File(Environment.getExternalStorageDirectory(), path)
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = fileFor(uri)
        if (!f.exists()) throw FileNotFoundException(f.absolutePath)
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? {
        val ext = fileFor(uri).extension.lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? {
        val f = fileFor(uri)
        val cursor = android.database.MatrixCursor(arrayOf(
            android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE))
        cursor.addRow(arrayOf(f.name, f.length()))
        return cursor
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0

    companion object {
        fun uriFor(authority: String, file: File): Uri {
            val base = Environment.getExternalStorageDirectory().absolutePath
            val rel = file.absolutePath.removePrefix(base).removePrefix("/")
            return Uri.Builder().scheme("content").authority(authority)
                .path(rel).build()
        }
    }
}
