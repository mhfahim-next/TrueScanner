package com.truescanner.app.ocr

import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Proposes a name for a scan from what is written on it. */
object TitleSuggester {
    private class Kind(val bn: String, val en: String, vararg val signs: List<String>)

    // Every word of one sign must appear. Signs are stems, since reading a photo often drops a vowel mark.
    private val kinds = listOf(
        Kind("বিদ্যুৎ বিল", "Electricity bill", listOf("বিদ্যু", "বিল"), listOf("electric", "bill"), listOf("power factor", "bill")),
        Kind("গ্যাস বিল", "Gas bill", listOf("গ্যাস", "বিল"), listOf("titas", "bill"), listOf("gas", "bill")),
        Kind("পানির বিল", "Water bill", listOf("ওয়াসা", "বিল"), listOf("পানি", "বিল"), listOf("wasa", "bill")),
        Kind("জাতীয় পরিচয়পত্র", "National ID", listOf("জাতীয় পরিচয়"), listOf("national id")),
        Kind("জন্ম নিবন্ধন", "Birth certificate", listOf("জন্ম নিবন্ধন"), listOf("birth", "registration"), listOf("birth", "certificate")),
        Kind("পাসপোর্ট", "Passport", listOf("পাসপোর্ট"), listOf("passport")),
        Kind("ট্রেড লাইসেন্স", "Trade licence", listOf("ট্রেড লাইসেন্স"), listOf("trade licen")),
        Kind("ওয়ারিশ সনদ", "Succession certificate", listOf("ওয়ারিশ")),
        Kind("প্রত্যয়নপত্র", "Attestation", listOf("প্রত্যয়ন"), listOf("testimonial")),
        Kind("নম্বরপত্র", "Mark sheet", listOf("নম্বরপত্র"), listOf("transcript"), listOf("mark sheet"), listOf("marksheet")),
        Kind("প্রেসক্রিপশন", "Prescription", listOf("প্রেসক্রিপশন"), listOf("prescription"), listOf("mbbs")),
        Kind("ব্যাংক স্টেটমেন্ট", "Bank statement", listOf("bank", "statement"), listOf("ব্যাংক", "স্টেটমেন্ট")),
        Kind("মানি রিসিট", "Money receipt", listOf("money receipt"), listOf("রসিদ"), listOf("receipt")),
        Kind("ইনভয়েস", "Invoice", listOf("invoice"), listOf("ইনভয়েস"), listOf("চালান")),
        Kind("চুক্তিপত্র", "Agreement", listOf("চুক্তি"), listOf("agreement")),
        Kind("সনদপত্র", "Certificate", listOf("সনদ"), listOf("certificate")),
        Kind("আবেদনপত্র", "Application", listOf("বরাবর", "আবেদন"), listOf("application for"), listOf("subject", "sincerely")),
    )

    fun suggest(text: String, bangla: Boolean, date: LocalDate = LocalDate.now()): String? {
        val t = norm(text).lowercase()
        val name = kinds.firstOrNull { k -> k.signs.any { s -> s.all { norm(it) in t } } }
            ?.let { if (bangla) it.bn else it.en } ?: heading(text) ?: return null
        val month = date.format(DateTimeFormatter.ofPattern("MMMM yyyy", if (bangla) Locale.forLanguageTag("bn") else Locale.ENGLISH))
        return "$name – ${if (bangla) banglaDigits(month) else month}"
    }

    /** The first line near the top that reads like words rather than a number, a stamp or noise. */
    private fun heading(text: String): String? = text.lines().asSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(6)
        .firstOrNull { l ->
            val all = l.split(" "); val words = all.filter { w -> w.count { it.isLetter() } >= 3 }
            // Blurred print comes out as scraps of two letters and brackets; a real heading is mostly whole words.
            l.length in 6..48 && words.size >= 2 && words.size >= all.size * 0.7 && l.count { it.isLetter() || it.isWhitespace() || Character.getType(it) in MARKS } > l.length * 0.92
        }

    private val MARKS = setOf(Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt())
    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)
    fun banglaDigits(s: String) = s.map { if (it in '0'..'9') '০' + (it - '0') else it }.joinToString("")
}
