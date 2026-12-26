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
    fun readingOptionsKeepPreviousValuesAndRoundTripNegativeMargins() {
        val defaults = DisplaySettings.decode(null)
        assertEquals(8, defaults.preloadCount)
        assertEquals(4, defaults.preloadConcurrency)
        assertTrue(defaults.disablePinch && defaults.doubleTap)
        assertEquals(4, DisplaySettings.decode("""{"preloadCount":4}""").preloadCount)
        val crop = defaults.copy(marginPercent = -3, marginDp = -6, preloadConcurrency = 6, doubleTap = false)
        assertEquals(crop, DisplaySettings.decode(crop.encode()))
        assertEquals(crop, DisplaySettings.decode(crop.copy(marginPercent = -5, marginDp = -20).encode()))
        assertEquals(60, crop.copy(fixedMargin = true, marginDp = 20).horizontalMargin(400, 3f))
        assertEquals(-12, crop.horizontalMargin(400, 3f))
        assertEquals(-18, crop.copy(fixedMargin = true).horizontalMargin(400, 3f))
        assertEquals(20, crop.copy(marginPercent = 5).horizontalMargin(400, 3f))
        assertFalse(DisplaySettings.decode(crop.copy(disablePinch = false).encode()).disablePinch)
        assertEquals(0, DisplaySettings.decode(crop.copy(preloadCount = 0).encode()).preloadCount)
    }

    @Test
    fun rememberedCredentialsRequireMatchingAccountAndRoute() {
        val account = AccountSession.decode("""{"uid":7,"username":"sample","cookies":"fixture"}""")!!
        assertFalse(ApiFailure("authentication", null).confirmsExpiry(account))
        assertFalse(ApiFailure("http", 403).confirmsExpiry(account))
        assertFalse(ApiFailure("http", 429).confirmsExpiry(account))
        assertTrue(ApiFailure("http", 401).confirmsExpiry(account))
        assertTrue(ApiFailure("service", 401).confirmsExpiry(account))
        val saved = RememberedLogin(7, "https://example.test", "sample", "fixture")
        val restored = RememberedLogin.decode(saved.encode())!!
        assertTrue(restored.matches("https://example.test/", account))
        assertFalse(restored.matches("https://other.test", account))
        assertFalse(RememberedLogin(8, saved.origin, "other", "fixture").matches(saved.origin, account))
        assertTrue(RememberedLogin.decode(JSONObject(saved.encode()).put("password", "").toString()) == null)
    }

    @Test
    fun readerPressureAndReservationAreBounded() = runBlocking {
        fun tier(low: Boolean, count: Int) = ReaderBudget.select(low, 256L * MiB, 180L * MiB,
            4000L * MiB, 15000L * MiB, count)
        assertEquals(ReaderBudget.Tight, tier(true, 16))
        assertEquals(ReaderBudget.High, tier(false, 8))
        assertEquals(ReaderBudget.Flagship, tier(false, 12))
        val store = ReaderBitmaps()
        store.resize(ReaderBudget.Normal)
        val first = PageKey(Any(), 0, 1024)
        val next = first.copy(index = 1)
        assertTrue(store.reserve(first, 28L * MiB, true, false))
        assertFalse(store.reserve(next, 24L * MiB, true, false))
        store.finish(first, null)
        assertTrue(store.reserve(next, 24L * MiB, true, true))
        assertFalse(store.reserve(first, 1L * MiB, true, false))
        store.finish(next, null)
        store.resize(ReaderBudget.Tight)
        assertFalse(store.reserve(first, 1L * MiB, true, false))
    }

    @Test
    fun loginDiagnosticsOnlyExposeExpirationMetadata() {
        val record = JSONObject().put("raw_cookie", "AVS=private")
        val jar = JSONObject().put("site\n/\nAVS", record)
            .put("site\n/favorite\nAVS", JSONObject().put("expires", "SessionEnd"))
        val session = JSONObject().put("cookie_jar", jar).put("username", "private")
        record.put("expires", JSONObject().put("AtUtc", "2026-01-01T00:00:00Z"))
        assertEquals("expiry=2026-01-01T00:00:00Z remaining_s=60", loginExpirySummary(session, 1767225540000L))
        assertEquals("expiry=2026-01-01T00:00:00Z remaining_s=0", loginExpirySummary(session, 1767225601000L))
        record.put("expires", "SessionEnd")
        assertEquals("expiry=session", loginExpirySummary(session))
        jar.remove("site\n/\nAVS")
        assertEquals("expiry=missing", loginExpirySummary(session))
        assertEquals("expiry=legacy_unknown", loginExpirySummary(JSONObject()))
    }

    @Test
    fun backgroundChaptersLeaveRoomForAnInteractiveRequest() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val count = java.util.concurrent.atomic.AtomicInteger()
        val first = List(2) { launch {
            ReadQueue.backgroundChapter {
                kotlinx.coroutines.withContext(ReadQueue.dispatcher(0)) {
                    if (count.incrementAndGet() == 2) started.complete(Unit)
                    runBlocking { release.await() }
                }
            }
        } }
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
            first.forEach { it.join() }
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
        val second = CompletableDeferred<Unit>()
        val active = launch(start = CoroutineStart.UNDISPATCHED) {
            ReadQueue.backgroundChapter { release.await() }
        }
        val other = launch(start = CoroutineStart.UNDISPATCHED) {
            ReadQueue.backgroundChapter { second.await() }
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
            second.complete(Unit)
            other.join()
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
