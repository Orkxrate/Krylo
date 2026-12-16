package it.spaziolibero.app

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.InvertedLuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.Result
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.GenericMultipleBarcodeReader

/**
 * Scanner codici Krylo Manager 1.4.4: QR e codici a barre, decodifica locale ZXing.
 *
 * Prima (fino a 1.4.3): solo QR_CODE, un tentativo HybridBinarizer + inverso,
 * rotazione EXIF ignorata. Un EAN su una confezione, un DataMatrix, un
 * PDF417 o un codice di traverso non venivano letti mai.
 *
 * Ora: tutti i formati che ZXing sa leggere, tentativi in cascata dal piu'
 * economico al piu' costoso (originale, inverso, istogramma globale,
 * screenshot pulito, riduzioni, rotazioni 90/270/180 per i codici 1D di
 * traverso, ritaglio centrale, contrasto stirato), piu' codici nella stessa
 * immagine, e validazione della cifra di controllo EAN/UPC prima di
 * accettare un risultato: niente falsi positivi dichiarati veri.
 *
 * Modulo puro su pixel ARGB: nessuna dipendenza Android, testabile su JVM.
 */
object CodeScanner {

    data class ScannedCode(val text: String, val format: String)

    private val FORMATS = listOf(
        BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC,
        BarcodeFormat.PDF_417, BarcodeFormat.MAXICODE,
        BarcodeFormat.EAN_13, BarcodeFormat.EAN_8,
        BarcodeFormat.UPC_A, BarcodeFormat.UPC_E, BarcodeFormat.UPC_EAN_EXTENSION,
        BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93,
        BarcodeFormat.ITF, BarcodeFormat.CODABAR,
        BarcodeFormat.RSS_14, BarcodeFormat.RSS_EXPANDED
    )

    private fun prettyFormat(f: BarcodeFormat): String = when (f) {
        BarcodeFormat.QR_CODE -> "QR"
        BarcodeFormat.DATA_MATRIX -> "DataMatrix"
        BarcodeFormat.AZTEC -> "Aztec"
        BarcodeFormat.PDF_417 -> "PDF417"
        BarcodeFormat.MAXICODE -> "MaxiCode"
        BarcodeFormat.EAN_13 -> "EAN-13"
        BarcodeFormat.EAN_8 -> "EAN-8"
        BarcodeFormat.UPC_A -> "UPC-A"
        BarcodeFormat.UPC_E -> "UPC-E"
        BarcodeFormat.UPC_EAN_EXTENSION -> "UPC/EAN ext"
        BarcodeFormat.CODE_128 -> "Code 128"
        BarcodeFormat.CODE_39 -> "Code 39"
        BarcodeFormat.CODE_93 -> "Code 93"
        BarcodeFormat.ITF -> "ITF"
        BarcodeFormat.CODABAR -> "Codabar"
        BarcodeFormat.RSS_14 -> "RSS-14"
        BarcodeFormat.RSS_EXPANDED -> "RSS Expanded"
        else -> f.name
    }

    /** Cifra di controllo EAN-13/EAN-8/UPC-A: se non torna, non e' vero. */
    private fun validCheckDigit(text: String, format: BarcodeFormat): Boolean {
        // Solo EAN/UPC hanno cifra di controllo da verificare: per gli
        // altri formati il testo e' libero (un QR con lettere e' valido).
        if (format !in setOf(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8,
                BarcodeFormat.UPC_A, BarcodeFormat.UPC_E)) return true
        val digits = text.filter { it.isDigit() }
        if (digits.length != text.length) return false
        return when (format) {
            BarcodeFormat.EAN_13 -> digits.length == 13 && eanCheck(digits, 1)
            BarcodeFormat.EAN_8 -> digits.length == 8 && eanCheck(digits, 3)
            BarcodeFormat.UPC_A -> digits.length == 12 && eanCheck(digits, 3)
            // UPC-E: ZXing valida gia' internamente espandendo a UPC-A.
            BarcodeFormat.UPC_E -> digits.length == 8
            else -> true
        }
    }

    private fun eanCheck(digits: String, firstWeight: Int): Boolean {
        var sum = 0
        var weight = firstWeight
        for (i in 0 until digits.length - 1) {
            sum += (digits[i] - '0') * weight
            weight = if (weight == 1) 3 else 1
        }
        val check = (10 - (sum % 10)) % 10
        return check == digits.last() - '0'
    }

    private fun accept(r: Result): ScannedCode? {
        val text = r.text ?: return null
        if (text.isBlank()) return null
        // Solo caratteri di controllo = lettura spazzatura, non un codice.
        if (text.none { it.code >= 0x20 }) return null
        if (!validCheckDigit(text, r.barcodeFormat)) return null
        return ScannedCode(text, prettyFormat(r.barcodeFormat))
    }

    private class Img(val pixels: IntArray, val w: Int, val h: Int)

    private fun rotate90(img: Img, clockwise: Boolean): Img {
        val out = IntArray(img.pixels.size)
        for (y in 0 until img.h) for (x in 0 until img.w) {
            val src = img.pixels[y * img.w + x]
            if (clockwise) out[x * img.h + (img.h - 1 - y)] = src
            else out[(img.w - 1 - x) * img.h + y] = src
        }
        return Img(out, img.h, img.w)
    }

    private fun rotate180(img: Img): Img {
        val out = IntArray(img.pixels.size)
        for (i in img.pixels.indices) out[img.pixels.size - 1 - i] = img.pixels[i]
        return Img(out, img.w, img.h)
    }

    private fun centerCrop(img: Img, fraction: Double): Img {
        val cw = (img.w * fraction).toInt().coerceAtLeast(1)
        val ch = (img.h * fraction).toInt().coerceAtLeast(1)
        val x0 = (img.w - cw) / 2; val y0 = (img.h - ch) / 2
        val out = IntArray(cw * ch)
        for (y in 0 until ch)
            System.arraycopy(img.pixels, (y0 + y) * img.w + x0, out, y * cw, cw)
        return Img(out, cw, ch)
    }

    /** Riduzione con media a blocchi: toglie rumore dalle foto enormi. */
    private fun downscale(img: Img, maxSide: Int): Img {
        val side = maxOf(img.w, img.h)
        if (side <= maxSide) return img
        val factor = side.toDouble() / maxSide
        val nw = (img.w / factor).toInt().coerceAtLeast(1)
        val nh = (img.h / factor).toInt().coerceAtLeast(1)
        val out = IntArray(nw * nh)
        for (y in 0 until nh) for (x in 0 until nw) {
            val sx = (x * factor).toInt().coerceAtMost(img.w - 1)
            val sy = (y * factor).toInt().coerceAtMost(img.h - 1)
            out[y * nw + x] = img.pixels[sy * img.w + sx]
        }
        return Img(out, nw, nh)
    }

    /**
     * Bordo bianco intorno: codici ritagliati stretti senza quiet zone
     * (EAN ne richiede ~9 moduli) non si leggono; con il bordo si'.
     */
    private fun padWhite(img: Img, fraction: Double): Img {
        val px = (img.w * fraction).toInt().coerceAtLeast(8)
        val py = (img.h * fraction).toInt().coerceAtLeast(8)
        val nw = img.w + px * 2; val nh = img.h + py * 2
        val out = IntArray(nw * nh) { (0xFF shl 24) or (255 shl 16) or (255 shl 8) or 255 }
        for (y in 0 until img.h)
            System.arraycopy(img.pixels, y * img.w, out, (y + py) * nw + px, img.w)
        return Img(out, nw, nh)
    }

    /** Stira il contrasto sulla luminanza: foto slavate o in penombra. */
    private fun contrastStretch(img: Img): Img {
        var min = 255; var max = 0
        val lum = IntArray(img.pixels.size)
        for (i in img.pixels.indices) {
            val p = img.pixels[i]
            val l = ((p shr 16 and 0xFF) * 299 + (p shr 8 and 0xFF) * 587 +
                (p and 0xFF) * 114) / 1000
            lum[i] = l
            if (l < min) min = l
            if (l > max) max = l
        }
        if (max - min < 40) return img // gia' contrastata o quasi piatta
        val out = IntArray(img.pixels.size)
        val range = (max - min).toDouble()
        for (i in lum.indices) {
            val v = (((lum[i] - min) / range) * 255).toInt().coerceIn(0, 255)
            out[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return Img(out, img.w, img.h)
    }

    private fun hints(pure: Boolean = false): Map<DecodeHintType, Any> {
        val m = mutableMapOf<DecodeHintType, Any>(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to FORMATS,
            DecodeHintType.ALSO_INVERTED to true
        )
        if (pure) m[DecodeHintType.PURE_BARCODE] = true
        return m
    }

    private fun tryDecode(img: Img, global: Boolean, pure: Boolean = false): List<ScannedCode> {
        fun freshBitmap(): BinaryBitmap {
            val source = RGBLuminanceSource(img.w, img.h, img.pixels)
            return BinaryBitmap(
                if (global) GlobalHistogramBinarizer(source) else HybridBinarizer(source))
        }
        val h = hints(pure)
        // Prima tutti i codici presenti, poi il singolo come ripiego.
        // Bitmap FRESCA per il singolo: GenericMultipleBarcodeReader
        // maschera le zone trovate e muta la black matrix; riusarla
        // faceva fallire anche codici puliti (verificato su JVM).
        try {
            val multi = GenericMultipleBarcodeReader(MultiFormatReader())
            val results = multi.decodeMultiple(freshBitmap(), h)
            val codes = results.mapNotNull { accept(it) }
                .distinctBy { it.format + "|" + it.text }
            if (codes.isNotEmpty()) return codes
        } catch (e: Exception) { /* nessun codice multiplo: prova singolo */ }
        return try {
            val r = MultiFormatReader().decode(freshBitmap(), h)
            listOfNotNull(accept(r))
        } catch (e: Exception) { emptyList() }
    }

    private fun tryInverted(img: Img): List<ScannedCode> {
        val source = InvertedLuminanceSource(RGBLuminanceSource(img.w, img.h, img.pixels))
        return try {
            val r = MultiFormatReader().decode(
                BinaryBitmap(HybridBinarizer(source)), hints())
            listOfNotNull(accept(r))
        } catch (e: Exception) { emptyList() }
    }

    /**
     * Decodifica con tentativi in cascata e tetto di tempo: su una foto
     * senza codici non deve macinare per minuti sui telefoni deboli.
     */
    fun decode(pixels: IntArray, w: Int, h: Int, deadlineMs: Long = 20_000): List<ScannedCode> {
        if (w <= 0 || h <= 0 || pixels.size < w * h) return emptyList()
        val start = System.currentTimeMillis()
        fun timeLeft() = System.currentTimeMillis() - start < deadlineMs
        val base = downscale(Img(pixels, w, h), 2400)

        val attempts = mutableListOf<() -> List<ScannedCode>>()
        attempts += { tryDecode(base, global = false) }
        attempts += { tryInverted(base) }
        attempts += { tryDecode(base, global = false, pure = true) } // screenshot puliti
        attempts += { tryDecode(base, global = true) }
        // Scale diverse: il detector ZXing a certe dimensioni manca codici
        // validi che a un'altra scala legge subito (verificato su JVM).
        for (side in listOf(1600, 1024, 800, 500, 320, 200))
            attempts += { tryDecode(downscale(base, side), global = false) }
        // Codici 1D di traverso (foto ruotata, confezione girata), con
        // bordo bianco: ruotando, la quiet zone mancante finisce sopra/sotto.
        val padded = padWhite(base, 0.12)
        attempts += { tryDecode(padded, global = false) }
        attempts += { tryDecode(rotate90(padded, true), global = false) }
        attempts += { tryDecode(rotate90(padded, false), global = false) }
        attempts += { tryDecode(rotate180(padded), global = false) }
        // Codice piccolo al centro / foto slavata.
        attempts += { tryDecode(centerCrop(base, 0.6), global = false) }
        attempts += { tryDecode(centerCrop(base, 0.4), global = false) }
        attempts += { tryDecode(contrastStretch(base), global = false) }
        attempts += { tryDecode(contrastStretch(centerCrop(base, 0.6)), global = true) }

        for (attempt in attempts) {
            if (!timeLeft()) break
            val codes = try { attempt() } catch (e: Throwable) { emptyList() }
            if (codes.isNotEmpty()) return codes
        }
        return emptyList()
    }
}
