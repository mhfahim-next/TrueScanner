package com.truescanner.app.scan

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Works out which way up a flattened page is. */
object Orientation {
    /** True when the lines of writing run up and down the image rather than across it. */
    fun isSideways(rgb: Mat): Boolean {
        val small = PageImage.fit(rgb, 1200)
        val g = Mat()
        Imgproc.cvtColor(small, g, Imgproc.COLOR_RGB2GRAY)
        val ink = Mat()
        Imgproc.adaptiveThreshold(g, ink, 255.0, Imgproc.ADAPTIVE_THRESH_MEAN_C, Imgproc.THRESH_BINARY_INV, 25, 14.0)
        // Ruled lines cross forms in both directions and say nothing about the writing.
        for (size in listOf(Size(70.0, 1.0), Size(1.0, 70.0))) {
            val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, size)
            val lines = Mat()
            Imgproc.morphologyEx(ink, lines, Imgproc.MORPH_OPEN, k)
            val fat = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
            Imgproc.dilate(lines, lines, fat)
            Core.subtract(ink, lines, ink)
            k.release(); fat.release(); lines.release()
        }
        // Letters sit closer to their neighbours in a word than to the line above. Smearing the ink
        // a little each way fills the gaps between letters first, so writing smears "solid" along its line.
        val across = smear(ink, Size(15.0, 1.0)); val down = smear(ink, Size(1.0, 15.0))
        listOf(small, g, ink).forEach { it.release() }
        return down < across
    }

    /** Ink added by closing gaps in one direction; small when the gaps are only those between letters. */
    private fun smear(ink: Mat, size: Size): Double {
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, size)
        val out = Mat()
        Imgproc.morphologyEx(ink, out, Imgproc.MORPH_CLOSE, k)
        val profile = Mat()
        // Peaky row (or column) totals mean separate lines of writing.
        Core.reduce(out, profile, if (size.width > 1) 1 else 0, Core.REDUCE_AVG, CvType.CV_64F)
        val v = DoubleArray(profile.total().toInt()).also { profile.get(0, 0, it) }
        k.release(); out.release(); profile.release()
        var change = 0.0
        for (i in 2 until v.size) change += kotlin.math.abs(v[i] - v[i - 2])
        return -change / v.size
    }

    /** Clockwise turn that makes the page readable, or 0 when the writing gives no clear answer. */
    fun correction(rgb: Mat, readability: (Mat) -> Double): Int {
        val options = if (isSideways(rgb)) listOf(90, 270) else listOf(0, 180)
        val small = PageImage.fit(rgb, 1800)
        // The middle of the page is enough to judge, and takes a fraction of the time.
        val w = small.cols(); val h = small.rows()
        val middle = small.submat(h / 5, h * 4 / 5, w / 5, w * 4 / 5)
        val scores = options.map { deg ->
            val t = PageImage.rotate(middle, deg)
            readability(t).also { t.release() }
        }
        middle.release(); small.release()
        val best = scores.indices.maxBy { scores[it] }
        val other = scores[1 - best]
        return if (scores[best] > 8 && scores[best] > other * 1.25) options[best] else 0
    }
}
