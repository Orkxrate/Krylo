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

    /** Estensione nota per un MIME type, null se sconosciuto/non sicuro. */
    fun extensionForMime(mimeType: String?): String? {
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase()
            ?: return null
        return when (mime) {
            "application/vnd.android.package-archive", "application/x-apk" -> "apk"
            "application/pdf" -> "pdf"
            "application/zip", "application/x-zip-compressed" -> "zip"
            "application/x-rar-compressed", "application/vnd.rar" -> "rar"
            "application/x-7z-compressed" -> "7z"
            "application/x-tar" -> "tar"
            "application/gzip", "application/x-gzip" -> "gz"
            "application/x-xz" -> "xz"
            "application/json" -> "json"
            "application/xml", "text/xml" -> "xml"
            "application/javascript", "text/javascript" -> "js"
            "application/octet-stream" -> null // generico: non inventare
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/bmp" -> "bmp"
            "image/svg+xml" -> "svg"
            "audio/mpeg" -> "mp3"
            "audio/ogg" -> "ogg"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/mp4", "audio/x-m4a" -> "m4a"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/x-matroska" -> "mkv"
            "text/plain" -> "txt"
            "text/html" -> "html"
            "text/csv" -> "csv"
            else -> null
        }
    }

    /**
     * Nome sicuro per un file in ingresso. Se il nome dichiarato
     * manca o non resta nulla dopo la pulizia (separatori, controlli,
     * solo punti), il fallback e' il nome NEUTRO "file" con
     * l'estensione ricavata dal MIME type ("file.pdf"), mai un nome
     * che presume il contenuto ("app.apk", "archivio.zip"). Un nome
     * presente viene ripulito ma non rinominato: niente estensione
     * aggiunta a un nome gia' dato.
     */
    fun neutralIncomingName(displayName: String?, mimeType: String?): String {
        val base = (displayName ?: "").replace('\\', '/')
            .substringAfterLast('/').trim()
        // Solo estensione (".pdf"): nome mancante, tieni l'estensione.
        val onlyExt = Regex("^\\.([A-Za-z0-9]{1,10})$").matchEntire(base)
            ?.groupValues?.get(1)?.lowercase()
        if (onlyExt != null) return "file.$onlyExt"
        var name = base.replace(Regex("[\\u0000-\\u001f\\u007f]"), "")
            .trim('.', ' ')
        if (name.isEmpty() || name == "." || name == "..") {
            val ext = onlyExt ?: extensionForMime(mimeType)
            return if (ext != null) "file.$ext" else "file"
        }
        if (name.length > 180) {
            val ext = name.substringAfterLast('.', "")
            name = if (ext.isNotEmpty() && ext.length <= 10) {
                name.take(180 - ext.length - 1) + "." + ext
            } else {
                name.take(180)
            }
        }
        return name
    }
}
