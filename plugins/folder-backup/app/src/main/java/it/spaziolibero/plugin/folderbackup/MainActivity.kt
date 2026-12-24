package it.spaziolibero.plugin.folderbackup

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/**
 * Plugin Step 5 Krylo Manager: backup cartelle.
 * Nessun permesso, nessun internet. Cartella sorgente e destinazione
 * ripristino scelte col selettore di sistema (SAF): il permesso e'
 * solo quello concesso dall'utente. Backup ZIP ricorsivo salvato in
 * Download via MediaStore, verificato prima di dire "fatto".
 * Ripristino con protezione anti path-traversal, mai sovrascrittura:
 * i file gia' presenti vengono saltati e conteggiati.
 */
class MainActivity : Activity() {

    private data class Entry(val docId: String, val relPath: String,
        val size: Long, val isDir: Boolean)

    private var sourceTree: Uri? = null
    private var sourceName = "cartella"
    private var entries: List<Entry> = emptyList()
    private var restoreZip: Uri? = null
    private var restoreZipName = ""
    private var destTree: Uri? = null
    private var destName = ""
    private var level = 6
    @Volatile private var cancelled = false
    @Volatile private var busy = false

    private lateinit var ui: KryloUi
    private lateinit var status: TextView
    private lateinit var restoreStatus: TextView
    private lateinit var progressText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var backupBtn: Button
    private lateinit var restoreBtn: Button
    private lateinit var cancelBtn: Button
    private val levelBtns = mutableMapOf<Int, Button>()

    // Lingua e aspetto seguono Krylo Manager (KryloUi li riceve
    // dall'intent e li ricorda): s() e le dimensioni usano la
    // lingua di Krylo, non quella del telefono. ui va creata prima
    // di buildUi()/handleIntent() in onCreate, come sotto.
    private fun s(it: String, en: String) =
        PluginStrings.translate(ui.language, it, en)
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()
    private fun fmtSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale(ui.language), "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format(Locale(ui.language), "%.1f MB", bytes / 1048576.0)
        else -> String.format(Locale(ui.language), "%.2f GB", bytes / 1073741824.0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = KryloUi(this)
        buildUi()
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Tema/lingua/sfondo cambiati in Krylo mentre eravamo in
        // background: ricrea con il nuovo aspetto. Mai durante un
        // backup/ripristino in corso.
        if (KryloUi.appearanceChanged(this) && !busy) recreate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Nuovo intent da Krylo con aspetto cambiato: ricrea (la
        // nuova istanza rilegge intent e tema in onCreate). Se un
        // lavoro e' in corso non si ricrea e l'intent si gestisce
        // come prima, senza interrompere backup/ripristino.
        if (KryloUi.appearanceChanged(this) && !busy) recreate()
        else handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        // Cartella corretta: senza '/' nel percorso il genitore non
        // e' il nome file stesso (substringBeforeLast lo restituiva).
        val filePath = intent?.getStringExtra("krylo_file_path")
        val dir = intent?.getStringExtra("krylo_current_dir")
            ?: filePath?.takeIf { it.contains('/') }
                ?.substringBeforeLast('/')?.ifEmpty { "/" }
        val shared: Uri? = if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent?.getParcelableExtra(Intent.EXTRA_STREAM)
        // VIEW (Apri con) porta lo ZIP in intent.data, SEND
        // (Condividi) in EXTRA_STREAM: prima data veniva ignorato
        // e il plugin si apriva senza ZIP da ripristinare.
        val stream = shared ?: intent?.data
        val name = stream?.let { queryName(it) }
            ?: filePath?.substringAfterLast('/')
            ?: stream?.lastPathSegment?.substringAfterLast('/')
        val isZip = name?.lowercase(Locale.ROOT)?.endsWith(".zip") == true ||
            intent?.type?.contains("zip", ignoreCase = true) == true
        if (stream != null && isZip && !name.isNullOrEmpty()) {
            restoreZip = stream
            restoreZipName = name
            restoreStatus.text = s(
                "Backup da Krylo: $name\nScegli la cartella di destinazione e tocca Ripristina.",
                "Backup from Krylo: $name\nChoose the destination folder and tap Restore.")
        } else if (!dir.isNullOrEmpty()) {
            status.text = s(
                "Cartella da Krylo: $dir\nTocca «Scegli cartella» e confermala nel selettore di sistema: senza quel permesso il plugin non puo' leggerla (nessun permesso storage).",
                "Folder from Krylo: $dir\nTap “Choose folder” and confirm it in the system picker: without that grant the plugin cannot read it (no storage permission).")
        }
    }

    private fun queryName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) { null }

    private fun buildUi() {
        val root = ui.rootLayout()
        root.addView(ui.header(R.drawable.ic_plugin, "Krylo Folder Backup", s(
            "Backup ZIP ricorsivo di una cartella in Download, con verifica. Ripristino sicuro, mai sovrascrittura.",
            "Recursive ZIP backup of a folder to Download, verified. Safe restore, never overwrites.")))

        val backupCard = ui.card()
        backupCard.addView(ui.section(s("Backup", "Backup")))
        status = ui.label(s(
            "Scegli una cartella: includo file e sottocartelle, l'originale non viene mai toccato.",
            "Choose a folder: files and subfolders are included, the original is never touched."),
            14f, ui.muted)
        backupCard.addView(status, ui.lp().apply { bottomMargin = ui.dp(12) })
        backupCard.addView(ui.label(s("Compressione", "Compression"), 13f, ui.muted, true),
            ui.lp().apply { bottomMargin = ui.dp(8) })
        val levels = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((lv, label) in listOf(1 to s("Veloce", "Fast"), 6 to s("Bilanciata", "Balanced"),
                9 to s("Massima", "Maximum"))) {
            val b = ui.pill(label, lv == level) {
                level = lv
                levelBtns.forEach { (k, btn) -> ui.stylePill(btn, k == level) }
            }
            levelBtns[lv] = b
            levels.addView(b, ui.lp(0).apply {
                weight = 1f; if (lv != 1) leftMargin = ui.dp(8)
            })
        }
        backupCard.addView(levels, ui.lp().apply { bottomMargin = ui.dp(12) })
        backupBtn = ui.btn(s("Crea backup", "Create backup"), true) { confirmBackup() }
        backupCard.addView(ui.row(
            ui.btn(s("Scegli cartella", "Choose folder")) { pickTree(REQ_SOURCE) },
            backupBtn))
        ui.add(root, backupCard)

        val restoreCard = ui.card()
        restoreCard.addView(ui.section(s("Ripristino", "Restore")))
        restoreStatus = ui.label(s(
            "Scegli un backup ZIP e la cartella di destinazione. I file gia' presenti vengono saltati, mai sovrascritti.",
            "Choose a ZIP backup and the destination folder. Existing files are skipped, never overwritten."),
            14f, ui.muted)
        restoreCard.addView(restoreStatus, ui.lp().apply { bottomMargin = ui.dp(12) })
        restoreBtn = ui.btn(s("Ripristina", "Restore"), true) { confirmRestore() }
        restoreCard.addView(ui.row(
            ui.btn(s("Scegli ZIP", "Choose ZIP")) { pickZip() },
            ui.btn(s("Destinazione", "Destination")) { pickTree(REQ_DEST) },
            restoreBtn))
        ui.add(root, restoreCard)

        val progressCard = ui.card()
        progressText = ui.label("", 14f, ui.muted)
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(ui.accent)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(ui.line)
            visibility = View.GONE
            contentDescription = s("Progresso", "Progress")
        }
        cancelBtn = ui.btn(s("Annulla", "Cancel")) { cancelled = true }
        cancelBtn.visibility = View.GONE
        progressCard.addView(progressText)
        progressCard.addView(progressBar, ui.lp().apply {
            topMargin = ui.dp(10); bottomMargin = ui.dp(10)
        })
        progressCard.addView(cancelBtn)
        root.addView(progressCard)
        setContentView(ui.scroll(root))
    }

    private fun setBusy(value: Boolean, message: String = "") {
        busy = value
        runOnUiThread {
            progressBar.visibility = if (value) View.VISIBLE else View.GONE
            cancelBtn.visibility = if (value) View.VISIBLE else View.GONE
            if (!value) progressBar.progress = 0
            if (message.isNotEmpty()) progressText.text = message
            backupBtn.isEnabled = !value; ui.styleButton(backupBtn, true)
            restoreBtn.isEnabled = !value; ui.styleButton(restoreBtn, true)
        }
    }

    private fun showProgress(done: Long, total: Long, label: String) {
        runOnUiThread {
            progressBar.progress = if (total > 0)
                ((done * 1000) / total).toInt().coerceIn(0, 1000) else 0
            val pct = if (total > 0) (done * 100 / total) else 0
            progressText.text = "$label · $pct%"
        }
    }

    private fun pickTree(request: Int) {
        if (busy) return
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            @Suppress("DEPRECATION") startActivityForResult(intent, request)
        } catch (e: Exception) {
            toast(s("Selettore cartelle non disponibile", "Folder picker not available"))
        }
    }

    private fun pickZip() {
        if (busy) return
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/zip"
                putExtra(Intent.EXTRA_MIME_TYPES,
                    arrayOf("application/zip", "application/x-zip-compressed"))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            @Suppress("DEPRECATION") startActivityForResult(intent, REQ_ZIP)
        } catch (e: Exception) {
            toast(s("Selettore file non disponibile", "File picker not available"))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_SOURCE, REQ_DEST -> {
                try {
                    contentResolver.takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                } catch (e: Exception) { }
                if (requestCode == REQ_SOURCE) {
                    sourceTree = uri
                    sourceName = treeName(uri)
                    scanSource()
                } else {
                    destTree = uri
                    destName = treeName(uri)
                    updateRestoreStatus()
                }
            }
            REQ_ZIP -> {
                restoreZip = uri
                restoreZipName = queryName(uri) ?: "backup.zip"
                updateRestoreStatus()
            }
        }
    }

    private fun treeName(uri: Uri): String = try {
        val docId = DocumentsContract.getTreeDocumentId(uri)
        val docUri = DocumentsContract.buildDocumentUriUsingTree(uri, docId)
        queryName(docUri) ?: docId.substringAfterLast(':').substringAfterLast('/')
            .ifEmpty { "cartella" }
    } catch (e: Exception) { "cartella" }

    private fun updateRestoreStatus() {
        val zip = if (restoreZipName.isEmpty()) s("nessuno", "none") else restoreZipName
        val dest = if (destName.isEmpty()) s("non scelta", "not chosen") else destName
        restoreStatus.text = s("ZIP: $zip\nDestinazione: $dest",
            "ZIP: $zip\nDestination: $dest")
    }

    private fun scanSource() {
        val tree = sourceTree ?: return
        status.text = s("Lettura cartella…", "Reading folder…")
        thread {
            var error: String? = null
            val found = mutableListOf<Entry>()
            try {
                val rootId = DocumentsContract.getTreeDocumentId(tree)
                scanDir(tree, rootId, "", found, 0)
            } catch (e: Exception) { error = e.message }
            runOnUiThread {
                entries = found
                if (error != null) {
                    status.text = s("Lettura non riuscita: $error",
                        "Could not read folder: $error")
                } else {
                    val files = found.count { !it.isDir }
                    val dirs = found.count { it.isDir }
                    val size = found.filter { !it.isDir }.sumOf { it.size }
                    status.text = s(
                        "$sourceName: $files file, $dirs sottocartelle, ${fmtSize(size)}.\nTocca «Crea backup»: lo ZIP va in Download.",
                        "$sourceName: $files files, $dirs subfolders, ${fmtSize(size)}.\nTap “Create backup”: the ZIP goes to Download.")
                }
            }
        }
    }

    private fun scanDir(tree: Uri, parentId: String, prefix: String,
                        out: MutableList<Entry>, depth: Int) {
        if (depth > 64) throw Exception(s("Cartelle troppo annidate", "Folders nested too deeply"))
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val rows = mutableListOf<Entry>()
        contentResolver.query(children, arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (name.isEmpty() || name.contains('/') || name == "." || name == "..") continue
                val mime = c.getString(2) ?: ""
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                val size = if (c.isNull(3)) 0L else c.getLong(3)
                rows.add(Entry(c.getString(0),
                    if (prefix.isEmpty()) name else "$prefix/$name",
                    if (isDir) 0 else size.coerceAtLeast(0), isDir))
            }
        }
        rows.sortBy { it.relPath.lowercase(Locale.ROOT) }
        for (row in rows) {
            out.add(row)
            if (row.isDir) scanDir(tree, row.docId, row.relPath, out, depth + 1)
        }
    }

    private fun confirmBackup() {
        if (busy) return
        val files = entries.count { !it.isDir }
        if (sourceTree == null || entries.isEmpty()) {
            toast(s("Prima scegli una cartella", "Choose a folder first")); return
        }
        val size = entries.filter { !it.isDir }.sumOf { it.size }
        ui.confirm(s("Crea backup", "Create backup"),
            s("Creare lo ZIP di $sourceName ($files file, ${fmtSize(size)}) in Download? L'originale non viene toccato.",
                "Create the ZIP of $sourceName ($files files, ${fmtSize(size)}) in Download? The original is not touched."),
            s("Annulla", "Cancel"), s("Crea backup", "Create backup")) { createBackup() }
    }

    private fun createBackup() {
        val tree = sourceTree ?: return
        val snapshot = entries
        cancelled = false
        setBusy(true, s("Backup in corso…", "Backup running…"))
        thread {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
            val safeName = sourceName.replace(Regex("[^A-Za-z0-9._-]+"), "_")
                .trim('_').ifEmpty { "cartella" }
            val fileName = "Krylo-backup-$safeName-$stamp.zip"
            val temp = File(cacheDir, fileName)
            var doneFiles = 0
            var failed = 0
            try {
                val totalBytes = snapshot.filter { !it.isDir }.sumOf { it.size }
                var doneBytes = 0L
                ZipOutputStream(FileOutputStream(temp)).use { zip ->
                    zip.setLevel(level)
                    val buffer = ByteArray(64 * 1024)
                    for (entry in snapshot) {
                        if (cancelled) throw InterruptedException()
                        if (entry.isDir) {
                            zip.putNextEntry(ZipEntry(entry.relPath + "/"))
                            zip.closeEntry()
                            continue
                        }
                        try {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(tree, entry.docId)
                            val input = contentResolver.openInputStream(docUri)
                                ?: throw Exception("open failed")
                            zip.putNextEntry(ZipEntry(entry.relPath))
                            input.use { stream ->
                                while (true) {
                                    if (cancelled) throw InterruptedException()
                                    val read = stream.read(buffer)
                                    if (read < 0) break
                                    zip.write(buffer, 0, read)
                                    doneBytes += read
                                    showProgress(doneBytes, totalBytes,
                                        s("Backup: ${entry.relPath}", "Backup: ${entry.relPath}"))
                                }
                            }
                            zip.closeEntry()
                            doneFiles++
                        } catch (e: InterruptedException) { throw e }
                        catch (e: Exception) { failed++ }
                    }
                }
                if (cancelled) throw InterruptedException()
                // Verifica vera: elenco e CRC di ogni voce leggibile.
                var verified = 0
                ZipFile(temp).use { zip ->
                    val list = zip.entries()
                    while (list.hasMoreElements()) {
                        val entry = list.nextElement()
                        if (!entry.isDirectory) {
                            zip.getInputStream(entry).use { it.readBytes() }
                            verified++
                        }
                    }
                }
                if (verified != doneFiles || temp.length() == 0L)
                    throw Exception(s("Verifica ZIP fallita", "ZIP verification failed"))
                copyToDownload(temp, fileName)
                val size = temp.length()
                runOnUiThread {
                    setBusy(false)
                    status.text = s(
                        "Backup creato in Download: $fileName\n$doneFiles file, ${fmtSize(size)}, verificato." +
                            if (failed > 0) " $failed file non leggibili saltati." else "",
                        "Backup created in Download: $fileName\n$doneFiles files, ${fmtSize(size)}, verified." +
                            if (failed > 0) " $failed unreadable files skipped." else "")
                    progressText.text = status.text
                    toast(s("Backup creato e verificato", "Backup created and verified"))
                }
            } catch (e: InterruptedException) {
                runOnUiThread {
                    setBusy(false, s("Backup annullato, nessun file salvato.",
                        "Backup cancelled, nothing saved."))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setBusy(false, s("Backup non riuscito: ${e.message}",
                        "Backup failed: ${e.message}"))
                }
            } finally {
                try { temp.delete() } catch (e: Exception) { }
            }
        }
    }

    private fun confirmRestore() {
        if (busy) return
        if (restoreZip == null || destTree == null) {
            toast(s("Scegli ZIP e destinazione", "Choose ZIP and destination")); return
        }
        ui.confirm(s("Ripristina backup", "Restore backup"),
            s("Ripristinare $restoreZipName in $destName? I file gia' presenti vengono saltati, mai sovrascritti.",
                "Restore $restoreZipName into $destName? Existing files are skipped, never overwritten."),
            s("Annulla", "Cancel"), s("Ripristina", "Restore")) { restoreBackup() }
    }

    private fun safeRelPath(name: String): String? {
        val clean = name.replace('\\', '/').trim()
        if (clean.isEmpty() || clean.startsWith("/") || clean.contains(':')) return null
        val parts = clean.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }

    private fun restoreBackup() {
        val zipUri = restoreZip ?: return
        val tree = destTree ?: return
        cancelled = false
        setBusy(true, s("Ripristino in corso…", "Restore running…"))
        thread {
            var restored = 0
            var skipped = 0
            var failed = 0
            try {
                val rootId = DocumentsContract.getTreeDocumentId(tree)
                val dirCache = mutableMapOf("" to rootId)
                // Indice esistenti per non sovrascrivere mai.
                val existing = mutableSetOf<String>()
                val found = mutableListOf<Entry>()
                scanDir(tree, rootId, "", found, 0)
                found.forEach {
                    existing.add(it.relPath.lowercase(Locale.ROOT))
                    if (it.isDir) dirCache[it.relPath] = it.docId
                }
                val input = contentResolver.openInputStream(zipUri)
                    ?: throw Exception(s("ZIP non leggibile", "ZIP not readable"))
                ZipInputStream(input).use { zip ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled) throw InterruptedException()
                        val entry = zip.nextEntry ?: break
                        val rel = safeRelPath(entry.name)
                        if (rel == null) { skipped++; zip.closeEntry(); continue }
                        showProgress(restored.toLong(), restored + skipped + failed + 1L,
                            s("Ripristino: $rel", "Restore: $rel"))
                        try {
                            if (entry.isDirectory) {
                                ensureDir(tree, dirCache, rel)
                            } else if (rel.lowercase(Locale.ROOT) in existing) {
                                skipped++
                            } else {
                                val parentRel = rel.substringBeforeLast('/', "")
                                val fileName = rel.substringAfterLast('/')
                                val parentId = ensureDir(tree, dirCache, parentRel)
                                val parentUri = DocumentsContract
                                    .buildDocumentUriUsingTree(tree, parentId)
                                val created = DocumentsContract.createDocument(
                                    contentResolver, parentUri,
                                    "application/octet-stream", fileName)
                                    ?: throw Exception("create failed")
                                val out = contentResolver.openOutputStream(created)
                                    ?: throw Exception("open output failed")
                                out.use { stream ->
                                    while (true) {
                                        if (cancelled) throw InterruptedException()
                                        val read = zip.read(buffer)
                                        if (read < 0) break
                                        stream.write(buffer, 0, read)
                                    }
                                }
                                existing.add(rel.lowercase(Locale.ROOT))
                                restored++
                            }
                        } catch (e: InterruptedException) { throw e }
                        catch (e: Exception) { failed++ }
                        zip.closeEntry()
                    }
                }
                runOnUiThread {
                    setBusy(false)
                    restoreStatus.text = s(
                        "Ripristino finito in $destName: $restored file ripristinati, $skipped saltati (gia' presenti o percorsi non sicuri), $failed errori.",
                        "Restore finished in $destName: $restored files restored, $skipped skipped (already present or unsafe paths), $failed errors.")
                    progressText.text = restoreStatus.text
                    toast(s("$restored file ripristinati", "$restored files restored"))
                }
            } catch (e: InterruptedException) {
                runOnUiThread {
                    setBusy(false, s(
                        "Ripristino annullato. Gia' ripristinati: $restored file (non vengono cancellati).",
                        "Restore cancelled. Already restored: $restored files (they are not deleted)."))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setBusy(false, s("Ripristino non riuscito: ${e.message}",
                        "Restore failed: ${e.message}"))
                }
            }
        }
    }

    private fun ensureDir(tree: Uri, cache: MutableMap<String, String>, rel: String): String {
        if (rel.isEmpty()) return cache[""]!!
        cache[rel]?.let { return it }
        val parentRel = rel.substringBeforeLast('/', "")
        val parentId = ensureDir(tree, cache, parentRel)
        val name = rel.substringAfterLast('/')
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
        val created = DocumentsContract.createDocument(contentResolver, parentUri,
            DocumentsContract.Document.MIME_TYPE_DIR, name)
            ?: throw Exception("create folder failed")
        val id = DocumentsContract.getDocumentId(created)
        cache[rel] = id
        return id
    }

    private fun copyToDownload(temp: File, fileName: String) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            if (Build.VERSION.SDK_INT >= 29)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val collection = if (Build.VERSION.SDK_INT >= 29)
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        else MediaStore.Files.getContentUri("external")
        val uri = contentResolver.insert(collection, values)
            ?: throw Exception(s("Download non accessibile", "Download not accessible"))
        try {
            val out = contentResolver.openOutputStream(uri)
                ?: throw Exception(s("Download non accessibile", "Download not accessible"))
            out.use { o -> FileInputStream(temp).use { it.copyTo(o) } }
        } catch (e: Exception) {
            try { contentResolver.delete(uri, null, null) } catch (x: Exception) { }
            throw e
        }
    }

    companion object {
        private const val REQ_SOURCE = 3101
        private const val REQ_DEST = 3102
        private const val REQ_ZIP = 3103
    }
}
