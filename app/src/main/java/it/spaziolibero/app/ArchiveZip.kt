package it.spaziolibero.app

import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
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

    data class Entry(
        val name: String,
        val isDirectory: Boolean,
        val size: Long,
        val compressedSize: Long,
        val method: Int,
        val flags: Int,
        val localOffset: Long,
        /** CRC-32 dalla central directory; -1 se sconosciuto (voci costruite a mano). */
        val crc: Long = -1L
    )

    data class VerifyResult(val entries: Int, val bytes: Long)

    // Tetti anti-crafted. Generosi per un file manager su telefono,
    // ma impediscono allocazioni/conteggi assurdi da header falsi.
    private const val MAX_ENTRIES = 100_000L
    private const val MAX_CD_SIZE = 64L * 1024 * 1024
    private const val MAX_NAME_BYTES = 8192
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

    fun list(file: File, charset: Charset): List<Entry> {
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
            if (count < 0 || count > MAX_ENTRIES) throw invalid("too_many_entries")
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
                entries.add(Entry(name, name.endsWith("/"), size, comp, method, flags, localOff, crc))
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
        if (entry.size > maxBytes) throw IOException("zip_entry_too_big:${entry.name}")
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
                    else -> XZInputStream(raw) // 95 = XZ
                }
                return VerifyingInputStream(decoded, entry)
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
        maxTotalBytes: Long = MAX_TOTAL_SIZE
    ): VerifyResult {
        if (maxTotalBytes < 0) throw IOException("zip_budget_invalid")
        var entries = 0
        var total = 0L
        for (entry in list(file, charset)) {
            if (entry.isDirectory) {
                if (entry.size != 0L) throw invalid("directory_with_data")
                continue
            }
            if (entry.size > maxTotalBytes - total) {
                throw IOException("zip_entry_too_big:${entry.name}")
            }
            total += verify(file, entry, maxTotalBytes - total)
            entries++
        }
        return VerifyResult(entries, total)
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

        override fun read(): Int {
            if (finished) return -1
            val v = super.read()
            if (v < 0) return onEof()
            account(null, 0, 1, v)
            return v
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (finished) return -1
            val n = super.read(b, off, len)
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
