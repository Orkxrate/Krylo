package it.spaziolibero.app

import java.io.*
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.*
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.*
import kotlin.math.max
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
//
// Robustezza (audit P1):
// - voci non modificate in streaming (stored diretto, deflate via spool
//   su file temporaneo): mai una voce intera in RAM tranne manifest e
//   resources.arsc, che vanno parsati e hanno un tetto esplicito;
// - tetti su numero voci, dimensione singola/totale e limiti ZIP32;
// - nessun fallback silenzioso: manifest/resources non riscrivibili,
//   package non trovato, dex corrotto o con riferimenti al vecchio
//   package ma lunghezza diversa = errore esplicito, nessun clone;
// - scrittura su temporanei univoci nella cartella di destinazione,
//   verifica finale del file firmato (voci, CRC, hash delle voci
//   modificate, allineamento, blocco firma v2: digest dei contenuti,
//   firma RSA, certificato e chiave pubblica) e solo dopo rename
//   atomico senza sovrascrittura su dest;
// - chiave clone: lock in-process + lock su file, validazione completa
//   (coppia RSA coerente, certificato autofirmato valido e coerente),
//   creazione via temporanei+rename con marker di completamento. Il
//   formato su disco resta quello storico (clone-key.pk8,
//   clone-pub.der, clone-cert.der); il marker e' un file in piu' che
//   le versioni vecchie ignorano.
object ApkCloner {

    data class Result(val file: File, val dexPatched: Int, val dexSkipped: Boolean)

    private const val MAX_ENTRIES = 65_535 // conteggio EOCD a 16 bit, niente ZIP64 in scrittura
    private const val MAX_MANIFEST_BYTES = 32L * 1024 * 1024
    private const val MAX_RESOURCES_BYTES = 128L * 1024 * 1024
    private const val MAX_MODIFIED_OUTPUT = 160L * 1024 * 1024
    private const val MAX_ZIP32 = 0xFFFFF000L // sotto la sentinella 0xFFFFFFFF
    private const val MAX_SIGNING_BLOCK = 1024L * 1024
    private const val MAX_KEY_FILE_BYTES = 16_384L
    private val PACKAGE_RE = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
    private val DEX_RE = Regex("classes\\d*\\.dex")
    private val keyLock = Any()

    fun suggestPackage(old: String): String {
        if (old.isEmpty()) return "app.clone"
        // Stessa lunghezza: permette di correggere anche i dex.
        val last = old.last()
        val repl = when {
            last.isDigit() -> if (last == '9') '8' else last + 1
            last == 'z' -> 'y'
            last == 'Z' -> 'Y'
            else -> '1'
        }
        return old.dropLast(1) + repl
    }

    fun clone(src: File, dest: File, oldPkg: String, newPkg: String, keyDir: File): Result {
        require(oldPkg.matches(PACKAGE_RE) && newPkg.matches(PACKAGE_RE) && oldPkg != newPkg) {
            "package non valido"
        }
        // Il nome package in resources.arsc sta in 128 char UTF-16: oltre
        // verrebbe troncato in silenzio, quindi errore esplicito.
        require(oldPkg.length <= 127 && newPkg.length <= 127) { "package troppo lungo" }
        if (!src.isFile) throw IOException("clone_source_missing")
        if (src.length() <= 0 || src.length() > MAX_ZIP32) throw IOException("clone_source_too_big")
        val destDir = dest.absoluteFile.parentFile ?: throw IOException("clone_dest_invalid")
        if (!destDir.isDirectory) throw IOException("clone_dest_dir_missing")
        if (dest.exists()) throw IOException("clone_dest_exists")
        if (src.canonicalFile == dest.canonicalFile) throw IOException("clone_dest_is_source")

        val temps = mutableListOf<File>()
        fun tempFile(prefix: String): File =
            File.createTempFile(prefix, ".tmp", destDir).also { temps.add(it) }

        try {
            val unsigned = tempFile(".krylo-clone-unsigned-")
            val signed = tempFile(".krylo-clone-signed-")
            val state = CloneState()
            var records: List<Record> = emptyList()
            var cdOffset = 0L
            var cdSize = 0L
            var eocd = ByteArray(0)
            lateinit var priv: PrivateKey
            lateinit var pub: PublicKey
            lateinit var cert: ByteArray

            ZipFile(src).use { zip ->
                val all = zip.entries().toList()
                if (all.size > MAX_ENTRIES) throw IOException("clone_too_many_entries")
                val entries = all.filter { !it.isDirectory && !isSignatureEntry(it.name) }
                if (entries.isEmpty()) throw IOException("clone_no_entries")
                val names = HashSet<String>()
                var totalSize = 0L
                for (e in entries) {
                    if (!names.add(e.name)) throw IOException("clone_duplicate_entry:${e.name}")
                    validateEntry(e)
                    totalSize += e.size
                    if (totalSize > MAX_ZIP32) throw IOException("clone_total_too_big")
                }
                if (entries.none { it.name == "AndroidManifest.xml" }) {
                    throw IOException("clone_manifest_missing")
                }
                val dexEntries = entries.filter { it.name.matches(DEX_RE) }
                state.dexSkipped = newPkg.length != oldPkg.length && dexEntries.isNotEmpty()
                if (newPkg.length != oldPkg.length) {
                    // Senza stessa lunghezza i riferimenti nel dex non sono
                    // correggibili in posto: se esistono, meglio nessun
                    // clone che un clone rotto in silenzio.
                    for (dex in dexEntries) {
                        val refs = zip.getInputStream(dex).use { input ->
                            processDex(input, null, oldPkg, newPkg, dex.size)
                        }
                        if (refs > 0) throw IOException("clone_dex_package_length:${dex.name}")
                    }
                }

                val key = loadOrCreateKey(keyDir)
                priv = key.first; pub = key.second; cert = key.third

                // Manifest per primo, resources.arsc subito dopo: ordine gradito ad Android.
                val ordered = entries.sortedBy {
                    when (it.name) { "AndroidManifest.xml" -> 0; "resources.arsc" -> 1; else -> 2 }
                }
                val written = mutableListOf<Record>()
                FileOutputStream(unsigned).use { fos ->
                    val out = BufferedOutputStream(fos)
                    var offset = 0L
                    for (e in ordered) {
                        val prepared = prepareEntry(zip, e, oldPkg, newPkg, destDir, temps, state)
                        try {
                            offset = writePrepared(out, prepared, offset, written)
                        } finally {
                            prepared.cleanup?.delete()
                        }
                    }
                    cdOffset = offset
                    for (r in written) {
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
                        if (offset > MAX_ZIP32) throw IOException("clone_total_too_big")
                    }
                    cdSize = offset - cdOffset
                    eocd = ByteArray(22)
                    put32(eocd, 0, 0x06054b50)
                    put16(eocd, 8, written.size); put16(eocd, 10, written.size)
                    put32(eocd, 12, cdSize.toInt()); put32(eocd, 16, cdOffset.toInt())
                    out.write(eocd)
                    out.flush()
                    fos.channel.force(true)
                }
                records = written
            }

            // Firma v2: blocco inserito tra voci e central directory,
            // scritto sul temporaneo firmato, mai direttamente su dest.
            val digest = contentDigest(unsigned, cdOffset, cdOffset, cdSize, cdOffset)
            val block = signingBlock(digest, priv, pub, cert)
            insertSigningBlock(unsigned, signed, cdOffset, block)

            verifySigned(signed, records, state.modifiedHashes, pub, cert)

            if (dest.exists()) throw IOException("clone_dest_exists")
            moveNoReplace(signed, dest)
            syncDir(destDir)
            return Result(dest, state.dexPatched, state.dexSkipped)
        } finally {
            for (t in temps) try { t.delete() } catch (_: Exception) { }
        }
    }

    private class CloneState {
        var dexPatched = 0
        var dexSkipped = false
        val modifiedHashes = mutableMapOf<String, ByteArray>()
    }

    private data class Record(
        val name: String, val method: Int, val crc: Long,
        val compSize: Long, val size: Long, val offset: Long,
        val extra: ByteArray, val align: Int
    )

    private class Prepared(
        val name: String,
        val method: Int,
        val crc: Long,
        val size: Long,
        val compSize: Long,
        val align: Int,
        /** true se i byte copiati sono quelli decompressi (stored da sorgente). */
        val verifyPlainCrc: Boolean,
        val cleanup: File?,
        val openCompressed: () -> InputStream
    )

    private fun validateEntry(e: ZipEntry) {
        if (e.name.isEmpty() || e.name.indexOf('\u0000') >= 0) {
            throw IOException("clone_entry_name_invalid")
        }
        if (e.name.toByteArray(Charsets.UTF_8).size > 0xFFFF) {
            throw IOException("clone_entry_name_too_long:${e.name}")
        }
        if (e.method != ZipEntry.STORED && e.method != ZipEntry.DEFLATED) {
            throw IOException("clone_entry_method_unsupported:${e.name}:${e.method}")
        }
        if (e.size < 0 || e.compressedSize < 0 || e.crc < 0) {
            throw IOException("clone_entry_size_unknown:${e.name}")
        }
        if (e.size > MAX_ZIP32 || e.compressedSize > MAX_ZIP32) {
            throw IOException("clone_entry_too_big:${e.name}")
        }
        if (e.method == ZipEntry.STORED && e.size != e.compressedSize) {
            throw IOException("clone_entry_stored_mismatch:${e.name}")
        }
    }

    private fun alignFor(name: String, method: Int): Int = when {
        method != ZipEntry.STORED -> 1
        name.startsWith("lib/") && name.endsWith(".so") -> 4096
        else -> 4
    }

    private fun prepareEntry(
        zip: ZipFile, e: ZipEntry, oldPkg: String, newPkg: String,
        destDir: File, temps: MutableList<File>, state: CloneState
    ): Prepared {
        fun spool(): File = File.createTempFile(".krylo-clone-spool-", ".tmp", destDir)
            .also { temps.add(it) }

        fun deflated(input: InputStream, expectedSize: Long, expectedCrc: Long): Prepared {
            val file = spool()
            val stats = input.use { deflateToSpool(it, file, expectedSize, expectedCrc) }
            return Prepared(e.name, ZipEntry.DEFLATED, stats.crc, stats.size, stats.compSize,
                align = 1, verifyPlainCrc = false, cleanup = file) { FileInputStream(file) }
        }

        fun storedBytes(data: ByteArray): Prepared {
            val crc = CRC32().apply { update(data) }.value
            return Prepared(e.name, ZipEntry.STORED, crc, data.size.toLong(), data.size.toLong(),
                alignFor(e.name, ZipEntry.STORED), verifyPlainCrc = false, cleanup = null
            ) { ByteArrayInputStream(data) }
        }

        fun unmodified(): Prepared =
            if (e.method == ZipEntry.STORED) {
                // Streaming diretto: CRC/dimensione noti dalla CD sorgente,
                // riverificati mentre si copia.
                Prepared(e.name, ZipEntry.STORED, e.crc, e.size, e.compressedSize,
                    alignFor(e.name, ZipEntry.STORED), verifyPlainCrc = true, cleanup = null
                ) { zip.getInputStream(e) }
            } else {
                deflated(zip.getInputStream(e), e.size, e.crc)
            }

        return when {
            e.name == "AndroidManifest.xml" -> {
                val data = readEntryCapped(zip, e, MAX_MANIFEST_BYTES, "manifest")
                val rewritten = rewriteChunks(data, oldPkg, newPkg, isAxml = true, label = "manifest")
                if (!rewritten.exactPackageChanged) {
                    throw IOException("clone_manifest_package_not_found")
                }
                state.modifiedHashes[e.name] = sha256(rewritten.bytes)
                if (e.method == ZipEntry.STORED) storedBytes(rewritten.bytes)
                else deflated(ByteArrayInputStream(rewritten.bytes),
                    rewritten.bytes.size.toLong(), expectedCrc = -1)
            }
            e.name == "resources.arsc" -> {
                val data = readEntryCapped(zip, e, MAX_RESOURCES_BYTES, "resources")
                val rewritten = rewriteChunks(data, oldPkg, newPkg, isAxml = false, label = "resources")
                if (!rewritten.packageHeaderChanged) {
                    throw IOException("clone_resources_package_not_found")
                }
                state.modifiedHashes[e.name] = sha256(rewritten.bytes)
                storedBytes(rewritten.bytes) // resources.arsc va sempre stored/allineato
            }
            e.name.matches(DEX_RE) && newPkg.length == oldPkg.length -> {
                val patched = spool()
                val count = zip.getInputStream(e).use { input ->
                    FileOutputStream(patched).use { out ->
                        processDex(input, out, oldPkg, newPkg, e.size)
                    }
                }
                state.dexPatched += count
                val (crc, hash) = fixDexChecksums(patched, e.size)
                state.modifiedHashes[e.name] = hash
                if (e.method == ZipEntry.STORED) {
                    Prepared(e.name, ZipEntry.STORED, crc, e.size, e.size,
                        alignFor(e.name, ZipEntry.STORED), verifyPlainCrc = false,
                        cleanup = patched) { FileInputStream(patched) }
                } else {
                    try {
                        deflated(FileInputStream(patched), e.size, crc)
                    } finally {
                        patched.delete()
                    }
                }
            }
            else -> unmodified()
        }
    }

    private fun writePrepared(
        out: OutputStream, p: Prepared, offset: Long, records: MutableList<Record>
    ): Long {
        val nameBytes = p.name.toByteArray(Charsets.UTF_8)
        var extra = ByteArray(0)
        if (p.align > 1) {
            val dataOff = offset + 30 + nameBytes.size
            var pad = ((p.align - (dataOff % p.align)) % p.align).toInt()
            if (pad in 1..3) pad += p.align
            if (pad >= 4) {
                extra = ByteArray(pad)
                put16(extra, 0, 0xd935); put16(extra, 2, pad - 4)
            }
        }
        val end = offset + 30 + nameBytes.size + extra.size + p.compSize
        if (offset > MAX_ZIP32 || end > MAX_ZIP32 || p.size > MAX_ZIP32 || p.compSize > MAX_ZIP32) {
            throw IOException("clone_total_too_big")
        }
        records.add(Record(p.name, p.method, p.crc, p.compSize, p.size, offset, extra, p.align))
        val lh = ByteArray(30)
        put32(lh, 0, 0x04034b50); put16(lh, 4, 20); put16(lh, 6, 0x800)
        put16(lh, 8, p.method); put16(lh, 10, 0); put16(lh, 12, 0x21)
        put32(lh, 14, p.crc.toInt()); put32(lh, 18, p.compSize.toInt()); put32(lh, 22, p.size.toInt())
        put16(lh, 26, nameBytes.size); put16(lh, 28, extra.size)
        out.write(lh); out.write(nameBytes); out.write(extra)
        var copied = 0L
        val crc = CRC32()
        p.openCompressed().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n == 0) continue
                copied += n
                if (copied > p.compSize) throw IOException("clone_entry_grew:${p.name}")
                if (p.verifyPlainCrc) crc.update(buf, 0, n)
                out.write(buf, 0, n)
            }
        }
        if (copied != p.compSize) throw IOException("clone_entry_truncated:${p.name}")
        if (p.verifyPlainCrc && (copied != p.size || crc.value != p.crc)) {
            throw IOException("clone_entry_crc_mismatch:${p.name}")
        }
        return end
    }

    private fun readEntryCapped(zip: ZipFile, e: ZipEntry, cap: Long, label: String): ByteArray {
        if (e.size > cap) throw IOException("clone_${label}_too_big")
        val data = ByteArray(e.size.toInt())
        zip.getInputStream(e).use { input ->
            var pos = 0
            while (pos < data.size) {
                val n = input.read(data, pos, data.size - pos)
                if (n < 0) throw IOException("clone_${label}_truncated")
                pos += n
            }
            if (input.read() >= 0) throw IOException("clone_${label}_grew")
        }
        if (CRC32().apply { update(data) }.value != e.crc) {
            throw IOException("clone_${label}_crc_mismatch")
        }
        return data
    }

    private data class StreamStats(val crc: Long, val size: Long, val compSize: Long)

    /** Decompresso -> spool deflate, in streaming, con verifica dimensione/CRC sorgente. */
    private fun deflateToSpool(
        input: InputStream, spool: File, expectedSize: Long, expectedCrc: Long
    ): StreamStats {
        val crc = CRC32()
        var size = 0L
        var compSize = 0L
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        try {
            FileOutputStream(spool).use { fos ->
                val out = BufferedOutputStream(fos)
                val inBuf = ByteArray(64 * 1024)
                val outBuf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(inBuf)
                    if (n < 0) break
                    if (n == 0) continue
                    size += n
                    if (size > expectedSize) throw IOException("clone_entry_grew")
                    crc.update(inBuf, 0, n)
                    deflater.setInput(inBuf, 0, n)
                    while (!deflater.needsInput()) {
                        val m = deflater.deflate(outBuf)
                        if (m > 0) { out.write(outBuf, 0, m); compSize += m }
                    }
                }
                deflater.finish()
                while (!deflater.finished()) {
                    val m = deflater.deflate(outBuf)
                    if (m > 0) { out.write(outBuf, 0, m); compSize += m }
                }
                out.flush()
                fos.channel.force(true)
            }
        } finally {
            deflater.end()
        }
        if (size != expectedSize) throw IOException("clone_entry_truncated")
        if (expectedCrc >= 0 && crc.value != expectedCrc) {
            throw IOException("clone_entry_crc_mismatch")
        }
        return StreamStats(crc.value, size, compSize)
    }

    private fun isSignatureEntry(name: String): Boolean {
        val u = name.uppercase(Locale.ROOT)
        return u.startsWith("META-INF/") && (u.endsWith(".SF") || u.endsWith(".RSA") ||
            u.endsWith(".DSA") || u.endsWith(".EC") || u.endsWith(".MF"))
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

    // ---------- chunk binari (AXML / ARSC), validazione stretta ----------
    private data class RewriteResult(
        val bytes: ByteArray,
        val changed: Boolean,
        /** La stringa package esatta era in una string pool ed e' stata riscritta. */
        val exactPackageChanged: Boolean = false,
        /** Il nome package nel header ResTable_package e' stato riscritto. */
        val packageHeaderChanged: Boolean = false
    )

    private fun rewriteChunks(
        data: ByteArray, old: String, new: String, isAxml: Boolean, label: String
    ): RewriteResult {
        try {
            if (data.size < 8) throw IOException("too_small")
            val type = u16(data, 0)
            val expected = if (isAxml) 0x0003 else 0x0002
            if (type != expected) throw IOException("bad_type")
            val size = u32(data, 4)
            if (size < 8 || size > data.size) throw IOException("bad_size")
            // Eventuale padding finale solo di zeri, preservato.
            for (i in size until data.size) if (data[i] != 0.toByte()) throw IOException("trailing_data")
            val result = rewriteChunk(data, 0, size, old, new, depth = 0)
            if (result.bytes.size > MAX_MODIFIED_OUTPUT) throw IOException("output_too_big")
            val bytes = if (data.size > size) result.bytes + data.copyOfRange(size, data.size)
                else result.bytes
            return RewriteResult(bytes, result.changed, result.exactPackageChanged,
                result.packageHeaderChanged)
        } catch (e: IOException) {
            throw IOException("clone_${label}_invalid:${e.message}", e)
        } catch (e: Exception) {
            throw IOException("clone_${label}_invalid:${e.javaClass.simpleName}", e)
        }
    }

    private fun rewriteChunk(
        d: ByteArray, off: Int, len: Int, old: String, new: String, depth: Int
    ): RewriteResult {
        if (depth > 32) throw IOException("chunk_nesting")
        if (len < 8 || off < 0 || off > d.size - len) throw IOException("chunk_bounds")
        val type = u16(d, off); val headerSize = u16(d, off + 2); val size = u32(d, off + 4)
        if (size != len) throw IOException("chunk_size_mismatch")
        if (headerSize < 8 || headerSize > size) throw IOException("chunk_header_size")
        if (type == 0x0001) return rewriteStringPool(d, off, size, old, new)
        val container = depth == 0 || type == 0x0002 || type == 0x0200 // file, ResTable, package
        if (!container) return RewriteResult(d.copyOfRange(off, off + size), changed = false)
        val header = d.copyOfRange(off, off + headerSize)
        var changed = false
        var exactPackageChanged = false
        var packageHeaderChanged = false
        if (type == 0x0200) {
            // Nome package nel header ResTable_package: 128 char UTF-16 a offset 12.
            if (headerSize < 12 + 256) throw IOException("package_header_size")
            val name = StringBuilder()
            for (i in 0 until 128) {
                val c = u16(header, 12 + i * 2); if (c == 0) break; name.append(c.toChar())
            }
            if (name.toString() == old) {
                for (i in 0 until 128) put16(header, 12 + i * 2, 0)
                for (i in new.indices) put16(header, 12 + i * 2, new[i].code)
                changed = true
                packageHeaderChanged = true
            }
        }
        val out = ByteArrayOutputStream()
        out.write(header)
        var pos = off + headerSize
        val end = off + size
        while (pos < end) {
            val remaining = end - pos
            if (remaining < 8) {
                // Solo padding di zeri in coda al container.
                for (i in pos until end) if (d[i] != 0.toByte()) throw IOException("chunk_trailing")
                out.write(d, pos, remaining)
                pos = end
                break
            }
            val csize = u32(d, pos + 4)
            if (csize < 8 || csize > remaining) throw IOException("child_chunk_size")
            val child = rewriteChunk(d, pos, csize, old, new, depth + 1)
            if (child.changed) changed = true
            if (child.exactPackageChanged) exactPackageChanged = true
            if (child.packageHeaderChanged) packageHeaderChanged = true
            out.write(child.bytes)
            val pad = (4 - (child.bytes.size % 4)) % 4
            repeat(pad) { out.write(0) }
            if (out.size() > MAX_MODIFIED_OUTPUT) throw IOException("output_too_big")
            pos += csize
        }
        val bytes = out.toByteArray()
        put32(bytes, 4, bytes.size)
        return RewriteResult(bytes, changed, exactPackageChanged, packageHeaderChanged)
    }

    private fun rewriteStringPool(
        d: ByteArray, off: Int, size: Int, old: String, new: String
    ): RewriteResult {
        val end = off + size
        val headerSize = u16(d, off + 2)
        if (headerSize < 28) throw IOException("string_pool_header")
        val stringCount = u32(d, off + 8); val styleCount = u32(d, off + 12)
        val flags = u32(d, off + 16); val stringsStart = u32(d, off + 20); val stylesStart = u32(d, off + 24)
        if (stringCount < 0 || styleCount < 0 || stringCount > 1_000_000 || styleCount > 1_000_000) {
            throw IOException("string_pool_count")
        }
        val offsetsEnd = headerSize.toLong() + (stringCount.toLong() + styleCount) * 4
        if (offsetsEnd > size) throw IOException("string_pool_offsets")
        if (stringCount > 0 && (stringsStart < offsetsEnd || stringsStart > size)) {
            throw IOException("string_pool_start")
        }
        if (styleCount > 0 && (stylesStart < stringsStart || stylesStart > size)) {
            throw IOException("string_pool_styles_start")
        }
        val utf8 = flags and 0x100 != 0
        val strings = ArrayList<String>(stringCount)
        var changed = false
        var exactPackageChanged = false
        for (i in 0 until stringCount) {
            val rel = u32(d, off + headerSize + i * 4)
            if (rel < 0 || stringsStart.toLong() + rel >= size) {
                throw IOException("string_pool_string_offset")
            }
            val so = off + stringsStart + rel
            val s = if (utf8) readUtf8(d, so, end) else readUtf16(d, so, end)
            val r = replacePkg(s, old, new)
            if (r != s) changed = true
            if (s == old) exactPackageChanged = true
            strings.add(r)
        }
        if (!changed) return RewriteResult(d.copyOfRange(off, off + size), changed = false)
        val dataOut = ByteArrayOutputStream()
        val offsets = IntArray(stringCount)
        for (i in strings.indices) {
            offsets[i] = dataOut.size()
            dataOut.write(if (utf8) encodeUtf8(strings[i]) else encodeUtf16(strings[i]))
            if (dataOut.size() > MAX_MODIFIED_OUTPUT) throw IOException("output_too_big")
        }
        while (dataOut.size() % 4 != 0) dataOut.write(0)
        val styleBytes = if (styleCount > 0) d.copyOfRange(off + stylesStart, end) else ByteArray(0)
        for (i in 0 until styleCount) {
            val rel = u32(d, off + headerSize + (stringCount + i) * 4)
            if (rel < 0 || rel >= max(1, styleBytes.size)) throw IOException("string_pool_style_offset")
        }
        val newStringsStart = headerSize + (stringCount + styleCount) * 4
        val newStylesStart = if (styleBytes.isEmpty()) 0 else newStringsStart + dataOut.size()
        val total = newStringsStart + dataOut.size() + styleBytes.size
        if (total > MAX_MODIFIED_OUTPUT) throw IOException("output_too_big")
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
        return RewriteResult(out.toByteArray(), changed = true,
            exactPackageChanged = exactPackageChanged)
    }

    private fun readUtf16(d: ByteArray, off: Int, end: Int): String {
        var p = off
        if (end - p < 2) throw IOException("utf16_truncated")
        var len = u16(d, p); p += 2
        if (len and 0x8000 != 0) {
            if (end - p < 2) throw IOException("utf16_truncated")
            len = ((len and 0x7fff) shl 16) or u16(d, p); p += 2
        }
        if (len < 0 || len > (end - p - 2) / 2) throw IOException("utf16_length")
        val sb = StringBuilder(len)
        for (i in 0 until len) { sb.append(u16(d, p).toChar()); p += 2 }
        if (u16(d, p) != 0) throw IOException("utf16_terminator")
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
    private fun readUtf8(d: ByteArray, off: Int, end: Int): String {
        var p = off
        fun len8(): Int {
            if (p >= end) throw IOException("utf8_truncated")
            var v = d[p++].toInt() and 0xff
            if (v and 0x80 != 0) {
                if (p >= end) throw IOException("utf8_truncated")
                v = ((v and 0x7f) shl 8) or (d[p++].toInt() and 0xff)
            }
            return v
        }
        len8(); val blen = len8()
        if (blen > end - p - 1) throw IOException("utf8_length")
        if (d[p + blen] != 0.toByte()) throw IOException("utf8_terminator")
        return String(d, p, blen, Charsets.UTF_8)
    }
    private fun encodeUtf8(s: String): ByteArray {
        val bytes = s.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        fun len8(v: Int) { if (v >= 0x80) out.write(0x80 or (v shr 8)); out.write(v and 0xff) }
        len8(s.length); len8(bytes.size); out.write(bytes); out.write(0)
        return out.toByteArray()
    }

    // ---------- dex: scansione/patch in streaming, stessa lunghezza ----------
    /**
     * Conta le occorrenze sostituibili di [old]. Se [output] non e' null
     * (richiede stessa lunghezza) scrive il dex patchato su spool.
     * Verifica sempre header, dimensione e checksum del dex sorgente:
     * un dex corrotto e' un errore, non un clone "sistemato" in silenzio.
     * I checksum del dex patchato li rifa' [fixDexChecksums].
     */
    private fun processDex(
        input: InputStream, output: OutputStream?, old: String, new: String, expectedSize: Long
    ): Int {
        if (output != null) require(old.length == new.length) { "dex patch richiede stessa lunghezza" }
        if (expectedSize < 112) throw IOException("clone_dex_too_small")
        val header = ByteArray(112)
        var read = 0
        while (read < header.size) {
            val n = input.read(header, read, header.size - read)
            if (n < 0) throw IOException("clone_dex_truncated")
            read += n
        }
        if (header[0] != 'd'.code.toByte() || header[1] != 'e'.code.toByte() ||
            header[2] != 'x'.code.toByte() || header[3] != '\n'.code.toByte() ||
            header[7] != 0.toByte() ||
            !(header[4].toInt().toChar().isDigit() && header[5].toInt().toChar().isDigit() &&
                header[6].toInt().toChar().isDigit())
        ) throw IOException("clone_dex_bad_magic")
        if (u32(header, 32).toLong() and 0xFFFFFFFFL != expectedSize) {
            throw IOException("clone_dex_size_mismatch")
        }
        if (u32(header, 36) != 112) throw IOException("clone_dex_header_size")
        if (u32(header, 40) != 0x12345678) throw IOException("clone_dex_endian")

        val oldB = old.toByteArray(Charsets.UTF_8)
        val newB = new.toByteArray(Charsets.UTF_8)
        val buf = ByteArray(64 * 1024 + oldB.size + 2)
        var start = 0
        var end = 0
        var prev = -1
        var position = 0L
        var matches = 0
        val adler = Adler32()
        val sha = MessageDigest.getInstance("SHA-1")

        fun consume(off: Int, len: Int) {
            val segStart = position
            val segEnd = position + len
            if (segEnd > 12) {
                val from = max(segStart, 12L)
                adler.update(buf, off + (from - segStart).toInt(), (segEnd - from).toInt())
            }
            if (segEnd > 32) {
                val from = max(segStart, 32L)
                sha.update(buf, off + (from - segStart).toInt(), (segEnd - from).toInt())
            }
            position = segEnd
        }
        fun boundaryBefore(): Boolean {
            if (prev < 0) return true
            val c = prev.toChar()
            return !(c.isLetterOrDigit() || c == '_' || c == '.' || c == '/')
        }
        fun boundaryAfter(avail: Int): Boolean {
            if (avail == oldB.size) return true // EOF
            val b = buf[start + oldB.size]
            val c = (b.toInt() and 0xFF).toChar()
            return when {
                b == 0.toByte() -> true
                c == '.' -> avail > oldB.size + 1 &&
                    ((buf[start + oldB.size + 1].toInt() and 0xFF).toChar().let {
                        it.isLowerCase() || it.isDigit()
                    })
                else -> !(c.isLetterOrDigit() || c == '_' || c == '.')
            }
        }
        fun process(final: Boolean) {
            while (end - start > oldB.size + 1 || (final && end > start)) {
                val avail = end - start
                val isMatch = avail >= oldB.size && boundaryBefore() && boundaryAfter(avail) &&
                    oldB.indices.all { buf[start + it] == oldB[it] }
                if (isMatch) {
                    output?.write(newB)
                    consume(start, oldB.size)
                    prev = newB.last().toInt() and 0xFF
                    start += oldB.size
                    matches++
                } else {
                    val b = buf[start]
                    output?.write(b.toInt())
                    consume(start, 1)
                    prev = b.toInt() and 0xFF
                    start++
                }
            }
        }
        fun compact() {
            if (start > 0) {
                System.arraycopy(buf, start, buf, 0, end - start)
                end -= start
                start = 0
            }
        }

        System.arraycopy(header, 0, buf, 0, header.size)
        end = header.size
        process(final = false)
        compact()
        while (true) {
            if (end == buf.size) { compact(); if (end == buf.size) throw IOException("clone_dex_internal") }
            val n = input.read(buf, end, buf.size - end)
            if (n < 0) break
            if (n == 0) continue
            end += n
            process(final = false)
            compact()
        }
        process(final = true)
        if (position != expectedSize) throw IOException("clone_dex_truncated")
        if (adler.value != (u32(header, 8).toLong() and 0xFFFFFFFFL)) {
            throw IOException("clone_dex_checksum_mismatch")
        }
        if (!MessageDigest.isEqual(sha.digest(), header.copyOfRange(12, 32))) {
            throw IOException("clone_dex_signature_mismatch")
        }
        output?.flush()
        return matches
    }

    /** Rifà SHA-1 e Adler32 del dex patchato su spool; ritorna CRC e SHA-256 finali. */
    private fun fixDexChecksums(file: File, expectedSize: Long): Pair<Long, ByteArray> {
        if (file.length() != expectedSize) throw IOException("clone_dex_truncated")
        val sha = MessageDigest.getInstance("SHA-1")
        digestFileRange(file, 32) { b, n -> sha.update(b, 0, n) }
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(12); raf.write(sha.digest())
        }
        val adler = Adler32()
        digestFileRange(file, 12) { b, n -> adler.update(b, 0, n) }
        RandomAccessFile(file, "rw").use { raf ->
            val b = ByteArray(4); put32(b, 0, adler.value.toInt())
            raf.seek(8); raf.write(b)
            raf.channel.force(true)
        }
        val crc = CRC32()
        val sha256 = MessageDigest.getInstance("SHA-256")
        digestFileRange(file, 0) { b, n -> crc.update(b, 0, n); sha256.update(b, 0, n) }
        return crc.value to sha256.digest()
    }

    private fun digestFileRange(file: File, start: Long, update: (ByteArray, Int) -> Unit) {
        FileInputStream(file).use { input ->
            input.channel.position(start)
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) update(buf, n)
            }
        }
    }

    // ---------- firma v2 ----------
    /**
     * Digest dei contenuti secondo APK Signature Scheme v2 sulle tre
     * sezioni: voci [0, entriesEnd), central directory
     * [cdStart, cdStart+cdSize) ed EOCD con offset CD = [eocdCdOffset]
     * (inizio del blocco di firma).
     */
    private fun contentDigest(
        file: File, entriesEnd: Long, cdStart: Long, cdSize: Long, eocdCdOffset: Long
    ): ByteArray {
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
            digestRange(0, entriesEnd)
            digestRange(cdStart, cdSize)
            val eocd = ByteArray(22)
            raf.seek(raf.length() - 22); raf.readFully(eocd)
            put32(eocd, 16, eocdCdOffset.toInt())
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
            if (raf.length() < cdOffset + 22) throw IOException("clone_unsigned_truncated")
            FileOutputStream(dest).use { fos ->
                val out = BufferedOutputStream(fos)
                val buf = ByteArray(64 * 1024)
                fun copyRange(start: Long, len: Long) {
                    var pos = start; var remain = len
                    raf.seek(pos)
                    while (remain > 0) {
                        val n = min(remain, buf.size.toLong()).toInt()
                        raf.readFully(buf, 0, n); out.write(buf, 0, n); pos += n; remain -= n
                    }
                }
                copyRange(0, cdOffset)
                out.write(block)
                val rest = raf.length() - cdOffset // CD + EOCD
                copyRange(cdOffset, rest - 22)
                val eocd = ByteArray(22); raf.seek(raf.length() - 22); raf.readFully(eocd)
                put32(eocd, 16, (cdOffset + block.size).toInt())
                out.write(eocd)
                out.flush()
                fos.channel.force(true)
            }
        }
    }

    // ---------- verifica finale del file firmato ----------
    private fun verifySigned(
        file: File, records: List<Record>, modifiedHashes: Map<String, ByteArray>,
        pub: PublicKey, cert: ByteArray
    ) {
        fun fail(reason: String): Nothing = throw IOException("clone_verify_failed:$reason")
        val len = file.length()
        if (len < 22 + 32) fail("too_small")
        val eocd = readRange(file, len - 22, 22)
        if (u32(eocd, 0) != 0x06054b50) fail("eocd_signature")
        if (u16(eocd, 20) != 0) fail("eocd_comment")
        val count = u16(eocd, 10)
        val cdSize = u32(eocd, 12).toLong() and 0xFFFFFFFFL
        val cdOffset = u32(eocd, 16).toLong() and 0xFFFFFFFFL
        if (count != records.size) fail("entry_count")
        if (cdOffset + cdSize + 22 != len) fail("cd_bounds")

        // Blocco di firma subito prima della CD.
        if (cdOffset < 32) fail("signing_block_missing")
        val magic = readRange(file, cdOffset - 16, 16)
        if (!magic.contentEquals("APK Sig Block 42".toByteArray(Charsets.US_ASCII))) {
            fail("signing_block_magic")
        }
        val blockSize = le64At(readRange(file, cdOffset - 24, 8), 0)
        if (blockSize < 24 || blockSize > MAX_SIGNING_BLOCK) fail("signing_block_size")
        val blockStart = cdOffset - (blockSize + 8)
        if (blockStart < 0) fail("signing_block_bounds")
        if (le64At(readRange(file, blockStart, 8), 0) != blockSize) fail("signing_block_size_mismatch")
        var v2: ByteArray? = null
        var pos = blockStart + 8
        val pairsEnd = cdOffset - 24
        while (pos < pairsEnd) {
            if (pairsEnd - pos < 12) fail("signing_pair_truncated")
            val pairLen = le64At(readRange(file, pos, 8), 0)
            if (pairLen < 4 || pairLen > pairsEnd - pos - 8) fail("signing_pair_size")
            val id = u32(readRange(file, pos + 8, 4), 0)
            if (id == 0x7109871a) {
                if (v2 != null) fail("signing_v2_duplicate")
                v2 = readRange(file, pos + 12, (pairLen - 4).toInt())
            }
            pos += 8 + pairLen
        }
        if (pos != pairsEnd) fail("signing_pairs_trailing")
        val v2Bytes = v2 ?: fail("signing_v2_missing")

        // Firmatario v2: sequenza lp di firmatari lp, ognuno con
        // signedData, firme, chiave pubblica.
        val signers = LpReader(v2Bytes)
        val signerSequence = LpReader(signers.readLp())
        if (signers.remaining() != 0) fail("signing_signer_count")
        val signer = LpReader(signerSequence.readLp())
        if (signerSequence.remaining() != 0) fail("signing_signer_count")
        val signedData = signer.readLp()
        val signatures = LpReader(signer.readLp())
        val pubBytes = signer.readLp()
        if (signer.remaining() != 0) fail("signing_signer_trailing")
        if (!pubBytes.contentEquals(pub.encoded)) fail("signing_public_key")

        val sd = LpReader(signedData)
        val digests = LpReader(sd.readLp())
        val certs = LpReader(sd.readLp())
        sd.readLp() // attributi aggiuntivi
        if (sd.remaining() != 0) fail("signing_signed_data_trailing")

        var embeddedDigest: ByteArray? = null
        while (digests.remaining() > 0) {
            val entry = LpReader(digests.readLp())
            val alg = entry.readU32()
            val digest = entry.readLp()
            if (entry.remaining() != 0) fail("signing_digest_trailing")
            if (alg == 0x0103) {
                if (embeddedDigest != null) fail("signing_digest_duplicate")
                embeddedDigest = digest
            }
        }
        val expectedDigest = embeddedDigest ?: fail("signing_digest_missing")
        var certCount = 0
        while (certs.remaining() > 0) {
            val c = certs.readLp()
            certCount++
            if (!c.contentEquals(cert)) fail("signing_certificate")
        }
        if (certCount != 1) fail("signing_certificate_count")

        var signature: ByteArray? = null
        while (signatures.remaining() > 0) {
            val entry = LpReader(signatures.readLp())
            val alg = entry.readU32()
            val sig = entry.readLp()
            if (entry.remaining() != 0) fail("signing_signature_trailing")
            if (alg == 0x0103) {
                if (signature != null) fail("signing_signature_duplicate")
                signature = sig
            }
        }
        val sigBytes = signature ?: fail("signing_signature_missing")

        val actualDigest = contentDigest(file, blockStart, cdOffset, cdSize, blockStart)
        if (!MessageDigest.isEqual(actualDigest, expectedDigest)) fail("content_digest")
        val verified = try {
            Signature.getInstance("SHA256withRSA").apply {
                initVerify(pub); update(signedData)
            }.verify(sigBytes)
        } catch (e: Exception) {
            false
        }
        if (!verified) fail("rsa_signature")

        // Voci: nomi/ordine/metodo/CRC/dimensioni, contenuto letto per
        // intero (CRC ricalcolato), hash delle voci modificate, allineamento.
        ZipFile(file).use { zip ->
            val entries = zip.entries().toList()
            if (entries.size != records.size) fail("entry_count")
            for ((entry, record) in entries.zip(records)) {
                if (entry.name != record.name || entry.method != record.method ||
                    entry.crc != record.crc || entry.size != record.size ||
                    entry.compressedSize != record.compSize
                ) fail("entry_mismatch:${record.name}")
                val crc = CRC32()
                val hash = if (modifiedHashes.containsKey(record.name)) {
                    MessageDigest.getInstance("SHA-256")
                } else null
                var total = 0L
                zip.getInputStream(entry).use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n == 0) continue
                        total += n
                        crc.update(buf, 0, n)
                        hash?.update(buf, 0, n)
                    }
                }
                if (total != record.size || crc.value != record.crc) {
                    fail("entry_crc:${record.name}")
                }
                if (hash != null &&
                    !MessageDigest.isEqual(hash.digest(), modifiedHashes[record.name])) {
                    fail("entry_hash:${record.name}")
                }
                val local = readRange(file, record.offset, 30)
                if (u32(local, 0) != 0x04034b50) fail("local_signature:${record.name}")
                val nameLen = u16(local, 26)
                val extraLen = u16(local, 28)
                if (nameLen != record.name.toByteArray(Charsets.UTF_8).size ||
                    extraLen != record.extra.size
                ) fail("local_header:${record.name}")
                val dataStart = record.offset + 30 + nameLen + extraLen
                if (record.align > 1 && dataStart % record.align != 0L) {
                    fail("alignment:${record.name}")
                }
            }
        }
    }

    private class LpReader(private val bytes: ByteArray) {
        private var pos = 0
        fun remaining(): Int = bytes.size - pos
        fun readU32(): Int {
            if (remaining() < 4) throw IOException("clone_verify_failed:lp_truncated")
            val v = (bytes[pos].toInt() and 0xFF) or ((bytes[pos + 1].toInt() and 0xFF) shl 8) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 16) or ((bytes[pos + 3].toInt() and 0xFF) shl 24)
            pos += 4
            return v
        }
        fun readLp(): ByteArray {
            val len = readU32()
            if (len < 0 || len > remaining()) throw IOException("clone_verify_failed:lp_size")
            val out = bytes.copyOfRange(pos, pos + len)
            pos += len
            return out
        }
    }

    private fun readRange(file: File, start: Long, len: Int): ByteArray {
        if (start < 0 || len < 0 || start > file.length() - len) {
            throw IOException("clone_verify_failed:range")
        }
        val out = ByteArray(len)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start); raf.readFully(out)
        }
        return out
    }

    // ---------- chiave e certificato autofirmato ----------
    private fun loadOrCreateKey(dir: File): Triple<PrivateKey, PublicKey, ByteArray> {
        synchronized(keyLock) {
            if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
                throw IOException("clone_key_dir_unavailable")
            }
            // Lock su file: un solo processo alla volta crea/legge la chiave.
            val lockFile = File(dir, "clone-key.lock")
            RandomAccessFile(lockFile, "rw").use { raf ->
                val lock = raf.channel.lock()
                try {
                    return loadOrCreateKeyLocked(dir)
                } finally {
                    try { lock.release() } catch (_: Exception) { }
                }
            }
        }
    }

    private fun loadOrCreateKeyLocked(dir: File): Triple<PrivateKey, PublicKey, ByteArray> {
        // Temporanei di una creazione interrotta: sotto lock sono stale.
        dir.listFiles()?.forEach {
            if (it.isFile && it.name.startsWith(".clone-key-")) it.delete()
        }
        val kf = File(dir, "clone-key.pk8")
        val pf = File(dir, "clone-pub.der")
        val cf = File(dir, "clone-cert.der")
        val marker = File(dir, "clone-key.complete")
        val present = listOf(kf, pf, cf).count { it.isFile }
        if (present == 3) {
            val key = loadExistingKey(kf, pf, cf)
            if (!marker.isFile) writeMarker(dir, marker) // installazione pre-marker
            return key
        }
        if (present > 0 && marker.isFile) {
            // Una chiave completa esisteva: un pezzo manca = danno vero,
            // rigenerare cambierebbe identita' ai clone gia' installati.
            throw IOException("clone_key_incomplete")
        }
        if (present > 0) {
            // Nessun marker: creazione mai completata (crash a meta') o
            // stato parziale legacy. Nessun clone puo' essere stato
            // firmato da questa procedura con una chiave incompleta.
            for (f in listOf(kf, pf, cf)) {
                if (f.exists() && !f.delete()) throw IOException("clone_key_cleanup_failed")
            }
        }
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
        val cert = selfSignedCert(kp)
        validateKey(kp.private, kp.public, cert)
        val temps = mutableListOf<File>()
        try {
            val privTmp = writeTempBytes(dir, kp.private.encoded, temps, privateFile = true)
            val pubTmp = writeTempBytes(dir, kp.public.encoded, temps, privateFile = false)
            val certTmp = writeTempBytes(dir, cert, temps, privateFile = false)
            moveNoReplace(privTmp, kf)
            moveNoReplace(pubTmp, pf)
            moveNoReplace(certTmp, cf)
            writeMarker(dir, marker)
            syncDir(dir)
        } finally {
            for (t in temps) try { t.delete() } catch (_: Exception) { }
        }
        return Triple(kp.private, kp.public, cert)
    }

    private fun loadExistingKey(kf: File, pf: File, cf: File): Triple<PrivateKey, PublicKey, ByteArray> {
        fun readCapped(f: File): ByteArray {
            if (f.length() <= 0 || f.length() > MAX_KEY_FILE_BYTES) {
                throw IOException("clone_key_invalid_size:${f.name}")
            }
            return f.readBytes()
        }
        val privBytes = readCapped(kf)
        val pubBytes = readCapped(pf)
        val cert = readCapped(cf)
        val priv: PrivateKey
        val pub: PublicKey
        try {
            priv = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(privBytes))
            pub = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(pubBytes))
        } catch (e: Exception) {
            throw IOException("clone_key_invalid", e)
        }
        validateKey(priv, pub, cert)
        return Triple(priv, pub, cert)
    }

    private fun validateKey(priv: PrivateKey, pub: PublicKey, certBytes: ByteArray) {
        try {
            if (priv.algorithm != "RSA" || pub.algorithm != "RSA") {
                throw IOException("clone_key_not_rsa")
            }
            val rsaPub = pub as? RSAPublicKey ?: throw IOException("clone_key_not_rsa")
            if (rsaPub.modulus.bitLength() < 2048) throw IOException("clone_key_too_small")
            if (priv is RSAPrivateCrtKey && priv.modulus != rsaPub.modulus) {
                throw IOException("clone_key_pair_mismatch")
            }
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certBytes)) as? X509Certificate
                ?: throw IOException("clone_key_cert_invalid")
            if (!cert.publicKey.encoded.contentEquals(pub.encoded)) {
                throw IOException("clone_key_cert_mismatch")
            }
            cert.verify(pub) // autofirmato con la stessa chiave
            cert.checkValidity()
            // Prova firma/verifica: la coppia deve funzionare davvero.
            val probe = "krylo-clone-key-check".toByteArray(Charsets.UTF_8)
            val sig = Signature.getInstance("SHA256withRSA").apply {
                initSign(priv); update(probe)
            }.sign()
            val ok = Signature.getInstance("SHA256withRSA").apply {
                initVerify(pub); update(probe)
            }.verify(sig)
            if (!ok) throw IOException("clone_key_pair_mismatch")
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("clone_key_invalid", e)
        }
    }

    private fun writeTempBytes(
        dir: File, bytes: ByteArray, temps: MutableList<File>, privateFile: Boolean
    ): File {
        val tmp = File.createTempFile(".clone-key-", ".tmp", dir).also { temps.add(it) }
        if (privateFile) {
            tmp.setReadable(false, false); tmp.setWritable(false, false)
            tmp.setReadable(true, true); tmp.setWritable(true, true)
        }
        FileOutputStream(tmp).use { fos ->
            fos.write(bytes)
            fos.channel.force(true)
        }
        return tmp
    }

    private fun writeMarker(dir: File, marker: File) {
        if (marker.isFile) return
        val temps = mutableListOf<File>()
        try {
            val tmp = writeTempBytes(dir, "1\n".toByteArray(Charsets.UTF_8), temps, privateFile = false)
            try {
                moveNoReplace(tmp, marker)
            } catch (e: IOException) {
                if (!marker.isFile) throw e // un altro processo l'ha creato: ok
            }
        } finally {
            for (t in temps) try { t.delete() } catch (_: Exception) { }
        }
    }

    private fun moveNoReplace(src: File, dest: File) {
        try {
            Files.move(src.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            try {
                Files.move(src.toPath(), dest.toPath())
            } catch (exists: FileAlreadyExistsException) {
                throw IOException("clone_dest_exists", exists)
            }
        } catch (e: FileAlreadyExistsException) {
            throw IOException("clone_dest_exists", e)
        }
    }

    private fun syncDir(dir: File) {
        try {
            java.nio.channels.FileChannel.open(dir.toPath(), StandardOpenOption.READ)
                .use { it.force(true) }
        } catch (_: Exception) {
            // Best effort: non tutti i filesystem/Android lo consentono.
        }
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
    private fun sha256(data: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(data)
    private fun u16(d: ByteArray, o: Int) = (d[o].toInt() and 0xff) or ((d[o + 1].toInt() and 0xff) shl 8)
    private fun u32(d: ByteArray, o: Int) = (d[o].toInt() and 0xff) or ((d[o + 1].toInt() and 0xff) shl 8) or
        ((d[o + 2].toInt() and 0xff) shl 16) or ((d[o + 3].toInt() and 0xff) shl 24)
    private fun put16(d: ByteArray, o: Int, v: Int) { d[o] = v.toByte(); d[o + 1] = (v shr 8).toByte() }
    private fun put32(d: ByteArray, o: Int, v: Int) {
        d[o] = v.toByte(); d[o + 1] = (v shr 8).toByte(); d[o + 2] = (v shr 16).toByte(); d[o + 3] = (v shr 24).toByte()
    }
    private fun le32(v: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
    private fun le64(v: Long) = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()
    private fun le64At(d: ByteArray, o: Int): Long =
        ByteBuffer.wrap(d, o, 8).order(ByteOrder.LITTLE_ENDIAN).long
    private fun lp(b: ByteArray) = le32(b.size) + b
}
