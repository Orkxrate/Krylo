package it.spaziolibero.app

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Krylo Manager 1.4.6 canary — logica pura dell'update checker (niente Android,
 * testabile su JVM: vedi android-app/tests/UpdateCheckerTest.kt).
 *
 * Regole oneste:
 * - release draft escluse sempre; prerelease (beta) incluse;
 * - il versionCode remoto si legge SOLO da un pattern esplicito nelle
 *   note ("versionCode: NNN" / "versionCode NNN" / "versionCode=NNN");
 * - senza versionCode dichiarato, fallback prudente: confronto tag solo
 *   se stessa major.minor della versione installata e patch superiore
 *   (i canali canary 1.4.x e beta 1.9.x NON sono confrontabili da tag:
 *   proporre 1.9.4 vc124 sopra una canary vc125 sarebbe un downgrade);
 * - mai proposto un versionCode <= a quello installato;
 * - P0: canale separato. Una beta (firma debug) non deve mai ricevere la
 *   stable (firma release) e viceversa: prima v2.0.0 vc172 veniva offerta
 *   alla beta vc171 e scaricata, poi Android rifiutava la firma. Release
 *   plugin e asset dell'altro canale sono esclusi; MainActivity verifica
 *   inoltre il certificato di firma dell'APK scaricato prima di proporlo;
 * - prima dell'installazione MainActivity riverifica comunque
 *   package, versionCode reale dell'APK scaricato, dimensione e
 *   SHA-256 se dichiarato nelle note o nel digest dell'asset.
 */
object UpdateLogic {

    data class Asset(val name: String, val url: String, val size: Long, val digest: String?)
    data class Release(
        val tag: String, val name: String, val body: String, val htmlUrl: String,
        val draft: Boolean, val prerelease: Boolean, val publishedAt: String,
        val assets: List<Asset>
    )
    enum class Channel { BETA, STABLE }

    data class Candidate(
        val release: Release, val asset: Asset,
        val remoteCode: Int?, val expectedSha256: String?,
        val fallbackTag: Boolean
    )

    // ---------- Parsing GitHub Releases API ----------
    fun parseReleases(json: String): List<Release> {
        val root = JsonParser(json).parse() as? List<*> ?: return emptyList()
        return root.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            fun s(k: String) = (m[k] as? String) ?: ""
            fun b(k: String) = (m[k] as? Boolean) ?: false
            val assets = (m["assets"] as? List<*>)?.mapNotNull { a ->
                val am = a as? Map<*, *> ?: return@mapNotNull null
                Asset(
                    name = (am["name"] as? String) ?: "",
                    url = (am["browser_download_url"] as? String) ?: "",
                    size = ((am["size"] as? Number)?.toLong()) ?: 0L,
                    digest = am["digest"] as? String
                )
            } ?: emptyList()
            Release(
                tag = s("tag_name"), name = s("name"), body = s("body"),
                htmlUrl = s("html_url"), draft = b("draft"),
                prerelease = b("prerelease"), publishedAt = s("published_at"),
                assets = assets
            )
        }
    }

    // ---------- Versioni ----------
    private val codeRegex = Regex("(?i)versionCode\\s*[:=]?\\s*(\\d{1,9})\\b")
    fun extractVersionCode(body: String): Int? =
        codeRegex.find(body)?.groupValues?.get(1)?.toIntOrNull()

    private val verRegex = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)")
    fun parseVersion(text: String): List<Int>? =
        verRegex.find(text.trim())?.let { m ->
            listOf(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        }

    fun compareVersion(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = (a.getOrElse(i) { 0 }) - (b.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /**
     * Canale di una release, o null se non è una release dell'app
     * (plugin, tag non versione). Convenzione nomi Krylo:
     * beta = tag/nome con "beta" o prerelease GitHub; stable = il resto.
     */
    fun releaseChannel(release: Release): Channel? {
        val tag = release.tag.lowercase()
        if (tag.contains("plugin")) return null
        if (parseVersion(release.tag) == null) return null
        val beta = release.prerelease || tag.contains("beta") ||
            release.name.lowercase().contains("beta")
        return if (beta) Channel.BETA else Channel.STABLE
    }

    fun chooseApkAsset(release: Release, channel: Channel): Asset? {
        if (releaseChannel(release) != channel) return null
        val apks = release.assets.filter {
            val name = it.name.lowercase()
            name.endsWith(".apk") && it.url.startsWith("https://") &&
                !name.contains("plugin") &&
                // Asset dell'altro canale mai scelto, anche se è il più grande.
                if (channel == Channel.BETA) name.contains("beta")
                else !name.contains("beta")
        }
        if (apks.isEmpty()) return null
        val krylo = apks.filter { it.name.lowercase().contains("krylo") }
        return (krylo.ifEmpty { apks }).maxByOrNull { it.size }
    }

    // ---------- SHA-256 atteso ----------
    private val shaRegex = Regex("(?i)sha-?256\\s*[:=]?\\s*([0-9a-f]{64})\\b")
    private val hex64 = Regex("(?i)\\b([0-9a-f]{64})\\b")
    fun extractSha256(body: String, asset: Asset): String? {
        // 1) digest ufficiale dell'asset GitHub ("sha256:<hex>"), se presente
        asset.digest?.let { d ->
            shaRegex.find(d)?.let { return it.groupValues[1].lowercase() }
            if (d.startsWith("sha256:", true)) {
                val h = d.substringAfter(':').trim().lowercase()
                if (h.matches(Regex("[0-9a-f]{64}"))) return h
            }
        }
        // 2) riga delle note che cita proprio questo asset con un hash
        for (line in body.lines()) {
            if (asset.name.isNotEmpty() && line.contains(asset.name, ignoreCase = true)) {
                hex64.find(line)?.let { return it.groupValues[1].lowercase() }
            }
        }
        // 3) pattern esplicito "SHA-256: <hex>" nelle note
        return shaRegex.find(body)?.groupValues?.get(1)?.lowercase()
    }

    fun sha256Hex(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (n > 0) md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
    fun sha256Hex(file: File): String = file.inputStream().use { sha256Hex(it) }

    /** true se non dichiarato (niente da verificare) o se combacia. */
    fun shaMatches(expected: String?, actual: String): Boolean =
        expected == null || expected.equals(actual, ignoreCase = true)

    fun sizeMatches(expectedSize: Long, actualSize: Long): Boolean =
        expectedSize <= 0 || expectedSize == actualSize

    // ---------- Scelta aggiornamento ----------
    fun findUpdate(
        releases: List<Release>,
        installedCode: Long,
        installedName: String,
        channel: Channel
    ): Candidate? {
        val installedVer = parseVersion(installedName)
        val candidates = mutableListOf<Candidate>()
        for (rel in releases) {
            if (rel.draft) continue
            // P0: solo release del canale installato.
            if (releaseChannel(rel) != channel) continue
            val asset = chooseApkAsset(rel, channel) ?: continue
            val remoteCode = extractVersionCode(rel.body)
            val fallback: Boolean
            if (remoteCode != null) {
                if (remoteCode.toLong() <= installedCode) continue // mai downgrade / stessa build
                fallback = false
            } else {
                // Fallback tag: sensato solo nello stesso canale major.minor.
                val tagVer = parseVersion(rel.tag) ?: continue
                if (installedVer == null) continue
                if (tagVer[0] != installedVer[0] || tagVer[1] != installedVer[1]) continue
                if (compareVersion(tagVer, installedVer) <= 0) continue
                fallback = true
            }
            candidates.add(Candidate(rel, asset, remoteCode, extractSha256(rel.body, asset), fallback))
        }
        return candidates.sortedWith(
            compareByDescending<Candidate> { if (it.remoteCode != null) 1 else 0 }
                .thenByDescending { it.remoteCode ?: -1 }
                .thenByDescending { parseVersion(it.release.tag)?.let { v -> v[0] * 1000000 + v[1] * 1000 + v[2] } ?: -1 }
                .thenByDescending { it.release.publishedAt }
        ).firstOrNull()
    }


    // ---------- Fallback senza api.github.com (DNS POCO) ----------
    // github.com/releases.atom: stesse release pubbliche (beta incluse,
    // draft escluse per definizione), corpo con versionCode/SHA-256.
    // Gli asset arrivano da github.com/releases/expanded_assets/<tag>.
    fun unescapeHtml(t: String): String = t
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&amp;", "&")

    fun parseAtomReleases(xml: String): List<Release> {
        val out = mutableListOf<Release>()
        for (entry in Regex("(?s)<entry>(.*?)</entry>").findAll(xml)) {
            val e = entry.groupValues[1]
            val link = Regex("href=\"(https://github\\.com/[^\"]+/releases/tag/([^\"]+))\"")
                .find(e) ?: continue
            val title = Regex("(?s)<title>(.*?)</title>").find(e)
                ?.groupValues?.get(1)?.let { unescapeHtml(it).trim() } ?: ""
            val updated = Regex("<updated>([^<]+)</updated>").find(e)
                ?.groupValues?.get(1) ?: ""
            val contentHtml = Regex("(?s)<content[^>]*>(.*?)</content>").find(e)
                ?.groupValues?.get(1) ?: ""
            val body = unescapeHtml(contentHtml)
                .replace(Regex("(?i)<br\\s*/?>"), "\n")
                .replace(Regex("(?i)</(p|li|ul|h\\d)>"), "\n")
                .replace(Regex("<[^>]+>"), "")
                .let { unescapeHtml(it) }
                .lines().map { it.trim() }.filter { it.isNotEmpty() }
                .joinToString("\n")
            out.add(Release(
                tag = link.groupValues[2], name = title, body = body,
                htmlUrl = link.groupValues[1], draft = false,
                prerelease = link.groupValues[2].contains("beta", true),
                publishedAt = updated, assets = emptyList()))
        }
        return out
    }

    fun parseExpandedAssets(html: String): List<Asset> {
        val out = mutableListOf<Asset>()
        val hrefRe = Regex("href=\"(/[^\"]+/releases/download/[^\"]+\\.apk)\"")
        for (m in hrefRe.findAll(html)) {
            val path = m.groupValues[1]
            val name = path.substringAfterLast('/')
            // Digest sha256 dichiarato accanto all'asset, se presente.
            val window = html.substring(m.range.first,
                minOf(html.length, m.range.first + 4000))
            val digest = Regex("sha256:([0-9a-f]{64})").find(window)
                ?.groupValues?.get(1)?.let { "sha256:$it" }
            // Dimensione in pagina e' approssimata (MB): size=0, la
            // verifica vera resta SHA-256 + package + versionCode reale.
            out.add(Asset(name = name, url = "https://github.com$path",
                size = 0L, digest = digest))
        }
        return out.distinctBy { it.url }
    }

    // ---------- Mini parser JSON (niente dipendenze, JVM-testabile) ----------
    class JsonParser(private val s: String) {
        private var i = 0
        fun parse(): Any? { val v = value(); ws(); return v }
        private fun ws() { while (i < s.length && s[i] in " \t\r\n") i++ }
        private fun value(): Any? {
            ws()
            if (i >= s.length) return null
            return when (s[i]) {
                '{' -> obj(); '[' -> arr(); '"' -> str()
                't' -> { lit("true"); true }
                'f' -> { lit("false"); false }
                'n' -> { lit("null"); null }
                else -> num()
            }
        }
        private fun lit(word: String) {
            require(s.startsWith(word, i)) { "JSON non valido a $i" }
            i += word.length
        }
        private fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++; ws()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                ws(); val k = str(); ws()
                require(i < s.length && s[i] == ':') { "JSON: atteso ':' a $i" }
                i++; m[k] = value(); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == '}') { i++; return m }
                require(false) { "JSON: oggetto malformato a $i" }
            }
        }
        private fun arr(): List<Any?> {
            val l = mutableListOf<Any?>()
            i++; ws()
            if (i < s.length && s[i] == ']') { i++; return l }
            while (true) {
                l.add(value()); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == ']') { i++; return l }
                require(false) { "JSON: array malformato a $i" }
            }
        }
        private fun str(): String {
            require(i < s.length && s[i] == '"') { "JSON: atteso stringa a $i" }
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) break
                        when (val e = s[i++]) {
                            '"' -> sb.append('"'); '\\' -> sb.append('\\')
                            '/' -> sb.append('/'); 'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C'); 'n' -> sb.append('\n')
                            'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> {
                                val hex = s.substring(i, minOf(i + 4, s.length)); i += 4
                                sb.append(hex.toIntOrNull(16)?.toChar() ?: '?')
                            }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            require(false) { "JSON: stringa non chiusa" }
            return sb.toString()
        }
        private fun num(): Number {
            val start = i
            while (i < s.length && s[i] in "-+0123456789.eE") i++
            val txt = s.substring(start, i)
            return txt.toLongOrNull() ?: txt.toDoubleOrNull()
                ?: throw IllegalArgumentException("JSON: numero non valido '$txt'")
        }
    }
}
