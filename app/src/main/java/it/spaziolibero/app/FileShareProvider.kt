package it.spaziolibero.app

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.Process
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale

/**
 * Provider minimale per aprire i file con altre app, senza dipendenze esterne.
 *
 * Regole:
 * - non esportato: un'altra app accede solo a un URI preciso per cui
 *   Krylo le ha dato un grant (FLAG_GRANT_*_URI_PERMISSION sul singolo
 *   URI). Mai grant a prefisso (FLAG_GRANT_PREFIX_URI_PERMISSION): un
 *   grant deve valere per quel file, non per tutta la cartella/cache.
 * - dati privati di Krylo (filesDir e fratelli: chiavi, impostazioni)
 *   non escono mai, anche con URI artefatta.
 * - cache privata: da un uid esterno sono apribili SOLO le
 *   sottocartelle nate per essere condivise (APK install/update/
 *   plugin verso l'installer scelto dall'utente, anteprime
 *   incoming-view/krylo-archive, foto qr). Il resto della cache
 *   (es. drive/, snapshot in radice) non e' riapribile da intent
 *   esterni nemmeno con un grant su un altro file della cache.
 * - scrittura da uid esterno: solo cache/qr (foto scanner); un grant
 *   di lettura non diventa scrittura altrove.
 */
class FileShareProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun canonicalPath(f: File): String =
        try { f.canonicalPath } catch (e: Exception) { f.absolutePath }

    private fun isOwnUid(): Boolean = Binder.getCallingUid() == Process.myUid()

    /** Sottocartelle cache condivisibili con altre app (lettura). */
    private val shareCacheDirs = setOf(
        "install", "update", "plugins", "incoming-view", "krylo-archive", "qr"
    )

    /**
     * true se [canon] sta in una cache (interna o esterna) ma fuori
     * dalle sottocartelle di condivisione: per un uid esterno e'
     * cache privata, da non riaprire.
     */
    private fun isPrivateCachePath(canon: String): Boolean {
        val caches = listOfNotNull(context?.cacheDir, context?.externalCacheDir)
            .map { canonicalPath(it) }
        for (cache in caches) {
            if (canon == cache) return true
            if (canon.startsWith(cache + "/")) {
                val first = canon.removePrefix(cache + "/").substringBefore('/')
                if (first !in shareCacheDirs) return true
            }
        }
        return false
    }

    private fun fileFor(uri: Uri): File {
        val path = uri.path ?: throw FileNotFoundException("URI non valida")
        // URI nuove: percorso assoluto completo (memoria interna, USB/SD, cache)
        val direct = File(path)
        val f = if (direct.exists()) direct
            // compatibilita' con URI vecchie relative alla memoria interna
            else File(Environment.getExternalStorageDirectory(), path.removePrefix("/"))
        // Sicurezza 1.4.5: i dati privati di Krylo Manager (chiave clone, firma,
        // impostazioni) non escono mai dal provider, anche con URI artefatta.
        // Eccezione: la cache, ma per gli uid esterni solo le
        // sottocartelle di condivisione (vedi isPrivateCachePath).
        val priv = context?.filesDir?.parentFile?.let { canonicalPath(it) }
        val canon = canonicalPath(f)
        val cache = context?.cacheDir?.let { canonicalPath(it) }
        val inCache = cache != null && canon.startsWith(cache + "/")
        if (priv != null && (canon == priv || canon.startsWith(priv + "/")) && !inCache)
            throw FileNotFoundException("privato")
        if (!isOwnUid() && isPrivateCachePath(canon))
            throw FileNotFoundException("cache privata")
        // Ritorna il percorso canonicalizzato: niente symlink che
        // puntano altrove dopo il controllo.
        return File(canon)
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = fileFor(uri)
        // Scrittura solo con grant esplicito (es. fotocamera per lo scanner QR):
        // il provider non e' exported, chi scrive ha ricevuto l'URI da Krylo Manager.
        if (mode.contains("w") || mode.contains("+")) {
            // Scrittura solo nella cache di Krylo Manager (foto scanner QR):
            // un grant di lettura non deve diventare scrittura altrove.
            // Da uid esterno solo cache/qr, non tutta la cache.
            val cache = context?.cacheDir?.let { canonicalPath(it) }
            val canon = canonicalPath(f)
            val writeRoot = if (isOwnUid()) cache
                else cache?.let { it + "/qr" }
            if (writeRoot == null || !canon.startsWith(writeRoot + "/"))
                throw FileNotFoundException("scrittura non consentita")
            f.parentFile?.mkdirs()
            if (!f.exists()) f.createNewFile()
            if (!f.isFile) throw FileNotFoundException("non e' un file")
            val m = ParcelFileDescriptor.MODE_READ_WRITE or
                ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
            return ParcelFileDescriptor.open(f, m)
        }
        if (!f.isFile) throw FileNotFoundException(f.absolutePath)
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
        /**
         * URI per UN file preciso. Chi lo condivide deve usare
         * FLAG_GRANT_READ/WRITE_URI_PERMISSION sul singolo intent,
         * mai FLAG_GRANT_PREFIX_URI_PERMISSION.
         */
        fun uriFor(authority: String, file: File): Uri =
            Uri.Builder().scheme("content").authority(authority)
                .path(file.absolutePath).build()
    }
}
