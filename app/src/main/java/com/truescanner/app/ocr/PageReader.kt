package com.truescanner.app.ocr

import android.util.Log
import com.truescanner.app.Settings
import com.truescanner.app.data.DocRepository
import com.truescanner.app.data.Page
import com.truescanner.app.scan.PageImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Reads saved pages one after another in the background, so search and naming work without being asked. */
class PageReader(scope: CoroutineScope, private val repo: DocRepository, private val ocr: OcrEngine, private val settings: Settings) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val _reading = MutableStateFlow<Long?>(null)
    /** The page being read now, if any. */
    val reading: StateFlow<Long?> = _reading

    init {
        scope.launch {
            for (x in wake) {
                while (settings.autoRead.value) readOne(repo.nextUnread() ?: break)
                _reading.value = null
            }
        }
    }

    private suspend fun readOne(page: Page) {
        _reading.value = page.id
        val text = try {
            val m = PageImage.read(repo.files.page(page.processed))
            ocr.text(m).also { m.release() }
        } catch (e: Exception) {
            Log.w("PageReader", "page ${page.id} could not be read", e)
            "" // Marked as read: one bad page must not block the ones behind it.
        }
        repo.setText(page, text)
        if (page.position == 0 && repo.pageNow(page.id)?.processed == page.processed) {
            val doc = repo.docNow(page.docId)
            if (doc != null && settings.isAutomaticTitle(doc.title))
                TitleSuggester.suggest(text, settings.isBangla())?.let { repo.suggest(doc.id, it) }
        }
    }

    fun wake() { wake.trySend(Unit) }
}
