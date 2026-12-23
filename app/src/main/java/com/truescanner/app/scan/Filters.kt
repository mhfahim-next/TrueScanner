package com.truescanner.app.scan

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.pow

enum class Filter { ORIGINAL, ENHANCE, LIGHTEN, NO_SHADOW, GRAY, BW }

object Filters {
    /** [strength] fades between the untouched page (0) and the full effect (1). Always returns a new Mat. */
    fun apply(rgb: Mat, filter: Filter, strength: Float = 1f): Mat {
        val full = when (filter) {
            Filter.ORIGINAL -> return rgb.clone()
            Filter.ENHANCE -> enhance(rgb)
            Filter.LIGHTEN -> lighten(rgb)
            Filter.NO_SHADOW -> flatten(rgb)
            Filter.GRAY -> gray(rgb)
            Filter.BW -> blackAndWhite(rgb)
        }
        if (strength < 0.995f) Core.addWeighted(full, strength.toDouble(), rgb, 1.0 - strength, 0.0, full)
        return full
    }

    /**
     * Divides the page by an estimate of the bare paper under it, which cancels shadows and the
     * yellow of indoor light.
     */
    fun flatten(rgb: Mat): Mat {
        val s = 320.0 / maxOf(rgb.cols(), rgb.rows())
        val bg = Mat()
        Imgproc.resize(rgb, bg, Size(maxOf(8.0, rgb.cols() * s), maxOf(8.0, rgb.rows() * s)), 0.0, 0.0, Imgproc.INTER_AREA)
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(21.0, 21.0))
        Imgproc.morphologyEx(bg, bg, Imgproc.MORPH_CLOSE, k)
        k.release()
        Imgproc.medianBlur(bg, bg, 21)
        fillTintedAreas(bg)
        Imgproc.GaussianBlur(bg, bg, Size(0.0, 0.0), 5.0)
        // Dark covers and photos are not paper; without a floor they would be blown out to white.
        Core.max(bg, Scalar(90.0, 90.0, 90.0), bg)
        Imgproc.resize(bg, bg, rgb.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        val out = Mat()
        Core.divide(rgb, bg, out, 250.0)
        bg.release()
        return out
    }

    /**
     * A shadow dims paper but barely changes its hue; a printed pink box does the opposite. Areas whose
     * hue differs from the sheet's are therefore not paper, and get the brightness of the paper around
     * them. Without this, tinted boxes on forms would be bleached white along with the shadows.
     */
    private fun fillTintedAreas(bg: Mat) {
        val lab = Mat()
        Imgproc.cvtColor(bg, lab, Imgproc.COLOR_RGB2Lab)
        val n = bg.rows() * bg.cols()
        val px = ByteArray(n * 3).also { lab.get(0, 0, it) }
        lab.release()
        fun v(i: Int, c: Int) = px[i * 3 + c].toInt() and 255
        val mid = IntArray(n) { v(it, 0) }.apply { sort() }[n / 2]
        val bright = (0 until n).filter { v(it, 0) >= mid }
        val a = bright.map { v(it, 1) }.sorted()[bright.size / 2]; val b = bright.map { v(it, 2) }.sorted()[bright.size / 2]
        val paper = FloatArray(n) { if (kotlin.math.abs(v(it, 1) - a) < 6 && kotlin.math.abs(v(it, 2) - b) < 9) 1f else 0f }
        val share = paper.sum() / n
        // Mostly tinted means a photo or a coloured cover, where there is no paper to learn from.
        if (share < .25f || share > .999f) return
        val weight = Mat(bg.rows(), bg.cols(), CvType.CV_32FC1).also { it.put(0, 0, paper) }
        val tinted = Mat(); Core.compare(weight, Scalar(0.5), tinted, Core.CMP_LT)
        // Pixels at the rim of a box are a blend of box and paper, so they must not vote either.
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(7.0, 7.0))
        Imgproc.dilate(tinted, tinted, k); k.release()
        weight.setTo(Scalar(0.0), tinted)
        val w3 = Mat(); Core.merge(listOf(weight, weight, weight), w3)
        val sum = Mat(); bg.convertTo(sum, CvType.CV_32FC3); Core.multiply(sum, w3, sum)
        Imgproc.GaussianBlur(sum, sum, Size(0.0, 0.0), 24.0); Imgproc.GaussianBlur(w3, w3, Size(0.0, 0.0), 24.0)
        val reached = Mat(); val one = Mat(); Core.extractChannel(w3, one, 0); Core.compare(one, Scalar(0.004), reached, Core.CMP_GT)
        Core.max(w3, Scalar(1e-4, 1e-4, 1e-4), w3)
        Core.divide(sum, w3, sum); sum.convertTo(sum, CvType.CV_8UC3)
        Core.bitwise_and(tinted, reached, tinted)
        sum.copyTo(bg, tinted)
        listOf(weight, tinted, w3, sum, reached, one).forEach { it.release() }
    }

    private fun enhance(rgb: Mat): Mat {
        val flat = flatten(rgb)
        curve(flat, black = 45.0, white = 236.0, gamma = 1.1)
        val hsv = Mat()
        Imgproc.cvtColor(flat, hsv, Imgproc.COLOR_RGB2HSV)
        val ch = ArrayList<Mat>().also { Core.split(hsv, it) }
        // Subtracting first keeps the faint colour noise of plain paper from being boosted into blotches.
        ch[1].convertTo(ch[1], -1, 1.3, -8.0)
        Core.merge(ch, hsv)
        Imgproc.cvtColor(hsv, flat, Imgproc.COLOR_HSV2RGB)
        hsv.release(); ch.forEach { it.release() }
        sharpen(flat, 0.6)
        return flat
    }

    private fun lighten(rgb: Mat): Mat {
        val flat = flatten(rgb)
        val out = Mat()
        Core.addWeighted(flat, 0.65, rgb, 0.35, 0.0, out)
        flat.release()
        curve(out, black = 10.0, white = 238.0, gamma = 0.9)
        return out
    }

    private fun gray(rgb: Mat): Mat {
        val flat = flatten(rgb)
        val g = Mat()
        Imgproc.cvtColor(flat, g, Imgproc.COLOR_RGB2GRAY)
        curve(g, black = 40.0, white = 236.0, gamma = 1.1)
        Imgproc.cvtColor(g, flat, Imgproc.COLOR_GRAY2RGB)
        g.release()
        return flat
    }

    private fun blackAndWhite(rgb: Mat): Mat {
        val flat = flatten(rgb)
        val g = Mat()
        Imgproc.cvtColor(flat, g, Imgproc.COLOR_RGB2GRAY)
        Imgproc.GaussianBlur(g, g, Size(3.0, 3.0), 0.0)
        val block = (maxOf(g.cols(), g.rows()) / 60).coerceAtLeast(15) or 1
        Imgproc.adaptiveThreshold(g, g, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, block, 14.0)
        Imgproc.cvtColor(g, flat, Imgproc.COLOR_GRAY2RGB)
        g.release()
        return flat
    }

    private fun curve(m: Mat, black: Double, white: Double, gamma: Double) {
        val lut = Mat(1, 256, CvType.CV_8UC1)
        lut.put(0, 0, ByteArray(256) { i ->
            val t = ((i - black) / (white - black)).coerceIn(0.0, 1.0)
            (255 * t.pow(gamma)).toInt().toByte()
        })
        Core.LUT(m, lut, m)
        lut.release()
    }

    private fun sharpen(m: Mat, amount: Double) {
        val blur = Mat()
        Imgproc.GaussianBlur(m, blur, Size(0.0, 0.0), 1.6)
        Core.addWeighted(m, 1 + amount, blur, -amount, 0.0, m)
        blur.release()
    }
}
