package com.truescanner.app

import com.truescanner.app.scan.Pt
import com.truescanner.app.scan.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuadTest {
    private val q = Quad(Pt(.2f, .1f), Pt(.8f, .15f), Pt(.9f, .9f), Pt(.1f, .85f))

    @Test fun ordersCornersWhateverOrderTheyArriveIn() {
        for (p in listOf(listOf(2, 0, 3, 1), listOf(3, 2, 1, 0), listOf(1, 2, 3, 0)))
            assertEquals(q, Quad.ordered(p.map { q.points[it] }))
    }

    @Test fun refusesToFoldThePage() {
        assertTrue(q.isConvex())
        assertEquals(q, q.moveCorner(0, Pt(.95f, .95f)))
        assertEquals(Pt(.25f, .05f), q.moveCorner(0, Pt(.25f, .05f)).tl)
    }

    @Test fun edgeHandleCarriesBothCornersAndStaysInThePhoto() {
        val m = q.moveEdge(0, Pt(0f, -.5f))
        assertEquals(Pt(.2f, 0f), m.tl); assertEquals(Pt(.8f, 0f), m.tr); assertEquals(q.br, m.br)
    }

    @Test fun survivesStorage() {
        assertEquals(q, Quad.decode(q.encode()))
        assertEquals(Quad.FULL, Quad.decode("rubbish"))
    }

    @Test fun measuresOutputInPixels() {
        assertEquals(1000 to 500, Quad.FULL.outputSize(1000, 500))
        assertEquals(.25f, Quad(Pt(0f, 0f), Pt(.5f, 0f), Pt(.5f, .5f), Pt(0f, .5f)).area(), 1e-4f)
        assertFalse(Quad(Pt(0f, 0f), Pt(1f, 1f), Pt(1f, 0f), Pt(0f, 1f)).isConvex())
    }
}
