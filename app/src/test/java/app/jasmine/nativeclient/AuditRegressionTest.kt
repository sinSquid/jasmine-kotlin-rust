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
    fun rejectedSessionFallsBackToAnonymousDetails() {
        val calls = mutableListOf<Boolean>()
        val request = JSONObject().put("method", "album").put("id", 42)
        var rejection: Long? = null
        val result = runBlocking {
            readPublicAlbum(true, { rejection = it.code }) { authenticated ->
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
