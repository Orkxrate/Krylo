package it.spaziolibero.app

import java.io.*
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.*
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.*
import kotlin.math.min

// Clone APK completo senza librerie esterne:
// - editor AXML (manifest binario) e resources.arsc: riscrive package,
//   authorities e permessi custom nelle string pool (lunghezza libera)
// - riferimenti hardcoded nei dex corretti in posto quando il nuovo
//   package ha la stessa lunghezza del vecchio (checksum dex rifatti)
// - zip riscritto con allineamento (zipalign) delle voci stored
// - firma APK Signature Scheme v2 con chiave RSA generata e conservata
//   nella cartella privata dell'app (certificato autofirmato)
// Limiti onesti: niente firma v1 (serve Android 7+), split APK, controlli
// firma/Play Integrity e riferimenti nel codice nativo possono far fallire
// installazione o avvio del clone.
object ApkCloner {

    data class Result(val file: File, val dexPatched: Int, val dexSkipped: Boolean)

    fun suggestPackage(old: String): String {
        // Stessa lunghezza: permette di correggere anche i dex.
        val last = old.last()
        val repl = when {
            last.isDigit() -> if (last == '9') '8' else last + 1
            last == 'z' -> 'y'
            else -> '1'
        }
        return old.dropLast(1) + repl
    }

    fun clone(src: File, dest: File, oldPkg: String, newPkg: String, keyDir: File): Result {
        require(oldPkg.isNotEmpty() && newPkg.isNotEmpty() && oldPkg != newPkg) { "package non valido" }
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        var dexPatched = 0
        var dexSkipped = false
        try {
            val records = mutableListOf<Record>()
            ZipFile(src).use { zip ->
                val entries = zip.entries().toList()
                    .filter { !it.isDirectory && !isSignatureEntry(it.name) }
                // Manifest per primo, resources.arsc subito dopo: ordine gradito ad Android.
                val ordered = entries.sortedBy {
                    when (it.name) { "AndroidManifest.xml" -> 0; "resources.arsc" -> 1; else -> 2 }
                }
                BufferedOutputStream(FileOutputStream(tmp)).use { out ->
                    var offset = 0L
                    for (e in ordered) {
                        var data = zip.getInputStream(e).use { it.readBytes() }
                        when {
                            e.name == "AndroidManifest.xml" ->
                                data = rewriteChunks(data, oldPkg, newPkg, isAxml = true)
                            e.name == "resources.arsc" ->
                                data = rewriteChunks(data, oldPkg, newPkg, isAxml = false)
                            e.name.matches(Regex("classes\\d*\\.dex")) -> {
                                if (newPkg.length == oldPkg.length) {
                                    val n = patchDex(data, oldPkg, newPkg)
                                    if (n > 0) dexPatched += n
                                } else dexSkipped = true
                            }
                        }
                        val stored = e.method == ZipEntry.STORED || e.name == "resources.arsc"
                        val crc = CRC32().apply { update(data) }.value
                        val nameBytes = e.name.toByteArray(Charsets.UTF_8)
                        val comp: ByteArray
                        val method: Int
                        if (stored) { comp = data; method = 0 } else {
                            comp = deflate(data); method = 8
                        }
                        val align = when {
                            method != 0 -> 1
                            e.name.startsWith("lib/") && e.name.endsWith(".so") -> 4096
                            else -> 4
                        }
                        var extra = ByteArray(0)
                        if (align > 1) {
                            val dataOff = offset + 30 + nameBytes.size
                            var pad = ((align - (dataOff % align)) % align).toInt()
                            if (pad in 1..3) pad += align
                            if (pad >= 4) {
                                extra = ByteArray(pad)
                                put16(extra, 0, 0xd935); put16(extra, 2, pad - 4)
                            }
                        }
                        val rec = Record(e.name, method, crc, comp.size.toLong(), data.size.toLong(), offset, extra)
                        records.add(rec)
                        val lh = ByteArray(30)
                        put32(lh, 0, 0x04034b50); put16(lh, 4, 20); put16(lh, 6, 0x800)
                        put16(lh, 8, method); put16(lh, 10, 0); put16(lh, 12, 0x21)
                        put32(lh, 14, crc.toInt()); put32(lh, 18, comp.size); put32(lh, 22, data.size)
                        put16(lh, 26, nameBytes.size); put16(lh, 28, extra.size)
                        out.write(lh); out.write(nameBytes); out.write(extra); out.write(comp)
                        offset += 30 + nameBytes.size + extra.size + comp.size
                    }
                    val cdOffset = offset
                    for (r in records) {
                        val nameBytes = r.name.toByteArray(Charsets.UTF_8)
                        val ch = ByteArray(46)
                        put32(ch, 0, 0x02014b50); put16(ch, 4, 20); put16(ch, 6, 20)
                        put16(ch, 8, 0x800); put16(ch, 10, r.method)
                        put16(ch, 12, 0); put16(ch, 14, 0x21)
                        put32(ch, 16, r.crc.toInt()); put32(ch, 20, r.compSize.toInt())
                        put32(ch, 24, r.size.toInt()); put16(ch, 28, nameBytes.size)
                        put16(ch, 30, r.extra.size); put32(ch, 42, r.offset.toInt())
                        out.write(ch); out.write(nameBytes); out.write(r.extra)
                        offset += 46 + nameBytes.size + r.extra.size
                    }
                    val cdSize = offset - cdOffset
                    val eocd = ByteArray(22)
                    put32(eocd, 0, 0x06054b50)
                    put16(eocd, 8, records.size); put16(eocd, 10, records.size)
                    put32(eocd, 12, cdSize.toInt()); put32(eocd, 16, cdOffset.toInt())
                    out.write(eocd)
                    out.flush()
                    // Firma v2: blocco inserito tra voci e central directory.
                    val (priv, pub, cert) = loadOrCreateKey(keyDir)
                    val digest = contentDigest(tmp, cdOffset, cdSize, eocd)
                    val block = signingBlock(digest, priv, pub, cert)
                    insertSigningBlock(tmp, dest, cdOffset, block)
                }
            }
            if (!dest.isFile || dest.length() == 0L) throw IOException("clone vuoto")
            return Result(dest, dexPatched, dexSkipped)
        } finally {
            tmp.delete()
        }
    }

    private data class Record(val name: String, val method: Int, val crc: Long,
        val compSize: Long, val size: Long, val offset: Long, val extra: ByteArray)

    private fun isSignatureEntry(name: String): Boolean {
        val u = name.uppercase(Locale.ROOT)
        return u.startsWith("META-INF/") && (u.endsWith(".SF") || u.endsWith(".RSA") ||
            u.endsWith(".DSA") || u.endsWith(".EC") || u.endsWith(".MF"))
    }

    private fun deflate(data: ByteArray): ByteArray {
        val d = Deflater(Deflater.BEST_COMPRESSION, true)
        d.setInput(data); d.finish()
        val buf = ByteArray(data.size + 1024)
        val out = ByteArrayOutputStream()
        while (!d.finished()) {
            val n = d.deflate(buf); if (n > 0) out.write(buf, 0, n)
        }
        d.end(); return out.toByteArray()
    }

    // ---------- sostituzione package nelle stringhe ----------
    // Esatta, oppure old + "." + segmento minuscolo (authorities, permessi).
    // Mai old + "." + Maiuscola: sono nomi di classi, devono restare.
    private fun replacePkg(s: String, old: String, new: String): String {
        if (s == old) return new
        var idx = s.indexOf(old)
        if (idx < 0) return s
        val sb = StringBuilder()
        var pos = 0
        while (idx >= 0) {
            val after = idx + old.length
            val beforeOk = idx == 0 || !(s[idx - 1].isLetterOrDigit() || s[idx - 1] == '_' || s[idx - 1] == '.')
            val afterOk = after == s.length ||
                (s[after] == '.' && after + 1 < s.length && (s[after + 1].isLowerCase() || s[after + 1].isDigit())) ||
                !(s[after].isLetterOrDigit() || s[after] == '_' || s[after] == '.')
            if (beforeOk && afterOk) {
                sb.append(s, pos, idx).append(new); pos = after
            }
            idx = s.indexOf(old, after)
        }
        sb.append(s, pos, s.length)
        return sb.toString()
    }

    // ---------- chunk binari (AXML / ARSC) ----------
    private fun rewriteChunks(data: ByteArray, old: String, new: String, isAxml: Boolean): ByteArray {
        return try { rewriteChunk(data, 0, data.size, old, new, isAxml, top = true) }
        catch (e: Exception) { data } // formato inatteso: lascia com'e', l'installazione dira' la verita'
    }

    private fun rewriteChunk(d: ByteArray, off: Int, len: Int, old: String, new: String,
                             isAxml: Boolean, top: Boolean = false): ByteArray {
        if (len < 8) return d.copyOfRange(off, off + len)
        val type = u16(d, off); val headerSize = u16(d, off + 2); val size = u32(d, off + 4)
        if (size < 8 || size > len) return d.copyOfRange(off, off + len)
        if (type == 0x0001) return rewriteStringPool(d, off, size, old, new)
        val container = top || type == 0x0002 || type == 0x0200 // file AXML, ResTable, package
        if (!container || headerSize < 8 || headerSize > size) return d.copyOfRange(off, off + size)
        val header = d.copyOfRange(off, off + headerSize)
        if (type == 0x0200 && headerSize >= 12 + 256) {
            // Nome package nel header ResTable_package: 128 char UTF-16 a offset 12.
            val name = StringBuilder()
            for (i in 0 until 128) {
                val c = u16(header, 12 + i * 2); if (c == 0) break; name.append(c.toChar())
            }
            if (name.toString() == old) {
                for (i in 0 until 128) put16(header, 12 + i * 2, 0)
                for (i in new.indices) if (i < 127) put16(header, 12 + i * 2, new[i].code)
            }
        }
        val out = ByteArrayOutputStream()
        out.write(header)
        var pos = off + headerSize
        val end = off + size
        while (pos + 8 <= end) {
            val csize = u32(d, pos + 4)
            if (csize < 8 || pos + csize > end) { out.write(d, pos, end - pos); pos = end; break }
            val child = rewriteChunk(d, pos, csize, old, new, isAxml)
            out.write(child)
            val pad = (4 - (child.size % 4)) % 4
            repeat(pad) { out.write(0) }
            pos += csize
        }
        if (pos < end) out.write(d, pos, end - pos)
        val bytes = out.toByteArray()
        put32(bytes, 4, bytes.size)
        return bytes
    }

    private fun rewriteStringPool(d: ByteArray, off: Int, size: Int, old: String, new: String): ByteArray {
        val headerSize = u16(d, off + 2)
        val stringCount = u32(d, off + 8); val styleCount = u32(d, off + 12)
        val flags = u32(d, off + 16); val stringsStart = u32(d, off + 20); val stylesStart = u32(d, off + 24)
        val utf8 = flags and 0x100 != 0
        val strings = ArrayList<String>(stringCount)
        var changed = false
        for (i in 0 until stringCount) {
            val so = off + stringsStart + u32(d, off + headerSize + i * 4)
            val s = if (utf8) readUtf8(d, so) else readUtf16(d, so)
            val r = replacePkg(s, old, new)
            if (r != s) changed = true
            strings.add(r)
        }
        if (!changed) return d.copyOfRange(off, off + size)
        val dataOut = ByteArrayOutputStream()
        val offsets = IntArray(stringCount)
        for (i in strings.indices) {
            offsets[i] = dataOut.size()
            dataOut.write(if (utf8) encodeUtf8(strings[i]) else encodeUtf16(strings[i]))
        }
        while (dataOut.size() % 4 != 0) dataOut.write(0)
        val styleBytes = if (styleCount > 0 && stylesStart in 1 until size)
            d.copyOfRange(off + stylesStart, off + size) else ByteArray(0)
        val newStringsStart = headerSize + (stringCount + styleCount) * 4
        val newStylesStart = if (styleBytes.isEmpty()) 0 else newStringsStart + dataOut.size()
        val total = newStringsStart + dataOut.size() + styleBytes.size
        val out = ByteArrayOutputStream()
        val header = d.copyOfRange(off, off + headerSize)
        put32(header, 4, total); put32(header, 20, newStringsStart); put32(header, 24, newStylesStart)
        out.write(header)
        val ob = ByteArray(4)
        for (o in offsets) { put32(ob, 0, o); out.write(ob) }
        for (i in 0 until styleCount) {
            put32(ob, 0, u32(d, off + headerSize + (stringCount + i) * 4)); out.write(ob)
        }
        out.write(dataOut.toByteArray()); out.write(styleBytes)
        return out.toByteArray()
    }

    private fun readUtf16(d: ByteArray, off: Int): String {
        var p = off; var len = u16(d, p); p += 2
        if (len and 0x8000 != 0) { len = ((len and 0x7fff) shl 16) or u16(d, p); p += 2 }
        val sb = StringBuilder()
        for (i in 0 until len) { sb.append(u16(d, p).toChar()); p += 2 }
        return sb.toString()
    }
    private fun encodeUtf16(s: String): ByteArray {
        val out = ByteArrayOutputStream(); val b = ByteArray(2)
        if (s.length >= 0x8000) {
            put16(b, 0, 0x8000 or (s.length shr 16)); out.write(b)
            put16(b, 0, s.length and 0xffff); out.write(b)
        } else { put16(b, 0, s.length); out.write(b) }
        for (c in s) { put16(b, 0, c.code); out.write(b) }
        out.write(0); out.write(0); return out.toByteArray()
    }
    private fun readUtf8(d: ByteArray, off: Int): String {
        var p = off
        fun len8(): Int { var v = d[p++].toInt() and 0xff
            if (v and 0x80 != 0) v = ((v and 0x7f) shl 8) or (d[p++].toInt() and 0xff); return v }
        len8(); val blen = len8()
        return String(d, p, blen, Charsets.UTF_8)
    }
    private fun encodeUtf8(s: String): ByteArray {
        val bytes = s.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        fun len8(v: Int) { if (v >= 0x80) out.write(0x80 or (v shr 8)); out.write(v and 0xff) }
        len8(s.length); len8(bytes.size); out.write(bytes); out.write(0)
        return out.toByteArray()
    }

    // ---------- dex: sostituzione in posto, stessa lunghezza ----------
    private fun patchDex(data: ByteArray, old: String, new: String): Int {
        if (data.size < 112 || !String(data, 0, 3, Charsets.US_ASCII).startsWith("dex")) return 0
        val oldB = old.toByteArray(Charsets.UTF_8); val newB = new.toByteArray(Charsets.UTF_8)
        var count = 0; var i = 0
        while (i + oldB.size <= data.size) {
            if (oldB.indices.all { data[i + it] == oldB[it] }) {
                val after = i + oldB.size
                val afterOk = after >= data.size || data[after] == 0.toByte() ||
                    (data[after] == '.'.code.toByte() && after + 1 < data.size &&
                        (data[after + 1].toInt().toChar().isLowerCase() || data[after + 1].toInt().toChar().isDigit())) ||
                    !(data[after].toInt().toChar().isLetterOrDigit() || data[after] == '_'.code.toByte() || data[after] == '.'.code.toByte())
                val beforeOk = i == 0 || !(data[i - 1].toInt().toChar().isLetterOrDigit() ||
                    data[i - 1] == '_'.code.toByte() || data[i - 1] == '.'.code.toByte() || data[i - 1] == '/'.code.toByte())
                if (beforeOk && afterOk) {
                    newB.copyInto(data, i); count++; i = after; continue
                }
            }
            i++
        }
        if (count > 0) {
            val sha = MessageDigest.getInstance("SHA-1").digest(data.copyOfRange(32, data.size))
            sha.copyInto(data, 12)
            val adler = Adler32(); adler.update(data, 12, data.size - 12)
            put32(data, 8, adler.value.toInt())
        }
        return count
    }

    // ---------- firma v2 ----------
    private fun contentDigest(file: File, cdOffset: Long, cdSize: Long, eocdOrig: ByteArray): ByteArray {
        val chunkDigests = mutableListOf<ByteArray>()
        RandomAccessFile(file, "r").use { raf ->
            fun digestRange(start: Long, len: Long) {
                var pos = start; var remain = len
                val buf = ByteArray(1024 * 1024)
                while (remain > 0) {
                    val n = min(remain, buf.size.toLong()).toInt()
                    raf.seek(pos); raf.readFully(buf, 0, n)
                    val md = MessageDigest.getInstance("SHA-256")
                    md.update(0xa5.toByte()); md.update(le32(n)); md.update(buf, 0, n)
                    chunkDigests.add(md.digest()); pos += n; remain -= n
                }
            }
            digestRange(0, cdOffset)
            digestRange(cdOffset, cdSize)
            // EOCD con offset CD puntato all'inizio del blocco di firma.
            val eocd = eocdOrig.copyOf(); put32(eocd, 16, cdOffset.toInt())
            val md = MessageDigest.getInstance("SHA-256")
            md.update(0xa5.toByte()); md.update(le32(eocd.size)); md.update(eocd)
            chunkDigests.add(md.digest())
        }
        val md = MessageDigest.getInstance("SHA-256")
        md.update(0x5a.toByte()); md.update(le32(chunkDigests.size))
        chunkDigests.forEach { md.update(it) }
        return md.digest()
    }

    private fun signingBlock(digest: ByteArray, priv: PrivateKey, pub: PublicKey, cert: ByteArray): ByteArray {
        val alg = 0x0103 // RSASSA-PKCS1-v1_5 con SHA-256
        val digests = lp(lp(le32(alg) + lp(digest)))
        val certs = lp(lp(cert))
        val signedData = digests + certs + lp(ByteArray(0))
        val sig = Signature.getInstance("SHA256withRSA").apply {
            initSign(priv); update(signedData)
        }.sign()
        val signatures = lp(lp(le32(alg) + lp(sig)))
        val signer = lp(signedData) + signatures + lp(pub.encoded)
        val signers = lp(lp(signer)) // sequenza lp di firmatari lp
        val pair = le64((signers.size + 4).toLong()) + le32(0x7109871a) + signers
        val total = 8 + pair.size + 8 + 16
        return le64((total - 8).toLong()) + pair + le64((total - 8).toLong()) +
            "APK Sig Block 42".toByteArray(Charsets.US_ASCII)
    }

    private fun insertSigningBlock(tmp: File, dest: File, cdOffset: Long, block: ByteArray) {
        RandomAccessFile(tmp, "r").use { raf ->
            BufferedOutputStream(FileOutputStream(dest)).use { out ->
                val buf = ByteArray(64 * 1024)
                fun copyRange(start: Long, len: Long) {
                    var pos = start; var remain = len
                    raf.seek(pos)
                    while (remain > 0) {
                        val n = min(remain, buf.size.toLong()).toInt()
                        raf.readFully(buf, 0, n); out.write(buf, 0, n); remain -= n
                    }
                }
                copyRange(0, cdOffset)
                out.write(block)
                val rest = raf.length() - cdOffset // CD + EOCD
                copyRange(cdOffset, rest - 22)
                val eocd = ByteArray(22); raf.seek(raf.length() - 22); raf.readFully(eocd)
                put32(eocd, 16, (cdOffset + block.size).toInt())
                out.write(eocd)
            }
        }
    }

    // ---------- chiave e certificato autofirmato ----------
    private fun loadOrCreateKey(dir: File): Triple<PrivateKey, PublicKey, ByteArray> {
        dir.mkdirs()
        val kf = File(dir, "clone-key.pk8"); val pf = File(dir, "clone-pub.der"); val cf = File(dir, "clone-cert.der")
        if (kf.isFile && pf.isFile && cf.isFile) {
            val priv = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(kf.readBytes()))
            val pub = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(pf.readBytes()))
            return Triple(priv, pub, cf.readBytes())
        }
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
        val cert = selfSignedCert(kp)
        kf.writeBytes(kp.private.encoded); pf.writeBytes(kp.public.encoded); cf.writeBytes(cert)
        return Triple(kp.private, kp.public, cert)
    }

    private fun selfSignedCert(kp: KeyPair): ByteArray {
        val algId = derSeq(derOid(byteArrayOf(0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x0b)) + derNull())
        val name = derSeq(derSet(derSeq(derOid(byteArrayOf(0x55, 0x04, 0x03)) +
            der(0x0c, "Krylo Manager Clone".toByteArray(Charsets.UTF_8)))))
        val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val now = Date(); val later = Date(now.time + 20L * 365 * 24 * 3600 * 1000)
        val validity = derSeq(der(0x17, fmt.format(now).toByteArray(Charsets.US_ASCII)) +
            der(0x17, fmt.format(later).toByteArray(Charsets.US_ASCII)))
        val serial = derInt(BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE))
        val tbs = derSeq(
            der(0xa0, derInt(BigInteger.valueOf(2))) + serial + algId + name + validity + name + kp.public.encoded)
        val sig = Signature.getInstance("SHA256withRSA").apply { initSign(kp.private); update(tbs) }.sign()
        return derSeq(tbs + algId + der(0x03, byteArrayOf(0) + sig))
    }

    // DER minimo
    private fun der(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(); out.write(tag)
        when {
            content.size < 128 -> out.write(content.size)
            content.size < 256 -> { out.write(0x81); out.write(content.size) }
            else -> { out.write(0x82); out.write(content.size shr 8); out.write(content.size and 0xff) }
        }
        out.write(content); return out.toByteArray()
    }
    private fun derSeq(c: ByteArray) = der(0x30, c)
    private fun derSet(c: ByteArray) = der(0x31, c)
    private fun derOid(c: ByteArray) = der(0x06, c)
    private fun derNull() = byteArrayOf(0x05, 0x00)
    private fun derInt(v: BigInteger): ByteArray {
        var b = v.toByteArray(); if (b[0].toInt() and 0x80 != 0) b = byteArrayOf(0) + b
        return der(0x02, b)
    }

    // ---------- helper binari ----------
    private fun u16(d: ByteArray, o: Int) = (d[o].toInt() and 0xff) or ((d[o + 1].toInt() and 0xff) shl 8)
    private fun u32(d: ByteArray, o: Int) = (d[o].toInt() and 0xff) or ((d[o + 1].toInt() and 0xff) shl 8) or
        ((d[o + 2].toInt() and 0xff) shl 16) or ((d[o + 3].toInt() and 0xff) shl 24)
    private fun put16(d: ByteArray, o: Int, v: Int) { d[o] = v.toByte(); d[o + 1] = (v shr 8).toByte() }
    private fun put32(d: ByteArray, o: Int, v: Int) {
        d[o] = v.toByte(); d[o + 1] = (v shr 8).toByte(); d[o + 2] = (v shr 16).toByte(); d[o + 3] = (v shr 24).toByte()
    }
    private fun le32(v: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
    private fun le64(v: Long) = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()
    private fun lp(b: ByteArray) = le32(b.size) + b
}
