package it.spaziolibero.app

import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import org.tukaani.xz.MemoryLimitException
import org.tukaani.xz.XZInputStream

/**
 * Lettore ZIP proprio: java.util.zip rifiuta in blocco gli archivi con
 * metodi diversi da Stored/Deflate (es. LSPosed usa XZ, metodo 95) con
 * "invalid CEN header (bad compression method: 95)".
 * Qui si legge la central directory a mano e si decomprime per metodo:
 * 0 = stored, 8 = deflate, 95 = XZ. Altri metodi/criptati: errore pulito.
 *
 * Sicurezza su archivi crafted:
 * - la central directory NON viene caricata intera in RAM: tetto su
 *   dimensione CD / numero voci / offset / dimensioni dichiarate e
 *   parsing in streaming voce per voce (allocazioni limitate a
 *   nome+extra di una singola voce);
 * - ogni offset/dimensione e' validato contro la lunghezza reale del
 *   file con aritmetica anti-overflow;
 * - [open] restituisce uno stream che verifica dimensione decompressa
 *   e CRC-32 della central directory quando viene letto fino a EOF:
 *   una voce corrotta/troncata o con CRC sbagliato fa fallire la
 *   lettura invece di consegnare dati sbagliati in silenzio. Chi non
 *   legge fino a EOF non ottiene la verifica: usare [verify]/[verifyAll].
 */
object ArchiveZip {
    class Unsupported(val method: Int, val encrypted: Boolean = false) :
        IOException("unsupported_zip_method_$method")

    /** Troppe voci: messaggio distinto da "troppo grande" (byte). */
    class TooManyEntries(val limit: Long) :
        IOException("extract_too_many_entries:$limit")

    /** Voce/budget byte superato. Messaggio compatibile col vecchio controllo. */
    class EntryTooBig(val entryName: String) :
        IOException("zip_entry_too_big:$entryName")

    /** XZ oltre il limite di memoria: errore controllato, mai crash OOM. */
    class MemoryLimitExceeded(val entryName: String) :
        IOException("xz_memory_limit:$entryName")

    data class Entry(
        val name: String,
        val isDirectory: Boolean,
        val size: Long,
        val compressedSize: Long,
        val method: Int,
        val flags: Int,
        val localOffset: Long,
        /** CRC-32 dalla central directory; -1 se sconosciuto (voci costruite a mano). */
        val crc: Long = -1L,
        /**
         * true se la voce e' un symlink Unix (attributi esterni, host=3,
         * tipo file 0o120000). In estrazione un symlink NON viene mai
         * creato ne' seguito: la voce va saltata e segnalata, perche'
         * un link verso fuori dalla destinazione aggirerebbe
         * l'anti-traversal per le voci successive.
         */
        val isSymlink: Boolean = false,
        /** true per tipi Unix non regolari (fifo/device/socket). */
        val isSpecialFile: Boolean = false
    )

    data class VerifyResult(val entries: Int, val bytes: Long)

    data class ExtractResult(
        val files: Int,
        val dirs: Int,
        val bytes: Long,
        /**
         * Voci NON estratte ma senza abortire il resto: duplicati,
         * symlink/speciali, percorsi non sicuri, conflitti file/cartella.
         * Formato "nome (motivo)", da mostrare all'utente.
         */
        val skipped: List<String>
    )

    // Tetti anti-crafted. Generosi per un file manager su telefono,
    // ma impediscono allocazioni/conteggi assurdi da header falsi.
    /** Tetto voci per listare un archivio. */
    const val MAX_ENTRIES = 100_000L
    /**
     * Tetto voci per ESTRAZIONE (zip e tar, stesso valore): MainActivity
     * deve usare questa costante invece del 20000 hardcoded e mappare
     * [TooManyEntries] su un messaggio "troppe voci", non "troppo grande".
     */
    const val MAX_EXTRACT_ENTRIES = 20_000
    /** Limite memoria XZ: 32 MiB, in KiB come vuole XZInputStream. */
    const val XZ_MEMORY_LIMIT_KIB = 32 * 1024
    const val MAX_NAME_BYTES = 8192
    private const val MAX_CD_SIZE = 64L * 1024 * 1024
    private const val MAX_ENTRY_SIZE = 64L * 1024 * 1024 * 1024
    private const val MAX_TOTAL_SIZE = 256L * 1024 * 1024 * 1024

    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun u32(b: ByteArray, o: Int) = (b[o].toLong() and 0xFF) or
        ((b[o + 1].toLong() and 0xFF) shl 8) or ((b[o + 2].toLong() and 0xFF) shl 16) or
        ((b[o + 3].toLong() and 0xFF) shl 24)
    private fun u64(b: ByteArray, o: Int): Long {
        var v = 0L; for (i in 7 downTo 0) v = (v shl 8) or (b[o + i].toLong() and 0xFF); return v
    }

    private fun invalid(reason: String): IOException = IOException("not_a_zip:$reason")

    fun list(
        file: File,
        charset: Charset,
        maxEntries: Long = MAX_ENTRIES
    ): List<Entry> {
        if (maxEntries < 0) throw IOException("zip_budget_invalid")
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            if (len < 22) throw invalid("too_small")
            val tailSize = minOf(len, 22L + 65536L).toInt()
            val tail = ByteArray(tailSize)
            raf.seek(len - tailSize); raf.readFully(tail)
            var eocd = -1
            for (i in tailSize - 22 downTo 0) {
                if (u32(tail, i) == 0x06054b50L && i + 22 + u16(tail, i + 20) == tailSize) { eocd = i; break }
            }
            if (eocd < 0) throw invalid("no_eocd")
            val diskThis = u16(tail, eocd + 4)
            val diskCd = u16(tail, eocd + 6)
            var count = u16(tail, eocd + 10).toLong()
            val countThis = u16(tail, eocd + 8).toLong()
            var cdSize = u32(tail, eocd + 12)
            var cdOffset = u32(tail, eocd + 16)
            val zip64 = count == 0xFFFFL || countThis == 0xFFFFL ||
                cdSize == 0xFFFFFFFFL || cdOffset == 0xFFFFFFFFL ||
                diskThis == 0xFFFF || diskCd == 0xFFFF
            if (zip64) {
                // ZIP64: locator subito prima dell'EOCD
                val loc = eocd - 20
                if (loc < 0 || u32(tail, loc) != 0x07064b50L) throw invalid("zip64_locator")
                if (u32(tail, loc + 4) != 0L) throw invalid("multi_disk")
                val totalDisks = u32(tail, loc + 16)
                if (totalDisks > 1) throw invalid("multi_disk")
                val recOffset = u64(tail, loc + 8)
                if (recOffset < 0 || recOffset > len - 56) throw invalid("zip64_record_offset")
                val rec = ByteArray(56); raf.seek(recOffset); raf.readFully(rec)
                if (u32(rec, 0) != 0x06064b50L) throw invalid("zip64_record")
                val recSize = u64(rec, 4)
                // recSize = byte dopo il campo size stesso; record totale 12+recSize.
                if (recSize < 44 || recSize > len || recOffset + 12 + recSize > len) {
                    throw invalid("zip64_record_size")
                }
                if (u32(rec, 16) != 0L || u32(rec, 20) != 0L) throw invalid("multi_disk")
                if (u64(rec, 24) != u64(rec, 32)) throw invalid("multi_disk")
                count = u64(rec, 32); cdSize = u64(rec, 40); cdOffset = u64(rec, 48)
            } else {
                if (diskThis != 0 || diskCd != 0 || countThis != count) throw invalid("multi_disk")
            }
            // Tetti e coerenza CD prima di qualsiasi allocazione proporzionale.
            if (count < 0 || count > maxEntries) throw TooManyEntries(maxEntries)
            if (cdSize < 0 || cdSize > MAX_CD_SIZE || cdSize > len) throw invalid("cd_size")
            if (cdOffset < 0 || cdOffset > len - cdSize) throw invalid("cd_offset")
            if (count == 0L && cdSize != 0L) throw invalid("cd_size")
            if (count > 0 && cdSize < count * 46) throw invalid("cd_too_small")

            // Parsing in streaming: mai un ByteArray grande quanto la CD.
            val entries = ArrayList<Entry>(count.toInt())
            var totalSize = 0L
            var pos = 0L // offset relativo all'inizio della CD
            val head = ByteArray(46)
            for (index in 0 until count) {
                if (cdSize - pos < 46) throw invalid("cd_truncated")
                raf.seek(cdOffset + pos); raf.readFully(head)
                if (u32(head, 0) != 0x02014b50L) throw invalid("cd_signature")
                val flags = u16(head, 8)
                val method = u16(head, 10)
                val crc = u32(head, 16)
                var comp = u32(head, 20)
                var size = u32(head, 24)
                val nameLen = u16(head, 28)
                val extraLen = u16(head, 30)
                val commentLen = u16(head, 32)
                var localOff = u32(head, 42)
                if (nameLen == 0 || nameLen > MAX_NAME_BYTES) throw invalid("entry_name_size")
                val recordLen = 46L + nameLen + extraLen + commentLen
                if (recordLen > cdSize - pos) throw invalid("cd_truncated")
                // Nome+extra di UNA voce: al massimo ~74 KiB, mai la CD intera.
                val nameExtra = ByteArray(nameLen + extraLen)
                raf.readFully(nameExtra)
                val nameBytes = nameExtra.copyOfRange(0, nameLen)
                // nome UTF-8 se flag bit 11, altrimenti charset scelto
                val name = String(nameBytes, if (flags and 0x800 != 0) Charsets.UTF_8 else charset)
                if (name.indexOf('\u0000') >= 0) throw invalid("entry_name_nul")
                // extra ZIP64 (0x0001): valori nell'ordine size, comp, offset,
                // presenti solo per i campi sentinella 0xFFFFFFFF.
                var q = nameLen
                val extraEnd = nameLen + extraLen
                while (q < extraEnd) {
                    if (extraEnd - q < 4) throw invalid("extra_truncated")
                    val id = u16(nameExtra, q); val sz = u16(nameExtra, q + 2)
                    if (sz > extraEnd - q - 4) throw invalid("extra_truncated")
                    if (id == 0x0001) {
                        var r = q + 4
                        val fieldEnd = r + sz
                        fun zip64Value(): Long {
                            if (fieldEnd - r < 8) throw invalid("zip64_extra_truncated")
                            val v = u64(nameExtra, r); r += 8
                            if (v < 0) throw invalid("zip64_value_overflow")
                            return v
                        }
                        if (size == 0xFFFFFFFFL) size = zip64Value()
                        if (comp == 0xFFFFFFFFL) comp = zip64Value()
                        if (localOff == 0xFFFFFFFFL) localOff = zip64Value()
                    }
                    q += 4 + sz
                }
                // Validazione voce contro il file reale.
                if (size < 0 || size > MAX_ENTRY_SIZE) throw invalid("entry_size")
                if (comp < 0 || comp > len) throw invalid("entry_compressed_size")
                if (localOff < 0 || localOff > len - 30) throw invalid("entry_local_offset")
                val encrypted = flags and 0x1 != 0
                if (method == 0 && !encrypted && size != comp) throw invalid("stored_size_mismatch")
                totalSize += size
                if (totalSize < 0 || totalSize > MAX_TOTAL_SIZE) throw invalid("total_size")
                // Tipo Unix dagli attributi esterni (solo host=3): il
                // mode sta nei 16 bit alti. 0o120000=symlink, 0o100000=
                // file regolare, 0o040000=cartella, altro=speciale.
                val host = (u16(head, 4) shr 8) and 0xFF
                val unixMode = if (host == 3) (u32(head, 38) shr 16).toInt() else 0
                val fileType = unixMode and 0xF000 // 0o170000
                val isSymlink = fileType == 0xA000 // 0o120000
                val isSpecial = unixMode != 0 && fileType != 0 &&
                    fileType != 0x8000 && fileType != 0x4000 && !isSymlink
                entries.add(Entry(name, name.endsWith("/"), size, comp, method, flags, localOff, crc,
                    isSymlink = isSymlink, isSpecialFile = isSpecial))
                pos += recordLen
            }
            if (pos != cdSize) throw invalid("cd_trailing_bytes")
            return entries
        }
    }

    /**
     * Stream decompresso della voce, da chiudere dal chiamante.
     * Letto fino a EOF verifica dimensione e CRC dichiarati in CD.
     * [maxBytes] (opzionale, compatibile con le chiamate esistenti)
     * rifiuta subito voci dichiarate piu' grandi del budget.
     */
    fun open(file: File, entry: Entry, maxBytes: Long = Long.MAX_VALUE): InputStream {
        if (maxBytes < 0) throw IOException("zip_budget_invalid")
        if (entry.size < 0 || entry.size > MAX_ENTRY_SIZE) throw invalid("entry_size")
        if (entry.size > maxBytes) throw EntryTooBig(entry.name)
        if (entry.compressedSize < 0 || entry.localOffset < 0) throw invalid("entry_offset")
        // bit 0 = criptata, bit 6 = strong encryption, bit 13 = header mascherato
        if (entry.flags and 0x2041 != 0) throw Unsupported(entry.method, encrypted = true)
        if (entry.method !in intArrayOf(0, 8, 95)) throw Unsupported(entry.method)
        val len = file.length()
        if (entry.compressedSize > len) throw invalid("entry_compressed_size")
        if (entry.localOffset > len - 30) throw invalid("entry_local_offset")
        RandomAccessFile(file, "r").use { raf ->
            val head = ByteArray(30)
            raf.seek(entry.localOffset); raf.readFully(head)
            if (u32(head, 0) != 0x04034b50L) throw invalid("local_signature")
            val localFlags = u16(head, 6)
            val localMethod = u16(head, 8)
            if (localMethod != entry.method) throw invalid("local_method_mismatch")
            if ((localFlags and 0x1) != (entry.flags and 0x1)) throw invalid("local_flags_mismatch")
            val localNameLen = u16(head, 26)
            val localExtraLen = u16(head, 28)
            if (localNameLen == 0 || localNameLen > MAX_NAME_BYTES) throw invalid("local_name_size")
            val dataStart = entry.localOffset + 30 + localNameLen + localExtraLen
            if (dataStart < 0 || dataStart > len - entry.compressedSize) {
                throw invalid("entry_data_out_of_file")
            }
            // Coerenza header locale / central directory. Con data descriptor
            // (bit 3) i campi locali possono essere zero; se presenti e non
            // sentinella ZIP64 devono coincidere.
            var localCrc = u32(head, 14)
            var localComp = u32(head, 18)
            var localSize = u32(head, 22)
            if (localComp == 0xFFFFFFFFL || localSize == 0xFFFFFFFFL) {
                val extra = ByteArray(localExtraLen)
                raf.seek(entry.localOffset + 30 + localNameLen); raf.readFully(extra)
                var q = 0
                var found = false
                while (q < extra.size) {
                    if (extra.size - q < 4) throw invalid("local_extra_truncated")
                    val id = u16(extra, q); val sz = u16(extra, q + 2)
                    if (sz > extra.size - q - 4) throw invalid("local_extra_truncated")
                    if (id == 0x0001) {
                        var r = q + 4
                        val fieldEnd = r + sz
                        fun zip64Value(): Long {
                            if (fieldEnd - r < 8) throw invalid("local_zip64_truncated")
                            val v = u64(extra, r); r += 8
                            if (v < 0) throw invalid("zip64_value_overflow")
                            return v
                        }
                        // Nell'header locale l'ordine e' size, compressedSize.
                        if (localSize == 0xFFFFFFFFL) localSize = zip64Value()
                        if (localComp == 0xFFFFFFFFL) localComp = zip64Value()
                        found = true
                    }
                    q += 4 + sz
                }
                if (!found) throw invalid("local_zip64_missing")
            }
            val descriptor = entry.flags and 0x8 != 0
            fun checkLocal(local: Long, central: Long, what: String) {
                if (local == central) return
                if (descriptor && local == 0L) return
                throw invalid("local_${what}_mismatch")
            }
            if (entry.crc >= 0) checkLocal(localCrc, entry.crc, "crc")
            checkLocal(localComp, entry.compressedSize, "compressed_size")
            checkLocal(localSize, entry.size, "size")

            val raw = BoundedInputStream(FileInputStream(file), dataStart, entry.compressedSize)
            try {
                val decoded: InputStream = when (entry.method) {
                    0 -> raw
                    8 -> InflaterInputStream(raw, Inflater(true))
                    // 95 = XZ con tetto 32 MiB: un dizionario crafted da
                    // 128 MiB deve dare MemoryLimitException, non OOM.
                    else -> XZInputStream(raw, XZ_MEMORY_LIMIT_KIB)
                }
                return VerifyingInputStream(decoded, entry)
            } catch (e: MemoryLimitException) {
                try { raw.close() } catch (_: Exception) { }
                throw MemoryLimitExceeded(entry.name)
            } catch (e: OutOfMemoryError) {
                // Error, non Exception: senza questo catch crasherebbe.
                try { raw.close() } catch (_: Exception) { }
                throw MemoryLimitExceeded(entry.name)
            } catch (e: Exception) {
                try { raw.close() } catch (_: Exception) { }
                throw e
            }
        }
    }

    /**
     * Legge tutta la voce e ne verifica dimensione+CRC.
     * Ritorna i byte decompressi; lancia IOException se corrotta.
     */
    fun verify(file: File, entry: Entry, maxBytes: Long = Long.MAX_VALUE): Long {
        var total = 0L
        open(file, entry, maxBytes).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
            }
        }
        if (total != entry.size) throw IOException("zip_size_mismatch:${entry.name}")
        return total
    }

    /** Verifica CRC+dimensione di tutte le voci, con tetto totale opzionale. */
    fun verifyAll(
        file: File,
        charset: Charset,
        maxTotalBytes: Long = MAX_TOTAL_SIZE,
        maxEntries: Long = MAX_ENTRIES
    ): VerifyResult {
        if (maxTotalBytes < 0) throw IOException("zip_budget_invalid")
        var entries = 0
        var total = 0L
        for (entry in list(file, charset, maxEntries)) {
            if (entry.isDirectory) {
                if (entry.size != 0L) throw invalid("directory_with_data")
                continue
            }
            if (entry.size > maxTotalBytes - total) {
                throw EntryTooBig(entry.name)
            }
            total += verify(file, entry, maxTotalBytes - total)
            entries++
        }
        return VerifyResult(entries, total)
    }

    /**
     * File di destinazione sicuro per una voce, o null se il nome esce
     * da [destDir] (assoluto, "..", NUL, symlink nel percorso). Chi
     * estrae NON deve scartare in silenzio le voci null: deve fallire
     * con errore (es. IOException("archive_unsafe_path:" + name)).
     */
    fun safeEntryFile(destDir: File, entryName: String): File? {
        if (entryName.isBlank() || entryName.contains('\u0000')) return null
        if (entryName.startsWith("/") || entryName.startsWith("\\")) return null
        if (entryName.length >= 2 && entryName[1] == ':' &&
            entryName[0].isLetter()) return null
        if (entryName.split('/').any { it == ".." }) return null
        return try {
            val destCanon = destDir.canonicalFile
            val out = File(destDir, entryName)
            val outCanon = out.canonicalFile
            if (outCanon.path == destCanon.path ||
                outCanon.path.startsWith(destCanon.path + File.separator)) out else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Estrazione completa in [destDir] (pensata per una cartella
     * staging vuota, poi committata dal chiamante).
     *
     * Duplicati, symlink, tipi speciali, percorsi fuori destinazione e
     * conflitti file/cartella sono rifiutati PER VOCE e riportati in
     * [ExtractResult.skipped]: non abortiscono l'estrazione delle altre
     * voci e non vengono mai creati symlink. Restano invece fatali
     * (IOException) i problemi di integrita'/budget: CRC o dimensione
     * sbagliati, voce oltre budget, troppe voci, archivio illeggibile.
     * In caso di errore fatale puo' restare un parziale in [destDir]:
     * il chiamante rimuove lo staging.
     */
    fun extract(
        file: File,
        destDir: File,
        charset: Charset,
        maxEntries: Int = MAX_EXTRACT_ENTRIES,
        maxTotalBytes: Long = Long.MAX_VALUE
    ): ExtractResult {
        if (maxEntries < 0 || maxTotalBytes < 0) throw IOException("zip_budget_invalid")
        if (!destDir.exists()) destDir.mkdirs()
        if (!destDir.isDirectory) throw IOException("zip_dest_not_dir")
        val destCanon = destDir.canonicalFile
        val entries = list(file, charset)
        if (entries.size > maxEntries) throw TooManyEntries(maxEntries.toLong())
        var files = 0
        var dirs = 0
        var bytes = 0L
        val skipped = mutableListOf<String>()
        // Percorsi gia' visti (case-insensitive: lo storage Android lo e'
        // in pratica): la seconda occorrenza e' un duplicato, non un
        // overwrite ne' un errore fatale.
        val seen = HashSet<String>()
        for (entry in entries) {
            val normalized = entry.name.replace('\\', '/')
                .split('/').filter { it.isNotEmpty() && it != "." }
                .joinToString("/")
            if (entry.isSymlink || entry.isSpecialFile) {
                skipped.add("${entry.name} (symlink/tipo speciale)")
                continue
            }
            val out = safeEntryFile(destDir, entry.name)
            if (out == null || normalized.isEmpty()) {
                skipped.add("${entry.name} (percorso non sicuro)")
                continue
            }
            if (!seen.add(normalized.lowercase())) {
                skipped.add("${entry.name} (duplicato)")
                continue
            }
            if (entry.isDirectory || normalized.endsWith("/")) {
                if (SafeFileOps.existsNoFollow(out) && !out.isDirectory) {
                    skipped.add("${entry.name} (conflitto con file)")
                    continue
                }
                out.mkdirs()
                if (out.isDirectory) dirs++
                else skipped.add("${entry.name} (cartella non creata)")
                continue
            }
            if (entry.size > maxTotalBytes - bytes) throw EntryTooBig(entry.name)
            out.parentFile?.mkdirs()
            // Genitore canonicale dentro la destinazione: niente fuga
            // tramite symlink preesistenti nello staging.
            val parentCanon = (out.parentFile ?: destDir).canonicalFile
            if (parentCanon.path != destCanon.path &&
                !parentCanon.path.startsWith(destCanon.path + File.separator)) {
                skipped.add("${entry.name} (percorso non sicuro)")
                continue
            }
            if (SafeFileOps.existsNoFollow(out)) {
                // Conflitto con qualcosa gia' presente (o creato da una
                // voce precedente con altro percorso equivalente).
                skipped.add("${entry.name} (conflitto)")
                continue
            }
            val channel = java.nio.channels.FileChannel.open(
                out.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
            )
            try {
                java.nio.channels.Channels.newOutputStream(channel).use { output ->
                    // Lettura a EOF = verifica dimensione + CRC.
                    open(file, entry, maxTotalBytes - bytes).use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            if (n > 0) output.write(buf, 0, n)
                        }
                    }
                    output.flush()
                    try { channel.force(true) } catch (_: Exception) { }
                }
            } catch (e: Exception) {
                SafeFileOps.deleteTree(out)
                throw e
            }
            bytes += entry.size
            files++
        }
        return ExtractResult(files, dirs, bytes, skipped)
    }

    /**
     * Conta i byte e il CRC di quanto letto; a EOF confronta con quanto
     * dichiarato in central directory. La chiusura anticipata (lettura
     * parziale voluta dal chiamante) non e' un errore.
     */
    private class VerifyingInputStream(
        inner: InputStream,
        private val entry: Entry
    ) : FilterInputStream(inner) {
        private val crc = CRC32()
        private var count = 0L
        private var finished = false

        private fun onEof(): Int {
            if (!finished) {
                finished = true
                if (count != entry.size) {
                    throw IOException("zip_size_mismatch:${entry.name}:$count!=${entry.size}")
                }
                if (entry.crc >= 0 && crc.value != entry.crc) {
                    throw IOException("zip_crc_mismatch:${entry.name}")
                }
            }
            return -1
        }

        private fun account(b: ByteArray?, off: Int, n: Int, single: Int = -1) {
            count += n
            if (count > entry.size) {
                throw IOException("zip_size_mismatch:${entry.name}:>$count")
            }
            if (b != null) crc.update(b, off, n) else crc.update(single)
        }

        // La decompressione XZ puo' sforare la memoria anche in lettura:
        // MemoryLimitException/OOM diventano IOException controllata.
        private fun <T> guarded(block: () -> T): T = try {
            block()
        } catch (e: MemoryLimitException) {
            throw MemoryLimitExceeded(entry.name)
        } catch (e: OutOfMemoryError) {
            throw MemoryLimitExceeded(entry.name)
        }

        override fun read(): Int {
            if (finished) return -1
            val v = guarded { super.read() }
            if (v < 0) return onEof()
            account(null, 0, 1, v)
            return v
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (finished) return -1
            val n = guarded { super.read(b, off, len) }
            if (n < 0) return onEof()
            if (n > 0) account(b, off, n)
            return n
        }

        override fun skip(n: Long): Long {
            if (n <= 0) return 0
            // Salta leggendo: cosi' CRC e conteggio restano veri.
            val buf = ByteArray(minOf(n, 8192L).toInt())
            var skipped = 0L
            while (skipped < n) {
                val r = read(buf, 0, minOf(buf.size.toLong(), n - skipped).toInt())
                if (r < 0) break
                skipped += r
            }
            return skipped
        }

        override fun markSupported(): Boolean = false
    }

    private class BoundedInputStream(
        private val inner: FileInputStream, start: Long, private var remaining: Long
    ) : FilterInputStream(inner) {
        init { inner.channel.position(start) }
        override fun read(): Int {
            if (remaining <= 0) return -1
            val v = inner.read(); if (v >= 0) remaining--; return v
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (off < 0 || len < 0 || len > b.size - off) throw IndexOutOfBoundsException()
            if (len == 0) return 0
            if (remaining <= 0) return -1
            val n = inner.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (n > 0) remaining -= n
            return n
        }
        override fun skip(n: Long): Long {
            if (n <= 0) return 0
            val s = inner.skip(minOf(n, remaining)); if (s > 0) remaining -= s; return s
        }
        override fun available() = minOf(inner.available().toLong(), remaining).toInt()
        override fun markSupported(): Boolean = false
    }
}

/**
 * Lettore TAR puro (streaming), da usare al posto del parser inline in
 * MainActivity.extractTarGz, che ignorava nomi lunghi e scartava in
 * silenzio. Supporta:
 * - ustar con prefix;
 * - GNU longname 'L' / longlink 'K';
 * - PAX extended header 'x' (path, linkpath, size) e global 'g'
 *   (letto e scartato, mai applicato come path);
 * - campi numerici base-256 (GNU) oltre all'ottale, es. size grandi;
 * - verifica checksum header.
 * Errori MAI silenziosi: header/dati troncati, checksum, nomi non
 * sicuri (assoluti/".."), limiti voci/byte lanciano IOException con
 * codice (tar_*, extract_too_*). Duplicati e conflitti file/cartella
 * sono rifiutati per voce senza abortire il resto. Tipi non
 * supportati (symlink, hardlink, device, sparse...): non creati, ma
 * riportati in [Result.skipped] per il messaggio utente.
 * Estrarre in una cartella staging: in caso di errore puo' restare un
 * file parziale nello staging, da rimuovere dal chiamante.
 */
object ArchiveTar {
    data class Result(
        val files: Int,
        val dirs: Int,
        val bytes: Long,
        /** Voci non create per tipo non supportato: "nome (tipo X)". */
        val skipped: List<String>
    )

    private const val BLOCK = 512
    private const val MAX_META_BYTES = 1024L * 1024
    private const val MAX_NAME_CHARS = 8192

    fun extract(
        input: InputStream,
        destDir: File,
        maxEntries: Int = ArchiveZip.MAX_EXTRACT_ENTRIES,
        maxTotalBytes: Long = Long.MAX_VALUE
    ): Result {
        if (maxEntries < 0 || maxTotalBytes < 0) throw IOException("tar_budget_invalid")
        if (!destDir.exists()) destDir.mkdirs()
        if (!destDir.isDirectory) throw IOException("tar_dest_not_dir")
        val destCanon = destDir.canonicalFile
        var files = 0
        var dirs = 0
        var bytes = 0L
        var entries = 0
        val skipped = mutableListOf<String>()
        var pendingLongName: String? = null
        var pendingPaxPath: String? = null
        var pendingPaxSize: Long? = null
        val header = ByteArray(BLOCK)
        while (true) {
            val read = readBlock(input, header)
            if (read == 0) break // EOF pulito senza blocchi zero
            if (read < BLOCK) throw IOException("tar_truncated_header")
            if (header.all { it == 0.toByte() }) {
                // Fine archivio: il resto deve essere solo padding zero.
                val rest = ByteArray(BLOCK)
                while (true) {
                    val n = readBlock(input, rest)
                    if (n == 0) break
                    if (rest.copyOf(n).any { it != 0.toByte() }) {
                        throw IOException("tar_trailing_data")
                    }
                    if (n < BLOCK) break
                }
                break
            }
            verifyChecksum(header)
            val type = header[156].toInt().toChar()
            val headerSize = parseNumber(header, 124, 12, "size")
            if (headerSize < 0) throw IOException("tar_bad_size")
            when (type) {
                'L', 'K', 'x', 'g' -> {
                    val data = readMeta(input, headerSize, type)
                    when (type) {
                        'L' -> pendingLongName = decodeName(data, "tar_bad_longname")
                        'K' -> decodeName(data, "tar_bad_longlink") // validato, non usato
                        'x' -> {
                            val pax = parsePax(data)
                            pendingPaxPath = pax.first ?: pendingPaxPath
                            pendingPaxSize = pax.second ?: pendingPaxSize
                        }
                        else -> parsePax(data) // 'g': validato e scartato
                    }
                    continue
                }
            }
            if (++entries > maxEntries) throw ArchiveZip.TooManyEntries(maxEntries.toLong())
            var name = fieldString(header, 0, 100)
            val magic = fieldString(header, 257, 6)
            if (magic.startsWith("ustar")) {
                val prefix = fieldString(header, 345, 155)
                if (prefix.isNotEmpty()) name = "$prefix/$name"
            }
            name = pendingPaxPath ?: pendingLongName ?: name
            val size = pendingPaxSize ?: headerSize
            pendingLongName = null
            pendingPaxPath = null
            pendingPaxSize = null
            if (name.isBlank()) throw IOException("tar_empty_name")
            if (name.length > MAX_NAME_CHARS) throw IOException("tar_name_too_long")
            val out = ArchiveZip.safeEntryFile(destDir, name)
                ?: throw IOException("tar_unsafe_path:$name")
            val isDir = type == '5' || name.endsWith("/")
            when {
                isDir -> {
                    // Duplicati/conflitti per voce, senza abortire tutto:
                    // riportati in skipped come symlink/tipi speciali.
                    if (SafeFileOps.existsNoFollow(out) && !out.isDirectory) {
                        skipped.add("$name (conflitto con file)")
                        skipExact(input, size, name)
                    } else {
                        val alreadyThere = out.isDirectory
                        out.mkdirs()
                        if (!out.isDirectory) {
                            skipped.add("$name (cartella non creata)")
                        } else if (!alreadyThere) {
                            dirs++
                        }
                        skipExact(input, size, name)
                    }
                }
                type == '0' || type == '\u0000' || type == '7' -> {
                    if (size > maxTotalBytes - bytes) {
                        throw ArchiveZip.EntryTooBig(name)
                    }
                    out.parentFile?.mkdirs()
                    // Genitore canonicale dentro la destinazione: niente
                    // fuga tramite symlink creati da voci precedenti.
                    val parentCanon = (out.parentFile ?: destDir).canonicalFile
                    if (parentCanon.path != destCanon.path &&
                        !parentCanon.path.startsWith(destCanon.path + File.separator)) {
                        throw IOException("tar_unsafe_path:$name")
                    }
                    if (SafeFileOps.existsNoFollow(out)) {
                        // Duplicato (o conflitto con cartella): salta
                        // questa voce e i suoi dati, continua con le
                        // altre invece di abortire l'estrazione.
                        skipped.add("$name (duplicato/conflitto)")
                        skipExact(input, size, name)
                        val padDup = (BLOCK - (size % BLOCK)) % BLOCK
                        if (padDup > 0) skipExact(input, padDup, name)
                        continue
                    }
                    val channel = java.nio.channels.FileChannel.open(
                        out.toPath(),
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
                    )
                    java.nio.channels.Channels.newOutputStream(channel).use { output ->
                        var remaining = size
                        val buf = ByteArray(64 * 1024)
                        while (remaining > 0) {
                            val n = input.read(
                                buf, 0, minOf(buf.size.toLong(), remaining).toInt()
                            )
                            if (n <= 0) throw IOException("tar_truncated_data:$name")
                            output.write(buf, 0, n)
                            remaining -= n
                        }
                        output.flush()
                        try { channel.force(true) } catch (_: Exception) { }
                    }
                    val mtime = try {
                        parseNumber(header, 136, 12, "mtime")
                    } catch (_: Exception) { 0L }
                    if (mtime > 0) out.setLastModified(mtime * 1000)
                    bytes += size
                    files++
                }
                else -> {
                    skipped.add("$name (tipo $type)")
                    skipExact(input, size, name)
                }
            }
            val pad = (BLOCK - (size % BLOCK)) % BLOCK
            if (pad > 0) skipExact(input, pad, name)
        }
        if (pendingLongName != null || pendingPaxPath != null || pendingPaxSize != null) {
            throw IOException("tar_dangling_meta")
        }
        return Result(files, dirs, bytes, skipped)
    }

    /** Legge fino a un blocco; ritorna byte letti (0 = EOF pulito). */
    private fun readBlock(input: InputStream, buf: ByteArray): Int {
        var read = 0
        while (read < buf.size) {
            val n = input.read(buf, read, buf.size - read)
            if (n < 0) break
            if (n == 0) continue
            read += n
        }
        return read
    }

    private fun skipExact(input: InputStream, bytes: Long, name: String) {
        var remaining = bytes
        val buf = ByteArray(64 * 1024)
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n <= 0) throw IOException("tar_truncated_data:$name")
            remaining -= n
        }
    }

    private fun readMeta(input: InputStream, size: Long, type: Char): ByteArray {
        if (size < 0 || size > MAX_META_BYTES) throw IOException("tar_meta_too_big:$type")
        val data = ByteArray(size.toInt())
        var read = 0
        while (read < data.size) {
            val n = input.read(data, read, data.size - read)
            if (n <= 0) throw IOException("tar_truncated_meta:$type")
            read += n
        }
        val pad = (BLOCK - (size % BLOCK)) % BLOCK
        if (pad > 0) skipExact(input, pad, "meta:$type")
        return data
    }

    private fun decodeUtf8Strict(bytes: ByteArray, error: String): String = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: Exception) {
        throw IOException(error)
    }

    private fun decodeName(data: ByteArray, error: String): String {
        val end = data.indexOf(0).let { if (it < 0) data.size else it }
        val name = decodeUtf8Strict(data.copyOf(end), error)
        if (name.isBlank()) throw IOException(error)
        return name
    }

    /** Record PAX "len chiave=valore\n": ritorna (path, size) se presenti. */
    private fun parsePax(data: ByteArray): Pair<String?, Long?> {
        var path: String? = null
        var size: Long? = null
        var pos = 0
        while (pos < data.size) {
            var space = -1
            for (i in pos until minOf(data.size, pos + 32)) {
                if (data[i] == ' '.code.toByte()) { space = i; break }
            }
            if (space < 0) throw IOException("tar_bad_pax")
            val lenText = String(data, pos, space - pos, Charsets.US_ASCII)
            val len = lenText.toIntOrNull() ?: throw IOException("tar_bad_pax")
            if (len < (space - pos) + 2 || pos + len > data.size) {
                throw IOException("tar_bad_pax")
            }
            val record = decodeUtf8Strict(
                data.copyOfRange(space + 1, pos + len), "tar_bad_pax"
            ).removeSuffix("\n")
            val eq = record.indexOf('=')
            if (eq <= 0) throw IOException("tar_bad_pax")
            val key = record.substring(0, eq)
            val value = record.substring(eq + 1)
            when (key) {
                "path" -> path = value
                "size" -> {
                    size = value.toLongOrNull()?.takeIf { it >= 0 }
                        ?: throw IOException("tar_bad_pax_size")
                }
                // linkpath e altre chiavi: accettate, non applicate.
            }
            pos += len
        }
        return path to size
    }

    private fun fieldString(header: ByteArray, off: Int, len: Int): String {
        var end = off
        while (end < off + len && header[end] != 0.toByte()) end++
        return decodeUtf8Strict(header.copyOfRange(off, end), "tar_bad_name_encoding")
    }

    /**
     * Numero ottale classico oppure base-256 GNU (primo bit a 1):
     * big-endian in complemento a due, negativi e overflow rifiutati.
     */
    private fun parseNumber(header: ByteArray, off: Int, len: Int, what: String): Long {
        val first = header[off].toInt() and 0xFF
        if (first and 0x80 != 0) {
            if (first and 0x40 != 0) throw IOException("tar_negative_number:$what")
            var value = (first and 0x7F).toLong()
            for (i in off + 1 until off + len) {
                if (value > (Long.MAX_VALUE - 255) / 256) {
                    throw IOException("tar_number_overflow:$what")
                }
                value = value * 256 + (header[i].toInt() and 0xFF)
            }
            return value
        }
        val text = String(header, off, len, Charsets.US_ASCII)
            .trim('\u0000', ' ')
        if (text.isEmpty()) return 0L
        if (text.any { it !in '0'..'7' }) throw IOException("tar_bad_number:$what")
        return text.toLongOrNull(8) ?: throw IOException("tar_number_overflow:$what")
    }

    private fun verifyChecksum(header: ByteArray) {
        val storedText = String(header, 148, 8, Charsets.US_ASCII)
            .trim('\u0000', ' ')
        val stored = storedText.toLongOrNull(8)
            ?: throw IOException("tar_bad_checksum_field")
        var unsigned = 0L
        var signed = 0L
        for (i in header.indices) {
            val b = if (i in 148 until 156) ' '.code else header[i].toInt()
            unsigned += b and 0xFF
            signed += b.toByte().toInt()
        }
        if (stored != unsigned && stored != signed) {
            throw IOException("tar_checksum")
        }
    }
}
