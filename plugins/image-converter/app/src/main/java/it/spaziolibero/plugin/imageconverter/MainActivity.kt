package it.spaziolibero.plugin.imageconverter

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlin.concurrent.thread

/**
 * Plugin pilota Krylo Manager: convertitore immagini.
 * Aperto da Krylo (extra krylo_file_path e/o data content:// con
 * grant) oppure dal launcher con selettore di sistema.
 * Nessun permesso, nessun internet: salvataggio in Download via
 * MediaStore, originale mai toccato.
 */
class MainActivity : Activity() {

    private var sourceUri: Uri? = null
    private var sourcePath: String? = null
    private var sourceName = "image"
    private var bitmap: Bitmap? = null
    private var format = "JPEG"
    private var scalePct = 100
    private var quality = 90

    private lateinit var preview: ImageView
    private lateinit var info: TextView
    private lateinit var formatLabel: TextView
    private lateinit var scaleLabel: TextView
    private lateinit var qualityLabel: TextView
    private lateinit var convertBtn: Button
    private lateinit var ui: KryloUi
    private val formatBtns = mutableMapOf<String, Button>()
    private val scaleBtns = mutableMapOf<Int, Button>()

    // Lingua scelta in Krylo Manager (via KryloUi), non quella di
    // sistema. ui e' inizializzata in onCreate prima di buildUi()/
    // handleIntent() e nessuna s() viene chiamata prima.
    private fun s(it: String, en: String) = PluginStrings.translate(ui.language, it, en)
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
        // Tema/lingua/sfondo cambiati in Krylo mentre il plugin era
        // in background: ricrea per applicare la nuova appearance.
        if (::ui.isInitialized && KryloUi.appearanceChanged(this)) recreate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Se l'appearance e' cambiata ricrea (onCreate gestira' il
        // nuovo intent gia' impostato con setIntent), altrimenti
        // gestisci subito il file ricevuto.
        if (KryloUi.appearanceChanged(this)) recreate() else handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val path = intent?.getStringExtra("krylo_file_path")
        @Suppress("DEPRECATION")
        val stream = intent?.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        val data = intent?.data ?: stream
        // URI content con grant prima del percorso: il plugin non ha
        // permessi storage, File(path) puo' esistere ma non essere
        // leggibile. Il percorso resta fallback.
        when {
            data != null -> loadImage(data, null)
            !path.isNullOrEmpty() && File(path).exists() -> loadImage(null, path)
        }
    }

private fun label(text: String, size: Float = 15f, color: Int? = null, bold: Boolean = false) =
        ui.label(text, size, color ?: ui.ink, bold)

    private fun btn(text: String, primary: Boolean = false, click: () -> Unit) =
        ui.btn(text, primary, click)

    private fun buildUi() {
        val root = ui.rootLayout()
        root.addView(ui.header(R.drawable.ic_plugin, "Krylo Image Converter", s(
            "Converti, ridimensiona e comprimi un'immagine. L'originale non viene mai toccato; il risultato va in Download.",
            "Convert, resize and compress an image. The original is never touched; the result goes to Download.")))

        val source = ui.card()
        source.addView(btn(s("Scegli immagine", "Choose image")) {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE)
            }
            @Suppress("DEPRECATION") startActivityForResult(i, 10)
        }, ui.lp().apply { bottomMargin = ui.dp(12) })
        preview = ImageView(this).apply {
            adjustViewBounds = true; maxHeight = ui.dp(320)
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = ui.rounded(ui.accentSoft, 16)
            contentDescription = s("Anteprima immagine", "Image preview")
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
        }
        source.addView(preview, ui.lp().apply { bottomMargin = ui.dp(8) })
        info = label(s("Nessuna immagine scelta", "No image chosen"), 14f, ui.muted)
        source.addView(info)
        ui.add(root, source)

        val options = ui.card()
        formatLabel = label("", 15f, ui.ink, true)
        options.addView(formatLabel, ui.lp().apply { bottomMargin = ui.dp(8) })
        val fmtRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (f in listOf("JPEG", "PNG", "WebP")) {
            val b = ui.pill(f, f == format) { format = f; refreshLabels() }
            formatBtns[f] = b
            fmtRow.addView(b, ui.lp(0).apply {
                weight = 1f; if (f != "JPEG") leftMargin = ui.dp(8)
            })
        }
        options.addView(fmtRow, ui.lp().apply { bottomMargin = ui.dp(16) })

        scaleLabel = label("", 15f, ui.ink, true)
        options.addView(scaleLabel, ui.lp().apply { bottomMargin = ui.dp(8) })
        val scaleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (pct in listOf(100, 75, 50, 25)) {
            val b = ui.pill("$pct%", pct == scalePct) { scalePct = pct; refreshLabels() }
            scaleBtns[pct] = b
            scaleRow.addView(b, ui.lp(0).apply {
                weight = 1f; if (pct != 100) leftMargin = ui.dp(8)
            })
        }
        options.addView(scaleRow, ui.lp().apply { bottomMargin = ui.dp(16) })

        qualityLabel = label("", 15f, ui.ink, true)
        options.addView(qualityLabel)
        options.addView(SeekBar(this).apply {
            max = 90; progress = quality - 10; ui.styleSeek(this)
            contentDescription = s("Qualità JPEG/WebP", "JPEG/WebP quality")
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    quality = p + 10; refreshLabels()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        ui.add(root, options)

        convertBtn = btn(s("Converti e salva in Download", "Convert and save to Download"), true) { convert() }
        convertBtn.isEnabled = false; ui.styleButton(convertBtn, true)
        ui.add(root, convertBtn)
        root.addView(label(s(
            "Formati in uscita: JPEG, PNG, WebP. Se il formato di partenza non è supportato dal telefono, te lo dico senza fingere.",
            "Output formats: JPEG, PNG, WebP. If the source format is not supported by this phone, I will say so honestly."),
            13f, ui.muted))
        setContentView(ui.scroll(root))
        refreshLabels()
    }

        private fun refreshLabels() {
        if (!::formatLabel.isInitialized) return
        formatBtns.forEach { (f, b) -> ui.stylePill(b, f == format) }
        scaleBtns.forEach { (pct, b) -> ui.stylePill(b, pct == scalePct) }
        if (::convertBtn.isInitialized) ui.styleButton(convertBtn, true)
        formatLabel.text = s("Formato: ", "Format: ") + format
        val b = bitmap
        scaleLabel.text = s("Ridimensiona: ", "Resize: ") + scalePct + "%" +
            if (b != null) "  (${b.width * scalePct / 100}×${b.height * scalePct / 100})" else ""
        qualityLabel.text = s("Qualità JPEG/WebP: ", "JPEG/WebP quality: ") + quality +
            if (format == "PNG") s(" (PNG è senza perdita)", " (PNG is lossless)") else ""
    }

    @Deprecated("startActivityForResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 10 && resultCode == RESULT_OK) {
            data?.data?.let { loadImage(it, null) }
        }
    }

    private fun openStream(): InputStream? = try {
        when {
            sourcePath != null -> FileInputStream(File(sourcePath!!))
            sourceUri != null -> contentResolver.openInputStream(sourceUri!!)
            else -> null
        }
    } catch (e: Exception) { null }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { if (it.isNotEmpty()) return it }
            }
        } catch (e: Exception) { }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "image"
    }

    private fun loadImage(uri: Uri?, path: String?) {
        sourceUri = uri; sourcePath = path
        sourceName = if (path != null) File(path).name else displayName(uri!!)
        info.text = s("Caricamento…", "Loading…")
        convertBtn.isEnabled = false; ui.styleButton(convertBtn, true)
        thread {
            var bmp: Bitmap? = null
            var origW = 0; var origH = 0
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                openStream()?.use { BitmapFactory.decodeStream(it, null, bounds) }
                origW = bounds.outWidth; origH = bounds.outHeight
                if (origW > 0 && origH > 0) {
                    var sample = 1
                    while (origW / (sample * 2) >= 1024 && origH / (sample * 2) >= 1024) sample *= 2
                    // Non scendere sotto il necessario per l'uscita scelta:
                    // campiona solo immagini enormi (lato lungo > 6144).
                    while (maxOf(origW, origH) / sample > 6144) sample *= 2
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    bmp = openStream()?.use { BitmapFactory.decodeStream(it, null, opts) }
                    if (bmp != null) bmp = applyExifRotation(bmp)
                }
            } catch (e: Exception) { bmp = null }
            runOnUiThread {
                bitmap = bmp
                if (bmp == null) {
                    preview.setImageDrawable(null)
                    info.text = s(
                        "Formato non supportato da questo telefono: $sourceName",
                        "Format not supported by this phone: $sourceName")
                    convertBtn.isEnabled = false; ui.styleButton(convertBtn, true)
                } else {
                    preview.setImageBitmap(bmp)
                    info.text = "$sourceName\n${origW}×${origH}" +
                        if (bmp.width != origW || bmp.height != origH)
                            s(" (anteprima ridotta per memoria)", " (preview reduced for memory)") else ""
                    convertBtn.isEnabled = true; ui.styleButton(convertBtn, true)
                }
                refreshLabels()
            }
        }
    }

    private fun applyExifRotation(bmp: Bitmap): Bitmap {
        val orientation = try {
            openStream()?.use { ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
                ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) { ExifInterface.ORIENTATION_NORMAL }
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            else -> return bmp
        }
        return try {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        } catch (e: Exception) { bmp }
    }

    private fun convert() {
        val src = bitmap ?: return
        convertBtn.isEnabled = false; ui.styleButton(convertBtn, true)
        toast(s("Conversione in corso…", "Converting…"))
        thread {
            var result: String? = null
            var error: String? = null
            try {
                val w = maxOf(1, src.width * scalePct / 100)
                val h = maxOf(1, src.height * scalePct / 100)
                var out = if (w == src.width && h == src.height) src
                    else Bitmap.createScaledBitmap(src, w, h, true)
                // JPEG non ha trasparenza: fondo bianco, non nero.
                if (format == "JPEG" && out.hasAlpha()) {
                    val flat = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(flat)
                    canvas.drawColor(Color.WHITE)
                    canvas.drawBitmap(out, 0f, 0f, null)
                    out = flat
                }
                val ext = when (format) { "JPEG" -> "jpg"; "PNG" -> "png"; else -> "webp" }
                val mime = when (format) {
                    "JPEG" -> "image/jpeg"; "PNG" -> "image/png"; else -> "image/webp"
                }
                val base = sourceName.substringBeforeLast('.', sourceName)
                    .replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "image" }
                val fileName = "$base-krylo.$ext"
                val compressFormat = when (format) {
                    "JPEG" -> Bitmap.CompressFormat.JPEG
                    "PNG" -> Bitmap.CompressFormat.PNG
                    else -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
                        else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    if (Build.VERSION.SDK_INT >= 29)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val collection = if (Build.VERSION.SDK_INT >= 29)
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI
                else MediaStore.Files.getContentUri("external")
                val uri = contentResolver.insert(collection, values)
                    ?: throw Exception(s("Download non accessibile", "Download not accessible"))
                val ok = contentResolver.openOutputStream(uri)?.use { stream ->
                    out.compress(compressFormat, quality, stream)
                } ?: false
                if (!ok) {
                    try { contentResolver.delete(uri, null, null) } catch (e: Exception) { }
                    throw Exception(s("Conversione fallita", "Conversion failed"))
                }
                result = fileName
            } catch (e: Exception) {
                error = e.message ?: s("Errore sconosciuto", "Unknown error")
            }
            runOnUiThread {
                convertBtn.isEnabled = true; ui.styleButton(convertBtn, true)
                if (result != null) toast(s("Salvato in Download: ", "Saved to Download: ") + result)
                else toast(s("Non riuscito: ", "Failed: ") + error)
            }
        }
    }
}
