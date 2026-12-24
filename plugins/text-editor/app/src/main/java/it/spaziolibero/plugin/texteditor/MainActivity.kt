package it.spaziolibero.plugin.texteditor

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import kotlin.concurrent.thread

/**
 * Plugin Step 2 Krylo Manager: editor testo/codice avanzato.
 * Aperto da Krylo (extra krylo_file_path e/o data content:// con
 * grant), dal launcher con selettore di sistema, o via Apri con.
 * Nessun permesso, nessun internet. L'originale non viene mai
 * sovrascritto in silenzio: "Salva" chiede conferma e funziona solo
 * se il file/URI e' davvero scrivibile; "Salva copia" va in Download.
 */
class MainActivity : Activity() {

    private var sourceUri: Uri? = null
    private var sourcePath: String? = null
    private var sourceName = "documento.txt"
    private var dirty = false
    private var loading = false
    private var wrap = true
    private var fontSize = 15f

    private lateinit var editor: CodeEditText
    private lateinit var statsView: TextView
    private lateinit var findField: EditText
    private lateinit var replaceField: EditText
    private lateinit var caseBox: CheckBox
    private lateinit var ui: KryloUi
    private var wrapBtn: Button? = null

    private val handler = Handler(Looper.getMainLooper())
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()
    private var lastSnapshot = ""
    private var snapshotRunnable: Runnable? = null
    private var highlightRunnable: Runnable? = null

    // Lingua secondo la scelta in Krylo Manager (ui.language);
    // s() va chiamata solo dopo l'inizializzazione di ui in onCreate.
    private fun s(it: String, en: String) =
        PluginStrings.translate(ui.language, it, en)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = KryloUi(this)
        buildUi()
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Tema/lingua/sfondo cambiati in Krylo mentre eravamo in
        // background: ricrea per applicarli, ma mai perdendo
        // modifiche non salvate.
        if (::ui.isInitialized && KryloUi.appearanceChanged(this) && !dirty)
            recreate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (KryloUi.appearanceChanged(this)) {
            // recreate() riesegue onCreate con il nuovo intent
            // (gia' impostato con setIntent), che lo gestisce.
            if (dirty) confirmDiscard { recreate() } else recreate()
        } else if (dirty) confirmDiscard { handleIntent(intent) }
        else handleIntent(intent)
    }

    @Deprecated("onBackPressed")
    override fun onBackPressed() {
        if (dirty) confirmDiscard { finish() } else super.onBackPressed()
    }

    private fun confirmDiscard(action: () -> Unit) {
        ui.confirm(s("Modifiche non salvate", "Unsaved changes"),
            s("Hai modifiche non salvate. Vuoi davvero continuare e perderle?",
                "You have unsaved changes. Continue and lose them?"),
            s("Annulla", "Cancel"), s("Continua", "Continue")) { action() }
    }

    private fun handleIntent(intent: Intent?) {
        val path = intent?.getStringExtra("krylo_file_path")
        @Suppress("DEPRECATION")
        val stream = intent?.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        val data = intent?.data ?: stream
        val sharedText = intent?.getStringExtra(Intent.EXTRA_TEXT)
        when {
            // URI content con grant prima del percorso: nessun permesso storage.
            data != null -> loadFrom(data, null)
            !path.isNullOrEmpty() && File(path).exists() -> loadFrom(null, path)
            !sharedText.isNullOrEmpty() -> setDocument(sharedText, "testo-condiviso.txt", null, null)
        }
    }

private fun label(text: String, size: Float = 15f, color: Int? = null, bold: Boolean = false) =
        ui.label(text, size, color ?: ui.ink, bold)

    private fun btn(text: String, primary: Boolean = false, click: () -> Unit) =
        ui.btn(text, primary, click)

    private fun row(vararg views: View): LinearLayout = ui.row(*views)

    private fun buildUi() {
        val root = ui.rootLayout()
        root.addView(ui.header(R.drawable.ic_plugin, "Krylo Text Editor", s(
            "Testo e codice: cerca/sostituisci, statistiche, a capo, annulla. L'originale non viene mai sovrascritto in silenzio.",
            "Text and code: find/replace, stats, wrap, undo. The original is never overwritten silently.")))

        val tools = ui.card()
        statsView = label(s("Nessun file aperto. Apri un file o scrivi e salva una copia in Download.",
            "No file open. Open a file, or type and save a copy to Download."),
            13f, ui.muted)
        tools.addView(statsView, ui.lp().apply { bottomMargin = ui.dp(12) })
        tools.addView(row(
            btn(s("Apri", "Open")) { if (dirty) confirmDiscard { pickFile() } else pickFile() },
            btn(s("Nuovo", "New")) {
                if (dirty) confirmDiscard { setDocument("", "documento.txt", null, null) }
                else setDocument("", "documento.txt", null, null)
            },
            btn(s("Salva", "Save")) { saveOriginal() },
            btn(s("Salva copia", "Save copy"), true) { saveCopy() }
        ), ui.lp().apply { bottomMargin = ui.dp(8) })
        wrapBtn = ui.pill(s("A capo", "Wrap"), wrap) {
            wrap = !wrap; applyWrap(); refreshHeader(); toast(if (wrap)
                s("Ritorno a capo attivo", "Word wrap on") else s("Ritorno a capo disattivo", "Word wrap off"))
        }
        tools.addView(row(
            btn(s("Annulla", "Undo")) { undo() },
            btn(s("Ripeti", "Redo")) { redo() },
            ui.pill("A-") { fontSize = (fontSize - 1f).coerceAtLeast(11f)
                editor.textSize = ui.scaledText(fontSize) }
                .apply { contentDescription =
                    s("Riduci dimensione testo", "Decrease text size") },
            ui.pill("A+") { fontSize = (fontSize + 1f).coerceAtMost(24f)
                editor.textSize = ui.scaledText(fontSize) }
                .apply { contentDescription =
                    s("Aumenta dimensione testo", "Increase text size") },
            wrapBtn!!
        ), ui.lp().apply { bottomMargin = ui.dp(8) })

        findField = ui.field(s("Cerca…", "Find…"))
        replaceField = ui.field(s("Sostituisci con…", "Replace with…"))
        tools.addView(row(findField, replaceField), ui.lp().apply { bottomMargin = ui.dp(8) })
        caseBox = ui.check(s("Maiuscole/minuscole", "Match case"))
        tools.addView(row(
            btn(s("Trova", "Find next")) { findNext() },
            btn(s("Sostituisci", "Replace")) { replaceOne() },
            btn(s("Sostituisci tutto", "Replace all")) { replaceAll() }
        ), ui.lp().apply { bottomMargin = ui.dp(4) })
        tools.addView(caseBox)
        ui.add(root, tools)

        editor = CodeEditText(this).apply {
            setTextColor(ui.ink)
            setHintTextColor(ui.muted)
            hint = s("Scrivi qui…", "Type here…")
            typeface = Typeface.MONOSPACE
            textSize = ui.scaledText(fontSize)
            gravity = Gravity.TOP or Gravity.START
            background = ui.rounded(ui.cardBg, 20)
            lineColor = ui.muted
            gutterColor = ui.accentSoft
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(ui.dp(58), ui.dp(12), ui.dp(12), ui.dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(c: CharSequence?, a: Int, b: Int, n: Int) {}
                override fun onTextChanged(c: CharSequence?, a: Int, b: Int, n: Int) {}
                override fun afterTextChanged(e: Editable?) {
                    if (loading) return
                    dirty = true
                    refreshHeader()
                    scheduleSnapshot()
                    scheduleHighlight()
                }
            })
        }
        applyWrap()
        root.addView(editor, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            bottomMargin = ui.dp(12)
        })
        root.addView(label(s(
            "Salva copia va sempre in Download. Salva sull'originale chiede conferma e funziona solo se il file è scrivibile; da Krylo il grant è di sola lettura, quindi usa Salva copia.",
            "Save copy always goes to Download. Saving over the original asks first and only works if the file is writable; from Krylo the grant is read-only, so use Save copy."),
            12f, ui.muted))
        setContentView(ui.content(root))
        refreshHeader()
    }

        private fun applyWrap() {
        if (!::editor.isInitialized) return
        editor.setHorizontallyScrolling(!wrap)
        editor.isHorizontalScrollBarEnabled = !wrap
        editor.isVerticalScrollBarEnabled = true
    }

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "text/*", "application/json", "application/xml",
                "application/javascript", "application/x-sh"))
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        @Suppress("DEPRECATION") startActivityForResult(i, 10)
    }

    @Deprecated("startActivityForResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 10 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                val flags = (data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
                if (flags != 0) contentResolver.takePersistableUriPermission(uri, flags)
            } catch (e: Exception) { }
            loadFrom(uri, null)
        }
    }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { if (it.isNotEmpty()) return it }
            }
        } catch (e: Exception) { }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "documento.txt"
    }

    private fun openStream(uri: Uri?, path: String?): InputStream? = try {
        when {
            uri != null -> contentResolver.openInputStream(uri)
            path != null -> FileInputStream(File(path))
            else -> null
        }
    } catch (e: Exception) { null }

    private fun loadFrom(uri: Uri?, path: String?) {
        val name = if (path != null) File(path).name else displayName(uri!!)
        statsView.text = s("Caricamento…", "Loading…")
        thread {
            var text: String? = null
            var error: String? = null
            try {
                val bytes = openStream(uri, path)?.use { it.readBytes() }
                    ?: throw Exception("unreadable")
                if (bytes.size > 5 * 1024 * 1024) {
                    error = s("File troppo grande per l'editor (oltre 5 MB). Non lo apro a metà.",
                        "File too large for the editor (over 5 MB). I will not open it halfway.")
                } else if (bytes.take(8192).any { it.toInt() == 0 }) {
                    error = s("Questo sembra un file binario, non testo. Non lo modifico.",
                        "This looks like a binary file, not text. I will not edit it.")
                } else {
                    text = decodeText(bytes)
                }
            } catch (e: Exception) {
                error = s("Impossibile leggere il file. Controlla che esista ancora e riprova.",
                    "Cannot read the file. Check it still exists and try again.")
            }
            runOnUiThread {
                if (text != null) setDocument(text, name, uri, path)
                else { toast(error ?: ""); refreshHeader() }
            }
        }
    }

    private fun decodeText(bytes: ByteArray): String = when {
        bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte() ->
            String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
            String(bytes, Charset.forName("UTF-16LE"))
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
            String(bytes, Charset.forName("UTF-16BE"))
        else -> String(bytes, Charsets.UTF_8)
    }

    private fun setDocument(text: String, name: String, uri: Uri?, path: String?) {
        loading = true
        sourceUri = uri; sourcePath = path; sourceName = name
        editor.setText(text)
        editor.setSelection(0)
        loading = false
        dirty = false
        undoStack.clear(); redoStack.clear(); lastSnapshot = text
        refreshHeader()
        scheduleHighlight()
    }

    private fun refreshHeader() {
        if (!::editor.isInitialized) return
        val text = editor.text?.toString() ?: ""
        val lines = if (text.isEmpty()) 0 else text.count { it == '\n' } + 1
        val words = text.split(Regex("\\s+")).count { it.isNotEmpty() }
        wrapBtn?.let { ui.stylePill(it, wrap) }
        statsView.text = sourceName + (if (dirty) " •" else "") + "  ·  " +
            s("$lines righe · $words parole · ${text.length} caratteri",
              "$lines lines · $words words · ${text.length} characters")
    }

    // --- Undo/redo a snapshot (debounce) ---
    private fun scheduleSnapshot() {
        snapshotRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable {
            val now = editor.text?.toString() ?: ""
            if (now != lastSnapshot) {
                undoStack.addLast(lastSnapshot)
                while (undoStack.size > 60) undoStack.removeFirst()
                redoStack.clear()
                lastSnapshot = now
            }
        }
        snapshotRunnable = r
        handler.postDelayed(r, 700)
    }

    private fun applySnapshot(text: String) {
        loading = true
        val pos = editor.selectionStart.coerceIn(0, text.length)
        editor.setText(text)
        editor.setSelection(pos)
        loading = false
        dirty = true
        lastSnapshot = text
        refreshHeader()
        scheduleHighlight()
    }

    private fun undo() {
        snapshotRunnable?.let { handler.removeCallbacks(it) }
        val now = editor.text?.toString() ?: ""
        if (now != lastSnapshot) {
            undoStack.addLast(lastSnapshot); lastSnapshot = now
        }
        if (undoStack.isEmpty()) { toast(s("Niente da annullare", "Nothing to undo")); return }
        redoStack.addLast(now)
        applySnapshot(undoStack.removeLast())
    }

    private fun redo() {
        if (redoStack.isEmpty()) { toast(s("Niente da ripetere", "Nothing to redo")); return }
        undoStack.addLast(editor.text?.toString() ?: "")
        applySnapshot(redoStack.removeLast())
    }

    // --- Cerca / sostituisci ---
    private fun findFrom(start: Int): Int {
        val needle = findField.text?.toString() ?: ""
        if (needle.isEmpty()) return -1
        val hay = editor.text?.toString() ?: ""
        return if (caseBox.isChecked) hay.indexOf(needle, start)
               else hay.indexOf(needle, start, ignoreCase = true)
    }

    private fun findNext() {
        val needle = findField.text?.toString() ?: ""
        if (needle.isEmpty()) { toast(s("Scrivi cosa cercare", "Type what to find")); return }
        var idx = findFrom(editor.selectionEnd.coerceAtLeast(0))
        if (idx < 0) idx = findFrom(0)
        if (idx < 0) { toast(s("Non trovato", "Not found")); return }
        editor.requestFocus()
        editor.setSelection(idx, idx + needle.length)
    }

    private fun replaceOne() {
        val needle = findField.text?.toString() ?: ""
        if (needle.isEmpty()) { toast(s("Scrivi cosa cercare", "Type what to find")); return }
        val selStart = editor.selectionStart; val selEnd = editor.selectionEnd
        val selected = if (selStart in 0..selEnd && selEnd <= (editor.text?.length ?: 0))
            editor.text?.substring(selStart, selEnd) ?: "" else ""
        val matches = if (caseBox.isChecked) selected == needle
                      else selected.equals(needle, ignoreCase = true)
        if (!matches) { findNext(); return }
        editor.text?.replace(selStart, selEnd, replaceField.text?.toString() ?: "")
        findNext()
    }

    private fun replaceAll() {
        val needle = findField.text?.toString() ?: ""
        if (needle.isEmpty()) { toast(s("Scrivi cosa cercare", "Type what to find")); return }
        val hay = editor.text?.toString() ?: ""
        var count = 0; var idx = 0
        val out = StringBuilder()
        while (true) {
            val found = if (caseBox.isChecked) hay.indexOf(needle, idx)
                        else hay.indexOf(needle, idx, ignoreCase = true)
            if (found < 0) break
            out.append(hay, idx, found).append(replaceField.text?.toString() ?: "")
            idx = found + needle.length; count++
        }
        if (count == 0) { toast(s("Non trovato", "Not found")); return }
        out.append(hay, idx, hay.length)
        undoStack.addLast(hay)
        applySnapshot(out.toString())
        toast(s("Sostituite $count occorrenze", "Replaced $count occurrences"))
    }

    // --- Salvataggio ---
    private fun saveOriginal() {
        if (sourceUri == null && sourcePath == null) {
            toast(s("Nessun file originale: usa Salva copia in Download.",
                "No original file: use Save copy to Download.")); return
        }
        ui.confirm(s("Salva sull'originale?", "Save over the original?"), s("Sovrascrivo $sourceName con il testo attuale?",
                "Overwrite $sourceName with the current text?"), s("Annulla", "Cancel"), s("Salva", "Save")) { doSaveOriginal() }
    }

    private fun doSaveOriginal() {
        val bytes = (editor.text?.toString() ?: "").toByteArray(Charsets.UTF_8)
        thread {
            var ok = false
            try {
                when {
                    sourcePath != null -> {
                        val f = File(sourcePath!!)
                        if (f.canWrite()) { FileOutputStream(f).use { it.write(bytes) }; ok = true }
                    }
                    sourceUri != null -> {
                        contentResolver.openOutputStream(sourceUri!!, "wt")?.use { it.write(bytes); ok = true }
                    }
                }
            } catch (e: Exception) { ok = false }
            runOnUiThread {
                if (ok) {
                    dirty = false; lastSnapshot = editor.text?.toString() ?: ""
                    refreshHeader()
                    toast(s("Salvato: $sourceName", "Saved: $sourceName"))
                } else {
                    toast(s("Originale non scrivibile da qui (grant di sola lettura o permessi). Usa Salva copia in Download.",
                        "Original is not writable from here (read-only grant or permissions). Use Save copy to Download."))
                }
            }
        }
    }

    private fun saveCopy() {
        val name = sourceName.ifEmpty { "documento.txt" }
        val bytes = (editor.text?.toString() ?: "").toByteArray(Charsets.UTF_8)
        thread {
            var saved: String? = null
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
                        contentResolver.update(uri, values, null, null)
                        saved = displayName(uri)
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    var f = File(dir, name); var n = 1
                    while (f.exists()) {
                        val base = name.substringBeforeLast('.', name)
                        val ext = name.substringAfterLast('.', "")
                        f = File(dir, if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext"); n++
                    }
                    FileOutputStream(f).use { it.write(bytes) }
                    saved = f.name
                }
            } catch (e: Exception) { saved = null }
            runOnUiThread {
                if (saved != null) {
                    dirty = false; lastSnapshot = editor.text?.toString() ?: ""
                    refreshHeader()
                    toast(s("Copia salvata in Download: $saved", "Copy saved to Download: $saved"))
                } else toast(s("Salvataggio copia non riuscito.", "Save copy failed."))
            }
        }
    }

    // --- Evidenziazione leggera codice (solo file piccoli) ---
    private fun scheduleHighlight() {
        highlightRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable { highlight() }
        highlightRunnable = r
        handler.postDelayed(r, 500)
    }

    private fun highlight() {
        val editable = editor.text ?: return
        if (editable.length > 200_000) return
        loading = true
        try {
            editable.getSpans(0, editable.length, ForegroundColorSpan::class.java)
                .forEach { editable.removeSpan(it) }
            val text = editable.toString()
            val keyword = Regex("\\b(fun|val|var|class|object|if|else|when|for|while|return|import|package|public|private|static|void|int|new|function|const|let|def|print|echo|true|false|null|None|True|False)\\b")
            for (m in keyword.findAll(text)) {
                editable.setSpan(ForegroundColorSpan(ui.accent),
                    m.range.first, m.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val number = Regex("\\b\\d+(\\.\\d+)?\\b")
            for (m in number.findAll(text)) {
                editable.setSpan(ForegroundColorSpan(if (ui.dark) Color.parseColor("#E3B341") else Color.parseColor("#B8860B")),
                    m.range.first, m.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val comment = Regex("(?m)(//.*$|#.*$)")
            for (m in comment.findAll(text)) {
                editable.setSpan(ForegroundColorSpan(ui.muted),
                    m.range.first, m.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } catch (e: Exception) { }
        loading = false
    }
}

/** EditText con numeri di riga nel margine sinistro. */
class CodeEditText(context: Context) : EditText(context) {
    var lineColor: Int = Color.rgb(120, 130, 145)
        set(v) { field = v; linePaint.color = v; invalidate() }
    var gutterColor: Int = Color.rgb(38, 38, 48)
        set(v) { field = v; gutterPaint.color = v; invalidate() }
    private val linePaint = Paint().apply {
        color = Color.rgb(120, 130, 145)
        textAlign = Paint.Align.RIGHT
        isAntiAlias = true
    }
    private val gutterPaint = Paint().apply { color = Color.rgb(38, 38, 48) }

    override fun onDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density
        val gutter = (48 * density).toInt()
        canvas.drawRect(scrollX.toFloat(), scrollY.toFloat(),
            (scrollX + gutter).toFloat(), (scrollY + height).toFloat(), gutterPaint)
        linePaint.textSize = textSize * 0.85f
        val layout = layout
        if (layout != null) {
            val first = layout.getLineForVertical(scrollY)
            val last = layout.getLineForVertical(scrollY + height)
            var previousNumber = -1
            for (line in first..last) {
                // Con il ritorno a capo una riga logica occupa piu' righe
                // visive: numero solo sulla prima.
                val logical = text?.substring(0, layout.getLineStart(line))?.count { it == '\n' } ?: line
                if (logical == previousNumber) continue
                previousNumber = logical
                val y = layout.getLineBaseline(line).toFloat()
                canvas.drawText((logical + 1).toString(),
                    scrollX + gutter - 8 * density, y, linePaint)
            }
        }
        super.onDraw(canvas)
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        invalidate()
    }

    override fun onScrollChanged(horiz: Int, vert: Int, oldHoriz: Int, oldVert: Int) {
        super.onScrollChanged(horiz, vert, oldHoriz, oldVert)
        invalidate()
    }
}
