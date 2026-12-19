package it.spaziolibero.app

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import java.util.UUID

/**
 * Operazioni file conservative per incolla/cestino/ripristino.
 *
 * Regole P0:
 * - mai cancellare la destinazione prima che una copia staging sia completa
 *   e verificata (albero, dimensioni e SHA-256 dei file);
 * - mai copiare una cartella dentro se stessa o sopra la sorgente;
 * - i nomi liberi nel cestino/ripristino sono scelti e committati sotto lo
 *   stesso lock, senza sovrascrivere un file arrivato nel frattempo;
 * - symlink trattati come symlink: non si segue mai il target cancellando.
 */
object SafeFileOps {
    private val lock = Any()

    data class PasteResult(
        val committed: Boolean,
        val dest: File? = null,
        val sourceRemoved: Boolean = false,
        val alreadyThere: Boolean = false
    )

    fun canonical(file: File): File = try {
        file.canonicalFile
    } catch (_: Exception) {
        file.absoluteFile
    }

    /** true se [child] coincide con [parent] o sta dentro [parent]. */
    fun isSameOrInside(child: File, parent: File): Boolean {
        val c = canonical(child).path
        val p = canonical(parent).path
        return c == p || c.startsWith(p.trimEnd(File.separatorChar) + File.separator)
    }

    fun existsNoFollow(file: File): Boolean =
        Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    fun isSymlink(file: File): Boolean = Files.isSymbolicLink(file.toPath())

    fun deleteTree(file: File): Boolean {
        return try {
            if (!existsNoFollow(file)) return true
            if (isSymlink(file) || !file.isDirectory) {
                Files.deleteIfExists(file.toPath())
                return !existsNoFollow(file)
            }
            var ok = true
            file.listFiles()?.forEach { if (!deleteTree(it)) ok = false }
            Files.deleteIfExists(file.toPath())
            ok && !existsNoFollow(file)
        } catch (_: Exception) {
            false
        }
    }

    fun sha256(file: File): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read > 0) digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        } catch (_: Exception) {
            null
        }
    }

    /** Confronto ricorsivo completo: nomi, tipi, target symlink, size e hash. */
    fun verifyTree(source: File, copy: File): Boolean {
        return try {
            if (!existsNoFollow(source) || !existsNoFollow(copy)) return false
            val sourceLink = isSymlink(source)
            val copyLink = isSymlink(copy)
            if (sourceLink || copyLink) {
                return sourceLink && copyLink &&
                    Files.readSymbolicLink(source.toPath()) == Files.readSymbolicLink(copy.toPath())
            }
            if (source.isDirectory != copy.isDirectory) return false
            if (source.isDirectory) {
                val sourceChildren = source.listFiles()?.associateBy { it.name } ?: return false
                val copyChildren = copy.listFiles()?.associateBy { it.name } ?: return false
                if (sourceChildren.keys != copyChildren.keys) return false
                sourceChildren.all { (name, child) ->
                    verifyTree(child, copyChildren.getValue(name))
                }
            } else {
                source.length() == copy.length() &&
                    sha256(source)?.let { it == sha256(copy) } == true
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Copia ricorsiva in [dest], che non deve esistere. In caso di errore o
     * verifica fallita rimuove la copia parziale e restituisce false.
     */
    fun copyTreeVerified(source: File, dest: File): Boolean {
        if (!existsNoFollow(source) || existsNoFollow(dest)) return false
        val copied = try {
            copyTree(source, dest)
        } catch (_: Exception) {
            false
        }
        if (!copied || !verifyTree(source, dest)) {
            deleteTree(dest)
            return false
        }
        return true
    }

    private fun copyTree(source: File, dest: File): Boolean {
        if (isSymlink(source)) {
            val target = Files.readSymbolicLink(source.toPath())
            Files.createSymbolicLink(dest.toPath(), target)
            return true
        }
        if (source.isDirectory) {
            if (!dest.mkdirs() && !dest.isDirectory) return false
            val children = source.listFiles() ?: return false
            for (child in children) {
                if (!copyTree(child, File(dest, child.name))) return false
            }
            dest.setLastModified(source.lastModified())
            return true
        }
        dest.parentFile?.mkdirs()
        Files.copy(source.toPath(), dest.toPath())
        dest.setLastModified(source.lastModified())
        return dest.length() == source.length()
    }

    private fun uniqueName(dir: File, preferred: String, reserved: Set<String> = emptySet()): String {
        val cleanPreferred = preferred.ifBlank { "file" }
        fun taken(name: String): Boolean =
            reserved.any { it.equals(name, ignoreCase = true) } ||
                existsNoFollow(File(dir, name))
        if (!taken(cleanPreferred)) return cleanPreferred
        val dot = cleanPreferred.lastIndexOf('.')
        val base = if (dot > 0) cleanPreferred.substring(0, dot) else cleanPreferred
        val ext = if (dot > 0) cleanPreferred.substring(dot) else ""
        var i = 1
        while (true) {
            val candidate = "$base ($i)$ext"
            if (!taken(candidate)) return candidate
            i++
        }
    }

    private fun stagingFile(dir: File, prefix: String): File {
        while (true) {
            val candidate = File(dir, ".krylo-$prefix-${UUID.randomUUID()}.tmp")
            if (!existsNoFollow(candidate)) return candidate
        }
    }

    /**
     * Commit di uno staging già verificato.
     *
     * Senza overwrite usa CREATE_NEW/rename no-replace tramite Files.move
     * senza REPLACE_EXISTING: se il nome viene occupato nel frattempo fallisce
     * e il chiamante può riprovare con un altro nome.
     *
     * Con overwrite sposta prima la vecchia destinazione in backup, poi lo
     * staging al suo posto; se il secondo rename fallisce ripristina il backup.
     * Il backup viene cancellato solo dopo il commit riuscito.
     */
    private fun commitStaging(staging: File, dest: File, overwrite: Boolean): Boolean {
        val dir = dest.parentFile ?: return false
        if (!existsNoFollow(staging)) return false
        if (!overwrite) {
            return try {
                Files.move(staging.toPath(), dest.toPath())
                existsNoFollow(dest) && !existsNoFollow(staging)
            } catch (_: Exception) {
                false
            }
        }
        if (!existsNoFollow(dest)) {
            return try {
                Files.move(staging.toPath(), dest.toPath())
                existsNoFollow(dest)
            } catch (_: Exception) {
                false
            }
        }
        val backup = stagingFile(dir, "backup")
        return try {
            Files.move(dest.toPath(), backup.toPath())
            try {
                Files.move(staging.toPath(), dest.toPath())
            } catch (e: Exception) {
                // Rollback: la vecchia destinazione deve tornare al suo posto.
                if (!existsNoFollow(dest) && existsNoFollow(backup)) {
                    Files.move(backup.toPath(), dest.toPath())
                }
                throw e
            }
            // Commit riuscito: solo ora il vecchio contenuto può sparire.
            // Se la pulizia del backup fallisce resta un file nascosto, ma
            // la nuova destinazione è integra e non va dichiarata fallita.
            deleteTree(backup)
            existsNoFollow(dest)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Incolla un elemento in [destDir]. La sorgente tagliata viene rimossa
     * solo dopo commit verificato. Se la rimozione sorgente fallisce,
     * committed=true ma sourceRemoved=false: il chiamante non deve riprovare
     * lo stesso incolla creando duplicati.
     */
    fun pasteOne(
        source: File,
        destDir: File,
        overwrite: Boolean,
        isCut: Boolean,
        preferredName: String = source.name,
        reservedNames: Set<String> = emptySet()
    ): PasteResult = synchronized(lock) {
        try {
            if (!existsNoFollow(source)) return@synchronized PasteResult(false)
            if (!destDir.exists()) destDir.mkdirs()
            if (!destDir.isDirectory) return@synchronized PasteResult(false)

            // Cartella dentro se stessa (o in una sua sottocartella): vietata.
            if (source.isDirectory && !isSymlink(source) && isSameOrInside(destDir, source)) {
                return@synchronized PasteResult(false)
            }

            val sameParent = canonical(destDir) == canonical(source.parentFile ?: source)
            val sameName = preferredName.equals(source.name, ignoreCase = false)
            if (sameParent && sameName && isCut) {
                return@synchronized PasteResult(
                    committed = true,
                    dest = source,
                    sourceRemoved = true,
                    alreadyThere = true
                )
            }

            // Copia su se stesso: mai overwrite della sorgente, nome libero.
            val selfCopy = sameParent && sameName && !isCut
            val destName = if (overwrite && !selfCopy) {
                preferredName
            } else {
                uniqueName(destDir, preferredName, reservedNames)
            }
            val dest = File(destDir, destName)
            if (isSameOrInside(dest, source) && canonical(dest) == canonical(source)) {
                return@synchronized PasteResult(false)
            }

            val staging = stagingFile(destDir, "paste")
            if (!copyTreeVerified(source, staging)) {
                deleteTree(staging)
                return@synchronized PasteResult(false)
            }
            if (!commitStaging(staging, dest, overwrite && !selfCopy)) {
                deleteTree(staging)
                return@synchronized PasteResult(false)
            }

            val removed = if (isCut) deleteTree(source) else false
            PasteResult(
                committed = true,
                dest = dest,
                sourceRemoved = removed
            )
        } catch (_: Exception) {
            PasteResult(false)
        }
    }

    /**
     * Sposta in [destDir] con nome libero, senza mai sovrascrivere.
     * Usato da cestino, migrazione cestino e ripristino.
     *
     * Prima tenta rename diretto verso staging unico nella destinazione;
     * se non è possibile (filesystem diversi) copia ricorsivamente con
     * verifica completa e cancella la sorgente solo dopo il commit.
     * Restituisce la destinazione finale o null senza lasciare parziali
     * con nome definitivo.
     */
    fun moveToUnique(source: File, destDir: File, preferredName: String = source.name): File? =
        synchronized(lock) {
            try {
                if (!existsNoFollow(source)) return@synchronized null
                if (!destDir.exists()) destDir.mkdirs()
                if (!destDir.isDirectory) return@synchronized null
                if (source.isDirectory && !isSymlink(source) && isSameOrInside(destDir, source)) {
                    return@synchronized null
                }
                // Già nella cartella di destinazione con quel nome: niente da fare.
                val directDest = File(destDir, preferredName)
                if (canonical(directDest) == canonical(source)) return@synchronized source

                val staging = stagingFile(destDir, "move")
                var stagedByRename = false
                try {
                    Files.move(source.toPath(), staging.toPath())
                    stagedByRename = true
                } catch (_: Exception) {
                    stagedByRename = false
                }
                if (!stagedByRename) {
                    if (!copyTreeVerified(source, staging)) {
                        deleteTree(staging)
                        return@synchronized null
                    }
                }

                // Scelta nome + commit sotto lock. Se un processo esterno
                // occupa il nome tra scelta e rename, riprova con altro nome.
                var attempts = 0
                while (attempts < 100) {
                    attempts++
                    val dest = File(destDir, uniqueName(destDir, preferredName))
                    if (commitStaging(staging, dest, overwrite = false)) {
                        if (!stagedByRename && !deleteTree(source)) {
                            // Destinazione integra ma sorgente non rimossa:
                            // non dichiarare successo pieno, però non perdere
                            // la copia committata. Il chiamante la tratta come
                            // fallimento e l'utente vede entrambe le copie.
                            return@synchronized null
                        }
                        return@synchronized dest
                    }
                    if (!existsNoFollow(staging)) break
                }

                // Commit mai riuscito: rimetti a posto la sorgente se era
                // stata rinominata in staging, altrimenti cancella la copia.
                if (stagedByRename) {
                    if (!existsNoFollow(source)) {
                        try {
                            Files.move(staging.toPath(), source.toPath())
                        } catch (_: Exception) {
                            // Lascia lo staging: è l'unica copia, non cancellarla.
                        }
                    }
                } else {
                    deleteTree(staging)
                }
                null
            } catch (_: Exception) {
                null
            }
        }

    /** Sposta sostituendo in modo atomico (backup/rollback), per usi mirati. */
    fun moveReplacing(source: File, dest: File): Boolean = synchronized(lock) {
        try {
            val dir = dest.parentFile ?: return@synchronized false
            if (!existsNoFollow(source)) return@synchronized false
            if (!dir.exists()) dir.mkdirs()
            if (!dir.isDirectory) return@synchronized false
            if (canonical(source) == canonical(dest)) return@synchronized true
            val staging = stagingFile(dir, "replace")
            if (!copyTreeVerified(source, staging)) {
                deleteTree(staging)
                return@synchronized false
            }
            if (!commitStaging(staging, dest, overwrite = true)) {
                deleteTree(staging)
                return@synchronized false
            }
            deleteTree(source)
        } catch (_: Exception) {
            false
        }
    }
    /** Nome libero (case-insensitive) in [dir], senza riservarlo. */
    fun freeName(dir: File, preferred: String): String = synchronized(lock) { uniqueName(dir, preferred) }

    /** Commit no-overwrite di uno staging file nella stessa cartella. */
    fun commitStagingToUnique(staging: File, destDir: File, preferredName: String): File? =
        synchronized(lock) {
            var attempts = 0
            while (attempts < 100) {
                attempts++
                val dest = File(destDir, uniqueName(destDir, preferredName))
                if (commitStaging(staging, dest, overwrite = false)) return@synchronized dest
                if (!existsNoFollow(staging)) break
            }
            null
        }

    /**
     * Scrive uno stream in [destDir] con nome univoco: staging `.part`,
     * limite byte/spazio, fsync e rename senza sovrascrittura. In caso di
     * errore/limite rimuove il parziale e restituisce null.
     */
    fun writeStreamToUnique(
        input: InputStream,
        destDir: File,
        preferredName: String,
        maxBytes: Long
    ): File? = synchronized(lock) {
        if (maxBytes < 0) return@synchronized null
        try {
            if (!destDir.exists()) destDir.mkdirs()
            if (!destDir.isDirectory) return@synchronized null
            val usable = try { destDir.usableSpace } catch (_: Exception) { 0L }
            val reserve = 64L * 1024 * 1024
            val spaceCap = if (usable > reserve) usable - reserve else 0L
            val cap = minOf(maxBytes, spaceCap)
            if (cap <= 0L) return@synchronized null
            var staging: File
            do {
                staging = File(destDir, ".krylo-incoming-${UUID.randomUUID()}.part")
            } while (existsNoFollow(staging))
            var total = 0L
            try {
                FileOutputStream(staging).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        total += read
                        if (total > cap) throw IllegalStateException("incoming too large")
                        out.write(buffer, 0, read)
                    }
                    out.flush()
                    try { out.channel.force(true) } catch (_: Exception) { }
                }
            } catch (_: Exception) {
                deleteTree(staging)
                return@synchronized null
            }
            val dest = commitStagingToUnique(staging, destDir, preferredName)
            if (dest == null) deleteTree(staging)
            dest
        } catch (_: Exception) {
            null
        }
    }

}
