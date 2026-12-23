package com.truescanner.app.scan

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class Pt(val x: Float, val y: Float) {
    fun clamp() = Pt(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
}

/** The four corners of a page, as fractions of the photo's width and height. */
data class Quad(val tl: Pt, val tr: Pt, val br: Pt, val bl: Pt) {
    val points get() = listOf(tl, tr, br, bl)

    /** Every turn goes the same way, so the shape is neither folded over nor dented. */
    fun isConvex(): Boolean {
        val p = points
        return (0..3).all { i ->
            val a = p[i]; val b = p[(i + 1) % 4]; val c = p[(i + 2) % 4]
            (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x) > 1e-5f
        }
    }

    fun area(): Float {
        val p = points
        return abs((0..3).sumOf { i ->
            val a = p[i]; val b = p[(i + 1) % 4]
            (a.x * b.y - b.x * a.y).toDouble()
        }.toFloat()) / 2f
    }

    fun withCorner(i: Int, p: Pt): Quad = of(points.toMutableList().also { it[i] = p.clamp() })

    /** Moves the corner; a move that would fold the shape is refused. */
    fun moveCorner(i: Int, p: Pt): Quad = withCorner(i, p).takeIf { it.isConvex() } ?: this

    /** Edge [i] joins corner i to corner i+1; dragging it carries both. */
    fun moveEdge(i: Int, by: Pt): Quad {
        val p = points.toMutableList()
        val j = (i + 1) % 4
        p[i] = (p[i] + by).clamp()
        p[j] = (p[j] + by).clamp()
        return of(p).takeIf { it.isConvex() } ?: this
    }

    /** Pixel size of the flattened page for a photo of [w] x [h]. */
    fun outputSize(w: Int, h: Int): Pair<Int, Int> {
        fun d(a: Pt, b: Pt) = hypot((a.x - b.x) * w, (a.y - b.y) * h)
        val ow = maxOf(d(tl, tr), d(bl, br)).toInt().coerceAtLeast(16)
        val oh = maxOf(d(tl, bl), d(tr, br)).toInt().coerceAtLeast(16)
        return ow to oh
    }

    /** Pulled slightly towards the middle, to cut off the sliver of table that shows along a paper's edge. */
    fun inset(by: Float): Quad {
        val cx = points.map { it.x }.average().toFloat(); val cy = points.map { it.y }.average().toFloat()
        return of(points.map { Pt(it.x + (cx - it.x) * by, it.y + (cy - it.y) * by) })
    }

    /** Largest distance any corner has moved, as a fraction of the frame. */
    fun distanceTo(o: Quad): Float = points.zip(o.points).maxOf { (a, b) -> hypot(a.x - b.x, a.y - b.y) }

    fun encode() = points.joinToString(";") { "${it.x},${it.y}" }

    companion object {
        val FULL = Quad(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f))

        fun of(p: List<Pt>) = Quad(p[0], p[1], p[2], p[3])

        fun decode(s: String): Quad = runCatching {
            of(s.split(";").map { c -> c.split(",").let { Pt(it[0].toFloat(), it[1].toFloat()) } })
        }.getOrDefault(FULL)

        /** Puts four corners found in any order into top-left, top-right, bottom-right, bottom-left. */
        fun ordered(p: List<Pt>): Quad {
            val cx = p.map { it.x }.average(); val cy = p.map { it.y }.average()
            val around = p.sortedBy { atan2(it.y - cy, it.x - cx) }
            val start = around.indices.minBy { around[it].x + around[it].y }
            return of(List(4) { around[(start + it) % 4] })
        }
    }
}
