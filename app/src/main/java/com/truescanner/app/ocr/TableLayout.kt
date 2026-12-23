package com.truescanner.app.ocr

import kotlin.math.abs

/** Turns words scattered over a page into rows and columns for a spreadsheet. */
object TableLayout {
    private class Cell(val text: String, val left: Int)

    fun toGrid(words: List<Word>): List<List<String>> {
        if (words.isEmpty()) return emptyList()
        val typical = words.map { it.bottom - it.top }.sorted()[words.size / 2].coerceAtLeast(1)
        val rows = ArrayList<MutableList<Word>>()
        for (w in words.sortedBy { it.top + it.bottom }) {
            val y = (w.top + w.bottom) / 2
            val row = rows.lastOrNull()
            val rowY = row?.map { (it.top + it.bottom) / 2 }?.average()
            if (rowY != null && abs(rowY - y) < typical * 0.6) row += w else rows += mutableListOf(w)
        }
        val cells = rows.map { joinWords(it.sortedBy { w -> w.left }, typical) }
        // A column starts wherever several cells line up on the left, give or take a character or two.
        val starts = ArrayList<MutableList<Int>>()
        for (x in cells.flatten().map { it.left }.sorted()) {
            val last = starts.lastOrNull()
            if (last != null && x - last.average() < typical * 1.6) last += x else starts += mutableListOf(x)
        }
        val columns = starts.map { it.average() }
        return cells.map { row ->
            val out = MutableList(columns.size) { "" }
            for (c in row) {
                val i = columns.indices.minBy { abs(columns[it] - c.left) }
                out[i] = if (out[i].isEmpty()) c.text else "${out[i]} ${c.text}"
            }
            out.dropLastWhile { it.isEmpty() }
        }
    }

    private fun joinWords(row: List<Word>, typical: Int): List<Cell> {
        val out = ArrayList<Cell>()
        var text = StringBuilder(row[0].text); var left = row[0].left; var right = row[0].right
        for (w in row.drop(1)) {
            if (w.left - right < typical * 1.1) text.append(' ').append(w.text)
            else { out += Cell(text.toString(), left); text = StringBuilder(w.text); left = w.left }
            right = maxOf(right, w.right)
        }
        out += Cell(text.toString(), left)
        return out
    }
}
