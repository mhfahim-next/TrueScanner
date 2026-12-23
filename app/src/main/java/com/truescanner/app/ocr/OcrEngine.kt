package com.truescanner.app.ocr

import android.content.Context
import com.googlecode.tesseract.android.TessBaseAPI
import com.truescanner.app.scan.PageImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.io.IOException

data class Word(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

/** Reads Bangla and English on the phone. One page at a time: the engine is not thread-safe and uses a lot of memory. */
class OcrEngine(private val context: Context) {
    private val lock = Mutex()

    private fun dataDir(): File {
        val root = File(context.filesDir, "ocr")
        val dir = File(root, "tessdata").apply { mkdirs() }
        for (name in context.assets.list("tessdata").orEmpty()) {
            val f = File(dir, name)
            if (f.exists()) continue
            val tmp = File(dir, "$name.part")
            context.assets.open("tessdata/$name").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(f)
        }
        return root
    }

    private suspend fun <T> withEngine(mode: Int, rgb: Mat, use: (TessBaseAPI) -> T): T = lock.withLock {
        withContext(Dispatchers.Default) {
            val api = TessBaseAPI()
            try {
                if (!api.init(dataDir().path, "ben+eng", TessBaseAPI.OEM_LSTM_ONLY)) throw IOException("OCR data did not load")
                api.pageSegMode = mode
                val bmp = prepare(rgb)
                api.setImage(bmp)
                use(api).also { bmp.recycle() }
            } finally { api.recycle() }
        }
    }

    /** The models were trained at about 300 dpi; small pages read far better enlarged. */
    private fun prepare(rgb: Mat) = run {
        val g = Mat()
        Imgproc.cvtColor(rgb, g, Imgproc.COLOR_RGB2GRAY)
        val s = 2400.0 / maxOf(g.cols(), g.rows())
        if (s > 1.05) Imgproc.resize(g, g, Size(g.cols() * s, g.rows() * s), 0.0, 0.0, Imgproc.INTER_CUBIC)
        removeRuling(g)
        Imgproc.cvtColor(g, g, Imgproc.COLOR_GRAY2RGB)
        PageImage.toBitmap(g).also { g.release() }
    }

    /**
     * Paints out the lines of tables and boxes. The engine takes a ruled table for a picture and skips
     * the writing in it: on a test bill it found 36 of 66 words with the lines and 63 without.
     */
    private fun removeRuling(g: Mat) {
        val ink = Mat()
        Imgproc.adaptiveThreshold(g, ink, 255.0, Imgproc.ADAPTIVE_THRESH_MEAN_C, Imgproc.THRESH_BINARY_INV, 41, 12.0)
        val n = maxOf(g.cols(), g.rows()).toDouble()
        val lines = Mat.zeros(g.size(), CvType.CV_8UC1)
        // Across, a line must be longer than any word, or the headstroke of Bangla words would go too.
        for ((length, thicken) in listOf(Size(n / 8, 1.0) to Size(1.0, 3.0), Size(1.0, n / 16) to Size(3.0, 1.0))) {
            // Thickened first, so a line that leans by a pixel or two still counts as one.
            val t = Mat(); val fat = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, thicken); val long = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, length)
            Imgproc.dilate(ink, t, fat)
            Imgproc.morphologyEx(t, t, Imgproc.MORPH_OPEN, long)
            Core.bitwise_or(lines, t, lines)
            listOf(t, fat, long).forEach { it.release() }
        }
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        Imgproc.dilate(lines, lines, k)
        g.setTo(Scalar(255.0), lines)
        listOf(ink, lines, k).forEach { it.release() }
    }

    suspend fun text(rgb: Mat): String = withEngine(TessBaseAPI.PageSegMode.PSM_AUTO, rgb) { tidy(it.utF8Text.orEmpty()) }

    suspend fun words(rgb: Mat): List<Word> = withEngine(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT, rgb) { api ->
        api.utF8Text
        val out = ArrayList<Word>()
        val it = api.resultIterator ?: return@withEngine out
        val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
        it.begin()
        do {
            val t = it.getUTF8Text(level)?.trim()
            if (!t.isNullOrEmpty() && it.confidence(level) > 25) {
                val r = it.getBoundingRect(level)
                out += Word(t, r.left, r.top, r.right, r.bottom)
            }
        } while (it.next(level))
        it.delete()
        out
    }

    /** Higher when the writing makes sense this way up. Used only to compare turns of the same page. */
    suspend fun readability(rgb: Mat): Double = withEngine(TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK, rgb) { api ->
        val words = api.utF8Text.orEmpty().split(Regex("\\s+")).count { w -> w.count { it.isLetter() } >= 3 }
        api.meanConfidence() * kotlin.math.ln(1.0 + words) / 5
    }

    companion object {
        /** Drops lines that are only ruling or specks read as punctuation, and squeezes blank runs. */
        fun tidy(raw: String): String = raw.lines()
            .map { it.replace(Regex("[ \\t]+"), " ").trim() }
            .filter { l -> l.isEmpty() || l.any { it.isLetterOrDigit() } }
            .joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
