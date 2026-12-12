package app.jasmine.nativeclient

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ReadingPosition(
    val albumId: Long,
    val albumTitle: String,
    val chapterId: Long,
    val page: Int,
)

internal data class SeenAlbum(val id: Long, val title: String)
internal data class SearchEntry(val query: String, val field: Int, val order: String)
internal data class HistorySnapshot(val albums: List<SeenAlbum>, val searches: List<SearchEntry>, val positions: List<ReadingPosition>)

internal class ReadingProgress(context: Context) : SQLiteOpenHelper(context.applicationContext, "jasmine_reading.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE reading_progress (
                account_id INTEGER NOT NULL,
                album_id INTEGER NOT NULL,
                album_title TEXT NOT NULL,
                chapter_id INTEGER NOT NULL,
                page INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (account_id, album_id)
            )""".trimIndent(),
        )
        createHistory(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion == 1 && newVersion == 2) createHistory(db)
        else error("Unsupported reading progress schema upgrade $oldVersion → $newVersion")
    }

    private fun createHistory(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE viewed_albums (account_id INTEGER NOT NULL, album_id INTEGER NOT NULL,
            title TEXT NOT NULL, updated_at INTEGER NOT NULL, PRIMARY KEY(account_id, album_id))""".trimIndent())
        db.execSQL("""CREATE TABLE searches (account_id INTEGER NOT NULL, query TEXT NOT NULL, field INTEGER NOT NULL,
            ordering TEXT NOT NULL, updated_at INTEGER NOT NULL, PRIMARY KEY(account_id, query, field, ordering))""".trimIndent())
    }

    suspend fun viewed(account: Long?, album: Album) = withContext(Dispatchers.IO) {
        insert("viewed_albums", account) { put("album_id", album.id); put("title", album.title) }
    }

    suspend fun searched(account: Long?, search: CatalogQuery.Search) = withContext(Dispatchers.IO) {
        insert("searches", account) { put("query", search.query.trim()); put("field", search.field); put("ordering", search.order) }
    }

    private fun insert(table: String, account: Long?, fields: ContentValues.() -> Unit) {
        val values = ContentValues().apply {
            put("account_id", account ?: 0L)
            put("updated_at", System.currentTimeMillis())
            fields()
        }
        check(writableDatabase.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
    }

    suspend fun history(account: Long?): HistorySnapshot = withContext(Dispatchers.IO) {
        val args = arrayOf((account ?: 0L).toString())
        val albums = readableDatabase.query("viewed_albums", arrayOf("album_id", "title"), "account_id=?", args,
            null, null, "updated_at DESC", null).use { cursor -> buildList {
                while (cursor.moveToNext()) add(SeenAlbum(cursor.getLong(0), cursor.getString(1)))
            } }
        HistorySnapshot(albums, readSearches(account), positions(account))
    }

    suspend fun recentSearches(account: Long?): List<SearchEntry> = withContext(Dispatchers.IO) {
        readSearches(account, "20").distinctBy(SearchEntry::query)
    }

    suspend fun clearSearches(account: Long?) = withContext(Dispatchers.IO) {
        writableDatabase.delete("searches", "account_id=?", arrayOf((account ?: 0L).toString()))
    }

    private fun readSearches(account: Long?, limit: String? = null): List<SearchEntry> =
        readableDatabase.query(
            "searches", arrayOf("query", "field", "ordering"), "account_id=?",
            arrayOf((account ?: 0L).toString()), null, null, "updated_at DESC", limit,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(SearchEntry(cursor.getString(0), cursor.getInt(1), cursor.getString(2)))
            }
        }

    suspend fun deleteAlbum(account: Long?, id: Long) = withContext(Dispatchers.IO) {
        writableDatabase.delete("viewed_albums", "account_id=? AND album_id=?", arrayOf((account ?: 0L).toString(), id.toString()))
    }

    suspend fun deleteSearch(account: Long?, entry: SearchEntry) = withContext(Dispatchers.IO) {
        writableDatabase.delete("searches", "account_id=? AND query=? AND field=? AND ordering=?",
            arrayOf((account ?: 0L).toString(), entry.query, entry.field.toString(), entry.order))
    }

    internal class ClearedGroup(val group: HistoryGroup, val rows: List<ContentValues>)

    suspend fun clearGroup(account: Long?, group: HistoryGroup): ClearedGroup = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val args = arrayOf((account ?: 0L).toString())
        db.beginTransaction()
        try {
            val rows = db.query(group.table, null, "account_id=?", args, null, null, null).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(ContentValues().also {
                        android.database.DatabaseUtils.cursorRowToContentValues(cursor, it)
                    })
                }
            }
            db.delete(group.table, "account_id=?", args)
            db.setTransactionSuccessful()
            ClearedGroup(group, rows)
        } finally { db.endTransaction() }
    }

    suspend fun restoreGroup(batch: ClearedGroup) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (row in batch.rows) db.insertWithOnConflict(batch.group.table, null, row, SQLiteDatabase.CONFLICT_IGNORE)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    suspend fun save(account: Long?, position: ReadingPosition) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put("account_id", account ?: 0)
            put("album_id", position.albumId)
            put("album_title", position.albumTitle)
            put("chapter_id", position.chapterId)
            put("page", position.page)
            put("updated_at", System.currentTimeMillis())
        }
        check(writableDatabase.insertWithOnConflict("reading_progress", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
    }

    suspend fun deletePosition(account: Long?, album: Long) = withContext(Dispatchers.IO) {
        writableDatabase.delete("reading_progress", "account_id=? AND album_id=?", arrayOf((account ?: 0L).toString(), album.toString()))
    }

    suspend fun recent(account: Long?): ReadingPosition? = withContext(Dispatchers.IO) { positions(account, "1").firstOrNull() }

    suspend fun forAlbum(account: Long?, albumId: Long): ReadingPosition? = withContext(Dispatchers.IO) {
        positions(account, albumId = albumId).firstOrNull()
    }

    private fun positions(account: Long?, limit: String? = null, albumId: Long? = null): List<ReadingPosition> =
        readableDatabase.query(
            "reading_progress", arrayOf("album_id", "album_title", "chapter_id", "page"),
            if (albumId == null) "account_id = ?" else "account_id = ? AND album_id = ?",
            listOfNotNull((account ?: 0L).toString(), albumId?.toString()).toTypedArray(),
            null, null, "updated_at DESC, album_id DESC", limit,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(ReadingPosition(cursor.getLong(0), cursor.getString(1), cursor.getLong(2), cursor.getInt(3)))
            }
        }
}
