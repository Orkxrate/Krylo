package it.spaziolibero.app

import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import org.tukaani.xz.XZInputStream

/**
 * Lettore ZIP proprio: java.util.zip rifiuta in blocco gli archivi con
 * metodi diversi da Stored/Deflate (es. LSPosed usa XZ, metodo 95) con
 * "invalid CEN header (bad compression method: 95)".
 * Qui si legge la central directory a mano e si decomprime per metodo:
 * 0 = stored, 8 = deflate, 95 = XZ. Altri metodi/criptati: errore pulito.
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
        val localOffset: Long
    )

    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun u32(b: ByteArray, o: Int) = (b[o].toLong() and 0xFF) or
        ((b[o + 1].toLong() and 0xFF) shl 8) or ((b[o + 2].toLong() and 0xFF) shl 16) or
        ((b[o + 3].toLong() and 0xFF) shl 24)
    private fun u64(b: ByteArray, o: Int): Long {
        var v = 0L; for (i in 7 downTo 0) v = (v shl 8) or (b[o + i].toLong() and 0xFF); return v
    }

    fun list(file: File, charset: Charset): List<Entry> {
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            if (len < 22) throw IOException("not_a_zip")
            val tailSize = minOf(len, 22L + 65536L).toInt()
            val tail = ByteArray(tailSize)
            raf.seek(len - tailSize); raf.readFully(tail)
            var eocd = -1
            for (i in tailSize - 22 downTo 0) {
                if (u32(tail, i) == 0x06054b50L && i + 22 + u16(tail, i + 20) == tailSize) { eocd = i; break }
            }
            if (eocd < 0) throw IOException("not_a_zip")
            var count = u16(tail, eocd + 10).toLong()
            var cdSize = u32(tail, eocd + 12)
            var cdOffset = u32(tail, eocd + 16)
            if (count == 0xFFFFL || cdSize == 0xFFFFFFFFL || cdOffset == 0xFFFFFFFFL) {
                // ZIP64: locator subito prima dell'EOCD
                val loc = eocd - 20
                if (loc < 0 || u32(tail, loc) != 0x07064b50L) throw IOException("not_a_zip")
                val recOffset = u64(tail, loc + 8)
                val rec = ByteArray(56); raf.seek(recOffset); raf.readFully(rec)
                if (u32(rec, 0) != 0x06064b50L) throw IOException("not_a_zip")
                count = u64(rec, 32); cdSize = u64(rec, 40); cdOffset = u64(rec, 48)
            }
            if (count > 100000 || cdOffset < 0 || cdOffset + cdSize > len) throw IOException("not_a_zip")
            val cd = ByteArray(cdSize.toInt())
            raf.seek(cdOffset); raf.readFully(cd)
            val entries = mutableListOf<Entry>()
            var p = 0
            while (p + 46 <= cd.size && entries.size < count) {
                if (u32(cd, p) != 0x02014b50L) break
                val flags = u16(cd, p + 8)
                val method = u16(cd, p + 10)
                var comp = u32(cd, p + 20)
                var size = u32(cd, p + 24)
                val nameLen = u16(cd, p + 28)
                val extraLen = u16(cd, p + 30)
                val commentLen = u16(cd, p + 32)
                var localOff = u32(cd, p + 42)
                val nameBytes = cd.copyOfRange(p + 46, minOf(cd.size, p + 46 + nameLen))
                // nome UTF-8 se flag bit 11, altrimenti charset scelto
                val name = String(nameBytes, if (flags and 0x800 != 0) Charsets.UTF_8 else charset)
                // extra ZIP64 (0x0001): valori nell'ordine size, comp, offset
                var q = p + 46 + nameLen
                val extraEnd = minOf(cd.size, q + extraLen)
                while (q + 4 <= extraEnd) {
                    val id = u16(cd, q); val sz = u16(cd, q + 2)
                    if (id == 0x0001) {
                        var r = q + 4
                        if (size == 0xFFFFFFFFL && r + 8 <= extraEnd) { size = u64(cd, r); r += 8 }
                        if (comp == 0xFFFFFFFFL && r + 8 <= extraEnd) { comp = u64(cd, r); r += 8 }
                        if (localOff == 0xFFFFFFFFL && r + 8 <= extraEnd) { localOff = u64(cd, r) }
                    }
                    q += 4 + sz
                }
                entries.add(Entry(name, name.endsWith("/"), size, comp, method, flags, localOff))
                p += 46 + nameLen + extraLen + commentLen
            }
            if (entries.isEmpty() && count > 0) throw IOException("not_a_zip")
            return entries
        }
    }

    /** Stream decompresso della voce. Da chiudere dal chiamante. */
    fun open(file: File, entry: Entry): InputStream {
        if (entry.flags and 0x1 != 0) throw Unsupported(entry.method, encrypted = true)
        if (entry.method !in intArrayOf(0, 8, 95)) throw Unsupported(entry.method)
        val raf = RandomAccessFile(file, "r")
        try {
            val head = ByteArray(30)
            raf.seek(entry.localOffset); raf.readFully(head)
            if (u32(head, 0) != 0x04034b50L) throw IOException("not_a_zip")
            val dataStart = entry.localOffset + 30 + u16(head, 26) + u16(head, 28)
            val raw = BoundedInputStream(FileInputStream(file), dataStart, entry.compressedSize)
            return when (entry.method) {
                0 -> raw
                8 -> InflaterInputStream(raw, Inflater(true))
                else -> XZInputStream(raw) // 95 = XZ
            }
        } catch (e: Exception) {
            try { raf.close() } catch (_: Exception) { }
            throw e
        } finally {
            try { raf.close() } catch (_: Exception) { }
        }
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
            if (remaining <= 0) return -1
            val n = inner.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (n > 0) remaining -= n
            return n
        }
        override fun skip(n: Long): Long {
            val s = inner.skip(minOf(n, remaining)); remaining -= s; return s
        }
        override fun available() = minOf(inner.available().toLong(), remaining).toInt()
    }
}
