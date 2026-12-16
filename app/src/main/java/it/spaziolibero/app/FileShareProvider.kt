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
        val path = uri.path ?: throw FileNotFoundException("URI non valida")
        // URI nuove: percorso assoluto completo (memoria interna, USB/SD, cache)
        val direct = File(path)
        val f = if (direct.exists()) direct
            // compatibilita' con URI vecchie relative alla memoria interna
            else File(Environment.getExternalStorageDirectory(), path.removePrefix("/"))
        // Sicurezza 1.4.5: i dati privati di Krylo Manager (chiave clone, firma,
        // impostazioni) non escono mai dal provider, anche con URI artefatta.
        val priv = context?.filesDir?.parentFile?.canonicalPath
        val canon = try { f.canonicalPath } catch (e: Exception) { f.absolutePath }
        if (priv != null && (canon == priv || canon.startsWith(priv + "/")) &&
            !canon.startsWith((context?.cacheDir?.canonicalPath ?: "\u0000") + "/"))
            throw FileNotFoundException("privato")
        return f
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = fileFor(uri)
        // Scrittura solo con grant esplicito (es. fotocamera per lo scanner QR):
        // il provider non e' exported, chi scrive ha ricevuto l'URI da Krylo Manager.
        if (mode.contains("w") || mode.contains("+")) {
            // Scrittura solo nella cache di Krylo Manager (foto scanner QR):
            // un grant di lettura non deve diventare scrittura altrove.
            val cache = context?.cacheDir?.canonicalPath
            val canon = try { f.canonicalPath } catch (e: Exception) { f.absolutePath }
            if (cache == null || !canon.startsWith(cache + "/"))
                throw FileNotFoundException("scrittura non consentita")
            f.parentFile?.mkdirs()
            if (!f.exists()) f.createNewFile()
            val m = ParcelFileDescriptor.MODE_READ_WRITE or
                ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
            return ParcelFileDescriptor.open(f, m)
        }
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
        fun uriFor(authority: String, file: File): Uri =
            Uri.Builder().scheme("content").authority(authority)
                .path(file.absolutePath).build()
    }
}
