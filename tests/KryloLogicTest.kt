package it.spaziolibero.app

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.CRC32

/**
 * Test JVM della logica pura (niente Android): eseguire con
 * tests/run-tests.sh. Copre i rifiuti P0 paste/copy/move, i duplicati
 * e symlink in estrazione ZIP/TAR, l'allowlist update e il nome
 * neutro dei file in ingresso.
 */
private var failures = 0
private var checks = 0

private fun check(name: String, condition: Boolean) {
    checks++
    if (condition) {
        println("ok   - $name")
    } else {
        failures++
        println("FAIL - $name")
    }
}

private fun checkEq(name: String, expected: Any?, actual: Any?) {
    check("$name (atteso=$expected, ottenuto=$actual)", expected == actual)
}

fun main() {
    val root = Files.createTempDirectory("krylo-test").toFile()
    try {
        testOverwriteRefusal(root)
        testPaste(root)
        testMoveReplacing(root)
        testZipExtract(root)
        testTarExtract(root)
        testUpdateAllowlist()
        testNeutralName()
        testArchiveBrowser()
        testSignatureChange()
        testEntryName()
        testEditorSave(root)
        testWalkDepth(root)
    } finally {
        root.deleteRecursively()
    }
    println("---")
    println("$checks controlli, $failures falliti")
    if (failures > 0) kotlin.system.exitProcess(1)
}

private fun testOverwriteRefusal(root: File) {
    val a = File(root, "a").apply { mkdirs() }
    val b = File(a, "b").apply { mkdirs() }
    val c = File(b, "c.txt").apply { writeText("dati") }

    checkEq("dest == sorgente", SafeFileOps.REFUSAL_DEST_IS_SOURCE,
        SafeFileOps.overwriteRefusal(c, c))
    checkEq("dest antenato della sorgente", SafeFileOps.REFUSAL_DEST_IS_ANCESTOR,
        SafeFileOps.overwriteRefusal(c, b))
    checkEq("dest antenato lontano", SafeFileOps.REFUSAL_DEST_IS_ANCESTOR,
        SafeFileOps.overwriteRefusal(c, a))
    checkEq("dest dentro la sorgente (cartella)", SafeFileOps.REFUSAL_DEST_INSIDE_SOURCE,
        SafeFileOps.overwriteRefusal(b, File(b, "nuovo.txt")))
    checkEq("dest fratello lecito", null,
        SafeFileOps.overwriteRefusal(c, File(b, "altro.txt")))
    checkEq("dest in cartella antenata con altro nome lecito", null,
        SafeFileOps.overwriteRefusal(c, File(a, "copia.txt")))
    checkEq("dest con .. che torna alla sorgente", SafeFileOps.REFUSAL_DEST_IS_SOURCE,
        SafeFileOps.overwriteRefusal(c, File(b, "../b/c.txt")))

    // Symlink verso l'antenato: il canonical lo smaschera.
    val link = File(root, "link-b")
    try {
        Files.createSymbolicLink(link.toPath(), b.toPath())
        checkEq("dest symlink all'antenato", SafeFileOps.REFUSAL_DEST_IS_ANCESTOR,
            SafeFileOps.overwriteRefusal(c, link))
        checkEq("dest attraverso symlink = sorgente", SafeFileOps.REFUSAL_DEST_IS_SOURCE,
            SafeFileOps.overwriteRefusal(c, File(link, "c.txt")))
    } catch (e: Exception) {
        println("skip - symlink non creabile: ${e.message}")
    }
}

private fun testPaste(root: File) {
    val dir = File(root, "paste").apply { mkdirs() }
    val sub = File(dir, "sub").apply { mkdirs() }
    val src = File(sub, "file.txt").apply { writeText("contenuto") }

    // P0: overwrite dell'antenato incollando il figlio.
    val ancestor = SafeFileOps.pasteOne(src, dir, overwrite = true,
        isCut = false, preferredName = "sub")
    check("paste overwrite antenato rifiutato", !ancestor.committed)
    checkEq("paste overwrite antenato codice",
        SafeFileOps.REFUSAL_DEST_IS_ANCESTOR, ancestor.refusal)
    check("sorgente intatta dopo rifiuto antenato",
        src.isFile && src.readText() == "contenuto" && sub.isDirectory)

    // P0: overwrite su se stesso.
    val self = SafeFileOps.pasteOne(src, sub, overwrite = true, isCut = false)
    check("paste overwrite su se stesso rifiutato", !self.committed)
    checkEq("paste overwrite su se stesso codice",
        SafeFileOps.REFUSAL_DEST_IS_SOURCE, self.refusal)
    check("sorgente intatta dopo rifiuto self", src.readText() == "contenuto")

    // Copia su se stesso senza overwrite: nome libero, come prima.
    val selfCopy = SafeFileOps.pasteOne(src, sub, overwrite = false, isCut = false)
    check("copia su se stesso senza overwrite crea duplicato",
        selfCopy.committed && selfCopy.dest?.name == "file (1).txt")

    // Taglia/incolla dove sta gia': no-op dichiarato.
    val already = SafeFileOps.pasteOne(src, sub, overwrite = true, isCut = true)
    check("cut nella stessa cartella alreadyThere",
        already.committed && already.alreadyThere)

    // Cartella dentro se stessa.
    val intoSelf = SafeFileOps.pasteOne(sub, sub, overwrite = false, isCut = false)
    check("paste cartella in se stessa rifiutato", !intoSelf.committed)
    checkEq("paste cartella in se stessa codice",
        SafeFileOps.REFUSAL_DEST_DIR_INSIDE_SOURCE, intoSelf.refusal)

    // Nome con traversal in overwrite: rifiuto, niente fuori da destDir.
    val traversal = SafeFileOps.pasteOne(src, dir, overwrite = true,
        isCut = false, preferredName = "../evil.txt")
    check("paste overwrite nome traversal rifiutato", !traversal.committed)
    checkEq("paste traversal codice",
        SafeFileOps.REFUSAL_INVALID_DEST_NAME, traversal.refusal)
    check("nessun file creato fuori", !File(root, "evil.txt").exists())

    // Copia normale: stesso filesystem, crossVolumeCopy=false.
    val destDir = File(root, "paste-dest").apply { mkdirs() }
    val normal = SafeFileOps.pasteOne(src, destDir, overwrite = false, isCut = false)
    check("copia normale riuscita",
        normal.committed && normal.dest?.readText() == "contenuto")
    check("copia normale non cross-volume", !normal.crossVolumeCopy)
    check("copia normale refusal null", normal.refusal == null)

    // copyTreeVerified dentro la sorgente: rifiutata.
    check("copyTreeVerified dentro sorgente rifiutata",
        !SafeFileOps.copyTreeVerified(sub, File(sub, "copia")))
}

/** ZIP stored costruito a mano: serve per duplicati e symlink. */
private fun makeZip(entries: List<Triple<String, ByteArray, Int>>): ByteArray {
    val out = ByteArrayOutputStream()
    val central = ByteArrayOutputStream()
    fun u16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
    fun u32(v: Long) { for (i in 0..3) out.write(((v shr (8 * i)) and 0xFF).toInt()) }
    fun c16(v: Int) { central.write(v and 0xFF); central.write((v shr 8) and 0xFF) }
    fun c32(v: Long) { for (i in 0..3) central.write(((v shr (8 * i)) and 0xFF).toInt()) }
    for ((name, data, externalAttrs) in entries) {
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        val crc = CRC32().apply { update(data) }.value
        val offset = out.size()
        u32(0x04034b50); u16(20); u16(0x800); u16(0) // local, UTF-8, stored
        u16(0); u16(0); u32(crc); u32(data.size.toLong()); u32(data.size.toLong())
        u16(nameBytes.size); u16(0); out.write(nameBytes); out.write(data)
        c32(0x02014b50); c16((3 shl 8) or 20); c16(20); c16(0x800); c16(0)
        c16(0); c16(0); c32(crc); c32(data.size.toLong()); c32(data.size.toLong())
        c16(nameBytes.size); c16(0); c16(0); c16(0); c16(0)
        c32(externalAttrs.toLong() and 0xFFFFFFFFL); c32(offset.toLong())
        central.write(nameBytes)
    }
    val cdStart = out.size()
    out.write(central.toByteArray())
    u32(0x06054b50); u16(0); u16(0); u16(entries.size); u16(entries.size)
    u32(central.size().toLong()); u32(cdStart.toLong()); u16(0)
    return out.toByteArray()
}

private fun testMoveReplacing(root: File) {
    val dir = File(root, "replace").apply { mkdirs() }
    val sub = File(dir, "sub").apply { mkdirs() }
    val src = File(sub, "file.txt").apply { writeText("nuovo") }

    val ancestor = SafeFileOps.moveReplacingDetailed(src, sub)
    check("moveReplacing su antenato rifiutato", !ancestor.committed)
    checkEq("moveReplacing antenato codice",
        SafeFileOps.REFUSAL_DEST_IS_ANCESTOR, ancestor.refusal)
    check("sorgente intatta dopo moveReplacing rifiutato",
        src.readText() == "nuovo")

    val self = SafeFileOps.moveReplacingDetailed(src, src)
    check("moveReplacing su se stesso rifiutato", !self.committed)
    checkEq("moveReplacing self codice",
        SafeFileOps.REFUSAL_DEST_IS_SOURCE, self.refusal)

    val dest = File(dir, "dest.txt").apply { writeText("vecchio") }
    val ok = SafeFileOps.moveReplacingDetailed(src, dest)
    check("moveReplacing normale riuscito",
        ok.committed && dest.readText() == "nuovo" && !src.exists())
}

private fun testZipExtract(root: File) {
    val dir = File(root, "zip").apply { mkdirs() }
    val zip = File(dir, "test.zip")
    val regular = (0b1000000110100100 shl 16) // 0o100644 << 16
    val symlink = (0b1010000111111111 shl 16) // 0o120777 << 16
    zip.writeBytes(makeZip(listOf(
        Triple("a.txt", "primo".toByteArray(), regular),
        Triple("a.txt", "secondo-duplicato".toByteArray(), regular),
        Triple("link", "/etc/passwd".toByteArray(), symlink),
        Triple("../evil.txt", "evil".toByteArray(), regular),
        Triple("cartella/b.txt", "bee".toByteArray(), regular)
    )))
    val dest = File(dir, "out").apply { mkdirs() }
    val result = ArchiveZip.extract(zip, dest, Charsets.UTF_8)
    checkEq("zip: file estratti", 2, result.files)
    checkEq("zip: primo duplicato vince", "primo", File(dest, "a.txt").readText())
    check("zip: symlink non creato",
        !SafeFileOps.existsNoFollow(File(dest, "link")))
    check("zip: traversal non creato", !File(dir, "evil.txt").exists())
    checkEq("zip: voci saltate segnalate", 3, result.skipped.size)
    check("zip: duplicato segnalato",
        result.skipped.any { it.contains("duplicato") })
    check("zip: symlink segnalato",
        result.skipped.any { it.contains("symlink") })
    checkEq("zip: file in cartella estratto", "bee",
        File(dest, "cartella/b.txt").readText())

    val listed = ArchiveZip.list(zip, Charsets.UTF_8)
    check("zip: list marca symlink", listed.any { it.name == "link" && it.isSymlink })
}

/** TAR minimale costruito a mano (ustar, checksum corretto). */
private fun tarEntry(name: String, type: Char, data: ByteArray): ByteArray {
    val header = ByteArray(512)
    fun put(off: Int, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        bytes.copyInto(header, off, 0, minOf(bytes.size, 512 - off))
    }
    fun octal(off: Int, len: Int, value: Long) {
        put(off, value.toString(8).padStart(len - 1, '0') + "\u0000")
    }
    put(0, name)
    octal(100, 8, 0b110100100) // 0o644
    octal(108, 8, 0); octal(116, 8, 0)
    octal(124, 12, data.size.toLong())
    octal(136, 12, 0)
    for (i in 148 until 156) header[i] = ' '.code.toByte()
    header[156] = type.code.toByte()
    put(257, "ustar\u0000")
    var sum = 0L
    for (b in header) sum += b.toInt() and 0xFF
    put(148, sum.toString(8).padStart(6, '0') + "\u0000 ")
    val out = ByteArrayOutputStream()
    out.write(header); out.write(data)
    val pad = (512 - (data.size % 512)) % 512
    out.write(ByteArray(pad))
    return out.toByteArray()
}

private fun testTarExtract(root: File) {
    val dir = File(root, "tar").apply { mkdirs() }
    val tar = ByteArrayOutputStream().apply {
        write(tarEntry("a.txt", '0', "primo".toByteArray()))
        write(tarEntry("a.txt", '0', "duplicato".toByteArray()))
        write(tarEntry("link", '2', ByteArray(0)))
        write(tarEntry("b.txt", '0', "bee".toByteArray()))
        write(ByteArray(1024))
    }.toByteArray()
    val dest = File(dir, "out").apply { mkdirs() }
    val result = ArchiveTar.extract(tar.inputStream(), dest)
    checkEq("tar: file estratti", 2, result.files)
    checkEq("tar: primo duplicato vince", "primo", File(dest, "a.txt").readText())
    check("tar: symlink non creato",
        !SafeFileOps.existsNoFollow(File(dest, "link")))
    check("tar: duplicato segnalato senza abortire",
        result.skipped.any { it.contains("duplicato") } &&
            File(dest, "b.txt").readText() == "bee")
}

private fun testUpdateAllowlist() {
    val ok = listOf(
        "https://github.com/Orkxrate/Krylo/releases",
        "https://api.github.com/repos/Orkxrate/Krylo/releases",
        "https://objects.githubusercontent.com/abc",
        "https://release-assets.githubusercontent.com/abc"
    )
    val no = listOf(
        "http://github.com/x",
        "https://evil.com/x",
        "https://github.com.evil.com/x",
        "https://evilgithub.com/x",
        "https://githubusercontent.com/x",
        "https://github.com@evil.com/x",
        "https://github.com:8443/x",
        "https://github.com./x",
        "https://127.0.0.1/x",
        "not a url"
    )
    for (url in ok) check("allowlist accetta $url", UpdateLogic.isAllowedUpdateUrl(url))
    for (url in no) check("allowlist rifiuta $url", !UpdateLogic.isAllowedUpdateUrl(url))

    val release = UpdateLogic.Release(
        tag = "v2.0.6", name = "2.0.6", body = "", htmlUrl = "",
        draft = false, prerelease = false, publishedAt = "",
        assets = listOf(
            UpdateLogic.Asset("Krylo.apk", "https://evil.com/Krylo.apk", 999, null),
            UpdateLogic.Asset("Krylo.apk",
                "https://github.com/Orkxrate/Krylo/releases/download/v2.0.6/Krylo.apk",
                100, null)
        )
    )
    val chosen = UpdateLogic.chooseApkAsset(release, UpdateLogic.Channel.STABLE)
    check("asset fuori allowlist mai scelto",
        chosen?.url?.startsWith("https://github.com/") == true)
}

private fun testNeutralName() {
    checkEq("nome mancante + MIME pdf", "file.pdf",
        IncomingUriPaths.neutralIncomingName(null, "application/pdf"))
    checkEq("nome mancante senza MIME", "file",
        IncomingUriPaths.neutralIncomingName("", null))
    checkEq("nome mancante MIME generico", "file",
        IncomingUriPaths.neutralIncomingName(null, "application/octet-stream"))
    checkEq("solo estensione", "file.apk",
        IncomingUriPaths.neutralIncomingName(".apk", null))
    checkEq("traversal ridotto a basename", "passwd",
        IncomingUriPaths.neutralIncomingName("../../etc/passwd", null))
    checkEq("nome presente invariato", "foto.jpg",
        IncomingUriPaths.neutralIncomingName("foto.jpg", "image/png"))
    checkEq("MIME con parametri", "file.txt",
        IncomingUriPaths.neutralIncomingName(null, "text/plain; charset=utf-8"))
}

private fun testArchiveBrowser() {
    fun entry(name: String, symlink: Boolean = false) = ArchiveZip.Entry(
        name = name, isDirectory = name.endsWith("/"), size = 1,
        compressedSize = 1, method = 0, flags = 0, localOffset = 0,
        isSymlink = symlink
    )
    val tree = ArchiveBrowser.build(listOf(
        entry("a.txt"), entry("a.txt"), entry("link", symlink = true),
        entry("dir/b.txt")
    ))
    val rootNodes = tree.at("")
    checkEq("browser: duplicati righe separate", 2,
        rootNodes.count { it.name == "a.txt" })
    check("browser: symlink segnalato",
        rootNodes.any { it.name == "link" && it.isSymlink })
    check("browser: cartella derivata", rootNodes.any { it.name == "dir" && it.isDirectory })
}

private fun testSignatureChange() {
    val cert = "a".repeat(64)
    val body = "Alert\nversionCode: 217\nSHA-256: " + "b".repeat(64) +
        "\nkrylo-signature-change: true\nnew-signing-certificate: " + cert
    check("marker cambio firma letto", UpdateLogic.extractSignatureChange(body))
    checkEq("certificato nuovo letto", cert, UpdateLogic.extractExpectedSigner(body))
    check("nessun marker = nessun cambio", !UpdateLogic.extractSignatureChange("note normali"))
    val asset = UpdateLogic.Asset("Krylo-beta-1.9.17-vc217.apk",
        "https://github.com/Orkxrate/Krylo/releases/download/v1.9.17-beta/Krylo-beta-1.9.17-vc217.apk", 10, null)
    val rel = UpdateLogic.Release("v1.9.17-beta", "Krylo 1.9.17 beta", body,
        "https://github.com/Orkxrate/Krylo/releases/tag/v1.9.17-beta", false, true, "2026-12-24", listOf(asset))
    val cand = UpdateLogic.findUpdate(listOf(rel), 208, "1.9.16-beta", UpdateLogic.Channel.BETA)
    check("candidate beta vc217 trovato", cand?.remoteCode == 217)
    check("candidate segnala cambio firma", cand?.signatureChange == true)
    checkEq("SHA asset non confuso col certificato", "b".repeat(64), cand?.expectedSha256)
    // Fix canale 1.9.18: marker con certificato UGUALE alla firma
    // installata = aggiornamento normale, niente alert/disinstalla.
    val sameSigner = UpdateLogic.SignerInfo(setOf(cert))
    val candSame = UpdateLogic.findUpdate(listOf(rel), 216, "1.9.17-beta",
        UpdateLogic.Channel.BETA, sameSigner)
    check("marker cert uguale installata = normale",
        candSame != null && !candSame.signatureChange)
    val diffSigner = UpdateLogic.SignerInfo(setOf("c".repeat(64)))
    val candDiff = UpdateLogic.findUpdate(listOf(rel), 208, "1.9.16-beta",
        UpdateLogic.Channel.BETA, diffSigner)
    check("marker cert diverso installata = alert",
        candDiff?.signatureChange == true)
    check("effective: uguale falso, diverso vero, ignota prudenza",
        !UpdateLogic.effectiveSignatureChange(body, sameSigner) &&
        UpdateLogic.effectiveSignatureChange(body, diffSigner) &&
        UpdateLogic.effectiveSignatureChange(body, null) &&
        !UpdateLogic.effectiveSignatureChange("note normali", diffSigner))
    check("stable non riceve beta firma cambiata",
        UpdateLogic.findUpdate(listOf(rel), 209, "2.0.5", UpdateLogic.Channel.STABLE) == null)
}

private fun testEntryName() {
    // Nomi con / in rinomina/nuova cartella/nuovo file: bloccati.
    check("nome semplice valido", SafeFileOps.isValidEntryName("foto.jpg"))
    check("nome con spazi valido", SafeFileOps.isValidEntryName("la mia foto.jpg"))
    check("nome con backslash valido su Android",
        SafeFileOps.isValidEntryName("a\\b.txt"))
    check("nome con / rifiutato", !SafeFileOps.isValidEntryName("a/b.txt"))
    check("nome ../ rifiutato", !SafeFileOps.isValidEntryName("../evil.txt"))
    check("nome / assoluto rifiutato", !SafeFileOps.isValidEntryName("/etc/passwd"))
    check("nome . rifiutato", !SafeFileOps.isValidEntryName("."))
    check("nome .. rifiutato", !SafeFileOps.isValidEntryName(".."))
    check("nome vuoto rifiutato", !SafeFileOps.isValidEntryName(""))
    check("nome solo spazi rifiutato", !SafeFileOps.isValidEntryName("   "))
}

private fun digestOf(f: File): ByteArray =
    java.security.MessageDigest.getInstance("SHA-256").digest(f.readBytes())

private fun testEditorSave(root: File) {
    val dir = File(root, "editor").apply { mkdirs() }

    // File regolare: permessi POSIX preservati (prima solo eseguibile).
    val plain = File(dir, "plain.txt").apply { writeText("vecchio") }
    val plainPerms = setOf(
        java.nio.file.attribute.PosixFilePermission.OWNER_READ,
        java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
        java.nio.file.attribute.PosixFilePermission.GROUP_READ)
    try {
        Files.setPosixFilePermissions(plain.toPath(), plainPerms)
    } catch (e: Exception) { println("skip - permessi POSIX: ${e.message}") }
    val plainResult = SafeFileOps.saveEditorText(
        plain, "nuovo contenuto".toByteArray(),
        plain.length(), plain.lastModified(), digestOf(plain))
    checkEq("editor file regolare ok", SafeFileOps.EDITOR_SAVE_OK, plainResult)
    checkEq("editor file regolare contenuto", "nuovo contenuto", plain.readText())
    try {
        checkEq("editor permessi preservati", plainPerms,
            Files.getPosixFilePermissions(plain.toPath()))
    } catch (e: Exception) { println("skip - lettura permessi: ${e.message}") }

    // Symlink: si scrive sul target, il link resta un link.
    val target = File(dir, "target.txt").apply { writeText("prima") }
    val link = File(dir, "link.txt")
    try {
        Files.createSymbolicLink(link.toPath(), target.toPath())
        val linkResult = SafeFileOps.saveEditorText(
            link, "dopo".toByteArray(),
            link.length(), link.lastModified(), digestOf(link))
        checkEq("editor symlink ok", SafeFileOps.EDITOR_SAVE_OK, linkResult)
        check("editor symlink resta symlink", Files.isSymbolicLink(link.toPath()))
        checkEq("editor symlink target aggiornato", "dopo", target.readText())
        checkEq("editor symlink lettura via link", "dopo", link.readText())

        // Symlink rotto: blocco dedicato, link non sostituito.
        val broken = File(dir, "broken.txt")
        Files.createSymbolicLink(broken.toPath(), File(dir, "manca.txt").toPath())
        val brokenResult = SafeFileOps.saveEditorText(
            broken, "x".toByteArray(), 0L, 0L, ByteArray(32))
        checkEq("editor symlink rotto bloccato",
            SafeFileOps.EDITOR_SAVE_SYMLINK_TARGET_MISSING, brokenResult)
        check("editor symlink rotto resta link",
            Files.isSymbolicLink(broken.toPath()) &&
                !File(dir, "manca.txt").exists())
    } catch (e: Exception) {
        println("skip - symlink editor: ${e.message}")
    }

    // Cambiato su disco dopo l'apertura: blocco, niente sovrascrittura.
    val changed = File(dir, "changed.txt").apply { writeText("aperto") }
    val sizeAtOpen = changed.length()
    val mtimeAtOpen = changed.lastModified()
    val digestAtOpen = digestOf(changed)
    changed.writeText("modificato da altri, piu lungo")
    val changedResult = SafeFileOps.saveEditorText(
        changed, "mio".toByteArray(), sizeAtOpen, mtimeAtOpen, digestAtOpen)
    checkEq("editor cambiato su disco bloccato",
        SafeFileOps.EDITOR_SAVE_CHANGED, changedResult)
    checkEq("editor cambiato su disco intatto",
        "modificato da altri, piu lungo", changed.readText())
}

private fun testWalkDepth(root: File) {
    // File oltre il sesto livello: con maxDepth 6 mancava dalle
    // categorie Home, con 12 (default attuale) viene trovato.
    var deep = File(root, "walk")
    for (i in 1..9) deep = File(deep, "livello$i")
    deep.mkdirs()
    val deepFile = File(deep, "profondo.jpg").apply { writeText("x") }
    File(root, "walk/vicino.jpg").writeText("x")
    File(root, "walk/Android").mkdirs()
    File(root, "walk/Android/nascosto.jpg").writeText("x")

    fun collect(maxDepth: Int): List<String> {
        val found = mutableListOf<String>()
        SafeFileOps.walkFiles(File(root, "walk"), maxDepth, false,
            setOf("Android")) { found.add(it.name) }
        return found
    }
    check("walk profondita 6 perde il file profondo",
        "profondo.jpg" !in collect(6))
    val at12 = collect(12)
    check("walk profondita 12 trova il file profondo", "profondo.jpg" in at12)
    check("walk trova il file vicino", "vicino.jpg" in at12)
    check("walk salta Android", "nascosto.jpg" !in at12)
    checkEq("walk nessun duplicato", at12.size, at12.toSet().size)
    check("file profondo esiste davvero", deepFile.isFile)
}
