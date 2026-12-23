package com.truescanner.app

import com.truescanner.app.export.Exporter
import com.truescanner.app.export.Office
import com.truescanner.app.ocr.OcrEngine
import com.truescanner.app.ocr.TableLayout
import com.truescanner.app.ocr.TitleSuggester
import com.truescanner.app.ocr.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class TextTest {
    private val date = LocalDate.of(2026, 12, 23)

    @Test fun namesABanglaBill() {
        val name = TitleSuggester.suggest("নেত্রকোণা পল্লী বিদ্যুৎ সমিতি\nবিদ্যুৎ বিল\nগ্রাহকের নাম", bangla = true, date = date)!!
        assertTrue(name, name.startsWith("বিদ্যুৎ বিল – ") && name.endsWith("২০২৬"))
        assertEquals("Electricity bill – December 2026", TitleSuggester.suggest("বিদ্যুৎ বিল", bangla = false, date = date))
    }

    @Test fun fallsBackToTheHeadingButNotToNoise() {
        assertEquals("Skill Development Project – December 2026", TitleSuggester.suggest("12/4\nSkill Development Project\nabc", false, date))
        assertNull(TitleSuggester.suggest("SP VAT TIO) XSAN ES |\n7 pa dst", true, date))
        assertNull(TitleSuggester.suggest("|| 12 -- 4\n০১৭ ৩৩\n", true, date))
    }

    @Test fun matchesEitherSpellingOfSplitLetters() {
        assertTrue(TitleSuggester.suggest("জাতী\u09DF পরিচ\u09DFপত্র", true, date)!!.startsWith("জাতীয়".let { java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFC) }.take(3)))
    }

    @Test fun laysWordsOutInColumns() {
        fun w(t: String, x: Int, y: Int, len: Int = 40) = Word(t, x, y, x + len, y + 20)
        val grid = TableLayout.toGrid(listOf(
            w("Item", 10, 10), w("Qty", 200, 12), w("Price", 400, 9),
            w("Blue", 12, 50), w("pen", 58, 51), w("3", 203, 50, 10), w("45", 402, 52, 20),
            w("Total", 11, 90), w("45", 401, 91, 20)))
        assertEquals(listOf(listOf("Item", "Qty", "Price"), listOf("Blue pen", "3", "45"), listOf("Total", "", "45")), grid)
    }

    @Test fun dropsRulingReadAsText() = assertEquals("মোট ৬৫৭\n\nend", OcrEngine.tidy("|  — \nমোট   ৬৫৭\n\n\n\n\n||\nend"))

    @Test fun officeFilesAreWellFormedWhateverTheTextHolds() {
        val nasty = "a < b & \"c\" \u0001 বিল"
        for (write in listOf<(ByteArrayOutputStream) -> Unit>(
            { Office.docx(it, listOf(nasty, "two")) }, { Office.xlsx(it, listOf(listOf(listOf(nasty, "1,250.50", "01712")), emptyList())) })) {
            val out = ByteArrayOutputStream().also(write)
            val parts = HashMap<String, String>()
            ZipInputStream(out.toByteArray().inputStream()).use { z -> generateSequence { z.nextEntry }.forEach { parts[it.name] = z.readBytes().decodeToString() } }
            parts.values.forEach { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it.byteInputStream()) }
            parts["xl/worksheets/sheet1.xml"]?.let {
                assertTrue(it, "<v>1250.50</v>" in it)
                assertFalse("phone numbers keep their zero", "<v>01712</v>" in it)
            }
        }
        assertEquals(listOf("A", "Z", "AA", "AB"), listOf(0, 25, 26, 27).map(Office::column))
    }

    @Test fun fileNamesAreSafe() {
        assertEquals("a-b-c", Exporter.fileName("a/b:c")); assertEquals("scan", Exporter.fileName(" .. "))
    }
}
