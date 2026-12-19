package it.spaziolibero.app

/** Logica pura navigazione percorsi (testabile su JVM): breadcrumb veri,
 *  risoluzione percorso scritto dall'utente, match ricerca nome+percorso. */
object PathNav {
    /** /storage/emulated/0/Download -> ["/" to "/", "storage" to "/storage",
     *  "emulated" to "/storage/emulated", "0" to "/storage/emulated/0",
     *  "Download" to "/storage/emulated/0/Download"] */
    fun segments(path: String): List<Pair<String, String>> {
        val out = mutableListOf("/" to "/")
        var acc = ""
        for (part in path.split("/").filter { it.isNotEmpty() }) {
            acc += "/$part"
            out.add(part to acc)
        }
        return out
    }

    /** Percorso scritto: assoluto o relativo alla cartella corrente,
     *  normalizza "." e ".." senza uscire sopra "/". */
    fun resolve(input: String, current: String): String {
        val raw = input.trim()
        if (raw.isEmpty()) return current
        val base = if (raw.startsWith("/")) raw else current.trimEnd('/') + "/" + raw
        val parts = mutableListOf<String>()
        for (p in base.split("/")) when (p) {
            "", "." -> {}
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
            else -> parts.add(p)
        }
        return "/" + parts.joinToString("/")
    }

    fun matches(name: String, path: String, query: String): Boolean {
        val q = query.trim()
        return q.isNotEmpty() && (name.contains(q, ignoreCase = true) ||
            path.contains(q, ignoreCase = true))
    }
}
