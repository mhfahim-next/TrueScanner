package com.truescanner.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import com.truescanner.app.scan.Filter
import com.truescanner.app.scan.Quad
import com.truescanner.app.scan.Recipe
import kotlinx.coroutines.flow.Flow

@Entity
data class Folder(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val createdAt: Long)

@Entity(
    foreignKeys = [ForeignKey(Folder::class, ["id"], ["folderId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("folderId")],
)
data class Doc(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val folderId: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val watermark: String? = null,
    /** A name read from the page, offered until it is taken or dismissed. */
    val suggestedTitle: String? = null,
)

@Entity(
    foreignKeys = [ForeignKey(Doc::class, ["id"], ["docId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("docId")],
)
data class Page(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val docId: Long,
    val position: Int,
    /** File names inside [Files.pages]. A changed page gets a new name, so image caches never go stale. */
    val original: String,
    val processed: String,
    val quad: String,
    val rotation: Int,
    val filter: Filter,
    val strength: Float,
    /** Signed or erased by hand; redoing the crop or filter would lose that work. */
    val edited: Boolean = false,
    /** Null until the page has been read. */
    val text: String? = null,
) {
    val recipe get() = Recipe(Quad.decode(quad), rotation, filter, strength)
}

data class DocRow(@Embedded val doc: Doc, val pages: Int, val cover: String?)
data class FolderRow(@Embedded val folder: Folder, val docs: Int)

@Dao
interface ScanDao {
    @Query("""SELECT d.*, (SELECT COUNT(*) FROM Page p WHERE p.docId = d.id) AS pages,
        (SELECT processed FROM Page p WHERE p.docId = d.id ORDER BY position LIMIT 1) AS cover
        FROM Doc d ORDER BY d.updatedAt DESC""")
    fun docs(): Flow<List<DocRow>>

    @Query("SELECT DISTINCT docId FROM Page WHERE text LIKE '%' || :q || '%' ESCAPE '\\'")
    fun docsWithText(q: String): Flow<List<Long>>

    @Query("SELECT f.*, (SELECT COUNT(*) FROM Doc d WHERE d.folderId = f.id) AS docs FROM Folder f ORDER BY f.name COLLATE NOCASE")
    fun folders(): Flow<List<FolderRow>>

    @Query("SELECT * FROM Doc WHERE id = :id") fun docFlow(id: Long): Flow<Doc?>
    @Query("SELECT * FROM Doc WHERE id = :id") suspend fun doc(id: Long): Doc?
    @Query("SELECT * FROM Page WHERE docId = :id ORDER BY position") fun pagesFlow(id: Long): Flow<List<Page>>
    @Query("SELECT * FROM Page WHERE docId = :id ORDER BY position") suspend fun pages(id: Long): List<Page>
    @Query("SELECT * FROM Page WHERE id = :id") suspend fun page(id: Long): Page?
    @Query("SELECT * FROM Page WHERE text IS NULL ORDER BY id DESC LIMIT 1") suspend fun nextUnread(): Page?
    @Query("SELECT original FROM Page UNION SELECT processed FROM Page") suspend fun allFiles(): List<String>

    @Insert suspend fun add(f: Folder): Long
    @Insert suspend fun add(d: Doc): Long
    @Insert suspend fun add(p: List<Page>)
    @Update suspend fun update(p: Page)
    @Update suspend fun update(p: List<Page>)

    @Query("UPDATE Doc SET title = :title, suggestedTitle = NULL WHERE id = :id") suspend fun rename(id: Long, title: String)
    @Query("UPDATE Doc SET suggestedTitle = :title WHERE id = :id") suspend fun suggest(id: Long, title: String?)
    @Query("UPDATE Doc SET watermark = :text, updatedAt = :now WHERE id = :id") suspend fun watermark(id: Long, text: String?, now: Long)
    @Query("UPDATE Doc SET updatedAt = :now WHERE id = :id") suspend fun touch(id: Long, now: Long)
    @Query("UPDATE Doc SET folderId = :folder WHERE id IN (:ids)") suspend fun move(ids: List<Long>, folder: Long?)
    // Only if the page is still the one that was read; an edit in the meantime means reading it again.
    @Query("UPDATE Page SET text = :text WHERE id = :id AND processed = :processed") suspend fun setText(id: Long, processed: String, text: String)
    @Query("UPDATE Folder SET name = :name WHERE id = :id") suspend fun renameFolder(id: Long, name: String)
    @Query("DELETE FROM Folder WHERE id = :id") suspend fun deleteFolder(id: Long)
    @Query("DELETE FROM Doc WHERE id IN (:ids)") suspend fun deleteDocs(ids: List<Long>)
    @Query("DELETE FROM Page WHERE id IN (:ids)") suspend fun deletePages(ids: List<Long>)
}

@Database(entities = [Folder::class, Doc::class, Page::class], version = 1)
abstract class Db : RoomDatabase() {
    abstract fun dao(): ScanDao

    companion object {
        fun open(context: Context) = Room.databaseBuilder(context, Db::class.java, "scanner.db").build()
    }
}
