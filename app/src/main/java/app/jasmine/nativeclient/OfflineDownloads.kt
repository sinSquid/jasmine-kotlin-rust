package app.jasmine.nativeclient

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.util.zip.CRC32
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkInfo
import androidx.work.WorkQuery
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.coroutineContext

internal data class DownloadKey(val account: Long, val album: Long, val chapter: Long) {
    fun arguments() = arrayOf(account.toString(), album.toString(), chapter.toString())
    val workName get() = "chapter-download-$account-$album-$chapter"
    val legacyWorkName get() = "book-download-$account-$album"
}

// A deletion must wait for any in-flight page write for the same chapter.
private class ChapterLock {
    val mutex = Mutex()
    var users = 0
}
private val chapterLocks = mutableMapOf<DownloadKey, ChapterLock>()

internal suspend fun <T> withChapterLock(key: DownloadKey, action: suspend () -> T): T {
    val lock = synchronized(chapterLocks) {
        chapterLocks.getOrPut(key, ::ChapterLock).also { it.users++ }
    }
    return try {
        lock.mutex.withLock { action() }
    } finally {
        synchronized(chapterLocks) {
            if (--lock.users == 0) chapterLocks.remove(key)
        }
    }
}

internal data class DownloadEntry(
    val key: DownloadKey,
    val albumTitle: String,
    val chapterTitle: String,
    val total: Int,
    val state: String,
    val downloadedPages: Int,
    val created: Long = 0,
    val nextId: Long? = null,
)

internal data class OfflineChapter(val title: String, val files: List<PageLocation>, val next: ChapterLink? = null)

internal class OfflineStore(context: Context) : SQLiteOpenHelper(context.applicationContext, "jasmine_downloads.db", null, 4) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE downloads (
            account INTEGER NOT NULL, album INTEGER NOT NULL, chapter INTEGER NOT NULL,
            album_title TEXT NOT NULL, chapter_title TEXT NOT NULL, total INTEGER NOT NULL DEFAULT 0,
            created INTEGER NOT NULL DEFAULT 0, next_id INTEGER, next_title TEXT, manifest TEXT, api_origin TEXT, state TEXT NOT NULL DEFAULT 'queued', PRIMARY KEY(account, album, chapter)
        )""".trimIndent())
        db.execSQL("""CREATE TABLE download_pages (
            account INTEGER NOT NULL, album INTEGER NOT NULL, chapter INTEGER NOT NULL, page INTEGER NOT NULL,
            path TEXT NOT NULL, width INTEGER NOT NULL, height INTEGER NOT NULL,
            PRIMARY KEY(account, album, chapter, page)
        )""".trimIndent())
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 4) db.execSQL("ALTER TABLE downloads ADD COLUMN api_origin TEXT")
        if (oldVersion < 3) db.execSQL("ALTER TABLE downloads ADD COLUMN created INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE downloads ADD COLUMN next_id INTEGER")
            db.execSQL("ALTER TABLE downloads ADD COLUMN next_title TEXT")
        }
    }

    fun enqueue(account: Long, album: Album, chapters: List<ChapterLink>, origin: String): List<DownloadKey> {
        val successors = album.chapters.zipWithNext().associate { (current, next) -> current.id to next }
        val db = writableDatabase
        val keys = db.transaction {
            val selected = chapters.map { chapter ->
                val key = DownloadKey(account, album.id, chapter.id)
                db.execSQL("""INSERT OR IGNORE INTO downloads
                    (account,album,chapter,album_title,chapter_title,created,api_origin) VALUES(?,?,?,?,?,?,?)""",
                    arrayOf<Any>(account, album.id, chapter.id, album.title, chapter.title, System.currentTimeMillis(), origin))
                key
            }
            // A new installment can change a previously downloaded chapter's successor.
            val stored = db.rawQuery("SELECT chapter,next_id,next_title FROM downloads WHERE account=? AND album=?",
                arrayOf(account.toString(), album.id.toString())).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val next = successors[id]
                        if (cursor.getLong(1) != (next?.id ?: 0L) || cursor.getString(2) != next?.title) add(id)
                    }
                }
            }
            for (id in stored) {
                val next = successors[id]
                db.execSQL("UPDATE downloads SET next_id=?, next_title=? WHERE $match",
                    arrayOf<Any?>(next?.id, next?.title, account, album.id, id))
            }
            selected
        }
        changed()
        return keys
    }

    @OptIn(FlowPreview::class)
    fun invalidations() = merge(changes, pageChanges.drop(1).sample(250L)).conflate()

    fun list(account: Long): List<DownloadEntry> = readableDatabase.rawQuery(
        """SELECT d.album, d.chapter, d.album_title, d.chapter_title, d.total, d.state,
            CASE WHEN d.total > 0 THEN (
                SELECT COUNT(*) FROM download_pages p
                WHERE p.account=d.account AND p.album=d.album AND p.chapter=d.chapter AND p.page>=0 AND p.page<d.total
            ) ELSE 0 END, d.created, d.next_id
            FROM downloads d WHERE d.account=? ORDER BY d.album_title, d.album, d.chapter""",
        arrayOf(account.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(DownloadEntry(DownloadKey(account, cursor.getLong(0), cursor.getLong(1)), cursor.getString(2),
                    cursor.getString(3).ifBlank { "章节 ID ${cursor.getLong(1)}" }, cursor.getInt(4), cursor.getString(5), cursor.getInt(6), cursor.getLong(7),
                    cursor.getLong(8).takeIf { it > 0 }))
            }
        }
    }

    fun readyChapters(account: Long, album: Long): List<DownloadEntry> = readableDatabase.rawQuery(
        """SELECT chapter,album_title,chapter_title,total,created,next_id FROM downloads
            WHERE account=? AND album=? AND state='ready' ORDER BY chapter""",
        arrayOf(account.toString(), album.toString()),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val total = cursor.getInt(3)
                add(DownloadEntry(DownloadKey(account, album, id), cursor.getString(1),
                    cursor.getString(2).ifBlank { "章节 ID $id" }, total, "ready", total,
                    cursor.getLong(4), cursor.getLong(5).takeIf { it > 0 }))
            }
        }
    }

    fun readyEntry(key: DownloadKey): DownloadEntry? = readableDatabase.query(
        "downloads", arrayOf("album_title", "chapter_title", "total", "created", "next_id"),
        "$match AND state='ready'", key.arguments(), null, null, null,
    ).use {
        if (!it.moveToFirst()) null else DownloadEntry(key, it.getString(0), it.getString(1), it.getInt(2),
            "ready", it.getInt(2), it.getLong(3), it.getLong(4).takeIf { id -> id > 0 })
    }

    fun pending(account: Long, album: Long): List<DownloadKey> = readableDatabase.query(
        "downloads", arrayOf("chapter"), "account=? AND album=? AND state IN ('queued','running')",
        arrayOf(account.toString(), album.toString()), null, null, "chapter",
    ).use { cursor ->
        buildList { while (cursor.moveToNext()) add(DownloadKey(account, album, cursor.getLong(0))) }
    }

    fun currentState(key: DownloadKey): String? = readableDatabase.query(
        "downloads", arrayOf("state"), match, key.arguments(), null, null, null,
    ).use { if (it.moveToFirst()) it.getString(0) else null }

    fun isPending(key: DownloadKey): Boolean = readableDatabase.query(
        "downloads", arrayOf("state"), "$match AND state IN ('queued','running')",
        key.arguments(), null, null, null,
    ).use { it.moveToFirst() }

    fun recoveryKeys(): List<Pair<DownloadKey, String>> = readableDatabase.rawQuery(
        "SELECT account,album,chapter,state FROM downloads WHERE state IN ('queued','running','paused','deleting')", null,
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(DownloadKey(cursor.getLong(0), cursor.getLong(1), cursor.getLong(2)) to cursor.getString(3))
            }
        }
    }

    fun origin(key: DownloadKey): String? = readableDatabase.query(
        "downloads", arrayOf("api_origin"), match, key.arguments(), null, null, null,
    ).use { if (it.moveToFirst()) it.getString(0) else null }

    fun bindOrigin(key: DownloadKey, origin: String) {
        writableDatabase.execSQL("UPDATE downloads SET api_origin=? WHERE $match AND api_origin IS NULL",
            arrayOf<Any>(origin, key.account, key.album, key.chapter))
    }

    fun transition(key: DownloadKey, state: String, allowed: Set<String>): Boolean =
        updateState(writableDatabase, key, state, allowed).also { if (it) changed() }

    fun transitionAll(keys: List<DownloadKey>, state: String, allowed: Set<String>): List<DownloadKey> {
        val db = writableDatabase
        val changedKeys = db.transaction {
            keys.filter { updateState(db, it, state, allowed) || currentState(it) == state }
        }
        if (changedKeys.isNotEmpty()) changed()
        return changedKeys
    }

    private fun updateState(db: SQLiteDatabase, key: DownloadKey, state: String, allowed: Set<String>): Boolean {
        val placeholders = allowed.joinToString(",") { "?" }
        return db.update("downloads", ContentValues().apply { put("state", state) },
            "$match AND state IN ($placeholders)", key.arguments() + allowed.toTypedArray()) > 0
    }

    private inline fun <T> SQLiteDatabase.transaction(action: () -> T): T {
        beginTransaction()
        return try {
            action().also { setTransactionSuccessful() }
        } finally {
            endTransaction()
        }
    }

    private fun invalidatePage(key: DownloadKey, index: Int) {
        writableDatabase.delete("download_pages", "$match AND page=?", key.arguments() + index.toString())
    }

    private fun damageLocked(key: DownloadKey, index: Int) {
        val db = writableDatabase
        db.transaction {
            if (updateState(db, key, "damaged", setOf("ready", "damaged"))) invalidatePage(key, index)
        }
        changed()
    }

    suspend fun flagDamage(key: DownloadKey, index: Int) = withChapterLock(key) {
        damageLocked(key, index)
    }

    fun discardBadPage(key: DownloadKey, index: Int) {
        invalidatePage(key, index)
        changed()
    }

    fun manifest(key: DownloadKey): Chapter? = readableDatabase.query(
        "downloads", arrayOf("manifest"), match, key.arguments(), null, null, null,
    ).use { cursor ->
        if (!cursor.moveToFirst() || cursor.isNull(0)) null else {
            val payload = JSONObject(cursor.getString(0))
            Chapter(payload.getString("title"), payload.getJSONArray("pages").length(), payload)
        }
    }

    fun saveManifest(key: DownloadKey, chapter: Chapter) {
        update(key, ContentValues().apply {
            put("manifest", chapter.payload.toString())
            put("total", chapter.pageCount)
        })
    }

    fun savePage(key: DownloadKey, index: Int, location: PageLocation) {
        check(writableDatabase.insertWithOnConflict("download_pages", null, values(key).apply {
            put("page", index)
            put("path", location.file.absolutePath)
            put("width", location.width)
            put("height", location.height)
        }, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
        pageChanges.update { it + 1 }
    }

    fun pages(key: DownloadKey): Map<Int, PageLocation> = readableDatabase.query(
        "download_pages", arrayOf("page", "path", "width", "height"), match, key.arguments(), null, null, "page",
    ).use { cursor ->
        buildMap {
            while (cursor.moveToNext()) put(cursor.getInt(0), PageLocation(File(cursor.getString(1)), cursor.getInt(2), cursor.getInt(3)))
        }
    }

    suspend fun open(entry: DownloadEntry, start: Int = 0): OfflineChapter = withChapterLock(entry.key) {
        val key = entry.key
        if (currentState(key) != "ready") throw OfflineUnavailable()
        if (entry.total <= 0) {
            damageLocked(key, 0)
            throw OfflineUnavailable()
        }
        val target = start.coerceIn(0, entry.total - 1)
        val downloaded = pages(key)
        val files = ArrayList<PageLocation>(entry.total)
        for (index in 0 until entry.total) {
            coroutineContext.ensureActive()
            val location = downloaded[index]
            if (location == null || (index == target && !location.isUsable())) {
                damageLocked(key, index)
                throw OfflineUnavailable()
            }
            files.add(location)
        }
        if (currentState(key) != "ready") throw OfflineUnavailable()
        val next = readableDatabase.rawQuery("SELECT next_id,next_title FROM downloads WHERE account=? AND album=? AND chapter=?",
            arrayOf(key.account.toString(), key.album.toString(), key.chapter.toString())).use {
            if (it.moveToFirst() && !it.isNull(0)) ChapterLink(it.getLong(0), it.getString(1)) else null
        }
        OfflineChapter(entry.chapterTitle, files, next)
    }

    suspend fun validateRemaining(entry: DownloadEntry, chapter: OfflineChapter, start: Int) {
        for ((index, location) in chapter.files.withIndex()) {
            coroutineContext.ensureActive()
            if (index != start && !validatePage(entry.key, index, location)) return
        }
    }

    // A broken starting page prevents the reader's normal validation effect from running.
    suspend fun validateDamaged(key: DownloadKey) {
        if (currentState(key) != "damaged") return
        for ((index, location) in pages(key)) {
            coroutineContext.ensureActive()
            if (!validatePage(key, index, location)) return
        }
    }

    private suspend fun validatePage(key: DownloadKey, index: Int, location: PageLocation): Boolean {
        if (location.isUsable()) return true
        // A repair may have taken over since the initial read. Check the row and file again.
        return withChapterLock(key) {
            if (currentState(key) !in setOf("ready", "damaged")) return@withChapterLock false
            val matches = readableDatabase.query("download_pages", arrayOf("path", "width", "height"),
                "$match AND page=?", key.arguments() + index.toString(), null, null, null).use {
                it.moveToFirst() && it.getString(0) == location.file.absolutePath &&
                    it.getInt(1) == location.width && it.getInt(2) == location.height
            }
            if (matches && !location.isUsable()) damageLocked(key, index)
            true
        }
    }

    fun delete(key: DownloadKey, root: File) {
        val album = root.resolve(key.account.toString()).resolve(key.album.toString()).canonicalFile
        check(album.isWithin(root))
        val chapter = album.resolve(key.chapter.toString())
        if (chapter.exists()) check(chapter.deleteRecursively())
        for (location in pages(key).values) {
            val file = location.file.canonicalFile
            if (file.isWithin(album) && file.isFile) check(file.delete())
        }
        if (album.list()?.isEmpty() == true) album.delete()

        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("download_pages", match, key.arguments())
            db.delete("downloads", match, key.arguments())
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    fun state(key: DownloadKey, state: String) = update(key, ContentValues().apply { put("state", state) })

    private fun update(key: DownloadKey, values: ContentValues) {
        check(writableDatabase.update("downloads", values, match, key.arguments()) == 1)
        changed()
    }

    private fun values(key: DownloadKey) = ContentValues().apply {
        put("account", key.account)
        put("album", key.album)
        put("chapter", key.chapter)
    }

    companion object {
        private const val match = "account=? AND album=? AND chapter=?"
        val changes = MutableStateFlow(0L)
        private val pageChanges = MutableStateFlow(0L)
        private fun changed() { changes.update { it + 1 } }
    }
}

internal class OfflineUnavailable : IOException("Offline chapter is unavailable")

// BitmapFactory can return a partial bitmap on older devices. Offline pages are stored as PNG.
internal fun File.hasCompletePng(): Boolean {
    return try {
        DataInputStream(BufferedInputStream(inputStream())).use { png ->
            if (png.readLong() != 0x89504E470D0A1A0AuL.toLong()) return false
            val buffer = ByteArray(8192)
            val crc = CRC32()
            var remaining = length() - 8
            while (remaining >= 12) {
                val size = png.readInt()
                if (size < 0 || size > remaining - 12) return false
                png.readFully(buffer, 0, 4)
                val end = buffer[0] == 'I'.code.toByte() && buffer[1] == 'E'.code.toByte() &&
                    buffer[2] == 'N'.code.toByte() && buffer[3] == 'D'.code.toByte()
                crc.reset()
                crc.update(buffer, 0, 4)
                var unread = size
                while (unread > 0) {
                    val count = minOf(unread, buffer.size)
                    png.readFully(buffer, 0, count)
                    crc.update(buffer, 0, count)
                    unread -= count
                }
                if (png.readInt() != crc.value.toInt()) return false
                remaining -= size.toLong() + 12
                if (end) return size == 0 && remaining == 0L
            }
            false
        }
    } catch (_: IOException) {
        false
    }
}

private fun PageLocation.isUsable(): Boolean {
    if (!file.isFile || width <= 0 || height <= 0) return false
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth != width || bounds.outHeight != height) return false
    val sample = sampleFor(128).coerceAtLeast(Integer.highestOneBit((maxOf(width, height) / 1024).coerceAtLeast(1)))
    return try {
        val bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
                decoder.setTargetSampleSize(sample)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setOnPartialImageListener { false }
            }
        } else {
            if (!file.hasCompletePng()) return false
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        bitmap?.recycle()
        bitmap != null
    } catch (_: IOException) {
        false
    }
}

private val pendingStates = setOf("queued", "running")
private val resumableStates = setOf("failed", "account", "paused", "damaged")
private val downloadCommands = Mutex()

internal class OfflineDownloads(
    context: Context,
    private val store: OfflineStore,
    private val settings: NetworkSettings,
    private val fixtureApi: String?,
    private val fixtureImages: String?,
) {
    private val workManager = WorkManager.getInstance(context)
    private val offlineRoot = context.filesDir.resolve("offline-images")

    private val origin = (fixtureApi ?: settings.origin(NetworkRoute.Api)).trimEnd('/')
    private val routes = workDataOf("api" to settings.api, "fixtureApi" to fixtureApi, "fixtureImages" to fixtureImages)

    private suspend fun command(action: suspend () -> Unit) = withContext(Dispatchers.IO) {
        downloadCommands.withLock { action() }
    }

    suspend fun enqueue(account: Long?, album: Album, chapters: List<ChapterLink>) = command {
        scheduleAll(store.enqueue(account ?: 0L, album, chapters, origin))
    }

    suspend fun retry(key: DownloadKey) = resume(listOf(key))

    suspend fun pause(keys: List<DownloadKey>) = command {
        val paused = store.transitionAll(keys, "paused", pendingStates)
        paused.map { workManager.cancelUniqueWork(it.workName) }.forEach { it.result.get() }
    }

    suspend fun resume(keys: List<DownloadKey>) = command {
        scheduleAll(keys)
    }

    suspend fun cancelIncomplete(keys: List<DownloadKey>) = remove(keys, pendingStates + resumableStates)

    suspend fun delete(keys: List<DownloadKey>) = remove(keys, pendingStates + resumableStates + "ready")

    private suspend fun remove(keys: List<DownloadKey>, allowed: Set<String>) = command {
        val marked = store.transitionAll(keys, "deleting", allowed)
        for (key in marked) finishDeletion(key)
    }

    private suspend fun finishDeletion(key: DownloadKey) {
        workManager.cancelUniqueWork(key.workName).result.get()
        withChapterLock(key) { store.delete(key, offlineRoot) }
    }

    suspend fun recover(account: Long) = withContext(Dispatchers.IO) {
        val legacyBooks = mutableMapOf<String, Boolean>()
        val states = listOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED)
        for (batch in store.recoveryKeys().chunked(64)) {
            coroutineContext.ensureActive()
            val names = batch.map { it.first.workName }
            val query = WorkQuery.Builder.fromUniqueWorkNames(names).addStates(states).build()
            val active = workManager.getWorkInfos(query).get()
            val tagged = active.flatMap { it.tags }.toSet()
            val hasUntagged = active.any { info -> info.tags.none { it in names } }
            val operations = mutableListOf<Operation>()
            for ((key, state) in batch) {
                coroutineContext.ensureActive()
                if (state == "paused" && !hasUntagged && key.workName !in tagged) continue
                if (state in pendingStates && key.account != account) continue
                // Only serialize the individual decision with user commands. KEEP
                // protects existing workers from versions without the chapter tag.
                downloadCommands.withLock {
                    if (store.currentState(key) != state) return@withLock
                    when (state) {
                        "deleting" -> try {
                            finishDeletion(key)
                        } catch (canceled: CancellationException) {
                            throw canceled
                        } catch (_: Exception) {
                            android.util.Log.w("JasmineDownload", "Incomplete deletion will be retried")
                        }
                        "paused" -> operations.add(workManager.cancelUniqueWork(key.workName))
                        else -> {
                            val original = store.origin(key)
                            if (original == origin) {
                                if (key.workName !in tagged) operations.add(enqueueChapter(workManager, key, routes))
                            } else {
                                val legacy = original == null && (
                                    legacyBooks.getOrPut(key.legacyWorkName) {
                                        workManager.getWorkInfosForUniqueWork(key.legacyWorkName).get().any { !it.state.isFinished }
                                    } || key.workName in tagged || hasUntagged &&
                                        workManager.getWorkInfosForUniqueWork(key.workName).get().any { !it.state.isFinished }
                                )
                                if (!legacy) store.transition(key, "account", pendingStates)
                            }
                        }
                    }
                }
            }
            operations.forEach { it.result.get() }
        }
    }

    private suspend fun scheduleAll(keys: List<DownloadKey>) {
        var failure: Exception? = null
        val operations = mutableListOf<Operation>()
        for (key in keys) {
            try {
                schedule(key)?.let(operations::add)
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (error: Exception) {
                failure = failure ?: error
            }
        }
        for (operation in operations) {
            try {
                operation.result.get()
            } catch (error: Exception) {
                failure = failure ?: error
            }
        }
        failure?.let { throw it }
    }

    private suspend fun schedule(key: DownloadKey): Operation? {
        if (store.currentState(key) in resumableStates) {
            return withChapterLock(key) {
                val original = store.origin(key)
                check(original == null || original == origin) { "Download route changed" }
                store.bindOrigin(key, origin)
                if (store.transition(key, "queued", resumableStates)) {
                    enqueueChapter(workManager, key, routes, ExistingWorkPolicy.APPEND_OR_REPLACE)
                } else null
            }
        }
        if (!store.isPending(key)) return null
        check(store.origin(key) == origin) { "Download route changed" }
        return enqueueChapter(workManager, key, routes)
    }

}

private fun enqueueChapter(
    workManager: WorkManager,
    key: DownloadKey,
    routes: Data,
    policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
): Operation {
    val input = Data.Builder().putAll(routes)
        .putLong("account", key.account)
        .putLong("album", key.album)
        .putLong("chapter", key.chapter)
        .build()
    val work = OneTimeWorkRequestBuilder<ChapterDownloadWorker>()
        .setInputData(input)
        .addTag(key.workName)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    return workManager.enqueueUniqueWork(key.workName, policy, work)
}

// WorkManager persists the original class name across APK upgrades.
class BookDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val account = inputData.getLong("account", -1)
        val album = inputData.getLong("album", 0)
        if (account < 0 || album <= 0) return@withContext Result.failure()
        try {
            OfflineStore(applicationContext).use { store ->
                val manager = WorkManager.getInstance(applicationContext)
                for (key in store.pending(account, album)) {
                    currentCoroutineContext().ensureActive()
                    enqueueChapter(manager, key, inputData).result.get()
                }
            }
            Result.success()
        } catch (canceled: CancellationException) {
            throw canceled
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

internal object DownloadConcurrency {
    val options = listOf(2, 4, 6, 8)
    private const val key = "download_concurrency"
    private val settingsLock = Mutex()
    private data class Slots(val limit: Int = 0, val active: Int = 0)
    private val slots = MutableStateFlow(Slots())

    suspend fun load(preferences: PrivatePreferences): Int = settingsLock.withLock {
        if (slots.value.limit == 0) {
            val saved = preferences.load(key)?.toIntOrNull()?.takeIf { it in options } ?: 2
            slots.update { it.copy(limit = saved) }
        }
        slots.value.limit
    }

    suspend fun save(preferences: PrivatePreferences, limit: Int) = settingsLock.withLock {
        require(limit in options)
        preferences.save(key, limit.toString())
        slots.update { it.copy(limit = limit) }
    }

    suspend fun <T> withSlot(preferences: PrivatePreferences, action: suspend () -> T): T {
        load(preferences)
        while (true) {
            val available = slots.first { it.active < it.limit }
            if (slots.compareAndSet(available, available.copy(active = available.active + 1))) break
        }
        return try {
            action()
        } finally {
            slots.update { it.copy(active = it.active - 1) }
        }
    }
}

class ChapterDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val account = inputData.getLong("account", -1)
        val album = inputData.getLong("album", 0)
        val chapterId = inputData.getLong("chapter", 0)
        if (account < 0 || album <= 0 || chapterId <= 0) return@withContext Result.failure()
        val key = DownloadKey(account, album, chapterId)
        withChapterLock(key) {
            val preferences = PrivatePreferences(applicationContext)
            DownloadConcurrency.withSlot(preferences) {
                OfflineStore(applicationContext).use { store -> download(store, key, preferences) }
            }
        }
    }

    private suspend fun download(store: OfflineStore, key: DownloadKey, preferences: PrivatePreferences): Result {
        if (!store.isPending(key)) return Result.success()
        val fixtureApi = if (BuildConfig.DEBUG) inputData.getString("fixtureApi") else null
        val fixtureImages = if (BuildConfig.DEBUG) inputData.getString("fixtureImages") else null
        val origin = (fixtureApi ?: NetworkSettings.apiOrigin(inputData.getString("api"))).trimEnd('/')
        val root = applicationContext.filesDir.resolve("offline-images").resolve(key.account.toString())
        val cache = ReaderCache(applicationContext.cacheDir.resolve("reader"))
        var previousSettings: NetworkSettings? = null
        var previousSession: AccountSession? = null
        var gateway: ReaderGateway? = null
        suspend fun gatewayAtBoundary(): ReaderGateway? {
            currentCoroutineContext().ensureActive()
            if (!store.isPending(key)) return null
            val settings = NetworkSettings.decode(preferences.readStored(NetworkSettings.key))
            val activeOrigin = (fixtureApi ?: settings.origin(NetworkRoute.Api)).trimEnd('/')
            val session = SessionVault.load(preferences)?.takeIf { it.payload.optString("origin").trimEnd('/') == activeOrigin }
            if ((session?.uid ?: 0L) != key.account || store.origin(key) != origin || activeOrigin != origin) {
                store.transition(key, "account", pendingStates)
                return null
            }
            if (settings != previousSettings || session !== previousSession || gateway == null) {
                gateway = ReaderGateway(cache, fixtureApi ?: settings.api.ifEmpty { null },
                    fixtureImages ?: settings.images.ifEmpty { null }, settings.proxy.ifEmpty { null }, session)
                previousSettings = settings
                previousSession = session
            }
            return gateway
        }
        return try {
            store.bindOrigin(key, origin)
            val initial = gatewayAtBoundary() ?: return Result.success()
            if (!store.transition(key, "running", pendingStates)) return Result.success()
            val chapter = store.manifest(key) ?: initial.backgroundChapter(key.album, key.chapter)
                .also { store.saveManifest(key, it) }
            val existing = store.pages(key)
            for (index in 0 until chapter.pageCount) {
                val reader = gatewayAtBoundary() ?: return Result.success()
                val saved = existing[index]
                if (saved?.isUsable() == true) continue
                if (saved != null) store.discardBadPage(key, index)
                if (saved != null && saved.file.isFile && saved.file.canonicalFile.isWithin(root)) {
                    check(saved.file.delete())
                }
                var page = reader.downloadPage(chapter, index, root)
                // An interrupted write can leave a file without a page row.
                if (page.fromDisk && !page.isUsable()) {
                    check(page.file.canonicalFile.isWithin(root) && page.file.delete())
                    val current = gatewayAtBoundary() ?: return Result.success()
                    page = current.downloadPage(chapter, index, root)
                }
                currentCoroutineContext().ensureActive()
                store.savePage(key, index, page)
            }
            if (gatewayAtBoundary() != null) store.transition(key, "ready", pendingStates)
            Result.success()
        } catch (canceled: CancellationException) {
            throw canceled
        } catch (_: SessionVault.ReadFailure) {
            Result.retry()
        } catch (_: Exception) {
            store.transition(key, "failed", pendingStates)
            Result.success()
        }
    }
}
