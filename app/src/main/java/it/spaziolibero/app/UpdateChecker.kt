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
 *   SHA-256 se dichiarato nelle note o nel digest dell'asset;
 * - SHA-256/versionCode nelle note sono ASSET-SPECIFICI: un valore
 *   associato a un altro asset non viene mai attribuito all'asset
 *   scelto e, se restano più valori globali distinti senza
 *   associazione, il risultato è null (ambiguo), mai "il primo";
 * - firma: vedi [signatureCompatible] (rotazione chiave valida
 *   accettata, canale diverso con chiave diversa rifiutato).
 */
object UpdateLogic {

    data class Asset(val name: String, val url: String, val size: Long, val digest: String?)
    data class Release(
        val tag: String, val name: String, val body: String, val htmlUrl: String,
        val draft: Boolean, val prerelease: Boolean, val publishedAt: String,
        val assets: List<Asset>
    )
    enum class Channel { BETA, STABLE }

    /**
     * Allowlist host per TUTTE le richieste dell'update checker
     * (API, feed, pagina asset, download APK e ogni redirect):
     * solo https verso github.com, api.github.com (endpoint Releases
     * API, senza il quale il controllo non funziona) e
     * *.githubusercontent.com (redirect di download GitHub, es.
     * objects./release-assets.githubusercontent.com).
     * Qualsiasi altro host, schema, userinfo o porta non standard:
     * rifiutato. MainActivity.httpsGet deve applicarla all'URL
     * iniziale e a ogni Location di redirect prima di seguirlo.
     */
    fun isAllowedUpdateUrl(url: String): Boolean {
        val uri = try {
            java.net.URI(url.trim())
        } catch (_: Exception) {
            return false
        }
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        if (uri.userInfo != null) return false
        if (uri.port != -1 && uri.port != 443) return false
        val host = uri.host?.lowercase() ?: return false
        if (host.endsWith(".")) return false
        return host == "github.com" || host == "api.github.com" ||
            (host.endsWith(".githubusercontent.com") &&
                host.length > ".githubusercontent.com".length)
    }

    data class Candidate(
        val release: Release, val asset: Asset,
        val remoteCode: Int?, val expectedSha256: String?,
        val fallbackTag: Boolean,
        // Cambio firma dichiarato nelle note (solo beta 1.9.17):
        // l'APK NON si installa sopra la vecchia beta. Il checker
        // deve avvisare PRIMA e salvare l'APK in Download, cosi'
        // l'utente disinstalla la vecchia e installa la nuova.
        val signatureChange: Boolean = false,
        val expectedSignerSha256: String? = null
    )

    private val sigChangeRegex =
        Regex("(?i)krylo-signature-change\\s*[:=]\\s*(true|yes)\\b")
    private val newSignerRegex =
        Regex("(?i)new-signing-certificate\\s*[:=]\\s*`?([0-9a-f]{64})\\b")
    fun extractSignatureChange(body: String): Boolean =
        sigChangeRegex.containsMatchIn(body)
    fun extractExpectedSigner(body: String): String? =
        newSignerRegex.find(body)?.groupValues?.get(1)?.lowercase()

    /**
     * Cambio firma EFFETTIVO per questa installazione: il marker
     * nelle note attiva alert/disinstallazione SOLO se il
     * certificato dichiarato e' diverso dalla firma installata.
     * Se dichiarato == installata (es. beta successive alla 1.9.17,
     * stessa chiave nuova) e' un aggiornamento normale. Firma
     * installata ignota: prudenza, alert (il flusso disinstalla/
     * installa funziona comunque; il contrario fallirebbe).
     */
    fun effectiveSignatureChange(body: String,
                                 installed: SignerInfo?): Boolean {
        if (!extractSignatureChange(body)) return false
        val expected = extractExpectedSigner(body) ?: return true
        val current = installed?.current
            ?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }
            .orEmpty()
        if (current.isEmpty()) return true
        return expected !in current
    }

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
    // "versionCode: NNN", "versionCode NNN", "versionCode=NNN",
    // "versionCode (Krylo-beta.apk): NNN". La prosa senza numero
    // subito dopo l'etichetta ("versionCode almeno 126") non matcha.
    private val codeRegex =
        Regex("(?i)versionCode\\s*(?:\\([^)]*\\))?\\s*[:=]?\\s*(\\d{1,9})\\b")

    /**
     * versionCode dichiarato nelle note SENZA riferimento a un asset:
     * ritorna il valore solo se è univoco. Più valori distinti (tipico
     * con più asset) = ambiguo -> null, mai il primo trovato.
     * Per l'asset scelto usare [extractVersionCode] con asset.
     */
    fun extractVersionCode(body: String): Int? {
        val values = codeRegex.findAll(body)
            .mapNotNull { it.groupValues[1].toIntOrNull() }.toSet()
        return values.singleOrNull()
    }

    /** versionCode associato a [asset] nelle note (vedi associazione). */
    fun extractVersionCode(body: String, asset: Asset,
                           allAssets: List<Asset> = emptyList()): Int? =
        assetSpecificValue(body, asset, allAssets, codeRegex) {
            it.groupValues[1].toIntOrNull()
        }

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
            // Solo URL in allowlist GitHub: un asset che punta altrove
            // (API compromessa/manomessa) non viene mai scelto.
            name.endsWith(".apk") && isAllowedUpdateUrl(it.url) &&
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
    private val shaRegex =
        Regex("(?i)sha-?256\\s*(?:\\([^)]*\\))?\\s*[:=]?\\s*`?([0-9a-f]{64})\\b")
    private val hex64 = Regex("(?i)\\b([0-9a-f]{64})\\b")

    /**
     * SHA-256 atteso per [asset], in ordine di affidabilità:
     * 1) digest ufficiale dell'asset GitHub ("sha256:<hex>");
     * 2) valore nelle note associato proprio a questo asset
     *    (stessa riga o sua sezione "NomeAsset.apk" seguita dai dati);
     * 3) unico valore globale esplicito "SHA-256: <hex>" non associato
     *    ad altri asset. Valori di altri asset ignorati; più valori
     *    globali distinti = ambiguo -> null, mai il primo.
     * Un hex nudo (senza etichetta) conta solo se associato all'asset:
     * globalmente potrebbe essere un commit hash.
     */
    fun extractSha256(body: String, asset: Asset,
                      allAssets: List<Asset> = emptyList()): String? {
        asset.digest?.let { d ->
            val h = d.trim().removePrefix("sha256:").removePrefix("SHA256:")
                .trim().trim('`').lowercase()
            if (h.matches(Regex("[0-9a-f]{64}"))) return h
            shaRegex.find(d)?.let { return it.groupValues[1].lowercase() }
        }
        // Priorità all'associato all'asset (con o senza etichetta)
        // sul globale: un "SHA-256:" globale non deve coprire l'hex
        // dichiarato sulla riga/nella sezione di questo asset.
        val (chosenExplicit, globalExplicit) =
            collectValues(body, asset, allAssets, shaRegex) {
                it.groupValues[1].lowercase()
            }
        val (chosenBare, _) =
            collectValues(body, asset, allAssets, hex64) {
                it.groupValues[1].lowercase()
            }
        val chosen = chosenExplicit + chosenBare
        if (chosen.isNotEmpty()) return chosen.singleOrNull()
        return globalExplicit.singleOrNull()
    }

    // ---------- Associazione valori <-> asset nelle note ----------
    private data class Mention(val start: Int, val end: Int, val name: String)
    private enum class Assoc { CHOSEN, OTHER, GLOBAL }

    private val apkNameRegex =
        Regex("(?i)[A-Za-z0-9][A-Za-z0-9._%+\\-]*\\.(?:apk|apks|xapk|apkm)\\b")

    private fun normalizeAssetName(name: String): String {
        // I nomi asset GitHub possono comparire URL-encoded nelle note.
        val sb = StringBuilder()
        var i = 0
        while (i < name.length) {
            if (name[i] == '%' && i + 2 < name.length) {
                val hex = name.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) { sb.append(hex.toChar()); i += 3; continue }
            }
            sb.append(name[i]); i++
        }
        return sb.toString().lowercase()
    }

    /** Menzioni di file .apk nelle note: nomi noti + pattern generico. */
    private fun assetMentions(body: String, asset: Asset,
                              allAssets: List<Asset>): List<Mention> {
        val found = mutableListOf<Mention>()
        val known = (listOf(asset) + allAssets).map { it.name }
            .filter { it.isNotEmpty() }.distinctBy { normalizeAssetName(it) }
        for (name in known) {
            var from = 0
            while (true) {
                val idx = body.indexOf(name, from, ignoreCase = true)
                if (idx < 0) break
                found.add(Mention(idx, idx + name.length, name))
                from = idx + name.length
            }
        }
        for (m in apkNameRegex.findAll(body)) {
            // Salta le menzioni generiche già coperte da un nome noto.
            if (found.any { m.range.first >= it.start && m.range.last < it.end })
                continue
            found.add(Mention(m.range.first, m.range.last + 1, m.value))
        }
        return found.sortedBy { it.start }
    }

    private fun lineBounds(body: String, pos: Int): IntRange {
        val start = body.lastIndexOf('\n', pos - 1) + 1
        var end = body.indexOf('\n', pos)
        if (end < 0) end = body.length
        return start until end
    }

    /**
     * A quale asset appartiene un valore a [matchStart]..[matchEnd]:
     * - menzione sulla stessa riga (dentro il match, prima o dopo):
     *   quella più vicina, a parità quella precedente;
     * - altrimenti sezione: ultima riga-titolo con un solo asset
     *   ("## Krylo-beta.apk", "- Krylo-beta.apk:") entro 10 righe,
     *   senza un titolo markdown senza asset in mezzo;
     * - altrimenti GLOBAL (nessuna associazione dichiarata).
     */
    private fun association(body: String, mentions: List<Mention>,
                            chosen: String, matchStart: Int,
                            matchEnd: Int): Assoc {
        fun of(m: Mention) =
            if (normalizeAssetName(m.name) == chosen) Assoc.CHOSEN
            else Assoc.OTHER
        val line = lineBounds(body, matchStart)
        val sameLine = mentions.filter { it.start >= line.first && it.end <= line.last + 1 }
        if (sameLine.isNotEmpty()) {
            val overlapping = sameLine.firstOrNull {
                it.start < matchEnd && it.end > matchStart
            }
            if (overlapping != null) return of(overlapping)
            val before = sameLine.filter { it.end <= matchStart }
                .maxByOrNull { it.end }
            val after = sameLine.filter { it.start >= matchEnd }
                .minByOrNull { it.start }
            val nearest = when {
                before != null && after != null ->
                    if (matchStart - before.end <= after.start - matchEnd)
                        before else after
                else -> before ?: after
            }
            if (nearest != null) return of(nearest)
        }
        // Sezione: risali le righe precedenti.
        var pos = line.first
        var linesBack = 0
        while (pos > 0 && linesBack < 10) {
            val prevEnd = pos - 1
            val prev = lineBounds(body, prevEnd)
            val text = body.substring(prev.first, prev.last + 1)
            val inLine = mentions.filter {
                it.start >= prev.first && it.end <= prev.last + 1
            }
            val stripped = text.trim().trim('#', '-', '*', '>', ' ', '`', ':')
            if (inLine.size == 1 &&
                normalizeAssetName(stripped) ==
                    normalizeAssetName(inLine[0].name)) {
                return of(inLine[0])
            }
            if (text.trimStart().startsWith("#")) break // nuovo titolo
            pos = prev.first
            linesBack++
        }
        return Assoc.GLOBAL
    }

    /**
     * Valore unico per [asset] tra i match di [regex] nelle note.
     * Associati all'asset: devono essere univoci, altrimenti null.
     * Nessun associato: si usa l'unico valore globale distinto
     * (valori di altri asset esclusi); più globali distinti = null.
     */
    /** (valori associati all'asset, valori globali); altri asset esclusi. */
    private fun <T> collectValues(
        body: String, asset: Asset, allAssets: List<Asset>,
        regex: Regex, value: (MatchResult) -> T?
    ): Pair<Set<T>, Set<T>> {
        val mentions = assetMentions(body, asset, allAssets)
        val chosen = normalizeAssetName(asset.name)
        val chosenValues = LinkedHashSet<T>()
        val globalValues = LinkedHashSet<T>()
        for (m in regex.findAll(body)) {
            val v = value(m) ?: continue
            when (association(body, mentions, chosen,
                m.range.first, m.range.last + 1)) {
                Assoc.CHOSEN -> chosenValues.add(v)
                Assoc.GLOBAL -> globalValues.add(v)
                Assoc.OTHER -> Unit // di un altro asset: mai attribuito
            }
        }
        return chosenValues to globalValues
    }

    private fun <T> assetSpecificValue(
        body: String, asset: Asset, allAssets: List<Asset>,
        regex: Regex, value: (MatchResult) -> T?
    ): T? {
        val (chosenValues, globalValues) =
            collectValues(body, asset, allAssets, regex, value)
        if (chosenValues.isNotEmpty()) return chosenValues.singleOrNull()
        return globalValues.singleOrNull()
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
        channel: Channel,
        installedSigner: SignerInfo? = null
    ): Candidate? {
        val installedVer = parseVersion(installedName)
        val candidates = mutableListOf<Candidate>()
        for (rel in releases) {
            if (rel.draft) continue
            // P0: solo release del canale installato.
            if (releaseChannel(rel) != channel) continue
            val asset = chooseApkAsset(rel, channel) ?: continue
            val remoteCode = extractVersionCode(rel.body, asset, rel.assets)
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
            candidates.add(Candidate(rel, asset, remoteCode,
                extractSha256(rel.body, asset, rel.assets), fallback,
                effectiveSignatureChange(rel.body, installedSigner),
                extractExpectedSigner(rel.body)))
        }
        return candidates.sortedWith(
            compareByDescending<Candidate> { if (it.remoteCode != null) 1 else 0 }
                .thenByDescending { it.remoteCode ?: -1 }
                .thenByDescending { parseVersion(it.release.tag)?.let { v -> v[0] * 1000000 + v[1] * 1000 + v[2] } ?: -1 }
                .thenByDescending { it.release.publishedAt }
        ).firstOrNull()
    }


    // ---------- Firma / rotazione chiave (logica pura) ----------
    /**
     * Firmatari di un APK, digest SHA-256 dei certificati.
     * [current]: certificati correnti (apkContentsSigners se
     * hasMultipleSigners, altrimenti ULTIMO elemento di
     * signingCertificateHistory: l'ordine Android è originale ->
     * corrente). [history]: signingCertificateHistory completa in
     * ordine di rotazione (vuota per multi-firmatario o API < 28,
     * dove esiste solo il certificato corrente/legacy).
     * MainActivity deve costruire questo dai SigningInfo: il vecchio
     * confronto tra SET dell'intera history bloccava una rotazione
     * valida (history installata {A} != history update {A,B}).
     */
    data class SignerInfo(
        val current: Set<String>,
        val history: List<String> = emptyList(),
        val multipleSigners: Boolean = false
    )

    private fun normDigests(digests: Collection<String>): List<String> =
        digests.map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    /**
     * true se [candidate] può aggiornare un'app firmata [installed]
     * secondo le regole Android, senza bloccare la rotazione valida:
     * - stessa chiave corrente: ok;
     * - rotazione: la history VERIFICATA del candidato contiene il
     *   certificato corrente installato prima del suo corrente
     *   (proof-of-rotation v3: A -> B aggiorna chi è firmato A,
     *   anche se l'installata era già ruotata A -> B e il candidato
     *   è A -> B -> C);
     * - multi-firmatario: solo set correnti identici (niente rotazione);
     * - chiave diversa senza lineage che includa l'installata: no.
     *   È questo che mantiene separati i canali beta (debug) e
     *   stable (release) anche dopo il download; la separazione
     *   canale in [findUpdate] resta comunque attiva prima.
     * - downgrade di rotazione (installata C, candidato B con
     *   history A -> B): no, C non è nella history del candidato.
     * Dati assenti/vuoti: false (mai proporre alla cieca).
     * Nota: è un pre-controllo; l'installer Android riverifica
     * comunque firma e lineage all'installazione.
     */
    fun signatureCompatible(installed: SignerInfo?,
                            candidate: SignerInfo?): Boolean {
        if (installed == null || candidate == null) return false
        val instCurrent = normDigests(installed.current).toSet()
        val candCurrent = normDigests(candidate.current).toSet()
        if (instCurrent.isEmpty() || candCurrent.isEmpty()) return false
        if (installed.multipleSigners || candidate.multipleSigners ||
            instCurrent.size > 1 || candCurrent.size > 1) {
            return instCurrent == candCurrent
        }
        val inst = instCurrent.single()
        val cand = candCurrent.single()
        if (inst == cand) return true
        val history = normDigests(candidate.history)
        val instIdx = history.indexOf(inst)
        val candIdx = history.lastIndexOf(cand)
        return instIdx >= 0 && candIdx > instIdx
    }

    /**
     * true se [candidate] è firmato dalla chiave attesa [expected]
     * o da una sua rotazione valida (expected nella history prima
     * del corrente). Per i certificati pinnati (plugin ufficiali):
     * sostituisce il confronto set == setOf(pinnato), che una
     * rotazione della chiave plugin bloccherebbe.
     */
    fun signerMatchesExpected(expectedDigest: String,
                              candidate: SignerInfo?): Boolean {
        val expected = expectedDigest.trim().lowercase()
        if (expected.isEmpty() || candidate == null) return false
        return signatureCompatible(
            SignerInfo(current = setOf(expected)), candidate)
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
        val matches = hrefRe.findAll(html).toList()
        for ((idx, m) in matches.withIndex()) {
            val path = m.groupValues[1]
            val name = path.substringAfterLast('/')
            // Digest sha256 dichiarato accanto all'asset, se presente.
            // Finestra chiusa al prossimo asset DIVERSO: senza, un
            // asset senza digest ereditava quello del successivo;
            // link duplicati dello stesso asset non la chiudono.
            val nextDifferent = matches.drop(idx + 1)
                .firstOrNull { it.groupValues[1] != path }
            val windowEnd = minOf(html.length, m.range.first + 4000,
                nextDifferent?.range?.first ?: html.length)
            val window = html.substring(m.range.first, windowEnd)
            val digest = Regex("sha256:([0-9a-f]{64})").find(window)
                ?.groupValues?.get(1)?.let { "sha256:$it" }
            // Dimensione in pagina e' approssimata (MB): size=0, la
            // verifica vera resta SHA-256 + package + versionCode reale.
            out.add(Asset(name = name, url = "https://github.com$path",
                size = 0L, digest = digest))
        }
        // Duplicati stesso URL: tieni quello col digest, se c'è.
        return out.groupBy { it.url }.values
            .map { group -> group.firstOrNull { it.digest != null } ?: group.first() }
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
