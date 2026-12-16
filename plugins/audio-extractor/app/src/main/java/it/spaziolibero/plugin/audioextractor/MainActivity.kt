package it.spaziolibero.plugin.audioextractor

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/**
 * Plugin Krylo Manager Step 4: estrattore audio da video.
 * - Modalita' "Originale": remux della traccia audio senza ricodifica
 *   (qualita' identica) quando il contenitore Android la supporta.
 * - Modalita' "AAC": decodifica + ricodifica AAC .m4a, per codec che
 *   non si possono remuxare (MP3, AC3...) se il telefono li decodifica.
 * Nessun permesso, nessun internet: risultato in Download via
 * MediaStore, originale mai toccato, risultato verificato prima di
 * dire "fatto" (mai un file vuoto spacciato per estratto).
 */
class MainActivity : Activity() {

    private data class Track(val index: Int, val mime: String, val lang: String?,
        val channels: Int, val sampleRate: Int, val bitrate: Int, val durationUs: Long)

    private var sourceUri: Uri? = null
    private var sourcePath: String? = null
    private var sourceName = "video"
    private var tracks: List<Track> = emptyList()
    private var chosen = 0
    private var modeAac = false
    private var aacBitrate = 128_000
    @Volatile private var cancelled = false
    @Volatile private var busy = false

    private lateinit var info: TextView
    private lateinit var trackRow: LinearLayout
    private lateinit var modeLabel: TextView
    private lateinit var bitrateRow: LinearLayout
    private lateinit var extractBtn: Button
    private lateinit var cancelBtn: Button
    private lateinit var progress: TextView
    private lateinit var ui: KryloUi
    private var modeOriginalBtn: Button? = null
    private var modeAacBtn: Button? = null
    private val bitrateBtns = mutableMapOf<Int, Button>()
    private val trackBtns = mutableListOf<Button>()

    // Lingua scelta in Krylo Manager (ui.language), non quella del
    // telefono: traduzioni es/fr/de/pt in PluginStrings.
    private fun s(it: String, en: String) = PluginStrings.translate(ui.language, it, en)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // ui prima di tutto: s() legge ui.language e buildUi usa
        // tema/sfondo Krylo gia' risolti da KryloUi.
        ui = KryloUi(this)
        buildUi()
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Tema/lingua/sfondo Krylo cambiati mentre eravamo in
        // background: ricrea per applicarli (mai a estrazione in
        // corso, non si perde il lavoro in atto).
        if (KryloUi.appearanceChanged(this) && !busy) recreate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Se l'aspetto Krylo e' cambiato, recreate() rilegge il
        // nuovo intent in onCreate (file incluso); altrimenti
        // gestisci subito il nuovo file.
        if (KryloUi.appearanceChanged(this) && !busy) recreate()
        else if (!busy) handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val path = intent?.getStringExtra("krylo_file_path")
        @Suppress("DEPRECATION")
        val stream = intent?.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        val data = intent?.data ?: stream
        // URI content con grant prima del percorso: il plugin non ha
        // permessi storage. Il percorso resta fallback.
        when {
            data != null -> loadVideo(data, null)
            !path.isNullOrEmpty() && File(path).exists() -> loadVideo(null, path)
        }
    }

private fun label(text: String, size: Float = 15f, color: Int? = null, bold: Boolean = false) =
        ui.label(text, size, color ?: ui.ink, bold)

    private fun btn(text: String, primary: Boolean = false, click: () -> Unit) =
        ui.btn(text, primary, click)

    private fun buildUi() {
        val root = ui.rootLayout()
        root.addView(ui.header(R.drawable.ic_plugin, "Krylo Audio Extractor", s(
            "Estrai l'audio da un video. L'originale non viene mai toccato; il risultato va in Download.",
            "Extract the audio from a video. The original is never touched; the result goes to Download.")))

        val source = ui.card()
        source.addView(btn(s("Scegli video", "Choose video")) {
            if (busy) return@btn
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "video/*"; addCategory(Intent.CATEGORY_OPENABLE)
            }
            @Suppress("DEPRECATION") startActivityForResult(i, 10)
        }, ui.lp().apply { bottomMargin = ui.dp(12) })
        info = label(s("Nessun video scelto", "No video chosen"), 14f, ui.muted)
        source.addView(info)
        trackRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        source.addView(trackRow, ui.lp().apply { topMargin = ui.dp(10) })
        ui.add(root, source)

        val options = ui.card()
        modeLabel = label("", 15f, ui.ink, true)
        options.addView(modeLabel, ui.lp().apply { bottomMargin = ui.dp(8) })
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        modeOriginalBtn = ui.pill(s("Originale", "Original"), !modeAac) {
            modeAac = false; refreshLabels()
        }
        modeAacBtn = ui.pill("AAC .m4a", modeAac) {
            modeAac = true; refreshLabels()
        }
        modeRow.addView(modeOriginalBtn, ui.lp(0).apply { weight = 1f })
        modeRow.addView(modeAacBtn, ui.lp(0).apply {
            weight = 1f; leftMargin = ui.dp(8)
        })
        options.addView(modeRow, ui.lp().apply { bottomMargin = ui.dp(10) })

        bitrateRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (kbps in listOf(96, 128, 192)) {
            val b = ui.pill("$kbps kbps", aacBitrate == kbps * 1000) {
                aacBitrate = kbps * 1000; modeAac = true; refreshLabels()
            }
            bitrateBtns[kbps] = b
            bitrateRow.addView(b, ui.lp(0).apply {
                weight = 1f; if (kbps != 96) leftMargin = ui.dp(8)
            })
        }
        options.addView(bitrateRow)
        ui.add(root, options)

        extractBtn = btn(s("Estrai audio in Download", "Extract audio to Download"), true) { extract() }
        extractBtn.isEnabled = false; ui.styleButton(extractBtn, true)
        ui.add(root, extractBtn, bottom = 8)
        cancelBtn = btn(s("Annulla", "Cancel")) { cancelled = true }
        cancelBtn.visibility = View.GONE
        ui.add(root, cancelBtn, bottom = 8)
        progress = label("", 14f, ui.muted)
        ui.add(root, progress, bottom = 8)
        root.addView(label(s(
            "Originale = stessa qualità, nessuna ricodifica (AAC, AMR, Opus, Vorbis, FLAC). " +
            "Per MP3, AC3 e altri codec usa AAC: funziona se il telefono sa decodificarli, altrimenti te lo dico senza fingere.",
            "Original = same quality, no re-encoding (AAC, AMR, Opus, Vorbis, FLAC). " +
            "For MP3, AC3 and other codecs use AAC: it works if this phone can decode them, otherwise I will say so honestly."),
            13f, ui.muted))
        setContentView(ui.scroll(root))
        refreshLabels()
    }

        private fun refreshLabels() {
        if (!::modeLabel.isInitialized) return
        val tr = tracks.getOrNull(chosen)
        modeLabel.text = s("Modalità: ", "Mode: ") +
            if (modeAac) "AAC .m4a (${aacBitrate / 1000} kbps)"
            else s("Originale senza ricodifica", "Original, no re-encode") +
                if (tr != null && muxTarget(tr.mime) == null)
                    s(" — non disponibile per ${tr.mime}, scegli AAC",
                      " — not available for ${tr.mime}, choose AAC") else ""
        bitrateRow.visibility = if (modeAac) View.VISIBLE else View.GONE
        modeOriginalBtn?.let { ui.stylePill(it, !modeAac) }
        modeAacBtn?.let { ui.stylePill(it, modeAac) }
        bitrateBtns.forEach { (kbps, b) -> ui.stylePill(b, modeAac && aacBitrate == kbps * 1000) }
        trackBtns.forEachIndexed { n, b -> ui.stylePill(b, n == chosen) }
        extractBtn.isEnabled = !busy && tr != null && (modeAac || muxTarget(tr.mime) != null)
        ui.styleButton(extractBtn, true)
    }

    @Deprecated("startActivityForResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 10 && resultCode == RESULT_OK) data?.data?.let { loadVideo(it, null) }
    }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { if (it.isNotEmpty()) return it }
            }
        } catch (e: Exception) { }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "video"
    }

    private fun openExtractor(): MediaExtractor {
        val ex = MediaExtractor()
        val uri = sourceUri; val path = sourcePath
        when {
            uri != null -> {
                val pfd = contentResolver.openFileDescriptor(uri, "r")
                    ?: throw Exception(s("Video non leggibile", "Video not readable"))
                // Il fd va tenuto aperto finche' l'extractor vive:
                // MediaExtractor duplica il descrittore in setDataSource.
                pfd.use { ex.setDataSource(it.fileDescriptor) }
            }
            path != null -> ex.setDataSource(path)
            else -> throw Exception(s("Nessun video", "No video"))
        }
        return ex
    }

    private fun loadVideo(uri: Uri?, path: String?) {
        sourceUri = uri; sourcePath = path
        sourceName = if (path != null) File(path).name else displayName(uri!!)
        info.text = s("Lettura tracce…", "Reading tracks…")
        extractBtn.isEnabled = false
        thread {
            var found: List<Track> = emptyList()
            var error: String? = null
            try {
                val ex = openExtractor()
                val list = mutableListOf<Track>()
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                    if (!mime.startsWith("audio/")) continue
                    list.add(Track(i, mime,
                        if (f.containsKey(MediaFormat.KEY_LANGUAGE))
                            f.getString(MediaFormat.KEY_LANGUAGE) else null,
                        if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                            f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 0,
                        if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                            f.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0,
                        if (f.containsKey(MediaFormat.KEY_BIT_RATE))
                            f.getInteger(MediaFormat.KEY_BIT_RATE) else 0,
                        if (f.containsKey(MediaFormat.KEY_DURATION))
                            f.getLong(MediaFormat.KEY_DURATION) else 0L))
                }
                ex.release()
                found = list
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            runOnUiThread {
                tracks = found; chosen = 0
                trackRow.removeAllViews(); trackBtns.clear()
                if (error != null) {
                    info.text = s("Video non leggibile da questo telefono: ",
                        "Video not readable by this phone: ") + sourceName + " ($error)"
                } else if (found.isEmpty()) {
                    info.text = "$sourceName\n" + s(
                        "Nessuna traccia audio in questo video.",
                        "No audio track in this video.")
                } else {
                    val sb = StringBuilder(sourceName)
                    found.forEachIndexed { n, tr ->
                        sb.append("\n").append(n + 1).append(". ").append(tr.mime)
                        if (!tr.lang.isNullOrEmpty() && tr.lang != "und") sb.append(" · ").append(tr.lang)
                        if (tr.channels > 0) sb.append(" · ").append(tr.channels).append(" ch")
                        if (tr.sampleRate > 0) sb.append(" · ").append(tr.sampleRate).append(" Hz")
                        if (tr.bitrate > 0) sb.append(" · ").append(tr.bitrate / 1000).append(" kbps")
                        if (tr.durationUs > 0) sb.append(" · ").append(fmtDur(tr.durationUs))
                        if (muxTarget(tr.mime) == null) sb.append(
                            s(" (originale non remuxabile, usa AAC)",
                              " (original cannot be remuxed, use AAC)"))
                    }
                    info.text = sb.toString()
                    if (found.size > 1) {
                        found.forEachIndexed { n, tr ->
                            val tb = ui.pill(
                                s("Traccia ", "Track ") + (n + 1) +
                                    if (tr.lang.isNullOrEmpty() || tr.lang == "und") "" else " ${tr.lang}",
                                n == chosen) {
                                chosen = n; refreshLabels()
                                toast(s("Traccia scelta: ", "Chosen track: ") + (n + 1))
                            }
                            trackBtns.add(tb)
                            trackRow.addView(tb, ui.lp(0).apply {
                                weight = 1f; if (n > 0) leftMargin = ui.dp(8)
                            })
                        }
                    }
                    // Se l'originale non e' remuxabile, parti da AAC.
                    if (muxTarget(found[0].mime) == null) modeAac = true
                }
                refreshLabels()
            }
        }
    }

    private fun fmtDur(us: Long): String {
        val sec = us / 1_000_000
        return "%d:%02d".format(sec / 60, sec % 60)
    }

    /** Contenitore Android per remux senza ricodifica, o null. */
    private fun muxTarget(mime: String): Triple<Int, String, String>? = when (mime) {
        "audio/mp4a-latm" -> Triple(MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4, "m4a", "audio/mp4")
        "audio/3gpp", "audio/amr-wb" ->
            Triple(MediaMuxer.OutputFormat.MUXER_OUTPUT_3GPP, "3gp", "audio/3gpp")
        "audio/opus", "audio/vorbis", "audio/flac" ->
            if (Build.VERSION.SDK_INT >= 29)
                Triple(MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG, "ogg", "audio/ogg")
            else Triple(MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM, "webm", "audio/webm")
        else -> null
    }

    private fun extract() {
        val tr = tracks.getOrNull(chosen) ?: return
        if (busy) return
        busy = true; cancelled = false
        extractBtn.isEnabled = false
        cancelBtn.visibility = View.VISIBLE
        progress.text = s("Estrazione in corso…", "Extracting…")
        thread {
            var result: String? = null
            var error: String? = null
            var temp: File? = null
            try {
                val target = if (modeAac)
                    Triple(MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4, "m4a", "audio/mp4")
                else muxTarget(tr.mime)
                    ?: throw Exception(s(
                        "Codec ${tr.mime} non remuxabile senza ricodifica: scegli AAC.",
                        "Codec ${tr.mime} cannot be remuxed without re-encoding: choose AAC."))
                temp = File(cacheDir, "krylo-audio-extract.${target.second}")
                if (temp.exists()) temp.delete()
                if (modeAac) transcodeAac(tr, temp) else remux(tr, temp, target.first)
                if (cancelled) throw Exception(s("Annullato", "Cancelled"))
                verifyAudio(temp)
                val base = sourceName.substringBeforeLast('.', sourceName)
                    .replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "video" }
                result = copyToDownload(temp, "$base-audio.${target.second}", target.third)
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                try { temp?.delete() } catch (e: Exception) { }
            }
            runOnUiThread {
                busy = false
                cancelBtn.visibility = View.GONE
                progress.text = ""
                refreshLabels()
                if (result != null) toast(s("Salvato in Download: ", "Saved to Download: ") + result)
                else toast(s("Non riuscito: ", "Failed: ") + error)
            }
        }
    }

    private fun reportProgress(ptsUs: Long, durationUs: Long) {
        if (durationUs <= 0) return
        val pct = (ptsUs * 100 / durationUs).toInt().coerceIn(0, 100)
        runOnUiThread { progress.text = s("Estrazione in corso… ", "Extracting… ") + pct + "%" }
    }

    private fun remux(tr: Track, temp: File, muxFormat: Int) {
        val ex = openExtractor()
        var muxer: MediaMuxer? = null
        try {
            ex.selectTrack(tr.index)
            val format = ex.getTrackFormat(tr.index)
            muxer = MediaMuxer(temp.absolutePath, muxFormat)
            val outTrack = muxer.addTrack(format)
            muxer.start()
            val maxSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
                maxOf(format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE), 64 * 1024) else 1024 * 1024
            val buffer = ByteBuffer.allocate(maxSize)
            val info = MediaCodec.BufferInfo()
            var firstPts = -1L
            var samples = 0
            var lastReport = 0L
            while (!cancelled) {
                buffer.clear()
                val size = ex.readSampleData(buffer, 0)
                if (size < 0) break
                if (size == 0) { ex.advance(); continue }
                val pts = ex.sampleTime
                if (firstPts < 0) firstPts = pts
                info.offset = 0; info.size = size
                info.presentationTimeUs = maxOf(0L, pts - firstPts)
                info.flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                    MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                muxer.writeSampleData(outTrack, buffer, info)
                samples++
                if (pts - lastReport > 500_000) { lastReport = pts; reportProgress(pts, tr.durationUs) }
                ex.advance()
            }
            if (samples == 0 && !cancelled) throw Exception(s(
                "Nessun campione audio letto dal video.",
                "No audio samples read from the video."))
        } finally {
            try { muxer?.stop() } catch (e: Exception) { }
            try { muxer?.release() } catch (e: Exception) { }
            ex.release()
        }
    }

    private fun transcodeAac(tr: Track, temp: File) {
        val ex = openExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        try {
            ex.selectTrack(tr.index)
            val inFormat = ex.getTrackFormat(tr.index)
            val sampleRate = if (inFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val inChannels = if (inFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            val outChannels = minOf(2, maxOf(1, inChannels))

            decoder = try {
                MediaCodec.createDecoderByType(tr.mime)
            } catch (e: Exception) {
                throw Exception(s(
                    "Questo telefono non sa decodificare ${tr.mime}: estrazione non possibile.",
                    "This phone cannot decode ${tr.mime}: extraction not possible."))
            }
            decoder.configure(inFormat, null, null, 0)
            decoder.start()

            val encFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, outChannels).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, aacBitrate)
                setInteger(MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(temp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxTrack = -1
            var muxStarted = false

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var firstPts = -1L
            var lastReport = 0L
            var stall = 0

            while (!encoderDone && !cancelled) {
                var progressed = false
                // Extractor -> decoder
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        progressed = true
                        val buf = decoder.getInputBuffer(inIdx)!!
                        buf.clear()
                        val size = ex.readSampleData(buf, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pts = ex.sampleTime
                            if (firstPts < 0) firstPts = pts
                            decoder.queueInputBuffer(inIdx, 0, size,
                                maxOf(0L, pts - firstPts), 0)
                            if (pts - lastReport > 500_000) {
                                lastReport = pts; reportProgress(pts, tr.durationUs)
                            }
                            ex.advance()
                        }
                    }
                }
                // Decoder -> encoder (PCM 16 bit, downmix a stereo se serve)
                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 10_000)
                    if (outIdx >= 0) {
                        progressed = true
                        val pcm = decoder.getOutputBuffer(outIdx)!!
                        val isEos = decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (decInfo.size > 0) {
                            val bytes = ByteArray(decInfo.size)
                            pcm.position(decInfo.offset)
                            pcm.get(bytes, 0, decInfo.size)
                            val mixed = downmix(bytes, inChannels, outChannels)
                            var off = 0
                            while (off < mixed.size && !cancelled) {
                                val encIdx = encoder.dequeueInputBuffer(10_000)
                                if (encIdx < 0) continue
                                val encBuf = encoder.getInputBuffer(encIdx)!!
                                encBuf.clear()
                                val chunk = minOf(encBuf.remaining(), mixed.size - off)
                                encBuf.put(mixed, off, chunk)
                                encoder.queueInputBuffer(encIdx, 0, chunk,
                                    decInfo.presentationTimeUs, 0)
                                off += chunk
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            decoderDone = true
                            var sent = false
                            while (!sent && !cancelled) {
                                val encIdx = encoder.dequeueInputBuffer(10_000)
                                if (encIdx >= 0) {
                                    encoder.queueInputBuffer(encIdx, 0, 0,
                                        decInfo.presentationTimeUs,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    sent = true
                                }
                            }
                        }
                    }
                }
                // Encoder -> muxer
                val encOut = encoder.dequeueOutputBuffer(encInfo, 10_000)
                if (encOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    progressed = true
                    muxTrack = muxer.addTrack(encoder.outputFormat)
                    muxer.start(); muxStarted = true
                } else if (encOut >= 0) {
                    progressed = true
                    val buf = encoder.getOutputBuffer(encOut)!!
                    if (encInfo.size > 0 && muxStarted &&
                        encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        buf.position(encInfo.offset)
                        buf.limit(encInfo.offset + encInfo.size)
                        muxer.writeSampleData(muxTrack, buf, encInfo)
                    }
                    val isEos = encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    encoder.releaseOutputBuffer(encOut, false)
                    if (isEos) encoderDone = true
                }
                if (progressed) stall = 0 else if (++stall > 3000) throw Exception(s(
                    "Decodifica bloccata su questo telefono.",
                    "Decoding stalled on this phone."))
            }
            if (!muxStarted && !cancelled) throw Exception(s(
                "Nessun audio prodotto dalla decodifica.",
                "No audio produced by decoding."))
            if (muxStarted) muxer.stop()
        } finally {
            try { decoder?.stop() } catch (e: Exception) { }
            try { decoder?.release() } catch (e: Exception) { }
            try { encoder?.stop() } catch (e: Exception) { }
            try { encoder?.release() } catch (e: Exception) { }
            try { muxer?.release() } catch (e: Exception) { }
            ex.release()
        }
    }

    /** PCM 16 bit interleaved: da N canali a 1/2, media dei canali. */
    private fun downmix(pcm: ByteArray, inCh: Int, outCh: Int): ByteArray {
        if (inCh <= outCh || inCh <= 0) return pcm
        val frameIn = inCh * 2
        val frames = pcm.size / frameIn
        val out = ByteArray(frames * outCh * 2)
        for (f in 0 until frames) {
            for (c in 0 until outCh) {
                // Canale sinistro da 0, destro da 1 (o media se mono in uscita).
                var sum = 0; var count = 0
                if (outCh == 1) {
                    for (k in 0 until inCh) { sum += sample(pcm, f * frameIn + k * 2); count++ }
                } else {
                    sum = sample(pcm, f * frameIn + c * 2); count = 1
                    if (inCh > 2) { // aggiungi centro ai due lati
                        sum += sample(pcm, f * frameIn + 2 * 2) / 2
                    }
                }
                val v = (sum / count).coerceIn(-32768, 32767)
                val o = f * outCh * 2 + c * 2
                out[o] = (v and 0xFF).toByte()
                out[o + 1] = ((v shr 8) and 0xFF).toByte()
            }
        }
        return out
    }

    private fun sample(pcm: ByteArray, off: Int): Int {
        if (off + 1 >= pcm.size) return 0
        return (pcm[off].toInt() and 0xFF) or (pcm[off + 1].toInt() shl 8)
    }

    /** Il risultato deve essere un audio vero: traccia presente, non vuoto. */
    private fun verifyAudio(temp: File) {
        if (!temp.exists() || temp.length() < 1024) throw Exception(s(
            "Risultato vuoto o troppo piccolo: non lo salvo come estratto.",
            "Result empty or too small: not saving it as extracted."))
        val ex = MediaExtractor()
        try {
            ex.setDataSource(temp.absolutePath)
            var hasAudio = false
            for (i in 0 until ex.trackCount) {
                val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) hasAudio = true
            }
            if (!hasAudio) throw Exception(s(
                "Risultato senza traccia audio leggibile: non lo salvo.",
                "Result has no readable audio track: not saving it."))
        } finally { ex.release() }
    }

    private fun copyToDownload(temp: File, fileName: String, mime: String): String {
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
        try {
            val out = contentResolver.openOutputStream(uri)
                ?: throw Exception(s("Download non accessibile", "Download not accessible"))
            out.use { o -> temp.inputStream().use { it.copyTo(o) } }
        } catch (e: Exception) {
            try { contentResolver.delete(uri, null, null) } catch (x: Exception) { }
            throw e
        }
        return fileName
    }
}
