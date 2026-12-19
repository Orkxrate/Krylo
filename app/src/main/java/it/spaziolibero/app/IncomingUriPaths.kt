package it.spaziolibero.app

/**
 * Risoluzione puramente testuale degli URI "Apri con" (ACTION_VIEW).
 *
 * Regola prodotto: VIEW apre l'originale, non lo salva in Download.
 * SEND/SEND_MULTIPLE restano l'unico percorso che copia in Download.
 * Qui non si accede al filesystem: MainActivity verifica esistenza,
 * leggibilita', dimensione e blocco dei dati privati prima di aprire.
 * Per file:// MainActivity passa qui il percorso gia' canonicalizzato,
 * cosi' symlink e traversal verso zone private non possono aggirare
 * il controllo testuale sullo storage pubblico.
 */
object IncomingUriPaths {

    /** Unisce [relative] a [root] rifiutando traversal e percorsi assoluti. */
    fun safeJoin(root: String, relative: String): String? {
        val cleanRoot = root.trimEnd('/')
        if (cleanRoot.isEmpty()) return null
        val cleanRelative = relative.replace('\\', '/').trim()
        if (cleanRelative.isEmpty() || cleanRelative.startsWith("/")) return null
        val segments = cleanRelative.split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.isEmpty() || segments.any { it == ".." || it.contains('\u0000') }) return null
        return cleanRoot + "/" + segments.joinToString("/")
    }

    /**
     * Document id di ExternalStorageProvider:
     *  - "primary:Download/file.pdf" -> memoria interna
     *  - "1234-ABCD:Download/file.pdf" -> /storage/1234-ABCD/...
     * L'id volume non puo' contenere separatori o traversal.
     */
    fun externalStorageDocumentPath(documentId: String, primaryRoot: String): String? {
        val separator = documentId.indexOf(':')
        if (separator <= 0) return null
        val volume = documentId.substring(0, separator)
        val relative = documentId.substring(separator + 1)
        if (relative.isEmpty()) return null
        return if (volume.equals("primary", ignoreCase = true)) {
            safeJoin(primaryRoot, relative)
        } else {
            if (!volume.matches(Regex("[A-Za-z0-9._-]+")) || volume == "." || volume == "..") null
            else safeJoin("/storage/$volume", relative)
        }
    }

    /** DownloadsProvider espone talvolta il percorso come "raw:/storage/...". */
    fun downloadsDocumentPath(documentId: String): String? {
        if (!documentId.startsWith("raw:")) return null
        val path = documentId.removePrefix("raw:").trim()
        if (!path.startsWith("/") || path.contains('\u0000')) return null
        if (path.split('/').any { it == ".." }) return null
        return path
    }

    /** MediaDocumentsProvider: "image:123", "video:123", "audio:123", "document:123". */
    fun mediaDocument(documentId: String): Pair<String, Long>? {
        val separator = documentId.lastIndexOf(':')
        if (separator <= 0) return null
        val type = documentId.substring(0, separator).lowercase()
        if (type !in setOf("image", "video", "audio", "document")) return null
        val id = documentId.substring(separator + 1).toLongOrNull() ?: return null
        if (id < 0) return null
        return type to id
    }

    /** Id numerico DownloadsProvider/MediaStore, anche con prefisso msf:. */
    fun numericDocumentId(documentId: String): Long? {
        val raw = documentId.removePrefix("msf:")
        return raw.toLongOrNull()?.takeIf { it >= 0 }
    }

    /** MediaStore RELATIVE_PATH + DISPLAY_NAME sulla memoria primaria. */
    fun relativeMediaPath(relativePath: String?, displayName: String?, primaryRoot: String): String? {
        val name = displayName?.trim().orEmpty()
        if (name.isEmpty() || name.contains('/') || name.contains('\\') ||
            name == "." || name == ".." || name.contains('\u0000')) return null
        val relative = relativePath?.trim().orEmpty().trim('/')
        return if (relative.isEmpty()) safeJoin(primaryRoot, name)
        else safeJoin(primaryRoot, "$relative/$name")
    }

    /**
     * FileShareProvider Krylo: il path dell'URI e' il percorso assoluto;
     * il fallback legacy lo interpretava relativo alla memoria interna.
     */
    fun ownProviderCandidates(uriPath: String?, primaryRoot: String): List<String> {
        val path = uriPath?.trim().orEmpty()
        if (path.isEmpty() || path.contains('\u0000') ||
            path.split('/').any { it == ".." }) return emptyList()
        val candidates = mutableListOf<String>()
        if (path.startsWith("/")) candidates.add(path)
        if (!path.startsWith(primaryRoot.trimEnd('/') + "/")) {
            safeJoin(primaryRoot, path.removePrefix("/"))?.let { candidates.add(it) }
        }
        return candidates.distinct()
    }

    /**
     * Vero solo per storage pubblico/condiviso Android. Il percorso deve
     * essere gia' canonicalizzato dal chiamante: un symlink in Download
     * verso /data/... arriva qui come /data/... e viene rifiutato.
     * Anche Android/data|obb del package Krylo e' privato, pur stando
     * fisicamente sulla memoria condivisa.
     */
    fun isPublicStoragePath(canonicalPath: String, packageName: String): Boolean {
        val path = canonicalPath.trim()
        if (!path.startsWith("/") || path.contains('\u0000')) return false
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.size < 2 || segments.any { it == "." || it == ".." }) return false
        // Dati esterni privati di Krylo: mai apribili via file://.
        for (i in 0 until segments.size - 2) {
            if (segments[i] == "Android" &&
                (segments[i + 1] == "data" || segments[i + 1] == "obb") &&
                segments[i + 2] == packageName) return false
        }
        return when {
            // Alias storico della memoria primaria.
            segments[0] == "sdcard" -> segments.size >= 2
            segments[0] == "mnt" && segments.getOrNull(1) == "sdcard" ->
                segments.size >= 3
            segments[0] == "mnt" && segments.getOrNull(1) == "media_rw" ->
                segments.size >= 4 && isVolumeId(segments[2])
            segments[0] == "storage" && segments.getOrNull(1) == "emulated" ->
                segments.size >= 4 && segments[2].all { it.isDigit() }
            segments[0] == "storage" ->
                segments.size >= 3 && isVolumeId(segments[1]) &&
                    segments[1] != "emulated" && segments[1] != "self"
            else -> false
        }
    }

    private fun isVolumeId(volume: String): Boolean =
        volume.matches(Regex("[A-Za-z0-9._-]+")) && volume != "." && volume != ".."
}
