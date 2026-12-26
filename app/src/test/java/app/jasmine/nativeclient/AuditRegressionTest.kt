package app.jasmine.nativeclient

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditRegressionTest {
    @Test
    fun backgroundChaptersLeaveRoomForAnInteractiveRequest() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = launch {
            ReadQueue.backgroundChapter {
                kotlinx.coroutines.withContext(ReadQueue.dispatcher(0)) {
                    started.complete(Unit)
                    runBlocking { release.await() }
                }
            }
        }
        try {
            withTimeout(2000) { started.await() }
            val second = launch(start = CoroutineStart.UNDISPATCHED) {
                ReadQueue.backgroundChapter { assertTrue(release.isCompleted) }
            }
            withTimeout(2000) {
                kotlinx.coroutines.withContext(ReadQueue.dispatcher(0)) { assertFalse(second.isCompleted) }
            }
        } finally {
            release.complete(Unit)
            first.join()
        }
    }

    @Test
    fun verifiedSessionRetriesPersonalDetailsOnce() = runBlocking {
        val calls = mutableListOf<Boolean>()
        val response = readPublicAlbum(true, { true }) { authenticated ->
            calls.add(authenticated)
            if (calls.size == 1) throw ApiFailure("http", 401)
            JSONObject().put("favorite", true)
        }
        assertEquals(listOf(true, true), calls)
        assertTrue(response.getBoolean("favorite"))
        calls.clear()
        readPublicAlbum(true, { true }) { authenticated ->
            calls.add(authenticated)
            if (authenticated) throw ApiFailure("http", 401)
            JSONObject()
        }
        assertEquals(listOf(true, true, false), calls)
    }

    @Test
    fun adjacentChaptersPassQueuedDownloadsAndSkipCancelledWaiters() = runBlocking {
        val order = mutableListOf<ReadQueue.Priority>()
        val release = CompletableDeferred<Unit>()
        val active = launch(start = CoroutineStart.UNDISPATCHED) {
            ReadQueue.backgroundChapter { release.await() }
        }
        fun enqueue(priority: ReadQueue.Priority) = launch(start = CoroutineStart.UNDISPATCHED) {
            ReadQueue.backgroundChapter(priority) { order.add(priority) }
        }
        val queued = ReadQueue.Priority.entries.reversed().map { enqueue(it) }
        enqueue(ReadQueue.Priority.Adjacent).cancelAndJoin()
        release.complete(Unit)
        withTimeout(2000) {
            active.join()
            queued.forEach { it.join() }
        }
        assertEquals(ReadQueue.Priority.entries.toList(), order)
    }

    @Test
    fun weeklyOptionsRejectBrokenPayloads() {
        assertThrows(IllegalArgumentException::class.java) { weeklyOptions(JSONObject()) }
        val valid = JSONObject("""{"categories":[{"id":"1","time":"Week"}],"type":[{"id":"a","title":"Topic"}]}""")
        assertEquals(listOf("1" to "Week"), weeklyOptions(valid).first)
        valid.getJSONArray("type").getJSONObject(0).put("id", "")
        assertThrows(IllegalArgumentException::class.java) { weeklyOptions(valid) }
    }

    @Test
    fun rejectedSessionFallsBackToAnonymousDetails() {
        val calls = mutableListOf<Boolean>()
        val request = JSONObject().put("method", "album").put("id", 42)
        var rejection: Long? = null
        val result = runBlocking {
            readPublicAlbum(true, { rejection = it.code; false }) { authenticated ->
                val payload = requestPayload(request, if (authenticated) JSONObject().put("uid", 7) else null)
                calls.add(JSONObject(payload).has("session"))
                if (authenticated) throw ApiFailure("http", 401)
                JSONObject().put("id", 42).put("favorite", false).put("liked", false)
            }
        }
        assertEquals(listOf(true, false), calls)
        assertEquals(401L, rejection)
        assertEquals(42L, result.getLong("id"))
        assertFalse(result.has("favorite"))
        assertFalse(result.has("liked"))
    }

    @Test
    fun expiredSessionStartsAnonymousAndNonAuthFailuresStayFailures() {
        val result = runBlocking {
            readPublicAlbum(false, { error("Unexpected session rejection") }) {
                assertFalse(it)
                JSONObject().put("id", 42)
            }
        }
        assertTrue(result.optBoolean("anonymous"))
        val failure = assertThrows(ApiFailure::class.java) {
            runBlocking {
                readPublicAlbum(true, { error("Unexpected session rejection") }) {
                    assertTrue(it)
                    throw ApiFailure("http", 503)
                }
            }
        }
        assertEquals(503L, failure.code)
    }

    @Test
    fun repeatedPageCanLeadToNewWorksAndLoopIsBounded() {
        val sample = CatalogPage(listOf(CatalogItem(7L, "fixture", "", null)), 4, emptyList())
        assertTrue(hasNextCatalogPage(sample, received = 1, repeatPages = 0, favorites = false))
        assertTrue(hasNextCatalogPage(sample, received = 2, repeatPages = 1, favorites = false))
        val next = sample.copy(items = listOf(CatalogItem(8L, "next", "", null)))
        assertTrue(hasNextCatalogPage(next, received = 3, repeatPages = 0, favorites = false))
        assertFalse(hasNextCatalogPage(next, received = 4, repeatPages = 0, favorites = false))
        assertFalse(hasNextCatalogPage(sample.copy(items = emptyList()), 1, 0, false))
        assertFalse(hasNextCatalogPage(sample.copy(total = null), 4, 3, false))
    }

    @Test
    fun validEmptyCommentsAreDistinctFromMalformedResponses() {
        validateCommentList(JSONObject("""{"list":[],"total":0}"""))
        assertThrows(JSONException::class.java) { validateCommentList(JSONObject("""{"total":0}""")) }
        assertThrows(JSONException::class.java) { validateCommentList(JSONObject("""{"list":[{"CID":"2"}]}""")) }
        assertThrows(JSONException::class.java) { validateCommentList(JSONObject("""{"list":[1]}""")) }
        validateCommentList(JSONObject("""{"list":[{"CID":"2","content":"fixture","replys":[]}]}"""))
    }

    @Test
    fun wholeBookReadRequiresEveryChapterInTheDirectory() {
        val read = setOf(11L, 12L)
        assertFalse(isAlbumRead(null, read))
        assertFalse(isAlbumRead(emptyList(), read))
        assertFalse(isAlbumRead(listOf(11L, 12L, 13L), read))
        assertTrue(isAlbumRead(listOf(11L, 12L), read))
    }

    @Test
    fun pngCheckRejectsTruncatedAndCorruptedOfflinePage() {
        val valid = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNgYGAAAAAEAAH2FzhVAAAAAElFTkSuQmCC",
        )
        val directory = java.nio.file.Files.createTempDirectory("jasmine-offline-page").toFile()
        try {
            val file = directory.resolve("page.png")
            file.writeBytes(valid)
            assertTrue(file.hasCompletePng())
            file.writeBytes(valid.copyOf(valid.size - 6))
            assertFalse(file.hasCompletePng())
            valid[45] = (valid[45].toInt() xor 1).toByte()
            file.writeBytes(valid)
            assertFalse(file.hasCompletePng())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun differentChaptersCanRunWhileSameChapterWaits() = runBlocking {
        val key = DownloadKey(1, 2, 3)
        val sameOldBucket = key.copy(chapter = key.chapter + 32)
        val release = CompletableDeferred<Unit>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            withChapterLock(key) { release.await() }
        }
        var secondEntered = false
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            withChapterLock(key) { secondEntered = true }
        }
        try {
            assertFalse(secondEntered)
            withTimeout(1000) { withChapterLock(sameOldBucket) { assertFalse(secondEntered) } }
        } finally {
            release.complete(Unit)
            first.join()
            second.join()
        }
        assertTrue(secondEntered)
    }

    @Test
    fun endOfChapterRequiresDwellAndLeavingCancelsTheMark() = runBlocking {
        var marked = 0
        awaitReadingEnd(false) { marked++ }
        val fastSwipe = launch(start = CoroutineStart.UNDISPATCHED) {
            awaitReadingEnd(true) { marked++ }
        }
        fastSwipe.cancelAndJoin()
        assertEquals(0, marked)
        awaitReadingEnd(true) { marked++ }
        assertEquals(1, marked)
    }

}
