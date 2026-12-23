package com.truescanner.app.scan

import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/** Lays the two sides of a card on one A4 sheet at real size, so a print can be cut out and used. */
object IdCard {
    const val SHEET_W = 2480
    const val SHEET_H = 3508
    // ISO 7810 ID-1, 85.6 mm wide, at 300 dpi.
    private const val CARD_W = 1011

    fun compose(sides: List<Mat>): Mat {
        val sheet = Mat(SHEET_H, SHEET_W, CvType.CV_8UC3, Scalar(255.0, 255.0, 255.0))
        val slot = SHEET_H / (sides.size + 1)
        sides.forEachIndexed { i, side ->
            val card = if (side.rows() > side.cols()) PageImage.rotate(side, 270) else side.clone()
            val h = (CARD_W.toDouble() * card.rows() / card.cols()).toInt().coerceAtMost(slot)
            val sized = Mat()
            Imgproc.resize(card, sized, Size(CARD_W.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            val at = Rect((SHEET_W - CARD_W) / 2, slot * (i + 1) - h / 2, CARD_W, h)
            val target = sheet.submat(at)
            sized.copyTo(target)
            listOf(card, sized, target).forEach { it.release() }
        }
        return sheet
    }
}
