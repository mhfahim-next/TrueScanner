package com.truescanner.app

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Settings(private val context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val autoRead = MutableStateFlow(prefs.getBoolean("autoRead", true))
    val autoCapture = MutableStateFlow(prefs.getBoolean("autoCapture", false))
    val a4 = MutableStateFlow(prefs.getBoolean("a4", true))
    val grid = MutableStateFlow(prefs.getBoolean("grid", false))
    val sortByName = MutableStateFlow(prefs.getBoolean("sortByName", false))

    fun set(flow: MutableStateFlow<Boolean>, on: Boolean) {
        val key = when (flow) { autoRead -> "autoRead"; autoCapture -> "autoCapture"; a4 -> "a4"; grid -> "grid"; else -> "sortByName" }
        flow.value = on
        prefs.edit { putBoolean(key, on) }
    }

    private fun locale(): Locale = context.resources.configuration.locales[0]
    fun isBangla() = locale().language == "bn"

    /** The name a scan gets before anyone names it. */
    fun automaticTitle(at: Long = System.currentTimeMillis()): String {
        val title = context.getString(R.string.auto_title, SimpleDateFormat("d MMM yyyy, h:mm a", locale()).format(Date(at)))
        // Remembered, so only names nobody chose are ever offered a better one, whatever the language was then.
        prefs.edit { putStringSet("autoTitles", (prefs.getStringSet("autoTitles", emptySet()).orEmpty().toList().takeLast(300) + title).toSet()) }
        return title
    }

    fun isAutomaticTitle(title: String) = title in prefs.getStringSet("autoTitles", emptySet()).orEmpty()
}
