package com.truescanner.app.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.truescanner.app.data.DocRepository
import com.truescanner.app.data.Page
import com.truescanner.app.ocr.OcrEngine
import com.truescanner.app.ocr.TableLayout
import com.truescanner.app.scan.PageImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.sqrt

enum class Format(val extension: String, val mime: String) {
    PDF("pdf", "application/pdf"),
    IMAGES("jpg", "image/jpeg"),
    LONG_IMAGE("jpg", "image/jpeg"),
    WORD("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    EXCEL("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    TEXT("txt", "text/plain"),
}

/** Longest side in pixels and JPEG quality. */
enum class Quality(val side: Int, val jpeg: Int) { FULL(PageImage.MAX_SIDE, 90), MEDIUM(1900, 72), SMALL(1240, 55) }

data class ExportOptions(
    val format: Format = Format.PDF,
    val quality: Quality = Quality.FULL,
    val password: String? = null,
    val a4: Boolean = true,
)

class Exporter(private val context: Context, private val repo: DocRepository, private val ocr: OcrEngine) {

    /** Writes the document to the share folder. Several files come back only for [Format.IMAGES]. */
    suspend fun export(docId: Long, o: ExportOptions, progress: (Float) -> Unit = {}): List<File> = withContext(Dispatchers.IO) {
        val doc = repo.docNow(docId) ?: error("Document is gone")
        val pages = repo.pagesNow(docId)
        // A folder of its own, so two shares in a row never overwrite each other's files.
        val dir = File(repo.files.export, System.nanoTime().toString()).apply { mkdirs() }
        val base = fileName(doc.title)
        val single = File(dir, "$base.${o.format.extension}")
        val step = { i: Int -> progress((i + 1f) / pages.size) }
        when (o.format) {
            Format.PDF -> writePdf(single, pages, o, doc.watermark, step)
            Format.IMAGES -> return@withContext pages.mapIndexed { i, p ->
                val f = if (pages.size == 1) single else File(dir, "$base-${i + 1}.jpg")
                f.also { it.writeBytes(jpeg(p, o.quality, doc.watermark)); step(i) }
            }
            Format.LONG_IMAGE -> writeLongImage(single, pages, doc.watermark, step)
            Format.WORD -> single.outputStream().use { Office.docx(it, pages.mapIndexed { i, p -> textOf(p).also { step(i) } }) }
            Format.TEXT -> single.writeText(pages.mapIndexed { i, p -> textOf(p).also { step(i) } }.joinToString("\n\n"))
            Format.EXCEL -> single.outputStream().use { out ->
                Office.xlsx(out, pages.mapIndexed { i, p ->
                    val m = PageImage.read(repo.files.page(p.processed))
                    TableLayout.toGrid(ocr.words(m).also { m.release() }).also { step(i) }
                })
            }
        }
        listOf(single)
    }

    suspend fun textOf(p: Page): String = p.text ?: run {
        val m = PageImage.read(repo.files.page(p.processed))
        ocr.text(m).also { m.release(); repo.setText(p, it) }
    }

    private fun jpeg(p: Page, q: Quality, watermark: String?): ByteArray {
        val file = repo.files.page(p.processed)
        // Untouched pages go in byte for byte: no second round of compression, and much faster.
        if (q == Quality.FULL && watermark == null) return file.readBytes()
        val bmp = bitmap(p, q.side, watermark)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, q.jpeg, it); bmp.recycle() }.toByteArray()
    }

    private fun bitmap(p: Page, side: Int, watermark: String?): Bitmap {
        val full = PageImage.read(repo.files.page(p.processed))
        val m = PageImage.fit(full, side).also { full.release() }
        val bmp = PageImage.toBitmap(m).also { m.release() }
        if (watermark != null) Watermark.draw(Canvas(bmp), bmp.width.toFloat(), bmp.height.toFloat(), watermark)
        return bmp
    }

    private fun writePdf(out: File, pages: List<Page>, o: ExportOptions, watermark: String?, step: (Int) -> Unit) {
        PDDocument().use { pdf ->
            pages.forEachIndexed { i, p ->
                val image = JPEGFactory.createFromStream(pdf, ByteArrayInputStream(jpeg(p, o.quality, watermark)))
                val landscape = image.width > image.height
                val a4 = PDRectangle.A4
                val sheet = if (o.a4) (if (landscape) PDRectangle(a4.height, a4.width) else a4) else {
                    val s = a4.height / maxOf(image.width, image.height)
                    PDRectangle(image.width * s, image.height * s)
                }
                val page = PDPage(sheet).also { pdf.addPage(it) }
                val s = minOf(sheet.width / image.width, sheet.height / image.height)
                val w = image.width * s; val h = image.height * s
                PDPageContentStream(pdf, page).use { it.drawImage(image, (sheet.width - w) / 2, (sheet.height - h) / 2, w, h) }
                step(i)
            }
            if (!o.password.isNullOrEmpty()) {
                pdf.protect(StandardProtectionPolicy(o.password, o.password, AccessPermission()).apply {
                    encryptionKeyLength = 128; isPreferAES = true
                })
            }
            pdf.save(out)
        }
    }

    private fun writeLongImage(out: File, pages: List<Page>, watermark: String?, step: (Int) -> Unit) {
        val shapes = pages.map { p ->
            android.graphics.BitmapFactory.Options().also { it.inJustDecodeBounds = true; android.graphics.BitmapFactory.decodeFile(repo.files.page(p.processed).path, it) }
        }
        val ratio = shapes.sumOf { it.outHeight.toDouble() / it.outWidth }
        // Kept under 40 megapixels, and under the 65,535 row limit of the JPEG format.
        val width = minOf(1400.0, sqrt(40_000_000 / ratio), 65_000 / ratio).toInt()
        val heights = shapes.map { (width.toDouble() * it.outHeight / it.outWidth).toInt() }
        val strip = Bitmap.createBitmap(width, heights.sum(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(strip)
        var y = 0
        pages.forEachIndexed { i, p ->
            val b = bitmap(p, maxOf(width, heights[i]), watermark)
            canvas.drawBitmap(b, null, Rect(0, y, width, y + heights[i]), Paint(Paint.FILTER_BITMAP_FLAG))
            b.recycle(); y += heights[i]; step(i)
        }
        out.outputStream().use { strip.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        strip.recycle()
    }

    companion object {
        fun fileName(title: String) = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "-").trim(' ', '.').take(80).ifEmpty { "scan" }
    }
}

object Watermark {
    /** Repeated diagonally, so cropping the page does not remove it. Shared by export and the on-screen preview. */
    fun draw(canvas: Canvas, w: Float, h: Float, text: String) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33404A60; textSize = maxOf(w, h) / 28; textAlign = Paint.Align.CENTER }
        val stepX = paint.measureText(text) + paint.textSize * 3; val stepY = paint.textSize * 6
        val reach = maxOf(w, h)
        canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        canvas.rotate(-30f, w / 2, h / 2)
        var y = h / 2 - reach; var row = 0
        while (y < h / 2 + reach) {
            var x = w / 2 - reach - (row % 2) * stepX / 2
            while (x < w / 2 + reach + stepX) { canvas.drawText(text, x, y, paint); x += stepX }
            y += stepY; row++
        }
        canvas.restore()
    }
}

/** The smallest Word and Excel files that Office, Google Docs and WPS all open. */
object Office {
    private const val HEAD = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""
    private const val PKG = "http://schemas.openxmlformats.org/package/2006"
    private const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    fun docx(out: java.io.OutputStream, pages: List<String>) {
        val w = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        val font = """<w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Nirmala UI"/><w:sz w:val="22"/><w:szCs w:val="22"/></w:rPr>"""
        val body = pages.mapIndexed { i, page ->
            (if (i > 0) """<w:p><w:r><w:br w:type="page"/></w:r></w:p>""" else "") +
                page.lines().joinToString("") { """<w:p><w:r>$font<w:t xml:space="preserve">${escape(it)}</w:t></w:r></w:p>""" }
        }.joinToString("")
        zip(out,
            "[Content_Types].xml" to types("/word/document.xml" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"),
            "_rels/.rels" to rels("officeDocument" to "word/document.xml"),
            "word/document.xml" to """$HEAD<w:document xmlns:w="$w"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>""")
    }

    fun xlsx(out: java.io.OutputStream, sheets: List<List<List<String>>>) {
        val m = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val names = sheets.indices.map { "xl/worksheets/sheet${it + 1}.xml" }
        val parts = sheets.mapIndexed { i, rows ->
            val xml = rows.mapIndexed { r, row ->
                row.mapIndexed { c, v -> cell(column(c) + (r + 1), v) }.joinToString("", """<row r="${r + 1}">""", "</row>")
            }.joinToString("")
            names[i] to """$HEAD<worksheet xmlns="$m"><sheetData>$xml</sheetData></worksheet>"""
        }
        val list = sheets.indices.joinToString("") { """<sheet name="Page ${it + 1}" sheetId="${it + 1}" r:id="rId${it + 1}"/>""" }
        zip(out,
            "[Content_Types].xml" to types(
                "/xl/workbook.xml" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
                *names.map { "/$it" to "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml" }.toTypedArray()),
            "_rels/.rels" to rels("officeDocument" to "xl/workbook.xml"),
            "xl/workbook.xml" to """$HEAD<workbook xmlns="$m" xmlns:r="$REL"><sheets>$list</sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to rels(*names.map { "worksheet" to it.removePrefix("xl/") }.toTypedArray()),
            *parts.toTypedArray())
    }

    /** Plain numbers become numbers. Leading zeros mark an account or phone number, which must stay as written. */
    private fun cell(ref: String, v: String): String {
        val number = v.replace(",", "").takeIf { Regex("-?(0|[1-9][0-9]{0,14})(\\.[0-9]+)?").matches(it) }
        return when {
            v.isEmpty() -> ""
            number != null -> """<c r="$ref"><v>$number</v></c>"""
            else -> """<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${escape(v)}</t></is></c>"""
        }
    }

    fun column(i: Int): String = (if (i >= 26) column(i / 26 - 1) else "") + ('A' + i % 26)

    private fun types(vararg parts: Pair<String, String>) = parts.joinToString("",
        """$HEAD<Types xmlns="$PKG/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>""",
        "</Types>") { """<Override PartName="${it.first}" ContentType="${it.second}"/>""" }

    private fun rels(vararg r: Pair<String, String>) = r.mapIndexed { i, (type, target) ->
        """<Relationship Id="rId${i + 1}" Type="$REL/$type" Target="$target"/>"""
    }.joinToString("", """$HEAD<Relationships xmlns="$PKG/relationships">""", "</Relationships>")

    /** Control characters are not allowed in XML even when escaped, and one is enough to make Word refuse the file. */
    private fun escape(s: String) = s.filter { it >= ' ' || it == '\t' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun zip(out: java.io.OutputStream, vararg parts: Pair<String, String>) = ZipOutputStream(out).use { z ->
        for ((name, xml) in parts) { z.putNextEntry(ZipEntry(name)); z.write(xml.toByteArray()); z.closeEntry() }
    }
}
