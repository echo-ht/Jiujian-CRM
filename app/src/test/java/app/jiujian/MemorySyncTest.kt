package app.jiujian

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class MemorySyncTest {
    private val g = StrategyGoal("门店试点","收到首款",20500,20530,limits = "绝密底价")
    private val config = Cloud(url = "https://example.org/",user = "a",secret = "a",password = "only-for-test")
    private val left = DeviceData(config = config,synced = 1,strategy = StrategyDesk(listOf(g),digest = false))
    private fun preview(a: DeviceData,b: DeviceData?) =
        MemoryPreview(a,b?.strategy?.shared(),null,a.memoryBase)

    @Test fun encryptedFileIsSeparateAndLimitsNeverLeaveDevice() {
        val bytes = left.strategy.shared().encrypt(config.password)
        assertFalse(bytes.decodeToString().contains(g.title))
        assertEquals("",readMemory(bytes,config.password).goals.getValue(g.id).limits)
        assertThrows(Exception::class.java) { CloudFile.decrypt(bytes,config.password) }
        assertThrows(Exception::class.java) { readMemory(bytes,config.password+"x") }
        val invalid = left.strategy.shared().copy(goals = mapOf(g.id to g.copy(limits = "",stage = 4)))
        assertThrows(IllegalArgumentException::class.java) { invalid.check() }
    }

    @Test fun sameRevisionConflictPreservesLocalLimitsRefusalsAndIndependentEdits() {
        val synced = preview(left,null).resolve(emptyMap())
        val edited = g.result(Outcome.CHANGE,20501,"甲")
        val b = g.result(Outcome.CHANGE,20501,"乙").copy(refused = setOf("friend"),limits = "另一台")
        val a = synced.copy(strategy = synced.strategy.put(edited,1))
        val other = synced.copy(strategy = StrategyDesk(listOf(b),stopped = setOf("other")))
        val review = preview(a,other)
        assertEquals(MemoryChange.CONFLICT,review.rows.single().change)
        assertThrows(NoSuchElementException::class.java) { review.resolve(emptyMap()) }
        val chosen = review.resolve(mapOf(g.id to false)).strategy
        assertEquals(b.copy(limits = g.limits),chosen.goals.single())
        assertFalse(chosen.digest)
        assertEquals(setOf("other"),chosen.stopped)
        assertEquals(setOf("friend"),review.resolve(mapOf(g.id to true)).strategy.goals.single().refused)
        assertEquals(MemoryChange.DOWN,preview(synced,other).rows.single().change)
        assertEquals(MemoryChange.UP,preview(a,synced).rows.single().change)
    }

    @Test fun deletionWinsAgainstOfflineEditInEitherDirection() {
        val gone = left.copy(strategy = left.strategy.remove(g))
        val edited = left.copy(strategy = left.strategy.put(g.result(Outcome.PASS,20501,"已推进"),1))
        for (review in listOf(preview(gone,edited),preview(edited,gone))) {
            val result = review.resolve(emptyMap())
            assertTrue(result.strategy.goals.isEmpty())
            assertEquals(setOf(g.id),result.strategy.removed)
            assertTrue(preview(edited,result).resolve(emptyMap()).strategy.goals.isEmpty())
        }
    }

    @Test fun previewIsReadOnlyAndConcurrentChangeRequiresNewReview() {
        val server = MockWebServer()
        server.start()
        try {
            val engine = SyncEngine(OkHttpClient.Builder().addInterceptor {
                it.proceed(it.request().newBuilder().url(server.url(it.request().url.encodedPath)).build())
            }.build())
            server.enqueue(MockResponse().setHeader("ETag","\"s1\"")
                .setBody(Buffer().write(StrategyDesk().shared().encrypt(config.password))))
            val review = engine.previewMemory(left)
            assertEquals(1,server.requestCount)
            assertEquals("/"+MEMORY_FILE,server.takeRequest().path)
            server.enqueue(MockResponse().setResponseCode(412))
            assertThrows(SyncError::class.java) { engine.publishMemory(review,emptyMap()) }
            assertEquals("\"s1\"",server.takeRequest().getHeader("If-Match"))
            server.enqueue(MockResponse().setResponseCode(404))
            assertThrows(SyncError::class.java) { engine.previewMemory(preview(left,null).resolve(emptyMap())) }
            assertEquals(3,server.requestCount)
        } finally { server.shutdown() }
    }

    @Test fun explicitPermissionOnlyClearsObservedStops() {
        val old = left.copy(strategy = StrategyDesk(stopped = setOf("p")))
        val released = old.copy(strategy = old.strategy.resume("p"))
        assertTrue(preview(old,released).resolve(emptyMap()).strategy.stopped.isEmpty())
        assertTrue(preview(released,old).resolve(emptyMap()).strategy.stopped.isEmpty())
        val later = old.copy(strategy = old.strategy.stop("p"))
        val result = preview(later,released).resolve(emptyMap())
        assertEquals(setOf("p"),result.strategy.stopped)
        assertEquals(1,result.strategy.activeStops().size)
    }
    @Test fun cloudOnlyPreviewDoesNotApplyAnOutdatedDeletion() {
        val server = MockWebServer()
        server.start()
        try {
            val engine = SyncEngine(OkHttpClient.Builder().addInterceptor {
                it.proceed(it.request().newBuilder().url(server.url(it.request().url.encodedPath)).build())
            }.build())
            val erased = left.strategy.remove(g).shared()
            val preview = MemoryPreview(left,erased,"\"v1\"",null)
            server.enqueue(MockResponse().setHeader("ETag","\"v2\"")
                .setBody(Buffer().write(left.strategy.shared().encrypt(config.password))))
            assertThrows(SyncError::class.java) { engine.publishMemory(preview,emptyMap()) }
            assertEquals("GET",server.takeRequest().method)
            assertEquals(g,left.strategy.goals.single())
        } finally { server.shutdown() }
    }
}
