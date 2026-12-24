package it.spaziolibero.app

/**
 * Albero navigabile di un archivio.
 *
 * Le voci ZIP spesso non dichiarano le cartelle intermedie: vengono
 * derivate dai percorsi. Le cartelle esplicite vuote restano visibili,
 * i file duplicati restano righe separate (entryIndex li distingue) e
 * i percorsi con ".." non vengono mai trasformati in navigazione.
 */
object ArchiveBrowser {
    data class Node(
        val name: String,
        val path: String,
        val isDirectory: Boolean,
        val size: Long,
        val fileCount: Int,
        val entryIndex: Int?,
        /** Voce symlink/speciale: mai creata in estrazione, solo segnalata. */
        val isSymlink: Boolean = false
    )

    data class Tree(
        val children: Map<String, List<Node>>,
        val skippedUnsafe: Int
    ) {
        fun at(path: String): List<Node> = children[path].orEmpty()
    }

    /** Stack dei percorsi: back() torna al padre, false solo alla radice. */
    class Navigation {
        private val stack = mutableListOf("")
        val current: String get() = stack.last()
        val depth: Int get() = stack.size - 1
        fun enter(path: String) {
            if (path.isNotEmpty() && path != current) stack.add(path)
        }
        fun back(): Boolean {
            if (stack.size <= 1) return false
            stack.removeAt(stack.lastIndex)
            return true
        }
    }

    private class FolderAgg {
        var size: Long = 0
        var fileCount: Int = 0
    }

    fun build(entries: List<ArchiveZip.Entry>): Tree {
        val folders = linkedMapOf<String, FolderAgg>()
        val filesByParent = mutableMapOf<String, MutableList<Node>>()
        var skippedUnsafe = 0

        fun ensureFolder(path: String) {
            if (path.isNotEmpty() && path !in folders) folders[path] = FolderAgg()
        }

        entries.forEachIndexed { index, entry ->
            val raw = entry.name.replace('\\', '/')
            val segments = raw.split('/').filter { it.isNotEmpty() && it != "." }
            if (segments.isEmpty() || segments.any { it == ".." || it.indexOf('\u0000') >= 0 }) {
                skippedUnsafe++
                return@forEachIndexed
            }
            val isDir = entry.isDirectory || raw.endsWith("/")
            if (isDir) {
                // Cartella esplicita e tutti i suoi antenati.
                for (end in 1..segments.size) {
                    ensureFolder(segments.take(end).joinToString("/"))
                }
            } else {
                val parentSegments = segments.dropLast(1)
                for (end in 1..parentSegments.size) {
                    val folderPath = parentSegments.take(end).joinToString("/")
                    ensureFolder(folderPath)
                    val agg = folders.getValue(folderPath)
                    agg.fileCount++
                    if (entry.size > 0) agg.size += entry.size
                }
                val parent = parentSegments.joinToString("/")
                val path = segments.joinToString("/")
                filesByParent.getOrPut(parent) { mutableListOf() }.add(
                    Node(
                        name = segments.last(),
                        path = path,
                        isDirectory = false,
                        size = entry.size,
                        fileCount = 0,
                        entryIndex = index,
                        isSymlink = entry.isSymlink || entry.isSpecialFile
                    )
                )
            }
        }

        val children = mutableMapOf<String, MutableList<Node>>()
        for ((path, agg) in folders) {
            val parent = path.substringBeforeLast('/', "")
            children.getOrPut(parent) { mutableListOf() }.add(
                Node(
                    name = path.substringAfterLast('/'),
                    path = path,
                    isDirectory = true,
                    size = agg.size,
                    fileCount = agg.fileCount,
                    entryIndex = null
                )
            )
        }
        for ((parent, files) in filesByParent) {
            children.getOrPut(parent) { mutableListOf() }.addAll(files)
        }
        val sorted = children.mapValues { (_, nodes) ->
            nodes.sortedWith(
                compareBy<Node> { if (it.isDirectory) 0 else 1 }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.entryIndex ?: -1 }
            )
        }
        return Tree(sorted, skippedUnsafe)
    }
}
