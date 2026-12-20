package app.jiujian

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AssistantTest {
    private val server = MockWebServer().apply { start() }
    private val config = AssistantConfig(true,"https://example.org/v1/chat/completions","demo","test-only")
    private val client = AssistantClient(OkHttpClient.Builder().addInterceptor {
        val request = it.request()
        it.proceed(request.newBuilder().url(server.url(request.url.encodedPath)).build())
    }.build())

    @After fun close() = server.shutdown()

    @Test fun fetchBeforeChoosingModelPreservesGatewayAndUsesNoBody() {
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"Zeta"},{"id":"abc/v2"},{"id":"Zeta"},
            {"id":null},{"id":1},{"id":"  "},{"id":"bad\nname"},null]}"""))
        val draft = config.copy(endpoint = "https://example.org:8443/gate%20way/v1/chat/completions/",model = "")
        assertEquals("https://example.org:8443/gate%20way/v1/models",draft.modelsUrl().toString())
        assertEquals(listOf("abc/v2","Zeta"),runBlocking { client.models(draft) })
        val req = server.takeRequest()
        assertEquals("GET",req.method)
        assertEquals("/gate%20way/v1/models",req.path)
        assertEquals(0L,req.bodySize)
        assertEquals("Bearer test-only",req.getHeader("Authorization"))
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"a"}]}"""))
        runBlocking { client.models(config.copy(token = "")) }
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun rejectUnsafeDiscoveryAndUnusableLists() {
        for (invalid in listOf(config.copy(enabled = false),config.copy(token = "bad\nkey"),
            config.copy(endpoint = "https://user@example.org/chat/completions"),
            config.copy(endpoint = "http://example.org/chat/completions"),
            config.copy(endpoint = config.endpoint + "?foo"),config.copy(endpoint = "https://example.org/custom"))) {
            assertThrows(IllegalArgumentException::class.java) { runBlocking { client.models(invalid) } }
        }
        assertEquals(0,server.requestCount)
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location",server.url("/unexpected")))
        server.enqueue(MockResponse().setResponseCode(403).setBody("private"))
        server.enqueue(MockResponse().setBody("""{"data":[]}"""))
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"${"x".repeat(161)}"}]}"""))
        server.enqueue(MockResponse().setBody("""{"error":"private"}"""))
        repeat(5) {
            val failure = assertThrows(AssistantError::class.java) { runBlocking { client.models(config) } }
            assertFalse(failure.message.orEmpty().contains("private"))
        }
        assertEquals(5,server.requestCount)
    }

    @Test fun cachedModelsFollowCredentialsAndOldRecordsStillLoad() {
        val old = Json.decodeFromString<AssistantConfig>("""{"enabled":true,"endpoint":"https://example.org/chat","model":"demo"}""")
        assertTrue(old.availableModels.isEmpty())
        assertTrue(old.valid())
        val saved = config.copy(availableModels = listOf("demo","alt"))
        assertEquals(saved,Json.decodeFromString<AssistantConfig>(Json.encodeToString(AssistantConfig.serializer(),saved)))
        assertEquals(saved,saved.withToken(" test-only ").withEndpoint(config.endpoint))
        assertTrue(saved.withEndpoint("https://example.org/v2/chat/completions").availableModels.isEmpty())
        assertEquals("",saved.withEndpoint("").token)
        assertTrue(saved.withToken("new").availableModels.isEmpty())
        assertEquals(saved.availableModels,saved.copy(model = "alt").availableModels)
    }

    private fun reply(text: String) = MockResponse().setBody(buildJsonObject {
        putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content",text) } } }
    }.toString())

    @Test fun acceptsOnlyExplicitText() {
        server.enqueue(reply("```json\n" + """{"summary":"散步","place":"公园","next":"带相机"}""" + "\n```"))
        val input = "周末去了公园散步，下次带相机"
        val result = runBlocking { client.ask(config,AssistantMode.EXTRACT,input) }
        assertEquals("公园",result.place)
        assertEquals("摘要  散步\n待跟进  带相机",result.asNote())
        val req = server.takeRequest()
        assertEquals("/v1/chat/completions",req.path)
        assertEquals("Bearer test-only",req.getHeader("Authorization"))
        val data = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals(setOf("messages","model","stream"),data.keys)
        val messages = data.getValue("messages").jsonArray
        assertEquals(2,messages.size)
        assertEquals(input,messages[1].jsonObject.getValue("content").jsonPrimitive.content)
        server.enqueue(reply("一起散步吗？"))
        assertEquals("一起散步吗？",runBlocking { client.ask(config.copy(token = ""),AssistantMode.SUGGEST,input) }.text)
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun coachOnlyReceivesReviewedTextAndRejectsInventedEvidence() {
        val input = "对方提到周四开会"
        val result = """{"quote":"周四开会","closeness":"依据不足","attitude":"时间不便",
          "strength":"可改期","constraint":"时间有限","exchange":"先发资料","question":"哪天方便",
          "action":"下周发消息","days":7,"casual":"最近好吗","direct":"改天聊？","fallback":"暂缓"}"""
        server.enqueue(reply(result))
        server.enqueue(reply(result.replace("周四开会","周五聚餐")))
        val response = runBlocking { client.ask(config,AssistantMode.COACH,input) }
        assertEquals(7,response.advice!!.days)
        val json = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val messages = json.getValue("messages").jsonArray
        assertEquals(2,messages.size)
        assertEquals(input,messages.last().jsonObject.getValue("content").jsonPrimitive.content)
        assertThrows(AssistantError::class.java) { runBlocking { client.ask(config,AssistantMode.COACH,input) } }
    }

    @Test fun rejectsDisabledInvalidAndOversizeRequests() {
        for (invalid in listOf(config.copy(enabled = false),config.copy(endpoint = "http://example.org/api"),
            config.copy(endpoint = "https://example.org/api?key=secret"),config.copy(token = "bad\nkey"))) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { client.ask(invalid,AssistantMode.SUGGEST,"hi") }
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { client.ask(config,AssistantMode.SUGGEST,"a".repeat(6001)) }
        }
        assertEquals(0,server.requestCount)
    }

    @Test fun noRedirectAndMalformedResponses() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location",server.url("/unexpected")))
        server.enqueue(reply("{}"))
        server.enqueue(reply("x".repeat(270000)))
        repeat(3) {
            assertThrows(AssistantError::class.java) { runBlocking { client.ask(config,AssistantMode.EXTRACT,"hi") } }
        }
        assertEquals(3,server.requestCount)
    }
}
