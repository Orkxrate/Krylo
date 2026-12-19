package it.spaziolibero.app

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray
import com.tom_roush.pdfbox.util.Matrix
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary
import java.io.File
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Modificatore PDF serio (canary 1.3.4): annotazioni PDF native scritte
 * con PDFBox Android (Apache License 2.0) dentro una COPIA del documento.
 * Niente renderizzazione delle pagine: contenuto, testo selezionabile,
 * link, form e annotazioni esistenti restano quelli originali; si
 * aggiungono solo oggetti annotazione (Highlight, Underline, Ink,
 * FreeText, Text) con il loro appearance stream.
 *
 * Le coordinate in ingresso sono normalizzate 0..1 sulla pagina come
 * mostrata a schermo (origine in alto a sinistra, rotazione inclusa);
 * qui vengono convertite nello spazio PDF della pagina (origine in
 * basso a sinistra, CropBox e rotazione gestiti).
 */
object PdfAnnotator {
    data class Ann(val page: Int, val type: String,
        val pts: List<Pair<Float, Float>>, val text: String, val color: Int, val rotDelta: Int = 0,
        val strokes: List<List<Pair<Float, Float>>> = emptyList(),
        val imgW: Int = 0, val imgH: Int = 0,
        val imgRgb: ByteArray? = null, val imgAlpha: ByteArray? = null)

    private fun pdColor(argb: Int): PDColor = PDColor(
        floatArrayOf(((argb shr 16) and 0xFF) / 255f,
            ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f),
        PDDeviceRGB.INSTANCE)

    private fun rgbString(argb: Int): String = String.format(java.util.Locale.US,
        "%.3f %.3f %.3f", ((argb shr 16) and 0xFF) / 255f,
        ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f)

    /** Geometria pagina: CropBox, rotazione, dimensioni a schermo (pt). */
    private class Geom(page: PDPage, rotDelta: Int = 0) {
        val box: PDRectangle = page.cropBox ?: page.mediaBox
        val rot: Int = ((page.rotation + rotDelta) % 360 + 360) % 360
        val dispW: Float = if (rot == 90 || rot == 270) box.height else box.width
        val dispH: Float = if (rot == 90 || rot == 270) box.width else box.height

        /** Normalizzato a schermo (x destra, y giu') -> punto PDF. */
        fun toPdf(x: Float, y: Float): Pair<Float, Float> {
            val (u, v) = when (rot) { // u: destra, v: giu' nello spazio pagina non ruotato
                90 -> y to (1f - x)
                180 -> (1f - x) to (1f - y)
                270 -> (1f - y) to x
                else -> x to y
            }
            return (box.lowerLeftX + u * box.width) to (box.lowerLeftY + (1f - v) * box.height)
        }

        /** Rettangolo normalizzato a schermo -> PDRectangle PDF. */
        fun rect(x1: Float, y1: Float, x2: Float, y2: Float): PDRectangle {
            val a = toPdf(x1, y1); val b = toPdf(x2, y2)
            return PDRectangle(min(a.first, b.first), min(a.second, b.second),
                abs(b.first - a.first), abs(b.second - a.second))
        }
    }

    private fun base(ann: PDAnnotation, rect: PDRectangle, argb: Int) {
        ann.rectangle = rect
        ann.color = pdColor(argb)
        ann.setModifiedDate(Calendar.getInstance())
        if (ann is PDAnnotationMarkup) {
            ann.titlePopup = "Krylo Manager"
            ann.creationDate = Calendar.getInstance()
        }
    }

    private fun build(doc: PDDocument, page: PDPage, a: Ann): PDAnnotation? {
        if (a.pts.isEmpty()) return null
        val g = Geom(page, a.rotDelta)
        return when (a.type) {
            "highlight", "underline" -> {
                if (a.pts.size < 2) return null
                val subtype = if (a.type == "highlight")
                    PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT
                else PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE
                val ann = PDAnnotationTextMarkup(subtype)
                var r = g.rect(a.pts[0].first, a.pts[0].second, a.pts[1].first, a.pts[1].second)
                if (r.height < 6f) r = PDRectangle(r.lowerLeftX, r.lowerLeftY, r.width, 6f)
                if (r.width < 2f) r = PDRectangle(r.lowerLeftX, r.lowerLeftY, 2f, r.height)
                // QuadPoints: alto-sinistra, alto-destra, basso-sinistra, basso-destra
                ann.quadPoints = floatArrayOf(
                    r.lowerLeftX, r.upperRightY, r.upperRightX, r.upperRightY,
                    r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.lowerLeftY)
                val argb = if (a.type == "highlight") 0xFFFFEB3B.toInt() else a.color
                base(ann, r, argb)
                ann.constructAppearances(doc)
                ann
            }
            "draw" -> {
                if (a.pts.size < 2) return null
                val ann = PDAnnotationMarkup()
                (ann.cosObject as COSDictionary)
                    .setItem(COSName.SUBTYPE, COSName.getPDFName(PDAnnotationMarkup.SUB_TYPE_INK))
                val pdfPts = a.pts.map { g.toPdf(it.first, it.second) }
                val flat = FloatArray(pdfPts.size * 2)
                pdfPts.forEachIndexed { i, p -> flat[i * 2] = p.first; flat[i * 2 + 1] = p.second }
                ann.setInkList(arrayOf(flat))
                val pad = 4f
                val r = PDRectangle(
                    pdfPts.minOf { it.first } - pad, pdfPts.minOf { it.second } - pad,
                    (pdfPts.maxOf { it.first } - pdfPts.minOf { it.first }) + pad * 2,
                    (pdfPts.maxOf { it.second } - pdfPts.minOf { it.second }) + pad * 2)
                val bs = PDBorderStyleDictionary()
                bs.width = max(1.5f, g.dispH * 0.005f)
                ann.borderStyle = bs
                base(ann, r, a.color)
                ann.constructAppearances(doc)
                ann
            }
            "text" -> {
                if (a.text.isBlank()) return null
                val size = (g.dispH * 0.024f).coerceIn(8f, 28f)
                val lines = a.text.split("\n")
                val textW = lines.maxOf { line ->
                    try { PDType1Font.HELVETICA_BOLD.getStringWidth(line) / 1000f * size }
                    catch (e: Exception) { line.length * size * 0.6f }
                } + 6f
                val textH = lines.size * size * 1.3f + 4f
                val x = a.pts[0].first; val y = a.pts[0].second
                val r = g.rect(x, y, x + textW / g.dispW, y + textH / g.dispH)
                val ann = PDAnnotationMarkup()
                (ann.cosObject as COSDictionary)
                    .setItem(COSName.SUBTYPE, COSName.getPDFName(PDAnnotationMarkup.SUB_TYPE_FREETEXT))
                ann.contents = a.text
                ann.intent = PDAnnotationMarkup.IT_FREE_TEXT_TYPE_WRITER
                ann.defaultAppearance = String.format(java.util.Locale.US,
                    "/Helv %.1f Tf %s rg", size, rgbString(a.color))
                ann.q = 0
                val bs = PDBorderStyleDictionary(); bs.width = 0f
                ann.borderStyle = bs
                base(ann, r, a.color)
                ann.constructAppearances(doc)
                ann
            }
            "note" -> {
                if (a.text.isBlank()) return null
                val ann = PDAnnotationText()
                ann.contents = a.text
                ann.open = false
                ann.name = PDAnnotationText.NAME_COMMENT
                val p = g.toPdf(a.pts[0].first, a.pts[0].second)
                val r = PDRectangle(p.first, p.second - 24f, 24f, 24f)
                base(ann, r, 0xFFFFD54F.toInt())
                ann.constructAppearances(doc)
                ann
            }
            else -> null
        }
    }


    /**
     * Firma visiva (step 3): tratti disegnati o immagine applicati come
     * contenuto pagina nella copia, con trasparenza (SMask) per le
     * immagini. Non e' una firma digitale certificata: e' la firma
     * grafica dell'utente impressa nel documento, visibile in ogni
     * lettore. Coordinate/rotazione come le annotazioni.
     */
    private fun applySignature(doc: PDDocument, page: PDPage, a: Ann) {
        if (a.pts.size < 2) return
        val g = Geom(page, a.rotDelta)
        val x1 = min(a.pts[0].first, a.pts[1].first); val x2 = max(a.pts[0].first, a.pts[1].first)
        val y1 = min(a.pts[0].second, a.pts[1].second); val y2 = max(a.pts[0].second, a.pts[1].second)
        if (x2 - x1 < 0.01f || y2 - y1 < 0.005f) return
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            if (a.imgRgb != null && a.imgW > 0 && a.imgH > 0 &&
                a.imgRgb.size >= a.imgW * a.imgH * 3) {
                val img = PDImageXObject(doc)
                img.width = a.imgW; img.height = a.imgH; img.bitsPerComponent = 8
                img.colorSpace = PDDeviceRGB.INSTANCE
                img.cosObject.createOutputStream(COSName.FLATE_DECODE).use {
                    it.write(a.imgRgb, 0, a.imgW * a.imgH * 3)
                }
                if (a.imgAlpha != null && a.imgAlpha.size >= a.imgW * a.imgH &&
                    a.imgAlpha.any { it.toInt() != -1 }) {
                    val mask = PDImageXObject(doc)
                    mask.width = a.imgW; mask.height = a.imgH; mask.bitsPerComponent = 8
                    mask.colorSpace = PDDeviceGray.INSTANCE
                    mask.cosObject.createOutputStream(COSName.FLATE_DECODE).use {
                        it.write(a.imgAlpha, 0, a.imgW * a.imgH)
                    }
                    img.cosObject.setItem(COSName.SMASK, mask.cosObject)
                }
                // Matrice dai 3 angoli a schermo: orientamento giusto
                // anche su pagine ruotate.
                val pBL = g.toPdf(x1, y2); val pBR = g.toPdf(x2, y2); val pTL = g.toPdf(x1, y1)
                cs.drawImage(img, Matrix(
                    pBR.first - pBL.first, pBR.second - pBL.second,
                    pTL.first - pBL.first, pTL.second - pBL.second,
                    pBL.first, pBL.second))
            } else {
                val r = g.rect(x1, y1, x2, y2)
                cs.setStrokingColor(pdColor(a.color))
                cs.setLineWidth(max(1.2f, r.height * 0.035f))
                cs.setLineCapStyle(1); cs.setLineJoinStyle(1)
                for (st in a.strokes) {
                    if (st.size < 2) continue
                    val first = g.toPdf(x1 + st[0].first * (x2 - x1), y1 + st[0].second * (y2 - y1))
                    cs.moveTo(first.first, first.second)
                    for (pt in st.drop(1)) {
                        val q = g.toPdf(x1 + pt.first * (x2 - x1), y1 + pt.second * (y2 - y1))
                        cs.lineTo(q.first, q.second)
                    }
                    cs.stroke()
                }
            }
        }
    }

    /**
     * Scrive la copia annotata in [dir]/[name] (nome univoco, originale
     * mai toccato). Ritorna il file creato o null in caso di errore
     * (PDF protetto da password, permessi che vietano le annotazioni,
     * documento corrotto...). Da chiamare fuori dal thread UI.
     */
    fun writeAnnotatedCopy(context: Context?, src: File, anns: List<Ann>,
                           dir: File, name: String): File? {
        var doc: PDDocument? = null
        var tmp: File? = null
        try {
            if (context != null && !PDFBoxResourceLoader.isReady())
                PDFBoxResourceLoader.init(context.applicationContext)
            dir.mkdirs()
            var out = File(dir, name)
            if (out.absolutePath == src.absolutePath)
                out = File(dir, name.removeSuffix(".pdf") + "-copia.pdf")
            var n = 1
            while (out.exists()) { out = File(dir, name.removeSuffix(".pdf") + " ($n).pdf"); n++ }

            doc = PDDocument.load(src)
            if (doc.isEncrypted && !doc.currentAccessPermission.canModifyAnnotations())
                return null
            val byPage = anns.groupBy { it.page }
            for ((pageIdx, pageAnns) in byPage) {
                if (pageIdx !in 0 until doc.numberOfPages) continue
                val page = doc.getPage(pageIdx)
                val list = page.annotations.toMutableList()
                for (a in pageAnns) {
                    if (a.type == "signature") applySignature(doc, page, a)
                    else build(doc, page, a)?.let { list.add(it) }
                }
                page.annotations = list
            }
            tmp = File(dir, ".krylo-pdf-" + System.currentTimeMillis() + ".tmp")
            doc.save(tmp)
            if (tmp.length() <= 0 || !tmp.renameTo(out)) { tmp.delete(); return null }
            return out
        } catch (e: Throwable) {
            // Anche Error (es. classi BouncyCastle assenti su PDF cifrati
            // particolari): errore onesto, originale intatto, niente crash.
            tmp?.delete(); return null
        } finally {
            try { doc?.close() } catch (e: Exception) {}
        }
    }

    private fun uniqueOut(dir: File, name: String, src: File? = null): File {
        dir.mkdirs()
        var out = File(dir, name)
        if (src != null && out.absolutePath == src.absolutePath)
            out = File(dir, name.removeSuffix(".pdf") + "-copia.pdf")
        var n = 1
        while (out.exists()) { out = File(dir, name.removeSuffix(".pdf") + " ($n).pdf"); n++ }
        return out
    }

    /** Documento modificato in memoria: annotazioni + ordine/rotazione
     *  pagine + PDF uniti in fondo. Originale mai toccato. */
    private fun buildEditedDoc(context: Context?, src: File, anns: List<Ann>,
        order: List<Int>, rotations: Map<Int, Int>, mergeFiles: List<File>): PDDocument? {
        if (context != null && !PDFBoxResourceLoader.isReady())
            PDFBoxResourceLoader.init(context.applicationContext)
        val doc = PDDocument.load(src)
        try {
            if (doc.isEncrypted && !doc.currentAccessPermission.canModify())
                { doc.close(); return null }
            val byPage = anns.groupBy { it.page }
            for ((pageIdx, pageAnns) in byPage) {
                if (pageIdx !in 0 until doc.numberOfPages) continue
                val page = doc.getPage(pageIdx)
                val list = page.annotations.toMutableList()
                for (a in pageAnns) {
                    if (a.type == "signature") applySignature(doc, page, a)
                    else build(doc, page, a)?.let { list.add(it) }
                }
                page.annotations = list
            }
            for ((pageIdx, delta) in rotations) {
                if (pageIdx in 0 until doc.numberOfPages && delta % 360 != 0) {
                    val page = doc.getPage(pageIdx)
                    page.rotation = ((page.rotation + delta) % 360 + 360) % 360
                }
            }
            val validOrder = order.filter { it in 0 until doc.numberOfPages }.distinct()
            if (validOrder.isNotEmpty() && validOrder != (0 until doc.numberOfPages).toList()) {
                val pages = validOrder.map { doc.getPage(it) }
                while (doc.numberOfPages > 0) doc.removePage(0)
                for (pg in pages) doc.addPage(pg)
            }
            val merger = PDFMergerUtility()
            for (mf in mergeFiles) {
                if (mf.absolutePath == src.absolutePath) continue
                var other: PDDocument? = null
                try {
                    other = PDDocument.load(mf)
                    merger.appendDocument(doc, other)
                } finally { try { other?.close() } catch (e: Exception) {} }
            }
            return doc
        } catch (e: Throwable) {
            try { doc.close() } catch (ex: Exception) {}
            throw e
        }
    }

    fun writeEditedCopy(context: Context?, src: File, anns: List<Ann>,
        order: List<Int>, rotations: Map<Int, Int>, mergeFiles: List<File>,
        dir: File, name: String): File? {
        var doc: PDDocument? = null; var tmp: File? = null
        try {
            val out = uniqueOut(dir, name, src)
            doc = buildEditedDoc(context, src, anns, order, rotations, mergeFiles) ?: return null
            tmp = File(dir, ".krylo-pdf-" + System.currentTimeMillis() + ".tmp")
            doc.save(tmp)
            if (tmp.length() <= 0 || !tmp.renameTo(out)) { tmp.delete(); return null }
            return out
        } catch (e: Throwable) { tmp?.delete(); return null }
        finally { try { doc?.close() } catch (e: Exception) {} }
    }

    /** Divide la copia modificata negli intervalli [ranges] (0-based,
     *  inclusivi). Ritorna i file creati, vuoto in caso di errore. */
    fun writeSplitCopies(context: Context?, src: File, anns: List<Ann>,
        order: List<Int>, rotations: Map<Int, Int>, mergeFiles: List<File>,
        ranges: List<IntRange>, dir: File, baseName: String): List<File> {
        var doc: PDDocument? = null
        val created = mutableListOf<File>()
        try {
            doc = buildEditedDoc(context, src, anns, order, rotations, mergeFiles)
                ?: return emptyList()
            for (range in ranges) {
                val first = range.first.coerceIn(0, doc.numberOfPages - 1)
                val last = range.last.coerceIn(first, doc.numberOfPages - 1)
                var part: PDDocument? = null; var tmp: File? = null
                try {
                    part = PDDocument()
                    for (i in first..last) part.importPage(doc.getPage(i))
                    val label = if (first == last) "p${first + 1}" else "p${first + 1}-${last + 1}"
                    val out = uniqueOut(dir, "$baseName-$label.pdf", src)
                    tmp = File(dir, ".krylo-pdf-" + System.currentTimeMillis() + "-" + label + ".tmp")
                    part.save(tmp)
                    if (tmp.length() <= 0 || !tmp.renameTo(out)) { tmp.delete(); return created }
                    created.add(out)
                } finally {
                    try { part?.close() } catch (e: Exception) {}
                    tmp?.let { if (it.exists()) it.delete() }
                }
            }
            return created
        } catch (e: Throwable) { return created }
        finally { try { doc?.close() } catch (e: Exception) {} }
    }
}
