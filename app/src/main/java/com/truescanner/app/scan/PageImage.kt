package com.truescanner.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo
import java.io.File
import java.io.IOException

/** How a page is made from its photo. Nothing here changes the photo, so every choice can be revisited. */
data class Recipe(
    val quad: Quad = Quad.FULL,
    val rotation: Int = 0,
    val filter: Filter = Filter.ENHANCE,
    val strength: Float = 1f,
)

object PageImage {
    /** About 300 dpi on A4: enough for small print, small enough to filter without running out of memory. */
    const val MAX_SIDE = 3508

    fun read(file: File): Mat {
        val bgr = Imgcodecs.imread(file.path, Imgcodecs.IMREAD_COLOR)
        if (bgr.empty()) throw IOException("Cannot read ${file.name}")
        Imgproc.cvtColor(bgr, bgr, Imgproc.COLOR_BGR2RGB)
        return bgr
    }

    fun write(rgb: Mat, file: File, quality: Int = 90) {
        val bgr = Mat()
        Imgproc.cvtColor(rgb, bgr, Imgproc.COLOR_RGB2BGR)
        file.parentFile?.mkdirs()
        // Written beside the target and renamed, so a crash never leaves half a page behind.
        val tmp = File(file.parentFile, "${file.nameWithoutExtension}.part.jpg")
        val ok = Imgcodecs.imwrite(tmp.path, bgr, MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, quality))
        bgr.release()
        if (!ok || !tmp.renameTo(file)) { tmp.delete(); throw IOException("Cannot save ${file.name}") }
    }

    fun fit(rgb: Mat, maxSide: Int): Mat {
        val s = maxSide.toDouble() / maxOf(rgb.cols(), rgb.rows())
        if (s >= 1) return rgb.clone()
        return Mat().also { Imgproc.resize(rgb, it, Size(rgb.cols() * s, rgb.rows() * s), 0.0, 0.0, Imgproc.INTER_AREA) }
    }

    fun flattenPage(rgb: Mat, quad: Quad): Mat {
        if (quad == Quad.FULL) return rgb.clone()
        val w = rgb.cols(); val h = rgb.rows()
        val (ow, oh) = quad.outputSize(w, h)
        val src = MatOfPoint2f(*quad.points.map { Point(it.x * w.toDouble(), it.y * h.toDouble()) }.toTypedArray())
        val dst = MatOfPoint2f(Point(0.0, 0.0), Point(ow.toDouble(), 0.0), Point(ow.toDouble(), oh.toDouble()), Point(0.0, oh.toDouble()))
        val m = Imgproc.getPerspectiveTransform(src, dst)
        val out = Mat()
        Imgproc.warpPerspective(rgb, out, m, Size(ow.toDouble(), oh.toDouble()), Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE)
        src.release(); dst.release(); m.release()
        return out
    }

    fun rotate(rgb: Mat, degrees: Int): Mat {
        val code = when (((degrees % 360) + 360) % 360) {
            90 -> Core.ROTATE_90_CLOCKWISE
            180 -> Core.ROTATE_180
            270 -> Core.ROTATE_90_COUNTERCLOCKWISE
            else -> return rgb.clone()
        }
        return Mat().also { Core.rotate(rgb, it, code) }
    }

    /** Crops, turns and filters. Pass a reduced [rgb] for previews; the result matches the full-size one. */
    fun render(rgb: Mat, r: Recipe): Mat {
        val flat = flattenPage(rgb, r.quad)
        val turned = rotate(flat, r.rotation).also { flat.release() }
        return Filters.apply(turned, r.filter, r.strength).also { turned.release() }
    }

    fun toBitmap(rgb: Mat): Bitmap =
        Bitmap.createBitmap(rgb.cols(), rgb.rows(), Bitmap.Config.ARGB_8888).also { Utils.matToBitmap(rgb, it) }

    fun fromBitmap(b: Bitmap): Mat {
        val rgba = Mat(b.height, b.width, CvType.CV_8UC4)
        Utils.bitmapToMat(b, rgba)
        return Mat().also { Imgproc.cvtColor(rgba, it, Imgproc.COLOR_RGBA2RGB); rgba.release() }
    }

    /** Fills the painted parts of [mask] (non-zero) from the paper around them. */
    fun erase(rgb: Mat, mask: Mat): Mat {
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(5.0, 5.0))
        Imgproc.dilate(mask, mask, k); k.release()
        return Mat().also { Photo.inpaint(rgb, mask, it, 5.0, Photo.INPAINT_TELEA) }
    }

    /** Copies any picture the phone can open into [out] as an upright JPEG no larger than [MAX_SIDE]. */
    fun importPicture(context: Context, uri: Uri, out: File) {
        val cr = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // Measuring returns no picture, so only a missing stream means the file could not be opened.
        (cr.openInputStream(uri) ?: throw IOException("Cannot open picture")).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) throw IOException("Not a picture")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val bmp = cr.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IOException("Cannot decode picture")
        val degrees = runCatching { cr.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } }.getOrNull() ?: 0
        saveUpright(bmp, degrees, out)
    }

    fun saveUpright(bmp: Bitmap, degrees: Int, out: File) {
        val s = (MAX_SIDE.toFloat() / maxOf(bmp.width, bmp.height)).coerceAtMost(1f)
        val upright = if (degrees == 0 && s == 1f) bmp else
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postScale(s, s); postRotate(degrees.toFloat()) }, true)
        out.parentFile?.mkdirs()
        out.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 93, it) }
        if (upright !== bmp) upright.recycle()
        bmp.recycle()
    }
}
