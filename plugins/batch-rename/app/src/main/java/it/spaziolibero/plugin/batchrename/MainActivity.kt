package it.spaziolibero.plugin.batchrename

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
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

    private lateinit var statusView: TextView
    private lateinit var previewView: TextView
    private lateinit var findField: EditText
    private lateinit var replaceField: EditText
    private lateinit var prefixField: EditText
    private lateinit var suffixField: EditText
    private lateinit var numberBox: CheckBox
    private lateinit var startField: EditText
    private lateinit var padField: EditText

    private val itLang get() = Locale.getDefault().language == "it"
    private fun s(it: String, en: String) = if (itLang) it else en
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        kryloDir = intent?.getStringExtra("krylo_current_dir")
            ?: intent?.getStringExtra("krylo_file_path")?.substringBeforeLast('/')
        if (!kryloDir.isNullOrEmpty()) {
            statusView.text = s(
                "Cartella da Krylo: $kryloDir\nTocca «Scegli cartella» e confermala nel selettore di sistema: senza quel permesso il plugin non puo' rinominare (nessun permesso storage).",
                "Folder from Krylo: $kryloDir\nTap “Choose folder” and confirm it in the system picker: without that grant the plugin cannot rename (no storage permission).")
        }
    }

    private fun label(text: String, size: Float = 15f, color: Int = Color.WHITE) =
        TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color)
            setPadding(dp(4), dp(8), dp(4), dp(4))
        }

    private fun btn(text: String, click: () -> Unit) = Button(this).apply {
        this.text = text; isAllCaps = false; minHeight = dp(48)
        setOnClickListener { click() }
    }

    private fun field(hint: String, numeric: Boolean = false) = EditText(this).apply {
        this.hint = hint; setTextColor(Color.WHITE); isSingleLine = true
        setHintTextColor(Color.rgb(150, 155, 165))
        if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
    }

    private fun row(vararg views: View): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (v in views) addView(v, LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(12))
            setBackgroundColor(Color.rgb(18, 18, 24))
        }
        root.addView(label("Krylo Batch Rename", 22f))
        statusView = label(s(
            "Scegli una cartella: rinomino solo i file diretti, con anteprima obbligatoria prima di applicare.",
            "Choose a folder: only direct files are renamed, with a mandatory preview before applying."),
            13f, Color.rgb(190, 195, 205))
        root.addView(statusView)
        root.addView(row(
            btn(s("Scegli cartella", "Choose folder")) { pickFolder() },
            btn(s("Anteprima", "Preview")) { makePreview() },
            btn(s("Applica", "Apply")) { confirmApply() }
        ))
        findField = field(s("Trova…", "Find…"))
        replaceField = field(s("Sostituisci con…", "Replace with…"))
        root.addView(row(findField, replaceField))
        prefixField = field(s("Prefisso…", "Prefix…"))
        suffixField = field(s("Suffisso…", "Suffix…"))
        root.addView(row(prefixField, suffixField))
        numberBox = CheckBox(this).apply {
            text = s("Numerazione", "Numbering"); setTextColor(Color.WHITE)
        }
        startField = field(s("Da (1)", "From (1)"), numeric = true)
        padField = field(s("Cifre (3)", "Digits (3)"), numeric = true)
        root.addView(row(numberBox, startField, padField))
        previewView = label(s("Nessuna anteprima ancora.", "No preview yet."),
            13f, Color.rgb(220, 224, 232))
        root.addView(ScrollView(this).apply { addView(previewView) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(label(s(
            "Estensione conservata. Nomi in collisione o invariati vengono saltati, mai sovrascritti. Nessuna rinomina senza conferma.",
            "Extension is kept. Colliding or unchanged names are skipped, never overwritten. Nothing is renamed without confirmation."),
            12f, Color.rgb(150, 155, 165)))
        setContentView(root)
    }

    private fun pickFolder() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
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
        AlertDialog.Builder(this)
            .setTitle(s("Rinomina in massa", "Batch rename"))
            .setMessage(s("Rinominare ${todo.size} file come in anteprima? Collisioni e invariati vengono saltati.",
                "Rename ${todo.size} files as previewed? Collisions and unchanged files are skipped."))
            .setNegativeButton(s("Annulla", "Cancel"), null)
            .setPositiveButton(s("Rinomina", "Rename")) { _, _ -> applyPlans(todo) }
            .show()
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
