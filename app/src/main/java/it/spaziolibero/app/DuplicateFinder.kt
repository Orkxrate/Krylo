package it.spaziolibero.app

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale

/**
 * Duplicati certi Krylo Manager 1.4.4.
 *
 * Prima (fino a 1.4.3): solo file sopra 500KB, MD5 completo di ogni file
 * con la stessa dimensione, teneva il piu' recente e segnalava l'originale
 * come duplicato. Un duplicato anche "pesante" perdeva la ragione
 * duplicato nel distinctBy e finiva nella categoria immagini.
 *
 * Ora: da 1KB in su, hash a stadi (dimensione -> SHA-256 di inizio+fine ->
 * SHA-256 completo) cosi' i file grandi diversi si scartano leggendo
 * 128KB invece di tutto il file; SHA-256 invece di MD5; file cambiato
 * durante la lettura scartato (dimensione/mtime verificati prima e dopo,
 * byte letti contati); stesso file raggiunto da due percorsi (link)
 * contato una volta sola via percorso canonico; la copia da tenere si
 * sceglie con punteggio (cartella primaria, nome pulito senza "(1)"/copy,
 * poi il piu' vecchio = originale), non il piu' recente a caso.
 *
 * Modulo puro java.io: testabile su JVM.
 */
object DuplicateFinder {

    /** Coppie (duplicato da valutare, copia da tenere). */
    fun findDuplicates(files: List<File>): List<Pair<File, File>> {
        // Stesso file da due percorsi: mai duplicato di se stesso.
        val unique = LinkedHashMap<String, File>()
        for (f in files) {
            if (!f.isFile || f.length() < 1024) continue
            val key = try { f.canonicalPath } catch (e: Exception) { f.absolutePath }
            if (key !in unique) unique[key] = f
        }
        val bySize = unique.values.groupBy { it.length() }
        val out = mutableListOf<Pair<File, File>>()
        for ((_, sameSize) in bySize) {
            if (sameSize.size < 2) continue
            // Stadio 1: hash parziale inizio+fine.
            val byPartial = HashMap<String, MutableList<File>>()
            for (f in sameSize) {
                val h = partialHash(f) ?: continue
                byPartial.getOrPut(h) { mutableListOf() }.add(f)
            }
            for ((_, candidates) in byPartial) {
                if (candidates.size < 2) continue
                // Stadio 2: SHA-256 completo, solo sui candidati veri.
                val byFull = HashMap<String, MutableList<File>>()
                for (f in candidates) {
                    val h = fullHash(f) ?: continue
                    byFull.getOrPut(h) { mutableListOf() }.add(f)
                }
                for ((_, dup) in byFull) {
                    if (dup.size < 2) continue
                    val keeper = dup.sortedWith(
                        compareByDescending<File> { keeperScore(it) }
                            .thenBy { it.lastModified() }
                            .thenBy { it.absolutePath.length }
                            .thenBy { it.absolutePath.lowercase(Locale.ROOT) }
                    ).first()
                    for (f in dup) if (f != keeper) out.add(f to keeper)
                }
            }
        }
        return out
    }

    /**
     * Punteggio copia da tenere: cartelle primarie dell'utente in alto,
     * Download e nomi da copia in basso.
     */
    fun keeperScore(f: File): Int {
        val path = f.absolutePath.lowercase(Locale.ROOT)
        val name = f.name.lowercase(Locale.ROOT)
        var score = 0
        when {
            "/dcim/camera/" in path -> score += 50
            "/dcim/" in path || "/pictures/" in path -> score += 40
            "/documents/" in path -> score += 35
            "/movies/" in path || "/music/" in path -> score += 30
            "/recordings/" in path || "/screenshots/" in path -> score += 20
            "/download" in path -> score -= 40
            "/whatsapp/" in path || "/telegram" in path -> score -= 10
        }
        if (Regex("""\(\d+\)(\.[^.]+)?$""").containsMatchIn(name)) score -= 25
        if ("copy" in name || "copia" in name || " - copy" in name) score -= 25
        if (Regex("""-\d+(\.[^.]+)?$""").containsMatchIn(name)) score -= 10
        return score
    }

    private fun stable(f: File, sizeBefore: Long, mtimeBefore: Long): Boolean =
        f.length() == sizeBefore && f.lastModified() == mtimeBefore

    private fun partialHash(f: File): String? {
        val size = f.length(); val mtime = f.lastModified()
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(size.toString().toByteArray(Charsets.UTF_8))
            RandomAccessFile(f, "r").use { raf ->
                val chunk = 64 * 1024
                val buf = ByteArray(chunk)
                val head = minOf(chunk.toLong(), size).toInt()
                raf.seek(0); raf.readFully(buf, 0, head); md.update(buf, 0, head)
                if (size > chunk) {
                    val tailStart = size - chunk
                    if (tailStart > head) {
                        raf.seek(tailStart); raf.readFully(buf, 0, chunk)
                        md.update(buf, 0, chunk)
                    }
                }
            }
            if (!stable(f, size, mtime)) null
            else md.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) { null }
    }

    /**
     * Hash completo con controllo stabilità (size/mtime invariati durante
     * la lettura). Usato da Pulizia per riverificare duplicato+keeper
     * subito prima del cestino (P0 risultati stantii).
     */
    fun fullHashStable(f: File): String? = fullHash(f)

    private fun fullHash(f: File): String? {
        val size = f.length(); val mtime = f.lastModified()
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            var read = 0L
            f.inputStream().use { input ->
                val buf = ByteArray(128 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n); read += n
                }
            }
            // Letti tutti i byte e file invariato: hash affidabile.
            if (read != size || !stable(f, size, mtime)) null
            else md.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) { null }
    }
}
