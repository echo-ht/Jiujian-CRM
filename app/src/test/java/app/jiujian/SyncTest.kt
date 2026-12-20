package app.jiujian

import java.time.Instant
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class SyncTest {
    private val cloud = Cloud(url = "https://example.org/私人/", user = "alice", secret = "test-only", password = "独立加密口令-12345")
    private val server = MockWebServer().apply { start() }
    // Keep production validation and request building intact, route the test traffic to localhost only.
    private val transport = OkHttpClient.Builder().addInterceptor {
        val req = it.request()
        it.proceed(req.newBuilder().url(server.url(req.url.encodedPath)).build())
    }.build()
    private val engine = SyncEngine(transport)
    @get:org.junit.Rule val temp = org.junit.rules.TemporaryFolder()
    private val local = Book().save(Person(name = "Alice"))
    private val other = Book().save(Person(name = "Bob"))
    private fun remote(book: Book) = MockResponse().setHeader("ETag", "\"v2\"")
        .setBody(Buffer().write(CloudFile.encrypt(book, cloud.password)))

    @After fun close() = server.shutdown()

    @Test fun cloudInspectionOnlyReadsAndReportsMissingFiles() {
        val ref = MediaStore(temp.newFolder()).add(byteArrayOf(1),"示例.jpg",true)
        val b = Book().save(Person(name = "顾",avatar = ref))
        val data = DeviceData(b,cloud,1)
        server.enqueue(remote(b))
        assertTrue(engine.inspect(data,false).contains("尚未检查"))
        server.enqueue(remote(b))
        server.enqueue(MockResponse().setResponseCode(404))
        assertTrue(engine.inspect(data,true).contains(ref.name))
        server.enqueue(MockResponse().setResponseCode(404))
        assertThrows(SyncError::class.java) { engine.inspect(data,false) }
        assertEquals(4,server.requestCount)
        repeat(4) { assertEquals("GET",server.takeRequest().method) }
    }

    @Test fun encryptedCreateAndRestore() {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(201))
        assertEquals(local, engine.sync(local, cloud))
        val get = server.takeRequest()
        assertEquals("GET", get.method)
        assertEquals("/%E7%A7%81%E4%BA%BA/jiujian-v1.enc", get.path)
        assertTrue(get.getHeader("Authorization")!!.startsWith("Basic "))
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("*", put.getHeader("If-None-Match"))
        val bytes = put.body.readByteArray()
        assertFalse(bytes.decodeToString().contains("Alice"))
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
        assertEquals(local, engine.sync(Book(), cloud))
        assertEquals(3, server.requestCount)
    }

    @Test fun staleWriteFetchesLatestAndMergesAgain() {
        val third = Book().save(Person(name = "Chloe"))
        server.enqueue(remote(other))
        server.enqueue(MockResponse().setResponseCode(412))
        server.enqueue(remote(other.merge(third)).setHeader("ETag", "\"v3\""))
        server.enqueue(MockResponse().setResponseCode(204))
        val merged = engine.sync(local, cloud)
        assertEquals(3, merged.profiles().size)
        server.takeRequest()
        assertEquals("\"v2\"", server.takeRequest().getHeader("If-Match"))
        server.takeRequest()
        val put = server.takeRequest()
        assertEquals("\"v3\"", put.getHeader("If-Match"))
        assertEquals(merged, CloudFile.decrypt(put.body.readByteArray(), cloud.password))
    }

    @Test fun transientWeakTagRereadsAndIncludesConcurrentEdits() {
        val third = Book().save(Person(name = "Chloe"))
        server.enqueue(remote(other).setHeader("ETag","W/\"old\""))
        server.enqueue(remote(other.merge(third)))
        server.enqueue(MockResponse().setResponseCode(204))
        val merged = engine.sync(local,cloud)
        assertEquals(3,merged.profiles().size)
        assertEquals("GET",server.takeRequest().method)
        assertEquals("GET",server.takeRequest().method)
        val put = server.takeRequest()
        assertEquals("\"v2\"",put.getHeader("If-Match"))
        assertEquals(merged,CloudFile.decrypt(put.body.readByteArray(),cloud.password))
    }

    @Test fun wrongPasswordDamagedFileAndWeakTagNeverWrite() {
        server.enqueue(remote(other))
        assertThrows(SyncError::class.java) { engine.sync(local, cloud.copy(password = "wrong-password")) }
        server.enqueue(MockResponse().setBody("broken"))
        assertThrows(SyncError::class.java) { engine.sync(local, cloud) }
        repeat(2) { server.enqueue(remote(other).setHeader("ETag", "W/\"weak\"")) }
        assertThrows(SyncError::class.java) { engine.sync(local, cloud) }
        assertEquals(4, server.requestCount)
    }

    @Test fun refusesPlainHttpAndRedirects() {
        assertThrows(SyncError::class.java) { cloud.copy(url = "http://example.org").target() }
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "https://example.org/other"))
        assertThrows(SyncError::class.java) { engine.sync(local, cloud) }
        assertEquals(1, server.requestCount)
    }

    @Test fun sigV4MatchesIndependentReference() {
        val cfg = cloud.copy(s3 = true, url = "https://s3.us-east-1.amazonaws.com", bucket = "example-bucket")
        val req = Request.Builder().url(cfg.target()).build()
        val signed = signS3(req, byteArrayOf(), cfg, Instant.parse("2025-01-02T03:04:05Z"))
        assertEquals("/example-bucket/jiujian-v1.enc", signed.url.encodedPath)
        assertEquals("7d77254051e6db4e404ddd62d9b3d42de9e1845e5a895eff2ffbd5f2999f64c4", signed.header("Authorization")!!.substringAfter("Signature="))
    }

    @Test fun mediaUploadedBeforeManifestAndRestoredOnAnotherDevice() {
        val source = MediaStore(temp.newFolder())
        val data = "test photo".toByteArray()
        val ref = source.add(data,"秘密.jpg",true)
        val book = Book().save(Person(name = "Alice",avatar = ref))
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setResponseCode(201))
        assertEquals(book,SyncEngine(transport,source).sync(book,cloud))
        server.takeRequest()
        val upload = server.takeRequest()
        assertTrue(upload.path!!.endsWith("/" + ref.objectName))
        assertEquals("*",upload.getHeader("If-None-Match"))
        val bytes = upload.body.readByteArray()
        assertArrayEquals(source.ciphertext(ref),bytes)
        assertEquals(book,CloudFile.decrypt(server.takeRequest().body.readByteArray(),cloud.password))
        val cfg = cloud.copy(s3 = true,url = "https://s3.us-east-1.amazonaws.com",bucket = "example-bucket")
        val dest = MediaStore(temp.newFolder())
        val second = SyncEngine(transport,dest)
        server.enqueue(remote(book))
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
        assertEquals(book,second.sync(Book(),cfg))
        assertArrayEquals(data,dest.read(ref))
        server.takeRequest()
        val get = server.takeRequest()
        assertEquals("/example-bucket/" + ref.objectName,get.path)
        assertTrue(get.getHeader("Authorization")!!.startsWith("AWS4-HMAC-SHA256"))
        server.enqueue(remote(book))
        assertEquals(book,second.sync(book,cfg))
        assertEquals(6,server.requestCount)
    }

    @Test fun missingOrDamagedObjectStopsManifestWrite() {
        val disk = MediaStore(temp.newFolder())
        val ref = disk.add("photo".toByteArray(),"face.jpg",true)
        val book = Book().save(Person(name = "Alice",avatar = ref))
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(412))
        server.enqueue(MockResponse().setBody("corrupt"))
        assertThrows(SyncError::class.java) { SyncEngine(transport,disk).sync(book,cloud) }
        assertTrue(disk.exists(ref))
        server.enqueue(remote(book))
        server.enqueue(MockResponse().setResponseCode(404))
        val empty = MediaStore(temp.newFolder())
        assertThrows(SyncError::class.java) { SyncEngine(transport,empty).sync(other,cloud) }
        assertEquals(5,server.requestCount)
    }

    @Test fun vanishedCloudDuringReviewCannotRecreateFromLocal() {
        server.enqueue(MockResponse().setResponseCode(404))
        assertThrows(SyncError::class.java) { engine.sync(local,cloud,requireExisting = true) }
        assertEquals(1,server.requestCount)
        assertEquals("GET",server.takeRequest().method)
    }

    @Test fun reviewPausesUploadAndRechecksAfterConditionalConflict() {
        val p = local.people.values.single()
        val here = local.save(p.copy(notes = "本地"))
        val there = local.save(p.copy(notes = "云端"))
        server.enqueue(remote(there))
        val diff = assertThrows(ReviewRequired::class.java) {
            engine.sync(here,cloud) { here.reconcile(it,local.tokens()) }
        }.conflicts.single()
        assertEquals(1,server.requestCount)
        server.enqueue(remote(there))
        server.enqueue(MockResponse().setResponseCode(412))
        server.enqueue(remote(there.save(there.people.values.single().copy(notes = "第三版"))))
        val newDiff = assertThrows(ReviewRequired::class.java) {
            engine.sync(here,cloud) { here.reconcile(it,local.tokens(),mapOf(diff.key to Decision(diff,true))) }
        }.conflicts.single()
        assertTrue(newDiff.remote.contains("第三版"))
        assertEquals(4,server.requestCount)
    }

    @Test fun conflictThenMissingManifestNeverRecreatesRemote() {
        for (cfg in listOf(cloud,cloud.copy(s3 = true,url = "https://example.org",bucket = "example-bucket"))) {
            server.enqueue(remote(other))
            server.enqueue(MockResponse().setResponseCode(412))
            server.enqueue(MockResponse().setResponseCode(404))
            assertThrows(SyncError::class.java) { engine.sync(local,cfg) }
        }
        assertEquals(6,server.requestCount)
    }

    @Test fun missingReleaseIsDifferentFromNetworkOrPermissionErrors() {
        server.enqueue(MockResponse().setResponseCode(404))
        assertNull(latestRelease(transport))
        server.enqueue(MockResponse().setResponseCode(403))
        assertThrows(IllegalArgumentException::class.java) { latestRelease(transport) }
    }

    @Test fun releaseCheckUsesFixedPathAndDoesNotFollowRedirects() {
        val json = """{"tag_name":"v1.0.0","draft":false,"prerelease":false,"assets":[{"name":"jiujian.apk","size":123,"state":"uploaded"}]}"""
        server.enqueue(MockResponse().setBody(json))
        assertEquals("v1.0.0",latestRelease(transport))
        val request = server.takeRequest()
        assertEquals("/repos/echo-ht/jiujian-android/releases/latest",request.path)
        assertNull(request.getHeader("Authorization"))
        assertEquals(0L,request.bodySize)
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location",server.url("/elsewhere")))
        assertThrows(IllegalArgumentException::class.java) { latestRelease(transport) }
        server.enqueue(MockResponse().setBody(json.replace("uploaded","new")))
        assertThrows(IllegalArgumentException::class.java) { latestRelease(transport) }
        assertEquals(3,server.requestCount)
    }
}
