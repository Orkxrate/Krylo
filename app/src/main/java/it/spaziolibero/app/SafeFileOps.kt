package it.spaziolibero.app

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Base64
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
        val alreadyThere: Boolean = false,
        /**
         * true se il rename diretto non era possibile perche' sorgente e
         * destinazione stanno su filesystem/volumi diversi e l'operazione
         * e' riuscita copiando (verifica completa) invece di rinominare.
         * Esito distinto dal rename: inode/permissions/hardlink non sono
         * preservati, il chiamante puo' segnalarlo.
         */
        val crossVolumeCopy: Boolean = false,
        /**
         * Codice di rifiuto esplicito quando committed=false per una
         * regola di sicurezza (vedi costanti REFUSAL_*), null per gli
         * altri fallimenti (I/O, permessi). Un rifiuto NON va ritentato
         * con un percorso privilegiato: e' la destinazione a essere
         * vietata, non un problema di permessi.
         */
        val refusal: String? = null
    )

    /** Esito dettagliato di moveToUnique/moveReplacing. */
    data class MoveResult(
        val dest: File? = null,
        val crossVolumeCopy: Boolean = false,
        val refusal: String? = null
    ) {
        val committed: Boolean get() = dest != null
    }

    // Codici di rifiuto P0 (destinazione vietata, mai ritentare da root).
    const val REFUSAL_DEST_IS_SOURCE = "dest_is_source"
    const val REFUSAL_DEST_IS_ANCESTOR = "dest_is_ancestor_of_source"
    const val REFUSAL_DEST_INSIDE_SOURCE = "dest_inside_source"
    const val REFUSAL_DEST_DIR_INSIDE_SOURCE = "dest_dir_inside_source"
    const val REFUSAL_INVALID_DEST_NAME = "invalid_dest_name"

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

    /** true se [ancestor] coincide con [file] o e' un suo antenato. */
    fun isAncestorOrSame(ancestor: File, file: File): Boolean =
        isSameOrInside(file, ancestor)

    /**
     * Controllo puro P0 su una destinazione gia' risolta (nome effettivo,
     * non la cartella): ritorna il codice di rifiuto se scrivere su
     * [dest] distruggerebbe o ingloberebbe [source], null se e' lecito.
     *
     * - dest == source: overwrite su se stesso;
     * - dest antenato di source (es. incolla /a/b/c.txt con overwrite
     *   su /a/b): il commit sposterebbe in backup l'intero antenato,
     *   sorgente inclusa, e poi lo cancellerebbe;
     * - dest dentro source (cartella copiata in una sua sottocartella).
     *
     * Da usare anche nel percorso privilegiato (root/Shizuku) PRIMA di
     * qualsiasi cp/mv: un rifiuto qui non e' un problema di permessi e
     * non deve mai essere aggirato con privilegi maggiori.
     * Il confronto e' su percorsi canonicalizzati: symlink e ".." che
     * puntano alla sorgente o a un suo antenato vengono riconosciuti.
     */
    fun overwriteRefusal(source: File, dest: File): String? {
        val src = canonical(source).path
        val dst = canonical(dest).path
        if (dst == src) return REFUSAL_DEST_IS_SOURCE
        val dstPrefix = dst.trimEnd(File.separatorChar) + File.separator
        if (src.startsWith(dstPrefix)) return REFUSAL_DEST_IS_ANCESTOR
        val srcPrefix = src.trimEnd(File.separatorChar) + File.separator
        if (dst.startsWith(srcPrefix)) return REFUSAL_DEST_INSIDE_SOURCE
        return null
    }

    /**
     * true/false se [a] e [b] stanno sullo stesso filesystem, null se
     * non determinabile. Serve a distinguere il fallback copia
     * cross-volume da un rename fallito per altri motivi.
     */
    fun sameFileStore(a: File, b: File): Boolean? = try {
        Files.getFileStore(canonical(a).toPath()) ==
            Files.getFileStore(canonical(b).toPath())
    } catch (_: Exception) {
        null
    }

    private fun isCrossVolume(source: File, destDir: File): Boolean =
        sameFileStore(source, destDir) == false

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
            // listFiles null = cartella illeggibile: non dichiarare successo.
            // I figli symlink ricadono nel ramo sopra: si cancella il link,
            // mai il target (verificato da test su file/cartella esterni).
            val children = file.listFiles()
            if (children == null) ok = false
            children?.forEach { if (!deleteTree(it)) ok = false }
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
        // Mai copiare dentro se stessi o sopra un antenato della
        // sorgente (ricorsione infinita / distruzione dell'albero).
        if (overwriteRefusal(source, dest) != null) return false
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
        // Un nome con separatori/".." non deve mai uscire da [dir]:
        // ripiega sul nome neutro invece di costruire un percorso.
        val cleanPreferred = if (validDestName(preferred)) preferred else "file"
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

    // Backup di overwrite: il nome di destinazione e' codificato nel nome
    // del backup (Base64 URL-safe), cosi' dopo un crash lo sweeper sa dove
    // ripristinarlo senza sidecar. Nomi troppo lunghi per il filesystem:
    // nome legacy + sidecar ".meta" scritto (e fsync) PRIMA di spostare la
    // destinazione nel backup. Backup senza nome decodificabile/meta
    // (legacy o root) = ambiguo: lo sweeper non lo cancella mai.
    private const val BACKUP_PREFIX = ".krylo-backup-"
    private const val BACKUP_ENCODED_MAX = 160

    private fun isBackupName(name: String): Boolean =
        name.startsWith(BACKUP_PREFIX) || name.startsWith(".krylo-root-backup-")

    private fun validDestName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." &&
            !name.contains('/') && !name.contains('\\') && !name.contains('\u0000')

    /** Sidecar con il nome di destinazione di un backup. Per MainActivity (path root). */
    fun writeBackupMeta(backup: File, destName: String): Boolean {
        if (!validDestName(destName)) return false
        return try {
            FileOutputStream(File(backup.parentFile, backup.name + ".meta")).use { out ->
                out.write(destName.toByteArray(Charsets.UTF_8))
                out.flush()
                try { out.channel.force(true) } catch (_: Exception) { }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Nome di destinazione codificato nel backup o nel suo sidecar; null se ambiguo. */
    fun backupDestName(backup: File): String? {
        val name = backup.name
        if (name.startsWith(BACKUP_PREFIX) && name.endsWith(".tmp")) {
            val body = name.removePrefix(BACKUP_PREFIX).removeSuffix(".tmp")
            val dot = body.lastIndexOf('.')
            if (dot > 0) {
                try {
                    val decoded = String(
                        Base64.getUrlDecoder().decode(body.substring(0, dot)),
                        Charsets.UTF_8
                    )
                    if (validDestName(decoded)) return decoded
                } catch (_: Exception) { }
            }
        }
        val meta = File(backup.parentFile, name + ".meta")
        if (meta.isFile && !isSymlink(meta) && meta.length() in 1..4096) {
            try {
                val decoded = meta.readText(Charsets.UTF_8).trim()
                if (validDestName(decoded)) return decoded
            } catch (_: Exception) { }
        }
        return null
    }

    /** Crea nome backup per [dest]; ritorna backup + eventuale sidecar gia' scritto. */
    private fun newBackupFile(dir: File, dest: File): Pair<File, File?> {
        val encoded = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(dest.name.toByteArray(Charsets.UTF_8))
        while (true) {
            if (encoded.length <= BACKUP_ENCODED_MAX) {
                val candidate = File(dir, "$BACKUP_PREFIX$encoded.${UUID.randomUUID()}.tmp")
                if (!existsNoFollow(candidate)) return candidate to null
            } else {
                val candidate = File(dir, "$BACKUP_PREFIX${UUID.randomUUID()}.tmp")
                if (!existsNoFollow(candidate)) {
                    val meta = File(dir, candidate.name + ".meta")
                    if (!existsNoFollow(meta) && writeBackupMeta(candidate, dest.name)) {
                        return candidate to meta
                    }
                    deleteTree(meta)
                }
            }
        }
    }

    private fun deleteBackupAndMeta(backup: File, meta: File?) {
        deleteTree(backup)
        if (meta != null && !existsNoFollow(backup)) deleteTree(meta)
    }

    /**
     * Rename atomico sorgente -> staging unico in [destDir]. ATOMIC_MOVE
     * riesce solo come rename vero (stesso filesystem): se non e'
     * possibile lancia e si torna null, senza copie parziali. Il nome
     * staging e' un UUID pre-verificato libero; il commit successivo
     * verso il nome definitivo e' no-replace (commitStaging).
     */
    private fun tryAtomicRenameToStaging(source: File, destDir: File, prefix: String): File? {
        val staging = stagingFile(destDir, prefix)
        return try {
            Files.move(source.toPath(), staging.toPath(), StandardCopyOption.ATOMIC_MOVE)
            if (existsNoFollow(staging) && !existsNoFollow(source)) staging else null
        } catch (_: Exception) {
            // Spostato nonostante l'eccezione: lo staging e' l'unica copia.
            if (existsNoFollow(staging) && !existsNoFollow(source)) staging else null
        }
    }

    /**
     * Ultima spiaggia se un rollback fallisce: rinomina lo staging (unica
     * copia) in backup codificato per [original], cosi' lo sweeper puo'
     * ripristinarlo invece di rimuoverlo come residuo .tmp vecchio.
     */
    private fun rescueAsBackup(staging: File, original: File): Boolean {
        val dir = original.parentFile ?: return false
        return try {
            val (backup, meta) = newBackupFile(dir, original)
            try {
                Files.move(staging.toPath(), backup.toPath())
                existsNoFollow(backup)
            } catch (e: Exception) {
                if (meta != null && !existsNoFollow(backup)) deleteTree(meta)
                throw e
            }
        } catch (_: Exception) {
            false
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
        val (backup, meta) = newBackupFile(dir, dest)
        return try {
            Files.move(dest.toPath(), backup.toPath())
            try {
                // No-replace: se un processo esterno ha ricreato dest nella
                // finestra, si fallisce senza sovrascriverlo; il backup
                // resta (nome codificato/meta) e lo sweeper lo segnala
                // come ambiguo invece di cancellarlo.
                Files.move(staging.toPath(), dest.toPath())
            } catch (e: Exception) {
                // Rollback: la vecchia destinazione deve tornare al suo posto.
                if (!existsNoFollow(dest) && existsNoFollow(backup)) {
                    Files.move(backup.toPath(), dest.toPath())
                    if (meta != null && !existsNoFollow(backup)) deleteTree(meta)
                }
                throw e
            }
            // Commit riuscito: solo ora il vecchio contenuto può sparire.
            // Se la pulizia del backup fallisce resta un file nascosto, ma
            // la nuova destinazione è integra e non va dichiarata fallita.
            deleteBackupAndMeta(backup, meta)
            existsNoFollow(dest)
        } catch (_: Exception) {
            // Backup mai creato: il sidecar orfano non serve.
            if (meta != null && !existsNoFollow(backup)) deleteTree(meta)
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
                return@synchronized PasteResult(
                    false, refusal = REFUSAL_DEST_DIR_INSIDE_SOURCE
                )
            }
            // Con overwrite il nome preferito diventa il percorso vero:
            // separatori/".." lo farebbero uscire da destDir (e potrebbe
            // puntare alla sorgente o a un suo antenato). Rifiuto.
            if (overwrite && !validDestName(preferredName)) {
                return@synchronized PasteResult(
                    false, refusal = REFUSAL_INVALID_DEST_NAME
                )
            }

            val sameParent = canonical(destDir) == canonical(source.parentFile ?: source)
            val sameName = preferredName.equals(source.name, ignoreCase = false)
            if (sameParent && sameName && isCut) {
                // Taglia/incolla dove sta gia': no-op, nessun overwrite.
                return@synchronized PasteResult(
                    committed = true,
                    dest = source,
                    sourceRemoved = true,
                    alreadyThere = true
                )
            }

            // Copia su se stesso senza overwrite: nome libero, come prima.
            // Con overwrite e' un rifiuto esplicito (dest == sorgente),
            // non una copia rinominata in silenzio.
            val selfCopy = sameParent && sameName && !isCut
            if (selfCopy && overwrite) {
                return@synchronized PasteResult(
                    false, refusal = REFUSAL_DEST_IS_SOURCE
                )
            }
            val destName = if (overwrite) {
                preferredName
            } else {
                uniqueName(destDir, preferredName, reservedNames)
            }
            var dest = File(destDir, destName)
            // P0: destinazione = sorgente, suo antenato (overwrite di
            // /a/b incollando /a/b/c.txt) o dentro la sorgente: rifiuto
            // esplicito, da non ritentare con privilegi maggiori.
            overwriteRefusal(source, dest)?.let { code ->
                return@synchronized PasteResult(false, refusal = code)
            }

            // Taglio senza overwrite: prima rename atomico (stesso
            // filesystem, inode preservato, nessuna copia/hash). Commit
            // verso il nome libero no-replace; se il nome viene occupato
            // nel frattempo si riprova con un altro nome libero. Se il
            // rename atomico non e' possibile (filesystem diversi) si
            // cade nel percorso copia verificata + cancella sotto.
            if (isCut && !overwrite && !selfCopy) {
                val staged = tryAtomicRenameToStaging(source, destDir, "paste")
                if (staged != null) {
                    var attempts = 0
                    while (attempts < 100) {
                        attempts++
                        if (attempts > 1) {
                            dest = File(destDir, uniqueName(destDir, preferredName, reservedNames))
                        }
                        if (commitStaging(staged, dest, overwrite = false)) {
                            return@synchronized PasteResult(
                                committed = true, dest = dest, sourceRemoved = true
                            )
                        }
                        if (!existsNoFollow(staged)) break
                    }
                    // Commit mai riuscito: rimetti la sorgente al suo posto;
                    // se anche il rollback fallisce, salvala come backup
                    // ripristinabile dallo sweeper, mai cancellarla.
                    if (!existsNoFollow(source)) {
                        try {
                            Files.move(staged.toPath(), source.toPath())
                        } catch (_: Exception) {
                            rescueAsBackup(staged, source)
                        }
                    } else {
                        rescueAsBackup(staged, source)
                    }
                    return@synchronized PasteResult(false)
                }
            }

            // Percorso copia: o e' una copia voluta, o il rename atomico
            // non era possibile. Se i filesystem sono diversi l'esito e'
            // segnalato come crossVolumeCopy, distinto dal rename.
            val crossVolume = isCrossVolume(source, destDir)
            val staging = stagingFile(destDir, "paste")
            if (!copyTreeVerified(source, staging)) {
                deleteTree(staging)
                return@synchronized PasteResult(false)
            }
            if (!commitStaging(staging, dest, overwrite)) {
                deleteTree(staging)
                return@synchronized PasteResult(false)
            }

            val removed = if (isCut) deleteTree(source) else false
            PasteResult(
                committed = true,
                dest = dest,
                sourceRemoved = removed,
                crossVolumeCopy = crossVolume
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
        moveToUniqueDetailed(source, destDir, preferredName).dest

    /** Come [moveToUnique], con esito cross-volume/rifiuto espliciti. */
    fun moveToUniqueDetailed(
        source: File, destDir: File, preferredName: String = source.name
    ): MoveResult =
        synchronized(lock) {
            try {
                if (!existsNoFollow(source)) return@synchronized MoveResult()
                if (!destDir.exists()) destDir.mkdirs()
                if (!destDir.isDirectory) return@synchronized MoveResult()
                if (source.isDirectory && !isSymlink(source) && isSameOrInside(destDir, source)) {
                    return@synchronized MoveResult(
                        refusal = REFUSAL_DEST_DIR_INSIDE_SOURCE
                    )
                }
                if (!validDestName(preferredName)) {
                    return@synchronized MoveResult(
                        refusal = REFUSAL_INVALID_DEST_NAME
                    )
                }
                // Già nella cartella di destinazione con quel nome: niente da fare.
                val directDest = File(destDir, preferredName)
                if (canonical(directDest) == canonical(source)) return@synchronized MoveResult(source)

                // Calcolato prima di spostare/cancellare la sorgente.
                val crossVolume = isCrossVolume(source, destDir)
                // Solo rename atomico: un Files.move semplice tra
                // filesystem diversi copierebbe senza verifica.
                val renamed = tryAtomicRenameToStaging(source, destDir, "move")
                val staging = renamed ?: stagingFile(destDir, "move")
                val stagedByRename = renamed != null
                if (!stagedByRename) {
                    if (!copyTreeVerified(source, staging)) {
                        deleteTree(staging)
                        return@synchronized MoveResult()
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
                            return@synchronized MoveResult()
                        }
                        return@synchronized MoveResult(dest, crossVolumeCopy = crossVolume && !stagedByRename)
                    }
                    if (!existsNoFollow(staging)) break
                }

                // Commit mai riuscito: rimetti a posto la sorgente se era
                // stata rinominata in staging, altrimenti cancella la copia.
                if (stagedByRename) {
                    var restored = false
                    if (!existsNoFollow(source)) {
                        try {
                            Files.move(staging.toPath(), source.toPath())
                            restored = !existsNoFollow(staging)
                        } catch (_: Exception) { }
                    }
                    // Unica copia: se non torna a posto, backup ripristinabile.
                    if (!restored && existsNoFollow(staging)) rescueAsBackup(staging, source)
                } else {
                    deleteTree(staging)
                }
                MoveResult()
            } catch (_: Exception) {
                MoveResult()
            }
        }

    /** Sposta sostituendo in modo atomico (backup/rollback), per usi mirati. */
    fun moveReplacing(source: File, dest: File): Boolean =
        moveReplacingDetailed(source, dest).committed

    /**
     * Come [moveReplacing], con esito cross-volume/rifiuto espliciti.
     * Destinazione = sorgente, suo antenato o dentro la sorgente:
     * rifiuto P0 (prima dest==source era un no-op "true" e un antenato
     * della sorgente non era bloccato affatto per i file).
     */
    fun moveReplacingDetailed(source: File, dest: File): MoveResult =
        synchronized(lock) {
            try {
                val dir = dest.parentFile ?: return@synchronized MoveResult()
                if (!existsNoFollow(source)) return@synchronized MoveResult()
                if (!dir.exists()) dir.mkdirs()
                if (!dir.isDirectory) return@synchronized MoveResult()
                overwriteRefusal(source, dest)?.let { code ->
                    return@synchronized MoveResult(refusal = code)
                }
                val crossVolume = isCrossVolume(source, dir)
                // Rename atomico verso staging nella cartella di destinazione
                // (stesso filesystem, inode preservato), poi commit con
                // backup/rollback no-replace: niente copia+hash dell'APK e
                // finestra TOCTOU ridotta ai due rename. Se il rename atomico
                // non e' possibile, fallback copia verificata sotto.
                val renamed = tryAtomicRenameToStaging(source, dir, "replace")
                if (renamed != null) {
                    if (commitStaging(renamed, dest, overwrite = true)) {
                        return@synchronized if (!existsNoFollow(source) &&
                            existsNoFollow(dest)) MoveResult(dest) else MoveResult()
                    }
                    var restored = false
                    if (!existsNoFollow(source)) {
                        try {
                            Files.move(renamed.toPath(), source.toPath())
                            restored = !existsNoFollow(renamed)
                        } catch (_: Exception) { }
                    }
                    if (!restored && existsNoFollow(renamed)) rescueAsBackup(renamed, source)
                    return@synchronized MoveResult()
                }
                val staging = stagingFile(dir, "replace")
                if (!copyTreeVerified(source, staging)) {
                    deleteTree(staging)
                    return@synchronized MoveResult()
                }
                if (!commitStaging(staging, dest, overwrite = true)) {
                    deleteTree(staging)
                    return@synchronized MoveResult()
                }
                if (deleteTree(source)) {
                    MoveResult(dest, crossVolumeCopy = crossVolume)
                } else {
                    MoveResult()
                }
            } catch (_: Exception) {
                MoveResult()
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

    data class SweepReport(
        /** Residui .part/.tmp vecchi rimossi. */
        val removed: List<File> = emptyList(),
        /** Backup ripristinati: coppia (backup, destinazione ricreata). */
        val restored: List<Pair<File, File>> = emptyList(),
        /** Backup NON toccati: destinazione presente, nome ambiguo o piu' backup per la stessa destinazione. */
        val keptAmbiguous: List<File> = emptyList(),
        /** Rimozioni/ripristini falliti (residuo ancora presente). */
        val failed: List<File> = emptyList()
    )

    const val SWEEP_DEFAULT_MAX_AGE_MS: Long = 24L * 60 * 60 * 1000

    /**
     * Sweeper dei residui `.krylo-*` in [dir] (chiamare all'avvio, prima
     * di nuove operazioni, per ogni cartella nota: Download, cache,
     * cartelle di destinazione/cestino). API pura: nessuna UI, ritorna
     * cosa ha fatto per messaggi/log.
     *
     * Regole:
     * - `.krylo-*.part/.tmp` (staging paste/zip/extract/update/incoming)
     *   piu' vecchi di [maxAgeMs]: rimossi (deleteTree, symlink-safe).
     *   Giovani o con mtime nel futuro: intoccati (operazione in corso).
     * - Backup `.krylo-backup-*` / `.krylo-root-backup-*`: se il nome di
     *   destinazione e' noto (codificato o sidecar .meta), la
     *   destinazione manca ed e' l'unico backup per quel nome, viene
     *   ripristinato con rename no-replace (mai sovrascrivere), a
     *   prescindere dall'eta': e' l'originale rimasto solo nel backup
     *   dopo un crash tra "dest -> backup" e "staging -> dest".
     * - Backup con destinazione presente, nome ambiguo (legacy/root
     *   senza meta) o duplicati per la stessa destinazione: MAI
     *   cancellati, riportati in [SweepReport.keptAmbiguous].
     * - Sidecar `.meta` orfani vecchi: rimossi.
     * - [maxDepth] > 0 scende nelle sottocartelle reali (mai symlink).
     */
    fun sweepResidues(
        dir: File,
        maxAgeMs: Long = SWEEP_DEFAULT_MAX_AGE_MS,
        nowMs: Long = System.currentTimeMillis(),
        maxDepth: Int = 0
    ): SweepReport = synchronized(lock) {
        val removed = mutableListOf<File>()
        val restored = mutableListOf<Pair<File, File>>()
        val kept = mutableListOf<File>()
        val failed = mutableListOf<File>()
        fun isOld(f: File): Boolean {
            val mtime = try { f.lastModified() } catch (_: Exception) { 0L }
            return mtime > 0 && mtime <= nowMs && nowMs - mtime >= maxAgeMs
        }
        fun sweepOne(current: File, depth: Int) {
            val children = try { current.listFiles() } catch (_: Exception) { null }
                ?: return
            if (depth < maxDepth) {
                for (child in children) {
                    if (child.isDirectory && !isSymlink(child) &&
                        !child.name.startsWith(".krylo-")) {
                        sweepOne(child, depth + 1)
                    }
                }
            }
            val backups = children.filter {
                isBackupName(it.name) && it.name.endsWith(".tmp") && existsNoFollow(it)
            }
            val byDest = backups.groupBy { backupDestName(it) }
            for (backup in backups) {
                val destName = backupDestName(backup)
                val dest = destName?.let { File(current, it) }
                val unambiguous = destName != null && dest != null &&
                    byDest[destName]?.size == 1 && !existsNoFollow(dest) &&
                    canonical(dest) != canonical(backup)
                if (!unambiguous) {
                    kept.add(backup)
                    continue
                }
                try {
                    Files.move(backup.toPath(), dest!!.toPath())
                    if (existsNoFollow(dest) && !existsNoFollow(backup)) {
                        restored.add(backup to dest)
                        deleteTree(File(current, backup.name + ".meta"))
                    } else {
                        failed.add(backup)
                    }
                } catch (_: Exception) {
                    // Destinazione comparsa nel frattempo: ambiguo, non toccare.
                    if (existsNoFollow(dest!!)) kept.add(backup) else failed.add(backup)
                }
            }
            for (child in children) {
                val name = child.name
                if (!name.startsWith(".krylo-") || !existsNoFollow(child)) continue
                if (isBackupName(name) && name.endsWith(".tmp")) continue
                val isResidue = name.endsWith(".part") || name.endsWith(".tmp")
                val isOrphanMeta = name.endsWith(".meta") &&
                    !existsNoFollow(File(current, name.removeSuffix(".meta")))
                if ((isResidue || isOrphanMeta) && isOld(child)) {
                    if (deleteTree(child)) removed.add(child) else failed.add(child)
                }
            }
        }
        try {
            if (dir.isDirectory && !isSymlink(dir)) sweepOne(dir, 0)
        } catch (_: Exception) { }
        SweepReport(removed, restored, kept, failed)
    }

    /**
     * Nome singolo valido per rinomina / nuova cartella / nuovo file:
     * un solo componente, mai un percorso. Prima "a/b" in rinomina
     * spostava il file in una sottocartella (o falliva senza spiegare)
     * e in Nuova cartella creava cartelle annidate in silenzio.
     * Il chiamante mostra un errore chiaro se ritorna false.
     * Backslash resta lecito: su Android e' un carattere di nome valido.
     */
    fun isValidEntryName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." &&
            !name.contains('/') && !name.contains('\u0000')

    const val EDITOR_SAVE_OK = 0
    const val EDITOR_SAVE_CHANGED = 1
    const val EDITOR_SAVE_FAILED = 2
    const val EDITOR_SAVE_SYMLINK_TARGET_MISSING = 3

    /**
     * Salvataggio editor interno (logica pura, testabile su JVM).
     *
     * Prima il tmp veniva rinominato SOPRA il percorso aperto: se era
     * un symlink, il link veniva sostituito da un file regolare e il
     * target restava vecchio; i permessi del file originale andavano
     * persi (si copiava solo il bit eseguibile).
     * Ora si scrive sul target canonicalizzato del symlink (il link
     * resta un link e punta allo stesso target) e i permessi POSIX
     * del target vengono copiati sul tmp prima del rename atomico.
     * Limite onesto: rename sostituisce l'inode, quindi proprieta',
     * xattr e hardlink del target non sono preservati; permessi e
     * symlink si'. Symlink rotto o verso una cartella: blocco con
     * codice dedicato, originale mai toccato.
     */
    fun saveEditorText(
        file: File,
        payload: ByteArray,
        expectedSize: Long,
        expectedMtime: Long,
        expectedDigest: ByteArray?
    ): Int {
        val wasSymlink = try { isSymlink(file) } catch (_: Exception) { false }
        if (!existsNoFollow(file)) return EDITOR_SAVE_CHANGED
        val target = canonical(file)
        if (wasSymlink && !target.isFile) return EDITOR_SAVE_SYMLINK_TARGET_MISSING
        if (!target.isFile) return EDITOR_SAVE_FAILED
        if (target.length() != expectedSize ||
            target.lastModified() != expectedMtime) return EDITOR_SAVE_CHANGED
        val dir = target.parentFile ?: return EDITOR_SAVE_FAILED
        var tmp: File? = null
        try {
            tmp = File(dir, ".krylo-edit-" + UUID.randomUUID().toString() + ".tmp")
            FileOutputStream(tmp).use { out ->
                out.write(payload); out.flush(); out.fd.sync()
            }
            // Permessi veri del target sul tmp, prima del rename.
            try {
                val perms = Files.getPosixFilePermissions(target.toPath())
                Files.setPosixFilePermissions(tmp.toPath(), perms)
            } catch (_: Exception) {
                try {
                    tmp.setReadable(target.canRead(), false)
                    tmp.setWritable(target.canWrite(), false)
                    tmp.setExecutable(target.canExecute(), false)
                } catch (_: Exception) { }
            }
            // Ricontrollo subito prima del commit: dimensione, mtime,
            // hash originale e symlink ancora sullo stesso target.
            val nowDigest = try {
                // Lettura con cap: se il file e' cresciuto nel frattempo
                // non lo carico tutto in memoria, il digest non
                // coinciderebbe comunque e il salvataggio si blocca.
                val cap = expectedSize + 1
                val out = java.io.ByteArrayOutputStream()
                target.inputStream().use { input ->
                    val buf = ByteArray(65536)
                    var remaining = cap
                    while (remaining > 0) {
                        val n = input.read(buf, 0,
                            minOf(buf.size.toLong(), remaining).toInt())
                        if (n < 0) break
                        out.write(buf, 0, n); remaining -= n
                    }
                }
                if (out.size().toLong() > expectedSize) null
                else MessageDigest.getInstance("SHA-256").digest(out.toByteArray())
            } catch (_: Exception) { null }
            val stillSameLink = try {
                isSymlink(file) == wasSymlink && canonical(file) == target
            } catch (_: Exception) { false }
            if (!stillSameLink || target.length() != expectedSize ||
                target.lastModified() != expectedMtime ||
                expectedDigest == null || nowDigest == null ||
                !expectedDigest.contentEquals(nowDigest)) {
                return EDITOR_SAVE_CHANGED
            }
            try {
                Files.move(tmp.toPath(), target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Exception) {
                Files.move(tmp.toPath(), target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING)
            }
            return if (target.isFile && target.length() == payload.size.toLong())
                EDITOR_SAVE_OK else EDITOR_SAVE_FAILED
        } catch (_: Exception) {
            return EDITOR_SAVE_FAILED
        } finally {
            try { tmp?.let { if (existsNoFollow(it)) it.delete() } }
            catch (_: Exception) { }
        }
    }

    /**
     * Camminata ricorsiva pura per categorie/ricerca/Pulizia: cartelle
     * gia' visitate per percorso canonico (un symlink non fa contare
     * gli stessi file due volte ne' crea cicli), nomi in [skipNames]
     * e cartelle nascoste (se [showHidden] e' false) non scese.
     * [maxDepth] e' il numero massimo di livelli di cartella sotto
     * [root] che vengono aperti: con 6 i file oltre il sesto livello
     * mancavano da conteggi e liste categoria Home.
     */
    fun walkFiles(
        root: File,
        maxDepth: Int,
        showHidden: Boolean,
        skipNames: Set<String>,
        visit: (File) -> Unit
    ) {
        val visitedDirs = HashSet<String>()
        fun walk(dir: File, depth: Int) {
            if (depth > maxDepth) return
            val key = try { dir.canonicalPath } catch (_: Exception) { dir.absolutePath }
            if (!visitedDirs.add(key)) return
            val children = try { dir.listFiles() } catch (_: Exception) { null } ?: return
            for (f in children) {
                if (f.isDirectory) {
                    if (f.name !in skipNames && (showHidden || !f.name.startsWith(".")))
                        walk(f, depth + 1)
                } else visit(f)
            }
        }
        walk(root, 0)
    }
}
