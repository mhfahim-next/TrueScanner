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
     * yellow of indoor light. The estimate is made on a small copy with a wide window, so tinted
     * boxes on a form keep their colour instead of being mistaken for paper.
     */
    fun flatten(rgb: Mat): Mat {
        val s = 320.0 / maxOf(rgb.cols(), rgb.rows())
        val bg = Mat()
        Imgproc.resize(rgb, bg, Size(maxOf(8.0, rgb.cols() * s), maxOf(8.0, rgb.rows() * s)), 0.0, 0.0, Imgproc.INTER_AREA)
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(21.0, 21.0))
        Imgproc.morphologyEx(bg, bg, Imgproc.MORPH_CLOSE, k)
        k.release()
        Imgproc.medianBlur(bg, bg, 21)
        Imgproc.GaussianBlur(bg, bg, Size(0.0, 0.0), 5.0)
        // Dark covers and photos are not paper; without a floor they would be blown out to white.
        Core.max(bg, Scalar(90.0, 90.0, 90.0), bg)
        Imgproc.resize(bg, bg, rgb.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        val out = Mat()
        Core.divide(rgb, bg, out, 250.0)
        bg.release()
        return out
    }

    private fun enhance(rgb: Mat): Mat {
        val flat = flatten(rgb)
        curve(flat, black = 45.0, white = 236.0, gamma = 1.1)
        val hsv = Mat()
        Imgproc.cvtColor(flat, hsv, Imgproc.COLOR_RGB2HSV)
        val ch = ArrayList<Mat>().also { Core.split(hsv, it) }
        // Subtracting first keeps the faint colour noise of plain paper from being boosted into blotches.
        ch[1].convertTo(ch[1], -1, 1.45, -9.0)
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
