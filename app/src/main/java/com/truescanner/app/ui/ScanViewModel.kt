package com.truescanner.app.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.truescanner.app.App
import com.truescanner.app.data.NewPage
import com.truescanner.app.data.Page
import com.truescanner.app.scan.EdgeDetector
import com.truescanner.app.scan.Filter
import com.truescanner.app.scan.IdCard
import com.truescanner.app.scan.Orientation
import com.truescanner.app.scan.PageImage
import com.truescanner.app.scan.Quad
import com.truescanner.app.scan.Recipe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.opencv.core.Mat
import java.io.File
import java.util.UUID

enum class ScanMode { DOCUMENT, ID_CARD }

/** One photo on its way to becoming a page. [found] is what the detector saw, kept so "Auto" can restore it. */
data class Draft(val file: File, val recipe: Recipe, val found: Quad?, val turnedByHand: Boolean = false)

/** The scan in progress, from first photo to saved document. Also reused to redo one saved page. */
class ScanViewModel(private val app: Application) : AndroidViewModel(app) {
    private val scanner = app as App
    private val sessionFile = File(scanner.files.draft, "session")

    var mode by mutableStateOf(ScanMode.DOCUMENT); private set
    var drafts by mutableStateOf<List<Draft>>(emptyList()); private set
    var title by mutableStateOf("")
    /** Set when new pages join an existing document. */
    var into by mutableStateOf<Long?>(null); private set
    var folder: Long? = null; private set
    /** Set when a saved page is being redone instead of a new scan. */
    var redoing by mutableStateOf<Page?>(null); private set
    var straightening by mutableStateOf(false); private set
    private var orientJob: Job? = null

    /** Pages left over from a scan the phone or the user interrupted. */
    val unfinished get() = if (redoing == null) drafts.size else 0

    init { restore() }

    fun start(mode: ScanMode, into: Long? = null, folder: Long? = null) {
        discard()
        this.mode = mode; this.into = into; this.folder = folder
        title = scanner.settings.automaticTitle()
        persist()
    }

    fun startRedo(page: Page) {
        discard()
        mode = ScanMode.DOCUMENT; into = null; redoing = page
        drafts = listOf(Draft(scanner.files.page(page.original), page.recipe, null, turnedByHand = true))
    }

    fun discard() {
        orientJob?.cancel(); straightening = false
        val mine = redoing == null
        if (mine) drafts.forEach { it.file.delete() }
        drafts = emptyList(); redoing = null; into = null
        previews.evictAll(); sources.evictAll()
        sessionFile.delete()
    }

    fun newFile() = File(scanner.files.draft, "${UUID.randomUUID()}.jpg")

    /** Brings a photo in from the camera or gallery, finds the page on it and adds it to the scan. */
    suspend fun add(uri: Uri) = withContext(Dispatchers.IO) {
        val file = newFile()
        PageImage.importPicture(app, uri, file)
        val m = PageImage.read(file)
        val found = try { EdgeDetector.detect(m) } finally { m.release() }
        val filter = if (mode == ScanMode.ID_CARD) Filter.LIGHTEN else Filter.ENHANCE
        withContext(Dispatchers.Main) {
            drafts = drafts + Draft(file, Recipe(found ?: Quad.FULL, 0, filter), found)
            persist()
        }
    }

    /** Adds what it can and returns how many could not be opened, so one bad file does not lose the rest. */
    suspend fun addAll(uris: List<Uri>, progress: (Float) -> Unit): Int {
        var failed = 0
        uris.forEachIndexed { i, u ->
            try { add(u) } catch (e: java.io.IOException) { failed++ } catch (e: SecurityException) { failed++ }
            progress((i + 1f) / uris.size)
        }
        if (failed == uris.size) throw java.io.IOException("None of the pictures could be opened")
        return failed
    }

    fun update(i: Int, change: (Draft) -> Draft) {
        drafts = drafts.mapIndexed { n, d -> if (n == i) change(d) else d }
        persist()
    }

    fun updateAll(change: (Draft) -> Draft) { drafts = drafts.map(change); persist() }

    fun remove(i: Int) {
        if (redoing == null) drafts.getOrNull(i)?.file?.delete()
        drafts = drafts.filterIndexed { n, _ -> n != i }
        persist()
    }

    /** Turns sideways and upside-down pages upright by reading them, leaving any page the user turned. */
    fun straighten() {
        if (redoing != null || mode == ScanMode.ID_CARD) return
        val previous = orientJob
        orientJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            straightening = true
            try {
                for (d in drafts.filter { !it.turnedByHand }) {
                    val turn = runCatching {
                        withContext(Dispatchers.Default) {
                            val m = PageImage.read(d.file)
                            val flat = PageImage.flattenPage(m, d.recipe.quad).also { m.release() }
                            Orientation.correction(flat) { scanner.ocr.readability(it) }.also { flat.release() }
                        }
                    }.getOrDefault(0)
                    val i = drafts.indexOfFirst { it.file == d.file }
                    // The user may have turned or removed it while it was being read.
                    if (i >= 0 && !drafts[i].turnedByHand) update(i) { it.copy(recipe = it.recipe.copy(rotation = turn)) }
                }
            } finally { straightening = false }
        }
    }

    /** Makes the full-size pages and files them. Returns the document. */
    suspend fun save(progress: (Float) -> Unit): Long {
        orientJob?.join()
        redoing?.let { page ->
            scanner.repo.redo(page, drafts.single().recipe)
            discard()
            return page.docId
        }
        val made = ArrayList<NewPage>()
        try {
            withContext(Dispatchers.Default) {
                val steps = drafts.size + 1f
                if (mode == ScanMode.ID_CARD) {
                    val sides = drafts.mapIndexed { i, d -> full(d).also { progress((i + 1) / steps) } }
                    val sheet = IdCard.compose(sides).also { sides.forEach(Mat::release) }
                    val f = newFile().also { PageImage.write(sheet, it) }; sheet.release()
                    made += NewPage(f, f, Recipe(Quad.FULL, 0, Filter.ORIGINAL))
                } else drafts.forEachIndexed { i, d ->
                    val out = full(d); val f = newFile()
                    PageImage.write(out, f); out.release()
                    made += NewPage(d.file, f, d.recipe)
                    progress((i + 1) / steps)
                }
            }
            val id = scanner.repo.save(title.ifBlank { scanner.settings.automaticTitle() }, made, folder, into)
            discard()
            return id
        } finally { made.forEach { it.processed.delete() } }
    }

    private fun full(d: Draft): Mat {
        val src = PageImage.read(d.file)
        return PageImage.render(src, d.recipe).also { src.release() }
    }

    // The large preview has its own lane, so it never queues behind the row of filter thumbnails.
    private val large = Semaphore(1); private val thumbs = Semaphore(1)
    private val sources = LruCache<String, Mat>(4)
    private val previews = object : LruCache<String, Bitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    private fun source(file: File): Mat = synchronized(sources) {
        sources.get(file.name) ?: run {
            val m = PageImage.read(file)
            // Not released on eviction: another preview may still be reading it. The finaliser frees it.
            PageImage.fit(m, 1400).also { m.release(); sources.put(file.name, it) }
        }
    }

    suspend fun preview(file: File, r: Recipe, side: Int = 1400): Bitmap? {
        val key = "${file.name}|$r|$side"
        previews.get(key)?.let { return it }
        return withContext(Dispatchers.Default) {
            (if (side < 1400) thumbs else large).withPermit {
                runCatching {
                    val src = source(file)
                    val small = if (side < 1400) PageImage.fit(src, side) else src
                    val out = PageImage.render(small, r)
                    if (small !== src) small.release()
                    PageImage.toBitmap(out).also { out.release(); previews.put(key, it) }
                }.getOrNull()
            }
        }
    }

    private fun persist() {
        if (redoing != null) return
        if (drafts.isEmpty()) { sessionFile.delete(); return }
        sessionFile.writeText(buildString {
            appendLine("${mode.name}|${into ?: ""}|${folder ?: ""}|${title.replace('\n', ' ')}")
            for (d in drafts) appendLine(listOf(d.file.name, d.recipe.quad.encode(), d.recipe.rotation, d.recipe.filter.name, d.recipe.strength, d.found?.encode() ?: "", d.turnedByHand).joinToString("|"))
        })
    }

    private fun restore() {
        runCatching {
            if (!sessionFile.exists()) return@runCatching
            val lines = sessionFile.readLines()
            val head = lines[0].split("|", limit = 4)
            mode = ScanMode.valueOf(head[0]); into = head[1].toLongOrNull(); folder = head[2].toLongOrNull(); title = head[3]
            drafts = lines.drop(1).map { l ->
                val p = l.split("|")
                Draft(File(scanner.files.draft, p[0]), Recipe(Quad.decode(p[1]), p[2].toInt(), Filter.valueOf(p[3]), p[4].toFloat()),
                    p[5].ifEmpty { null }?.let(Quad::decode), p[6].toBoolean())
            }.filter { it.file.exists() }
        }.onFailure { drafts = emptyList(); sessionFile.delete() }
        val keep = drafts.map { it.file.name }.toSet() + sessionFile.name
        scanner.files.draft.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
    }
}
