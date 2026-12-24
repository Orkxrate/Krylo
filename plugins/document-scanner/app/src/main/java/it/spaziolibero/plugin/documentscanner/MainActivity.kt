package it.spaziolibero.plugin.documentscanner

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Plugin Step 6 Krylo Manager: scanner documenti.
 * Nessun permesso, nessun internet, niente OCR promesso.
 * Fotocamera di sistema (foto a piena risoluzione in cache via
 * provider proprio) o immagini dal selettore di sistema / da Krylo.
 * Pagine multiple, rotazione, filtri Documento/Grigio/Bianco e nero,
 * salvataggio PDF multipagina o JPG in Download via MediaStore.
 * Originali mai toccati.
 */
class MainActivity : Activity() {

    private val pages = mutableListOf<Bitmap>()
    private var current = 0
    private var filter = "documento"
    private var cameraFile: File? = null
    @Volatile private var busy = false

    private lateinit var ui: KryloUi
    private lateinit var status: TextView
    private lateinit var preview: ImageView
    private lateinit var pageLabel: TextView
    private lateinit var progressBar: ProgressBar
    private val filterBtns = mutableMapOf<String, Button>()

    private fun s(it: String, en: String) =
        PluginStrings.translate(ui.language, it, en)
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = KryloUi(this)
        buildUi()
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (KryloUi.appearanceChanged(this) && !busy && pages.isEmpty()) recreate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun streamUri(intent: Intent?): Uri? =
        if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent?.getParcelableExtra(Intent.EXTRA_STREAM)

    private fun handleIntent(intent: Intent?) {
        val uri = streamUri(intent) ?: intent?.data
        val path = intent?.getStringExtra("krylo_file_path")
        when {
            uri != null -> loadUris(listOf(uri))
            !path.isNullOrEmpty() && File(path).exists() ->
                loadUris(listOf(Uri.fromFile(File(path))))
        }
    }

    private fun buildUi() {
        val root = ui.rootLayout()
        root.addView(ui.header(R.drawable.ic_plugin, "Krylo Document Scanner", s(
            "Scansiona documenti con la fotocamera o da immagini: pagine multiple, filtri, PDF o JPG in Download. Niente OCR.",
            "Scan documents with the camera or from images: multiple pages, filters, PDF or JPG to Download. No OCR.")))

        val scanCard = ui.card()
        scanCard.addView(ui.section(s("Scansione", "Scan")))
        status = ui.label(s(
            "Fotografa un documento o scegli immagini esistenti. Puoi aggiungere piu' pagine prima di salvare.",
            "Photograph a document or pick existing images. You can add more pages before saving."),
            14f, ui.muted)
        scanCard.addView(status, ui.lp().apply { bottomMargin = ui.dp(12) })
        scanCard.addView(ui.row(
            ui.btn(s("Fotocamera", "Camera"), true) { takePhoto() },
            ui.btn(s("Scegli immagini", "Pick images")) { pickImages() }))
        ui.add(root, scanCard)

        val pageCard = ui.card()
        pageCard.addView(ui.section(s("Pagine", "Pages")))
        preview = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = ui.rounded(ui.cream, 16)
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            minimumHeight = ui.dp(220)
            contentDescription = s("Anteprima pagina", "Page preview")
        }
        pageCard.addView(preview, ui.lp().apply { bottomMargin = ui.dp(10) })
        pageLabel = ui.label("", 14f, ui.muted, true)
        pageCard.addView(pageLabel, ui.lp().apply { bottomMargin = ui.dp(10) })
        pageCard.addView(ui.row(
            ui.btn(s("Indietro", "Previous")) {
                if (current > 0) { current--; refresh() } },
            ui.btn(s("Ruota", "Rotate")) { rotateCurrent() },
            ui.btn(s("Elimina pagina", "Delete page")) { deleteCurrent() },
            ui.btn(s("Avanti", "Next")) {
                if (current < pages.size - 1) { current++; refresh() } }))
        pageCard.addView(ui.label(s("Filtro", "Filter"), 13f, ui.muted, true),
            ui.lp().apply { topMargin = ui.dp(14); bottomMargin = ui.dp(8) })
        val filters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((key, label) in listOf(
                "originale" to s("Originale", "Original"),
                "documento" to s("Documento", "Document"),
                "grigio" to s("Grigio", "Gray"),
                "bn" to s("Bianco e nero", "Black and white"))) {
            val b = ui.pill(label, key == filter) {
                filter = key
                filterBtns.forEach { (k, btn) -> ui.stylePill(btn, k == filter) }
                refresh()
            }
            filterBtns[key] = b
            filters.addView(b, ui.lp(0).apply {
                weight = 1f; if (key != "originale") leftMargin = ui.dp(8)
            })
        }
        pageCard.addView(filters)
        ui.add(root, pageCard)

        val saveCard = ui.card()
        saveCard.addView(ui.section(s("Salva", "Save")))
        saveCard.addView(ui.label(s(
            "Il PDF contiene tutte le pagine con il filtro scelto. I JPG vengono salvati uno per pagina. Tutto va in Download, gli originali non vengono toccati.",
            "The PDF contains all pages with the chosen filter. JPGs are saved one per page. Everything goes to Download, originals are never touched."),
            14f, ui.muted), ui.lp().apply { bottomMargin = ui.dp(12) })
        saveCard.addView(ui.row(
            ui.btn(s("Salva PDF", "Save PDF"), true) { savePdf() },
            ui.btn(s("Salva JPG", "Save JPG")) { saveJpgs() }))
        progressBar = ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal).apply {
            visibility = View.GONE; isIndeterminate = ui.animationsEnabled
            contentDescription = s("Progresso", "Progress")
            if (!ui.animationsEnabled) { max = 100; progress = 50 }
        }
        ui.styleSeekProgress(progressBar)
        saveCard.addView(progressBar, ui.lp().apply { topMargin = ui.dp(12) })
        ui.add(root, saveCard)

        setContentView(ui.scroll(root))
        refresh()
    }

    // KryloUi non espone lo stile progress: tinta accent locale.
    private fun KryloUi.styleSeekProgress(p: ProgressBar) {
        p.progressTintList = android.content.res.ColorStateList.valueOf(accent)
        p.indeterminateTintList = android.content.res.ColorStateList.valueOf(accent)
    }

    private fun refresh() {
        if (pages.isEmpty()) {
            preview.setImageBitmap(null)
            pageLabel.text = s("Nessuna pagina", "No pages yet")
        } else {
            current = current.coerceIn(0, pages.size - 1)
            preview.setImageBitmap(applyFilter(pages[current]))
            pageLabel.text = s(
                "Pagina ${current + 1} di ${pages.size}",
                "Page ${current + 1} of ${pages.size}")
        }
    }

    private fun rotateCurrent() {
        if (pages.isEmpty()) return
        val src = pages[current]
        val m = Matrix().apply { postRotate(90f) }
        pages[current] = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        refresh()
    }

    private fun deleteCurrent() {
        if (pages.isEmpty()) return
        ui.confirm(s("Elimina pagina", "Delete page"),
            s("Eliminare la pagina ${current + 1}? L'originale non viene toccato.",
              "Delete page ${current + 1}? The original is not touched."),
            s("Annulla", "Cancel"), s("Elimina", "Delete")) {
            pages.removeAt(current)
            if (current > 0) current--
            refresh()
        }
    }

    private fun takePhoto() {
        try {
            val dir = File(cacheDir, "scan").apply { mkdirs() }
            val f = File(dir, "scan-" + System.currentTimeMillis() + ".jpg")
            cameraFile = f
            val uri = CacheShareProvider.uriFor(f)
            val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newUri(contentResolver, f.name, uri)
            }
            @Suppress("DEPRECATION") startActivityForResult(i, REQ_CAMERA)
        } catch (e: Exception) {
            toast(s("Fotocamera non disponibile", "Camera not available"))
        }
    }

    private fun pickImages() {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            @Suppress("DEPRECATION") startActivityForResult(i, REQ_PICK)
        } catch (e: Exception) {
            toast(s("Selettore immagini non disponibile", "Image picker not available"))
        }
    }

    @Deprecated("startActivityForResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQ_CAMERA -> cameraFile?.takeIf { it.exists() && it.length() > 0 }
                ?.let { loadUris(listOf(Uri.fromFile(it))) }
            REQ_PICK -> {
                val uris = mutableListOf<Uri>()
                data?.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { uris.add(it) }
                }
                if (uris.isEmpty()) data?.data?.let { uris.add(it) }
                if (uris.isNotEmpty()) loadUris(uris)
            }
        }
    }

    private fun openStream(uri: Uri) =
        if (uri.scheme == "file") FileInputStream(File(uri.path!!))
        else contentResolver.openInputStream(uri)

    private fun loadUris(uris: List<Uri>) {
        if (busy) return
        busy = true
        progressBar.visibility = View.VISIBLE
        status.text = s("Caricamento pagine…", "Loading pages…")
        thread {
            var added = 0
            var failed = 0
            for (uri in uris) {
                try {
                    val bmp = decode(uri)
                    if (bmp != null) {
                        runOnUiThread { pages.add(bmp); current = pages.size - 1 }
                        added++
                    } else failed++
                } catch (e: Exception) { failed++ }
            }
            runOnUiThread {
                busy = false
                progressBar.visibility = View.GONE
                refresh()
                status.text = when {
                    added > 0 && failed == 0 -> s(
                        "Pagine pronte: ${pages.size}. Aggiungine altre o salva in PDF/JPG.",
                        "Pages ready: ${pages.size}. Add more or save as PDF/JPG.")
                    added > 0 -> s(
                        "Aggiunte $added pagine, $failed non leggibili.",
                        "Added $added pages, $failed unreadable.")
                    else -> s("Immagine non leggibile", "Unreadable image")
                }
            }
        }
    }

    private fun decode(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2200) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = openStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null
        // Rotazione EXIF (foto fotocamera).
        val orientation = try {
            openStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) { ExifInterface.ORIENTATION_NORMAL }
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
        }
        if (!m.isIdentity)
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        return bmp
    }

    private fun applyFilter(src: Bitmap): Bitmap {
        if (filter == "originale") return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cm = ColorMatrix()
        when (filter) {
            "grigio" -> cm.setSaturation(0f)
            "documento" -> {
                // Grigio + contrasto: testo piu' leggibile, fondo piu' pulito.
                val gray = ColorMatrix().apply { setSaturation(0f) }
                val contrast = 1.35f
                val t = (-0.5f * contrast + 0.5f) * 255f
                val cmContrast = ColorMatrix(floatArrayOf(
                    contrast, 0f, 0f, 0f, t,
                    0f, contrast, 0f, 0f, t,
                    0f, 0f, contrast, 0f, t,
                    0f, 0f, 0f, 1f, 0f))
                cm.set(gray); cm.postConcat(cmContrast)
            }
            "bn" -> {
                val gray = ColorMatrix().apply { setSaturation(0f) }
                val contrast = 2.6f
                val t = (-0.62f * contrast + 0.5f) * 255f
                val cmContrast = ColorMatrix(floatArrayOf(
                    contrast, 0f, 0f, 0f, t,
                    0f, contrast, 0f, 0f, t,
                    0f, 0f, contrast, 0f, t,
                    0f, 0f, 0f, 1f, 0f))
                cm.set(gray); cm.postConcat(cmContrast)
            }
        }
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun stamp(): String =
        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())

    private fun saveToDownload(name: String, mime: String, bytes: ByteArray): Boolean {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= 29)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val collection = if (Build.VERSION.SDK_INT >= 29)
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        else MediaStore.Files.getContentUri("external")
        val uri = contentResolver.insert(collection, values) ?: return false
        return try {
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: return false
            // Verifica: file presente e non vuoto.
            val size = contentResolver.query(uri,
                arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
            } ?: -1L
            size > 0
        } catch (e: Exception) {
            try { contentResolver.delete(uri, null, null) } catch (x: Exception) { }
            false
        }
    }

    private fun requirePages(): Boolean {
        if (pages.isEmpty()) {
            toast(s("Prima aggiungi almeno una pagina", "Add at least one page first"))
            return false
        }
        if (busy) return false
        return true
    }

    private fun savePdf() {
        if (!requirePages()) return
        busy = true
        progressBar.visibility = View.VISIBLE
        status.text = s("Creazione PDF…", "Creating PDF…")
        val snapshot = pages.toList()
        val name = "Krylo-scan-" + stamp() + ".pdf"
        thread {
            var ok = false
            try {
                val doc = PdfDocument()
                for (page in snapshot) {
                    val bmp = applyFilter(page)
                    // Pagina A4 a 150 dpi circa, immagine adattata.
                    val pw = 1240; val ph = 1754
                    val info = PdfDocument.PageInfo.Builder(pw, ph, doc.pages.size + 1).create()
                    val pdfPage = doc.startPage(info)
                    val scale = minOf(pw.toFloat() / bmp.width, ph.toFloat() / bmp.height)
                    val w = (bmp.width * scale).toInt()
                    val h = (bmp.height * scale).toInt()
                    val left = (pw - w) / 2; val top = (ph - h) / 2
                    pdfPage.canvas.drawColor(android.graphics.Color.WHITE)
                    pdfPage.canvas.drawBitmap(bmp, null,
                        Rect(left, top, left + w, top + h),
                        Paint(Paint.FILTER_BITMAP_FLAG))
                    doc.finishPage(pdfPage)
                }
                val out = ByteArrayOutputStream()
                doc.writeTo(out)
                doc.close()
                ok = out.size() > 0 && saveToDownload(name, "application/pdf", out.toByteArray())
            } catch (e: Exception) { ok = false }
            runOnUiThread {
                busy = false
                progressBar.visibility = View.GONE
                status.text = if (ok) s(
                    "PDF salvato in Download: $name (${snapshot.size} pagine)",
                    "PDF saved to Download: $name (${snapshot.size} pages)")
                else s("Salvataggio PDF non riuscito", "PDF saving failed")
                toast(status.text.toString())
            }
        }
    }

    private fun saveJpgs() {
        if (!requirePages()) return
        busy = true
        progressBar.visibility = View.VISIBLE
        status.text = s("Salvataggio JPG…", "Saving JPGs…")
        val snapshot = pages.toList()
        val base = "Krylo-scan-" + stamp()
        thread {
            var saved = 0
            snapshot.forEachIndexed { i, page ->
                try {
                    val out = ByteArrayOutputStream()
                    applyFilter(page).compress(Bitmap.CompressFormat.JPEG, 92, out)
                    val name = if (snapshot.size == 1) "$base.jpg"
                        else base + "-" + (i + 1) + ".jpg"
                    if (out.size() > 0 && saveToDownload(name, "image/jpeg", out.toByteArray()))
                        saved++
                } catch (e: Exception) { }
            }
            runOnUiThread {
                busy = false
                progressBar.visibility = View.GONE
                status.text = if (saved > 0) s(
                    "Salvati $saved JPG in Download",
                    "Saved $saved JPGs to Download")
                else s("Salvataggio JPG non riuscito", "JPG saving failed")
                toast(status.text.toString())
            }
        }
    }

    companion object {
        private const val REQ_CAMERA = 21
        private const val REQ_PICK = 22
    }
}
