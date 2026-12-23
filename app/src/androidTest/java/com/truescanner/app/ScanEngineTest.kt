package com.truescanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.truescanner.app.data.NewPage
import com.truescanner.app.export.ExportOptions
import com.truescanner.app.export.Format
import com.truescanner.app.export.Quality
import com.truescanner.app.scan.EdgeDetector
import com.truescanner.app.scan.Filter
import com.truescanner.app.scan.Filters
import com.truescanner.app.scan.IdCard
import com.truescanner.app.scan.Orientation
import com.truescanner.app.scan.PageImage
import com.truescanner.app.scan.Pt
import com.truescanner.app.scan.Quad
import com.truescanner.app.scan.Recipe
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class ScanEngineTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
    internal val lines = listOf("নেত্রকোণা পল্লী বিদ্যুৎ সমিতি", "বিদ্যুৎ বিল", "গ্রাহকের নাম এবং ঠিকানা", "Customer Name and Address",
        "বিল পরিশোধের শেষ তারিখ", "সংযোগ বিচ্ছিন্নকরণ এড়াতে নিয়মিত বিল পরিশোধ করুন", "Meter Rent and Service Charge", "মোট টাকা ৬৫৭")

    /** A form: writing, a ruled table and a tinted box, like a utility bill. */
    internal fun form(): Mat {
        val b = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
        val c = Canvas(b).apply { drawColor(Color.rgb(246, 243, 236)) }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(30, 35, 60); textSize = 40f }
        repeat(2) { r -> lines.forEachIndexed { i, s -> c.drawText(s, 110f, 170f + (r * 9 + i) * 88f, p) } }
        c.drawRect(700f, 1100f, 1150f, 1300f, Paint().apply { color = Color.rgb(244, 190, 205) })
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f
        c.drawRect(80f, 90f, 1160f, 1690f, p)
        for (y in 850..1650 step 160) c.drawLine(80f, y.toFloat(), 1160f, y.toFloat(), p)
        return PageImage.fromBitmap(b)
    }

    /** Lays [page] on a blotchy cloth-like background at [q], with light falling off across the photo. */
    internal fun photo(page: Mat, q: Quad, w: Int, h: Int, cloth: Scalar): Mat {
        val bg = Mat(h, w, CvType.CV_8UC3, cloth)
        val rnd = Random(7)
        repeat(60) {
            Imgproc.circle(bg, Point(rnd.nextDouble(w.toDouble()), rnd.nextDouble(h.toDouble())), rnd.nextInt(8, 60),
                Scalar(cloth.`val`[0] + rnd.nextInt(-45, 45), cloth.`val`[1] + rnd.nextInt(-45, 45), cloth.`val`[2] + rnd.nextInt(-45, 45)), -1)
        }
        Imgproc.GaussianBlur(bg, bg, Size(9.0, 9.0), 0.0)
        val src = MatOfPoint2f(Point(0.0, 0.0), Point(page.cols().toDouble(), 0.0), Point(page.cols().toDouble(), page.rows().toDouble()), Point(0.0, page.rows().toDouble()))
        val dst = MatOfPoint2f(*q.points.map { Point(it.x * w.toDouble(), it.y * h.toDouble()) }.toTypedArray())
        Imgproc.warpPerspective(page, bg, Imgproc.getPerspectiveTransform(src, dst), bg.size(), Imgproc.INTER_AREA, Core.BORDER_TRANSPARENT)
        val light = Mat(1, w, CvType.CV_32FC3)
        light.put(0, 0, FloatArray(w * 3) { 1f - 0.4f * (it / 3) / w })
        val full = Mat(); Core.repeat(light, h, 1, full)
        val f = Mat(); bg.convertTo(f, CvType.CV_32FC3); Core.multiply(f, full, f); f.convertTo(bg, CvType.CV_8UC3)
        return bg
    }

    @Test fun findsThePageAndNotTheTableOnIt() {
        val page = form()
        val shapes = listOf(
            Quad(Pt(.18f, .12f), Pt(.84f, .16f), Pt(.90f, .88f), Pt(.12f, .84f)),
            Quad(Pt(.30f, .20f), Pt(.72f, .17f), Pt(.75f, .75f), Pt(.27f, .78f)),
            Quad(Pt(.08f, .15f), Pt(.93f, .10f), Pt(.97f, .99f), Pt(.05f, .97f)))
        val cloths = mapOf("green" to Scalar(110.0, 150.0, 135.0), "wood" to Scalar(140.0, 100.0, 70.0), "dark" to Scalar(50.0, 50.0, 55.0), "grey" to Scalar(165.0, 165.0, 170.0))
        for ((name, cloth) in cloths) shapes.forEachIndexed { i, q ->
            val t = System.nanoTime()
            val found = EdgeDetector.detect(photo(page, q, 1500, 2000, cloth))
            Log.i("ScanTest", "$name/$i off by ${found?.distanceTo(q)} in ${(System.nanoTime() - t) / 1_000_000} ms")
            assertNotNull("$name/$i not found", found)
            assertTrue("$name/$i off by ${found!!.distanceTo(q)}", found.distanceTo(q) < .025f)
        }
    }

    @Test fun findsNothingOnBareCloth() {
        val dot = Mat(4, 4, CvType.CV_8UC3, Scalar(110.0, 150.0, 135.0))
        assertNull(EdgeDetector.detect(photo(dot, Quad(Pt(.5f, .5f), Pt(.501f, .5f), Pt(.501f, .501f), Pt(.5f, .501f)), 1500, 2000, Scalar(110.0, 150.0, 135.0))))
    }

    @Test fun filtersRemoveShadowButKeepTintAndInk() {
        val shaded = photo(form(), Quad.FULL, 1240, 1754, Scalar(0.0, 0.0, 0.0))
        for (f in listOf(Filter.ENHANCE, Filter.NO_SHADOW, Filter.GRAY, Filter.BW)) {
            val out = Filters.apply(shaded, f)
            val left = out.get(60, 40); val right = out.get(60, 1200)
            assertTrue("$f paper ${left.toList()} ${right.toList()}", left.min() > 225 && right.min() > 225)
            val box = out.get(1200, 900)
            if (f == Filter.ENHANCE || f == Filter.NO_SHADOW) assertTrue("$f lost the pink: ${box.toList()}", box[0] - box[1] > 25)
            assertTrue("$f lost the ink", Core.minMaxLoc(Mat().also { Core.extractChannel(out, it, 0) }).minVal < 90)
        }
        assertEquals(0.0, Core.norm(shaded, Filters.apply(shaded, Filter.ORIGINAL)), 0.0)
    }

    @Test fun turnsThePageTheRightWayUp() = runBlocking {
        val upright = form()
        for (deg in listOf(0, 90, 180, 270)) {
            val t = System.nanoTime()
            val fix = runBlocking { Orientation.correction(PageImage.rotate(upright, deg)) { m -> app.ocr.readability(m) } }
            Log.i("ScanTest", "turned $deg, fixed by $fix in ${(System.nanoTime() - t) / 1_000_000} ms")
            assertEquals("page turned by $deg", (360 - deg) % 360, fix)
        }
    }

    @Test fun readsBanglaAndEnglish() = runBlocking {
        val t = System.nanoTime()
        val text = app.ocr.text(Filters.apply(form(), Filter.ENHANCE))
        Log.i("ScanTest", "read in ${(System.nanoTime() - t) / 1_000_000} ms:\n$text")
        for (w in listOf("বিদ্যুৎ বিল", "Customer Name", "পরিশোধ")) assertTrue("missing $w in\n$text", w in text)
        // Every line is printed twice, once in the open and once inside a ruled table, and both must be read.
        fun norm(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)
        val got = norm(text).split(Regex("\\s+")).groupingBy { it }.eachCount()
        val want = lines.flatMap { norm(it).split(" ") }.groupingBy { it }.eachCount()
        val hits = want.map { (w, n) -> minOf(2 * n, got[w] ?: 0) }.sum()
        assertTrue("only $hits of ${2 * want.values.sum()} words", hits >= 0.9 * 2 * want.values.sum())
        assertTrue(app.ocr.words(form()).size > 50)
    }

    @Test fun savesExportsAndCleansUp() = runBlocking {
        val repo = app.repo
        val photo = File(app.cacheDir, "t.jpg").also { PageImage.write(form(), it) }
        val a = repo.save("Test / one", List(2) { NewPage(photo, photo, Recipe()) })
        try {
            assertEquals(2, repo.pagesNow(a).size)
            val locked = app.exporter.export(a, ExportOptions(password = "gp-7391")).single()
            assertEquals("Test - one.pdf", locked.name)
            assertTrue("opened without the password", runCatching { PDDocument.load(locked).close() }.isFailure)
            PDDocument.load(locked, "gp-7391").use { assertEquals(2, it.numberOfPages) }

            repo.watermark(a, "নমুনা কপি")
            val big = app.exporter.export(a, ExportOptions()).single(); val small = app.exporter.export(a, ExportOptions(quality = Quality.SMALL)).single()
            assertTrue("${small.length()} vs ${big.length()}", small.length() < big.length() / 2)
            PdfRenderer(ParcelFileDescriptor.open(big, ParcelFileDescriptor.MODE_READ_ONLY)).use { assertEquals(2, it.pageCount) }
            assertEquals(2, app.exporter.export(a, ExportOptions(Format.IMAGES)).size)
            for (f in listOf(Format.LONG_IMAGE, Format.WORD, Format.EXCEL, Format.TEXT)) assertTrue("$f", app.exporter.export(a, ExportOptions(f)).single().length() > 500)

            val imported = repo.importPdf(Uri.fromFile(big), "Imported")
            val merged = repo.merge(listOf(a, imported), "Merged")
            assertEquals(listOf(0, 1, 2, 3), repo.pagesNow(merged).map { it.position })
            val order = repo.pagesNow(merged).map { it.id }.reversed()
            repo.reorder(merged, order)
            assertEquals(order, repo.pagesNow(merged).map { it.id })
            val part = repo.extract(setOf(order[1]), merged, "Part")
            val kept = repo.pagesNow(part).single()
            assertEquals("নমুনা কপি", repo.docNow(part)?.watermark)
            repo.deleteDocs(listOf(a, imported, merged))
            assertTrue("copy lost its file with the source", app.files.page(kept.processed).exists())
            repo.turn(kept, 90)
            assertEquals(90, repo.pagesNow(part).single().rotation)
            assertTrue(repo.deletePages(part, setOf(kept.id)))
            assertFalse(app.files.page(kept.original).exists())
        } finally { repo.deleteDocs(listOf(a)) }
    }

    @Test fun importsAPhotoTheRightWayUp() {
        val raw = File(app.cacheDir, "raw.jpg"); val out = File(app.cacheDir, "in.jpg")
        PageImage.write(Mat(3000, 5000, CvType.CV_8UC3, Scalar(200.0, 40.0, 40.0)), raw)
        androidx.exifinterface.media.ExifInterface(raw).apply { setAttribute("Orientation", "6"); saveAttributes() }
        PageImage.importPicture(app, Uri.fromFile(raw), out)
        val m = PageImage.read(out)
        assertEquals(PageImage.MAX_SIDE, m.rows()); assertTrue(m.cols() < m.rows())
        raw.writeText("not a picture")
        assertTrue(runCatching { PageImage.importPicture(app, Uri.fromFile(raw), out) }.isFailure)
    }

    @Test fun readsACodeOnAPhotographedPage() {
        val page = form()
        val bits = com.google.zxing.qrcode.QRCodeWriter().encode("https://example.com/bill?id=657", com.google.zxing.BarcodeFormat.QR_CODE, 420, 420)
        for (y in 0 until 420) for (x in 0 until 420) (if (bits[x, y]) 0.0 else 255.0).let { page.put(560 + y, 700 + x, it, it, it) }
        val shot = photo(page, Quad(Pt(.18f, .12f), Pt(.84f, .16f), Pt(.90f, .88f), Pt(.12f, .84f)), 1024, 1365, Scalar(110.0, 150.0, 135.0))
        assertEquals("https://example.com/bill?id=657", com.truescanner.app.scan.Codes.read(PageImage.toBitmap(shot)))
        assertNull(com.truescanner.app.scan.Codes.read(PageImage.toBitmap(form())))
    }

    @Test fun erasesAndComposesCards() {
        val m = form()
        val mask = Mat.zeros(m.size(), CvType.CV_8UC1)
        Imgproc.rectangle(mask, Point(100.0, 130.0), Point(700.0, 190.0), Scalar(255.0), -1)
        val out = PageImage.erase(m, mask)
        val area = out.submat(140, 180, 110, 690)
        assertTrue(Core.minMaxLoc(Mat().also { Core.extractChannel(area, it, 0) }).minVal > 200)
        val sheet = IdCard.compose(listOf(Mat(540, 856, CvType.CV_8UC3, Scalar(10.0, 90.0, 60.0)), Mat(856, 540, CvType.CV_8UC3, Scalar(10.0, 90.0, 60.0))))
        assertEquals(IdCard.SHEET_W, sheet.cols())
        for (y in listOf(IdCard.SHEET_H / 3, IdCard.SHEET_H * 2 / 3)) assertEquals(90.0, sheet.get(y, IdCard.SHEET_W / 2)[1], 2.0)
    }
}
