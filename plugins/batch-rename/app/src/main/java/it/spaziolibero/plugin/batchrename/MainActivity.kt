package it.spaziolibero.plugin.batchrename

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Plugin Step 3 Krylo Manager: rinomina in massa.
 * Cartella scelta col selettore di sistema (SAF): nessun permesso,
 * nessun internet. Da Krylo arriva krylo_current_dir, ma il plugin
 * non ha accesso storage: chiede di confermare la cartella nel
 * selettore, cosi' il permesso di scrittura e' quello concesso
 * dall'utente. Anteprima obbligatoria, collisioni saltate, nessuna
 * rinomina senza conferma. Solo file diretti della cartella.
 */
class MainActivity : Activity() {

    private data class Entry(val docId: String, val name: String)
    private data class Plan(val entry: Entry, val newName: String, val conflict: Boolean)

    private var treeUri: Uri? = null
    private var entries: List<Entry> = emptyList()
    private var plans: List<Plan> = emptyList()
    private var kryloDir: String? = null
    private var pendingInitialUri: Uri? = null

    private lateinit var statusView: TextView
    private lateinit var previewView: TextView
    private lateinit var findField: EditText
    private lateinit var replaceField: EditText
    private lateinit var prefixField: EditText
    private lateinit var suffixField: EditText
    private lateinit var numberBox: CheckBox
    private lateinit var startField: EditText
    private lateinit var padField: EditText
    private lateinit var ui: KryloUi

    // Lingua scelta in Krylo Manager (non quella del telefono):
    // s() usa ui, quindi va chiamato solo dopo ui = KryloUi(this)
    // in onCreate, prima di buildUi()/handleIntent().
    private fun s(it: String, en: String) =
        PluginStrings.translate(ui.language, it, en)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // ui per primo: legge tema/lingua/sfondo Krylo dall'intent e
        // s()/buildUi() dipendono da ui.language e dai suoi colori.
        ui = KryloUi(this)
        buildUi()
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Tema/lingua/sfondo Krylo cambiati mentre eravamo in
        // background: ricrea cosi' KryloUi e testi si riallineano.
        if (KryloUi.appearanceChanged(this)) recreate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // setIntent prima del controllo: appearanceChanged legge il
        // nuovo intent; se aspetto/lingua sono cambiati ricrea
        // (onCreate rilegge intent e cartella), altrimenti gestisci
        // subito la nuova cartella senza perdere lo stato.
        if (KryloUi.appearanceChanged(this)) recreate()
        else handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        // Cartella corretta: senza '/' nel percorso il genitore non
        // e' il nome file stesso (substringBeforeLast lo restituiva).
        val filePath = intent?.getStringExtra("krylo_file_path")
        kryloDir = intent?.getStringExtra("krylo_current_dir")
            ?: filePath?.takeIf { it.contains('/') }
                ?.substringBeforeLast('/')?.ifEmpty { "/" }
        // Apri con (VIEW: intent.data) / Condividi (SEND:
        // EXTRA_STREAM) su una cartella o un file.
        @Suppress("DEPRECATION")
        val shared = intent?.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        val incoming = intent?.data ?: shared
        if (incoming != null && handleIncomingUri(incoming)) return
        if (!kryloDir.isNullOrEmpty()) {
            statusView.text = s(
                "Cartella da Krylo: $kryloDir\nTocca «Scegli cartella» e confermala nel selettore di sistema: senza quel permesso il plugin non puo' rinominare (nessun permesso storage).",
                "Folder from Krylo: $kryloDir\nTap “Choose folder” and confirm it in the system picker: without that grant the plugin cannot rename (no storage permission).")
        }
    }

    /** True se l'URI in arrivo e' stato gestito. Tree URI (cartella
     *  condivisa/aperta): usata subito. Document URI (singolo
     *  file): il grant copre solo quel file, non i fratelli, quindi
     *  niente rinomina diretta: ricaviamo la cartella genitore dal
     *  document id (es. primary:Download/file.txt) e apriamo il
     *  selettore gia' li' per la conferma/grant di scrittura. */
    private fun handleIncomingUri(uri: Uri): Boolean {
        if (DocumentsContract.isTreeUri(uri)) {
            try {
                contentResolver.takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (e: Exception) { }
            treeUri = uri
            loadEntries()
            return true
        }
        if (!DocumentsContract.isDocumentUri(this, uri)) return false
        val docId = try { DocumentsContract.getDocumentId(uri) }
            catch (e: Exception) { null } ?: return false
        val parentId = docId.substringBeforeLast('/', "")
        val folderName = parentId.substringAfterLast('/')
            .substringAfterLast(':')
        if (parentId.isNotEmpty() && folderName.isNotEmpty()) {
            pendingInitialUri = uri.authority?.let { authority ->
                try {
                    DocumentsContract.buildTreeDocumentUri(authority, parentId)
                } catch (e: Exception) { null }
            }
            statusView.text = s(
                "Cartella da Krylo: $folderName\nTocca «Scegli cartella» e confermala nel selettore di sistema: senza quel permesso il plugin non puo' rinominare (nessun permesso storage).",
                "Folder from Krylo: $folderName\nTap “Choose folder” and confirm it in the system picker: without that grant the plugin cannot rename (no storage permission).")
        } else {
            val name = queryName(uri)
            statusView.text = s(
                "File ricevuto${if (name.isNullOrEmpty()) "" else ": $name"}. Tocca «Scegli cartella» e scegli la cartella che lo contiene: senza quel permesso il plugin non puo' rinominare (nessun permesso storage).",
                "File received${if (name.isNullOrEmpty()) "" else ": $name"}. Tap “Choose folder” and pick the folder containing it: without that grant the plugin cannot rename (no storage permission).")
        }
        return true
    }

    private fun queryName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
            null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) { null }

private fun label(text: String, size: Float = 15f, color: Int? = null, bold: Boolean = false) =
        ui.label(text, size, color ?: ui.ink, bold)

    private fun btn(text: String, primary: Boolean = false, click: () -> Unit) =
        ui.btn(text, primary, click)

    private fun field(hint: String, numeric: Boolean = false) = ui.field(hint, numeric)

    private fun row(vararg views: View): LinearLayout = ui.row(*views)

    private fun buildUi() {
        val root = ui.rootLayout()
        root.addView(ui.header(R.drawable.ic_plugin, "Krylo Batch Rename", s(
            "Rinomina i file diretti di una cartella, con anteprima obbligatoria prima di applicare.",
            "Rename the direct files in a folder, with a mandatory preview before applying.")))

        val source = ui.card()
        statusView = label(s(
            "Scegli una cartella: rinomino solo i file diretti, con anteprima obbligatoria prima di applicare.",
            "Choose a folder: only direct files are renamed, with a mandatory preview before applying."),
            14f, ui.muted)
        source.addView(statusView, ui.lp().apply { bottomMargin = ui.dp(12) })
        source.addView(row(
            btn(s("Scegli cartella", "Choose folder")) { pickFolder() },
            btn(s("Anteprima", "Preview")) { makePreview() },
            btn(s("Applica", "Apply"), true) { confirmApply() }
        ))
        ui.add(root, source)

        val rules = ui.card()
        rules.addView(ui.section(s("Regole", "Rules")))
        findField = field(s("Trova…", "Find…"))
        replaceField = field(s("Sostituisci con…", "Replace with…"))
        rules.addView(row(findField, replaceField), ui.lp().apply { bottomMargin = ui.dp(8) })
        prefixField = field(s("Prefisso…", "Prefix…"))
        suffixField = field(s("Suffisso…", "Suffix…"))
        rules.addView(row(prefixField, suffixField), ui.lp().apply { bottomMargin = ui.dp(8) })
        numberBox = ui.check(s("Numerazione", "Numbering"))
        startField = field(s("Da (1)", "From (1)"), numeric = true)
        padField = field(s("Cifre (3)", "Digits (3)"), numeric = true)
        rules.addView(row(numberBox, startField, padField))
        ui.add(root, rules)

        val previewCard = ui.card()
        previewCard.addView(ui.section(s("Anteprima", "Preview")))
        previewView = label(s("Nessuna anteprima ancora.", "No preview yet."), 13f, ui.ink)
        previewCard.addView(ScrollView(this).apply { addView(previewView) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(previewCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            bottomMargin = ui.dp(12)
        })
        root.addView(label(s(
            "Estensione conservata. Nomi in collisione o invariati vengono saltati, mai sovrascritti. Nessuna rinomina senza conferma.",
            "Extension is kept. Colliding or unchanged names are skipped, never overwritten. Nothing is renamed without confirmation."),
            12f, ui.muted))
        setContentView(ui.content(root))
    }

        private fun pickFolder() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                // Se sappiamo gia' la cartella giusta (file aperto/
                // condiviso), il selettore parte da li'.
                if (Build.VERSION.SDK_INT >= 26) pendingInitialUri?.let {
                    putExtra(DocumentsContract.EXTRA_INITIAL_URI, it)
                }
            }
            @Suppress("DEPRECATION") startActivityForResult(intent, 3001)
        } catch (e: Exception) {
            toast(s("Selettore cartelle non disponibile", "Folder picker not available"))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 3001 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: Exception) { }
        treeUri = uri
        loadEntries()
    }

    private fun loadEntries() {
        val tree = treeUri ?: return
        statusView.text = s("Lettura cartella…", "Reading folder…")
        thread {
            val found = mutableListOf<Entry>()
            var error: String? = null
            try {
                val treeId = DocumentsContract.getTreeDocumentId(tree)
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
                contentResolver.query(children, arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE),
                    null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val mime = c.getString(2) ?: ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                        val name = c.getString(1) ?: continue
                        found.add(Entry(c.getString(0), name))
                    }
                }
            } catch (e: Exception) { error = e.message }
            found.sortBy { it.name.lowercase(Locale.ROOT) }
            runOnUiThread {
                entries = found
                plans = emptyList()
                previewView.text = s("Nessuna anteprima ancora.", "No preview yet.")
                statusView.text = if (error != null)
                    s("Lettura non riuscita: $error", "Could not read folder: $error")
                else s("${found.size} file nella cartella. Imposta le regole e tocca Anteprima.",
                    "${found.size} files in folder. Set the rules and tap Preview.")
            }
        }
    }

    private fun splitName(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) to name.substring(dot)
        else name to ""
    }

    private fun makePreview() {
        if (treeUri == null || entries.isEmpty()) {
            toast(s("Prima scegli una cartella con file", "Choose a folder with files first"))
            return
        }
        val find = findField.text.toString()
        val replace = replaceField.text.toString()
        val prefix = prefixField.text.toString()
        val suffix = suffixField.text.toString()
        val numbering = numberBox.isChecked
        val start = startField.text.toString().toIntOrNull() ?: 1
        val pad = (padField.text.toString().toIntOrNull() ?: 3).coerceIn(1, 9)
        if (find.isEmpty() && prefix.isEmpty() && suffix.isEmpty() && !numbering) {
            toast(s("Imposta almeno una regola", "Set at least one rule"))
            return
        }
        val raw = entries.mapIndexed { i, entry ->
            val (base, ext) = splitName(entry.name)
            var newBase = if (find.isNotEmpty()) base.replace(find, replace) else base
            newBase = prefix + newBase + suffix
            if (numbering) newBase += " " + (start + i).toString().padStart(pad, '0')
            newBase = newBase.replace(Regex("[/\\\\:*?\"<>|]"), "_").trim()
            entry to (if (newBase.isEmpty()) entry.name else newBase + ext)
        }
        val targetCounts = raw.groupingBy { it.second.lowercase(Locale.ROOT) }.eachCount()
        val existing = entries.map { it.name.lowercase(Locale.ROOT) }.toSet()
        plans = raw.map { (entry, newName) ->
            val changed = newName != entry.name
            val conflict = changed && (
                (targetCounts[newName.lowercase(Locale.ROOT)] ?: 0) > 1 ||
                (newName.lowercase(Locale.ROOT) in existing &&
                    newName.lowercase(Locale.ROOT) != entry.name.lowercase(Locale.ROOT)))
            Plan(entry, newName, conflict)
        }
        val changed = plans.count { it.newName != it.entry.name && !it.conflict }
        val conflicts = plans.count { it.conflict }
        val unchanged = plans.count { it.newName == it.entry.name }
        val sb = StringBuilder()
        sb.append(s("Da rinominare: $changed · Collisioni saltate: $conflicts · Invariati: $unchanged\n\n",
            "To rename: $changed · Collisions skipped: $conflicts · Unchanged: $unchanged\n\n"))
        for (p in plans) {
            sb.append(when {
                p.conflict -> "⚠ ${p.entry.name} → ${p.newName} " +
                    s("(collisione, salto)", "(collision, skipped)")
                p.newName == p.entry.name -> "= ${p.entry.name}"
                else -> "${p.entry.name} → ${p.newName}"
            }).append('\n')
        }
        previewView.text = sb.toString()
        statusView.text = s("Anteprima pronta. Controllala, poi tocca Applica.",
            "Preview ready. Check it, then tap Apply.")
    }

    private fun confirmApply() {
        val todo = plans.filter { it.newName != it.entry.name && !it.conflict }
        if (treeUri == null || todo.isEmpty()) {
            toast(s("Niente da applicare: fai prima l'anteprima", "Nothing to apply: make a preview first"))
            return
        }
        ui.confirm(s("Rinomina in massa", "Batch rename"),
            s("Rinominare ${todo.size} file come in anteprima? Collisioni e invariati vengono saltati.",
                "Rename ${todo.size} files as previewed? Collisions and unchanged files are skipped."),
            s("Annulla", "Cancel"), s("Rinomina", "Rename")) { applyPlans(todo) }
    }

    private fun applyPlans(todo: List<Plan>) {
        val tree = treeUri ?: return
        statusView.text = s("Rinomina in corso…", "Renaming…")
        thread {
            var done = 0; var failed = 0
            for (p in todo) {
                try {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(tree, p.entry.docId)
                    val result = DocumentsContract.renameDocument(contentResolver, docUri, p.newName)
                    if (result != null) done++ else failed++
                } catch (e: Exception) { failed++ }
            }
            runOnUiThread {
                plans = emptyList()
                statusView.text = s("Fatto: $done rinominati, $failed errori. Rileggo la cartella…",
                    "Done: $done renamed, $failed errors. Reloading folder…")
                toast(s("$done file rinominati", "$done files renamed"))
                loadEntries()
            }
        }
    }
}
