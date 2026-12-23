package com.truescanner.app.scan

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Finds the sheet of paper in a photo.
 *
 * Several cheap segmentations each propose four-sided shapes. Every proposal is then judged the
 * same way: walk its sides and compare the colour just inside with the colour just outside. A real
 * paper edge changes colour all the way round, while a table printed on the page is white on both
 * sides, so the table loses even though its lines are the strongest edges in the picture.
 */
object EdgeDetector {
    private const val WORK = 480.0
    private const val MIN_AREA = 0.08
    private const val SIDE_SAMPLES = 28
    private const val COLOUR_STEP = 14.0

    /** [rgb] is an upright 8-bit RGB image. Null when nothing looks convincingly like a page. */
    fun detect(rgb: Mat): Quad? {
        val scale = WORK / maxOf(rgb.cols(), rgb.rows())
        val small = Mat()
        Imgproc.resize(rgb, small, Size(rgb.cols() * scale, rgb.rows() * scale), 0.0, 0.0, Imgproc.INTER_AREA)
        val lab = Mat(); val hsv = Mat()
        // The median removes print and fabric texture while keeping the sheet's edge sharp.
        Imgproc.medianBlur(small, small, 7)
        Imgproc.cvtColor(small, lab, Imgproc.COLOR_RGB2Lab)
        Imgproc.cvtColor(small, hsv, Imgproc.COLOR_RGB2HSV)
        val w = small.cols(); val h = small.rows()
        val pixels = ByteArray(w * h * 3).also { lab.get(0, 0, it) }

        val labCh = ArrayList<Mat>().also { Core.split(lab, it) }
        val sat = Mat().also { Core.extractChannel(hsv, it, 1) }
        val masks = ArrayList<Mat>()
        for (ch in listOf(labCh[0], sat, labCh[1], labCh[2])) {
            masks += edges(ch)
            masks += regions(ch)
        }
        var best: List<Point>? = null
        var bestScore = 0.0
        for (mask in masks) for (q in quads(mask, w, h)) {
            val s = score(q, pixels, w, h)
            if (s > bestScore) { bestScore = s; best = q }
        }
        (labCh + masks + listOf(small, lab, hsv, sat)).forEach { it.release() }
        if (bestScore < 0.28) return null
        return best?.let { q -> Quad.ordered(q.map { Pt((it.x / w).toFloat(), (it.y / h).toFloat()).clamp() }) }
            ?.takeIf { it.isConvex() }
    }

    private fun edges(ch: Mat): List<Mat> = listOf(20.0 to 60.0, 50.0 to 130.0).map { (lo, hi) ->
        val out = Mat()
        Imgproc.Canny(ch, out, lo, hi)
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
        Imgproc.morphologyEx(out, out, Imgproc.MORPH_CLOSE, k)
        k.release()
        out
    }

    /** Otsu split, both ways round, with print closed over so the sheet is one solid blob. */
    private fun regions(ch: Mat): List<Mat> = listOf(Imgproc.THRESH_BINARY, Imgproc.THRESH_BINARY_INV).map { type ->
        val out = Mat()
        Imgproc.threshold(ch, out, 0.0, 255.0, type or Imgproc.THRESH_OTSU)
        val open = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(7.0, 7.0))
        val close = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(13.0, 13.0))
        Imgproc.morphologyEx(out, out, Imgproc.MORPH_OPEN, open)
        Imgproc.morphologyEx(out, out, Imgproc.MORPH_CLOSE, close)
        open.release(); close.release()
        out
    }

    private fun quads(mask: Mat, w: Int, h: Int): List<List<Point>> {
        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        // A border of zeros lets a sheet that runs off the photo still close into a shape.
        val padded = Mat()
        Core.copyMakeBorder(mask, padded, 2, 2, 2, 2, Core.BORDER_CONSTANT)
        Imgproc.findContours(padded, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE, Point(-2.0, -2.0))
        hierarchy.release(); padded.release()
        val out = contours.map { it to hullOf(it) }
            .filter { polygonArea(it.second) > MIN_AREA * w * h }
            .sortedByDescending { polygonArea(it.second) }
            .take(6)
            .mapNotNull { reduceToFour(it.second) }
        contours.forEach { it.release() }
        return out
    }

    private fun hullOf(c: MatOfPoint): List<Point> {
        val idx = MatOfInt()
        Imgproc.convexHull(c, idx)
        val pts = c.toArray()
        return idx.toArray().map { pts[it] }.also { idx.release() }
    }

    private fun reduceToFour(hull: List<Point>): List<Point>? {
        if (hull.size < 4) return null
        val curve = MatOfPoint2f(*hull.toTypedArray())
        val length = Imgproc.arcLength(curve, true)
        var eps = 0.01
        var result: List<Point>? = null
        while (eps < 0.12) {
            val approx = MatOfPoint2f()
            Imgproc.approxPolyDP(curve, approx, eps * length, true)
            val p = approx.toList()
            approx.release()
            if (p.size == 4) { result = p; break }
            if (p.size < 4) break
            eps += 0.005
        }
        curve.release()
        // Rounded or torn corners shrink the shape; reject it if too much of the blob is lost.
        return result?.takeIf { polygonArea(it) > 0.8 * polygonArea(hull) }
    }

    private fun polygonArea(p: List<Point>): Double {
        var s = 0.0
        for (i in p.indices) { val a = p[i]; val b = p[(i + 1) % p.size]; s += a.x * b.y - b.x * a.y }
        return kotlin.math.abs(s) / 2
    }

    private fun score(q: List<Point>, lab: ByteArray, w: Int, h: Int): Double {
        val cx = q.sumOf { it.x } / 4; val cy = q.sumOf { it.y } / 4
        var worst = 1.0; var total = 0.0; var onBorder = 0
        for (i in 0..3) {
            val a = q[i]; val b = q[(i + 1) % 4]
            val len = hypot(b.x - a.x, b.y - a.y)
            if (len < 0.12 * minOf(w, h)) return 0.0
            var nx = (b.y - a.y) / len; var ny = -(b.x - a.x) / len
            if (nx * ((a.x + b.x) / 2 - cx) + ny * ((a.y + b.y) / 2 - cy) < 0) { nx = -nx; ny = -ny }
            var hit = 0.0; var outside = 0
            for (s in 1..SIDE_SAMPLES) {
                val t = s / (SIDE_SAMPLES + 1.0)
                val x = a.x + (b.x - a.x) * t; val y = a.y + (b.y - a.y) * t
                val ox = (x + nx * 6).toInt(); val oy = (y + ny * 6).toInt()
                if (ox !in 0 until w || oy !in 0 until h) { outside++; hit += 0.35; continue }
                val ix = (x - nx * 6).toInt().coerceIn(0, w - 1); val iy = (y - ny * 6).toInt().coerceIn(0, h - 1)
                if (difference(lab, (iy * w + ix) * 3, (oy * w + ox) * 3) > COLOUR_STEP) hit += 1.0
            }
            if (outside > SIDE_SAMPLES / 2) onBorder++
            val support = hit / SIDE_SAMPLES
            total += support; worst = minOf(worst, support)
        }
        // A shape resting on three or more photo borders is the photo itself, not a page in it.
        if (onBorder >= 3) return 0.0
        val area = polygonArea(q) / (w * h)
        return (0.6 * total / 4 + 0.4 * worst) * sqrt(area)
    }

    private fun difference(d: ByteArray, i: Int, j: Int): Double {
        val l = ((d[i].toInt() and 255) - (d[j].toInt() and 255)).toDouble()
        val a = ((d[i + 1].toInt() and 255) - (d[j + 1].toInt() and 255)).toDouble()
        val b = ((d[i + 2].toInt() and 255) - (d[j + 2].toInt() and 255)).toDouble()
        // OpenCV stretches L to 0..255 but leaves a and b in natural units.
        return sqrt(l * l * 0.25 + (a * a + b * b) * 1.5)
    }

    /** Wraps one luminance plane from the camera preview, so live detection avoids a colour conversion. */
    fun detectLuma(data: ByteArray, w: Int, h: Int): Quad? {
        val g = Mat(h, w, CvType.CV_8UC1)
        g.put(0, 0, data)
        val rgb = Mat()
        Imgproc.cvtColor(g, rgb, Imgproc.COLOR_GRAY2RGB)
        g.release()
        return detect(rgb).also { rgb.release() }
    }
}
