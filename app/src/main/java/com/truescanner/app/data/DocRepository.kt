package com.truescanner.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.room.withTransaction
import com.truescanner.app.scan.Filter
import com.truescanner.app.scan.PageImage
import com.truescanner.app.scan.Quad
import com.truescanner.app.scan.Recipe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import org.opencv.core.Mat
import java.io.File
import java.text.Normalizer
import java.util.UUID

class Files(context: Context) {
    val pages = File(context.filesDir, "pages").apply { mkdirs() }
    val draft = File(context.filesDir, "draft").apply { mkdirs() }
    val signature = File(context.filesDir, "signature.png")
    val export = File(context.cacheDir, "export").apply { mkdirs() }

    fun page(name: String) = File(pages, name)
    fun newPage() = "${UUID.randomUUID()}.jpg"
}

/** A page that has been cropped and filtered but not yet filed. Files are absolute. */
data class NewPage(val original: File, val processed: File, val recipe: Recipe)

class DocRepository(private val context: Context, private val db: Db, val files: Files) {
    private val dao = db.dao()

    /** Called after pages are added or changed, so the reader can pick them up. */
    var onPagesChanged: () -> Unit = {}

    val docs = dao.docs()
    val folders = dao.folders()
    fun doc(id: Long) = dao.docFlow(id)
    fun pages(id: Long) = dao.pagesFlow(id)
    suspend fun docNow(id: Long) = dao.doc(id)
    suspend fun pagesNow(id: Long) = dao.pages(id)
    suspend fun pageNow(id: Long) = dao.page(id)

    fun docsWithText(query: String): Flow<List<Long>> {
        val q = normalise(query)
        if (q.isBlank()) return flowOf(emptyList())
        return dao.docsWithText(q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"))
    }

    /** Files the pages into a new document, or onto the end of [into]. */
    suspend fun save(title: String, pages: List<NewPage>, folder: Long? = null, into: Long? = null): Long = withContext(Dispatchers.IO) {
        val rows = pages.map {
            val o = files.newPage(); val p = files.newPage()
            it.original.copyTo(files.page(o)); it.processed.copyTo(files.page(p))
            row(o, p, it.recipe)
        }
        file(title, rows, folder, into)
    }

    private fun row(original: String, processed: String, r: Recipe) =
        Page(docId = 0, position = 0, original = original, processed = processed, quad = r.quad.encode(),
            rotation = r.rotation, filter = r.filter, strength = r.strength)

    private suspend fun file(title: String, rows: List<Page>, folder: Long?, into: Long?): Long {
        val now = System.currentTimeMillis()
        val id = db.withTransaction {
            val doc = into ?: dao.add(Doc(title = title, folderId = folder, createdAt = now, updatedAt = now))
            val start = (dao.pages(doc).maxOfOrNull { it.position } ?: -1) + 1
            dao.add(rows.mapIndexed { i, p -> p.copy(id = 0, docId = doc, position = start + i) })
            dao.touch(doc, now)
            doc
        }
        onPagesChanged()
        return id
    }

    /** Copies pages, files included, so the source and the copy can be edited or deleted separately. */
    private fun duplicate(p: Page): Page {
        val o = files.newPage(); val n = files.newPage()
        files.page(p.original).copyTo(files.page(o))
        files.page(p.processed).copyTo(files.page(n))
        return p.copy(original = o, processed = n)
    }

    suspend fun merge(ids: List<Long>, title: String): Long = withContext(Dispatchers.IO) {
        val sources = ids.mapNotNull { dao.doc(it) }
        val id = file(title, ids.flatMap { dao.pages(it) }.map(::duplicate), sources.firstOrNull()?.folderId, null)
        // A mark put on a page to protect it must not fall off because the page was copied elsewhere.
        sources.firstNotNullOfOrNull { it.watermark }?.let { watermark(id, it) }
        id
    }

    suspend fun extract(pageIds: Set<Long>, docId: Long, title: String): Long = withContext(Dispatchers.IO) {
        val source = dao.doc(docId)
        val id = file(title, dao.pages(docId).filter { it.id in pageIds }.map(::duplicate), source?.folderId, null)
        source?.watermark?.let { watermark(id, it) }
        id
    }

    /** Remakes the page from its photo; anything drawn on it is lost, so callers warn first. */
    suspend fun redo(page: Page, r: Recipe) = withContext(Dispatchers.IO) {
        val src = PageImage.read(files.page(page.original))
        val out = PageImage.render(src, r).also { src.release() }
        replaceImage(page.copy(quad = r.quad.encode(), rotation = r.rotation, filter = r.filter, strength = r.strength, edited = false), out)
    }

    /** Turns the finished page, keeping signatures and erasures. */
    suspend fun turn(page: Page, degrees: Int) = withContext(Dispatchers.IO) {
        val src = PageImage.read(files.page(page.processed))
        val out = PageImage.rotate(src, degrees).also { src.release() }
        replaceImage(page.copy(rotation = (page.rotation + degrees + 360) % 360), out)
    }

    suspend fun edit(page: Page, change: (Mat) -> Mat) = withContext(Dispatchers.IO) {
        val src = PageImage.read(files.page(page.processed))
        val out = change(src).also { src.release() }
        replaceImage(page.copy(edited = true), out)
    }

    private suspend fun replaceImage(page: Page, image: Mat) {
        val name = files.newPage()
        PageImage.write(image, files.page(name)); image.release()
        dao.update(page.copy(processed = name, text = null))
        dao.touch(page.docId, System.currentTimeMillis())
        files.page(page.processed).delete()
        onPagesChanged()
    }

    suspend fun reorder(docId: Long, order: List<Long>) = db.withTransaction {
        val byId = dao.pages(docId).associateBy { it.id }
        dao.update(order.mapNotNull { byId[it] }.mapIndexed { i, p -> p.copy(position = i) })
        dao.touch(docId, System.currentTimeMillis())
    }

    suspend fun rename(id: Long, title: String) = dao.rename(id, title.trim())
    suspend fun dismissSuggestion(id: Long) = dao.suggest(id, null)
    suspend fun watermark(id: Long, text: String?) = dao.watermark(id, text?.trim()?.ifEmpty { null }, System.currentTimeMillis())
    suspend fun move(ids: List<Long>, folder: Long?) = dao.move(ids, folder)
    suspend fun addFolder(name: String) = dao.add(Folder(name = name.trim(), createdAt = System.currentTimeMillis()))
    suspend fun renameFolder(id: Long, name: String) = dao.renameFolder(id, name.trim())
    /** The documents inside are kept; they move back to the main list. */
    suspend fun deleteFolder(id: Long) = dao.deleteFolder(id)

    suspend fun deleteDocs(ids: List<Long>) = withContext(Dispatchers.IO) {
        val pages = ids.flatMap { dao.pages(it) }
        dao.deleteDocs(ids)
        pages.forEach(::deleteFiles)
    }

    /** Deleting the last page deletes the document. Returns true when that happened. */
    suspend fun deletePages(docId: Long, ids: Set<Long>): Boolean = withContext(Dispatchers.IO) {
        val all = dao.pages(docId)
        if (all.all { it.id in ids }) { deleteDocs(listOf(docId)); return@withContext true }
        dao.deletePages(ids.toList())
        dao.touch(docId, System.currentTimeMillis())
        all.filter { it.id in ids }.forEach(::deleteFiles)
        false
    }

    private fun deleteFiles(p: Page) { files.page(p.original).delete(); files.page(p.processed).delete() }

    /** Pages of a PDF become pictures, so every tool works on them exactly as on a scan. */
    suspend fun importPdf(uri: Uri, title: String): Long = withContext(Dispatchers.IO) {
        val made = ArrayList<String>()
        try {
            val rows = context.contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
                PdfRenderer(fd).use { pdf ->
                    (0 until pdf.pageCount).map { i ->
                        pdf.openPage(i).use { page ->
                            val s = 2200f / maxOf(page.width, page.height)
                            val bmp = Bitmap.createBitmap((page.width * s).toInt().coerceAtLeast(1), (page.height * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            val o = files.newPage().also { made += it }; val p = files.newPage().also { made += it }
                            files.page(o).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                            bmp.recycle()
                            files.page(o).copyTo(files.page(p))
                            row(o, p, Recipe(Quad.FULL, 0, Filter.ORIGINAL))
                        }
                    }
                }
            }
            file(title, rows, null, null)
        } catch (e: Exception) {
            made.forEach { files.page(it).delete() }
            throw e
        }
    }

    suspend fun nextUnread() = dao.nextUnread()
    suspend fun setText(p: Page, text: String) = dao.setText(p.id, p.processed, normalise(text))
    suspend fun suggest(docId: Long, title: String) = dao.suggest(docId, title)

    /** Removes page files that no row points to, left by a crash between writing and saving. */
    suspend fun sweep() = withContext(Dispatchers.IO) {
        val known = dao.allFiles().toSet()
        val old = System.currentTimeMillis() - 3_600_000
        files.pages.listFiles()?.filter { it.name !in known && it.lastModified() < old }?.forEach { it.delete() }
        files.export.listFiles()?.filter { it.lastModified() < old }?.forEach { it.deleteRecursively() }
    }

    companion object {
        /** Bangla letters such as য় and ড় can be stored two ways; both must compare equal. */
        fun normalise(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC).trim()
    }
}
