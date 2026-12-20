package app.jiujian

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AssistantProtocolTest {
    private val server = MockWebServer().apply { start() }
    private val client = AssistantClient(OkHttpClient.Builder().addInterceptor {
        val req = it.request()
        it.proceed(req.newBuilder().url(server.url(req.url.encodedPath)).build())
    }.build())
    private val chat = AssistantConfig(true,OPENAI_BASE,"demo","test-key",listOf("demo","alt"))
    private val responses = chat.withProtocol(AssistantProtocol.RESPONSES)
    @After fun close() = server.shutdown()

    @Test fun resolvesBaseFullUrlsProxiesAndLegacyPaths() {
        for (root in listOf("https://api.openai.com",OPENAI_BASE,"$OPENAI_BASE/","$OPENAI_BASE/chat/completions/",
            "$OPENAI_BASE/models")) {
            val config = chat.copy(endpoint = root)
            assertEquals("$OPENAI_BASE/chat/completions",config.destination())
            assertEquals("$OPENAI_BASE/models",config.modelsUrl().toString())
            assertEquals("$OPENAI_BASE/responses",config.withProtocol(AssistantProtocol.RESPONSES).destination())
        }
        val url = "https://example.org:8443/tenant%20id/api/v1"
        val api = chat.withEndpoint("$url/responses/")
        assertEquals(AssistantProtocol.RESPONSES,api.selectedProtocol())
        assertEquals("$url/responses",api.destination())
        assertEquals("$url/models",api.modelsUrl().toString())
        assertEquals("$url/chat/completions",api.withProtocol(AssistantProtocol.CHAT).destination())
        val old = Json.decodeFromString<AssistantConfig>("""{"enabled":true,"endpoint":"https://demo.example/private","model":"test"}""")
        assertEquals("https://demo.example/private",old.destination())
        assertNull(old.modelsUrl())
        assertEquals("https://demo.example/private/chat/completions",old.withProtocol(AssistantProtocol.CHAT).destination())
        val bare = chat.withEndpoint("https://demo.example/responses")
        assertEquals("https://demo.example/models",bare.modelsUrl().toString())
        assertEquals("https://demo.example/chat/completions",bare.withProtocol(AssistantProtocol.CHAT).destination())
    }

    @Test fun customChatModeKeepsTheTypedAddressUntilExplicitlyDisabled() {
        val fixed = responses.withProtocol(AssistantProtocol.EXACT)
        assertEquals("$OPENAI_BASE/chat/completions",fixed.destination())
        val typed = fixed.withEndpoint("").withEndpoint("https://gateway.org").withEndpoint("https://gateway.org/v1")
        assertEquals("https://gateway.org/v1",typed.destination())
        assertNull(typed.modelsUrl())
        assertEquals("https://gateway.org/v1/chat/completions",typed.withProtocol(AssistantProtocol.CHAT).destination())
    }

    @Test fun changedServiceNeverReusesCredentialsOrPrivateModelCache() {
        val prior = responses.copy(organization = "org-a",project = "proj-x")
        assertEquals(prior.token,prior.withEndpoint("$OPENAI_BASE/").token)
        assertEquals(prior.availableModels,prior.withProtocol(AssistantProtocol.CHAT).availableModels)
        for (url in listOf("https://other.example/v1","https://api.openai.com:8443/v1","https://api.openai.com/a/v1")) {
            val changed = prior.withEndpoint(url)
            assertEquals("",changed.token)
            assertEquals("",changed.organization)
            assertEquals("",changed.project)
            assertTrue(changed.availableModels.isEmpty())
        }
        for (url in listOf("http://server.test/v1","https://u@server.test/v1","https://server.test/v1?t=x",
            "https://server.test/v1#x","https://server.test/ bad","https://bad\\example.test/v1")) {
            assertFalse(chat.copy(endpoint = url).valid())
        }
        assertFalse(chat.copy(organization = "org\nBad").valid())
        assertFalse(chat.copy(project = "proj 1").valid())
        assertEquals(prior,codec.decodeFromString<AssistantConfig>(codec.encodeToString(AssistantConfig.serializer(),prior)))
    }

    @Test fun modelsAndConnectionCheckHonorProtocolModelAndScope() {
        val config = responses.copy(organization = "org-one",project = "proj-two")
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"demo"}]}"""))
        server.enqueue(MockResponse().setBody("""{"status":"completed","output":[{"type":"reasoning","summary":[]},{"type":"message","role":"assistant","content":[{"type":"output_text","text":"O"},{"type":"output_text","text":"K"}]}]}"""))
        runBlocking {
            assertEquals(listOf("demo"),client.models(config))
            client.test(config)
        }
        val models = server.takeRequest()
        val post = server.takeRequest()
        for (req in listOf(models,post)) {
            assertEquals("Bearer test-key",req.getHeader("Authorization"))
            assertEquals("org-one",req.getHeader("OpenAI-Organization"))
            assertEquals("proj-two",req.getHeader("OpenAI-Project"))
        }
        assertEquals("GET",models.method)
        assertEquals("/v1/models",models.path)
        assertEquals("/v1/responses",post.path)
        val payload = Json.parseToJsonElement(post.body.readUtf8()).jsonObject
        assertEquals(setOf("instructions","model","input","stream","store"),payload.keys)
        assertEquals("连接测试",payload.getValue("input").jsonPrimitive.content)
        assertEquals("demo",payload.getValue("model").jsonPrimitive.content)
        assertFalse(payload.getValue("store").jsonPrimitive.boolean)
    }

    @Test fun chatBaseAndResponsesBothParseTextAndStructuredOutputs() {
        server.enqueue(MockResponse().setBody("""{"choices":[{"finish_reason":"stop","message":{"content":[{"type":"text","text":"你好"}]}}]}"""))
        val result = runBlocking { client.ask(chat,AssistantMode.SUGGEST,"早上") }
        assertEquals("你好",result.text)
        val req = server.takeRequest()
        assertEquals("/v1/chat/completions",req.path)
        val data = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertFalse(data.getValue("store").jsonPrimitive.boolean)
        assertEquals("早上",data.getValue("messages").jsonArray.last().jsonObject.getValue("content").jsonPrimitive.content)
        server.enqueue(MockResponse().setBody("""{"output":[{"type":"message","role":"assistant","content":[{"type":"output_text","text":"{\"summary\":\"见面\",\"place\":\"书店\"}"}]}]}"""))
        val notes = runBlocking { client.ask(responses,AssistantMode.EXTRACT,"书店见面") }
        assertEquals("书店",notes.place)
        server.enqueue(MockResponse().setBody("""{"output_text":"{\"reply\":\"明天吧\",\"quote\":\"今天\",\"psychology\":\"匆忙\",\"other\":\"行程冲突\",\"risk\":\"仓促\",\"alternative\":\"明天方便吗\",\"reason\":\"留出时间\"}"}"""))
        val answer = runBlocking { client.practice(responses,PracticePlan().request(emptyList(),"今天可以吗")) }
        assertEquals("明天吧",(answer as Reaction).reply)
    }

    @Test fun onlyConfirmedExcerptReachesEachProtocolInOneRequest() {
        val window = List(80) { "第$it 行 " + "材料".repeat(55) }.joinToString("\n").contextWindow()
        assertTrue(window.valid && window.compressed)
        for (config in listOf(chat,responses)) {
            server.enqueue(MockResponse().setBody(if (config == chat)
                """{"choices":[{"message":{"content":"[暂停联系]"}}]}""" else """{"output_text":"[暂停联系]"}"""))
            val error = assertThrows(AssistantError::class.java) {
                runBlocking { client.ask(config,AssistantMode.SUGGEST,window.text) }
            }
            assertTrue(error.message.orEmpty().contains("建议先暂停"))
            val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            if (config == chat) {
                val messages = body.getValue("messages").jsonArray
                assertEquals(window.text,messages.last().jsonObject.getValue("content").jsonPrimitive.content)
                assertEquals(SUGGEST_PROMPT,messages.first().jsonObject.getValue("content").jsonPrimitive.content)
            } else {
                assertEquals(window.text,body.getValue("input").jsonPrimitive.content)
                assertEquals(SUGGEST_PROMPT,body.getValue("instructions").jsonPrimitive.content)
            }
        }
        assertEquals(2,server.requestCount)
    }

    @Test fun receivesSseWithoutLeakingReasoningOrDuplicatingTheFinalText() {
        val chatStream = listOf("""{"choices":[{"delta":{"role":"assistant","reasoning_content":"不要输出"}}]}""",
            """{"choices":[{"index":0,"delta":{"content":"你"}}]}""",
            """{"choices":[{"index":0,"delta":{"content":"好"},"finish_reason":"stop"}]}""",
            """{"choices":[],"usage":{}}""","[DONE]")
        val responseStream = listOf("""{"type":"response.output_text.delta","delta":"你好"}""",
            """{"type":"response.completed","response":{"status":"completed","output_text":"你好"}}""")
        for ((config,parts) in listOf(chat to chatStream,responses to responseStream)) {
            server.enqueue(MockResponse().setChunkedBody(parts.joinToString("\r\n\r\n") { "data: $it" },8))
            val result = runBlocking { client.ask(config.copy(stream = true),AssistantMode.SUGGEST,"试试") }
            assertEquals("你好",result.text)
            assertTrue(Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject.getValue("stream").jsonPrimitive.boolean)
        }
    }

    @Test fun doesNotAcceptTruncatedRefusedOrIncompleteOutputsAndNeverRepeatsARequest() {
        val inputs = listOf(
            chat to """{"choices":[{"finish_reason":"length","message":{"content":"private"}}]}""",
            chat to """{"choices":[{"message":{"refusal":"private","content":"ignored"}}]}""",
            responses to """{"status":"incomplete","output_text":"private"}""",
            responses to """{"output":[{"type":"message","content":[{"type":"refusal","refusal":"private"}]}]}""",
            responses to """data: {"type":"response.output_text.delta","delta":"private"}""",
            chat to """data: {"choices":[{"delta":{"content":"private"}}]}""")
        for ((config,input) in inputs) {
            server.enqueue(MockResponse().setBody(input))
            val failure = assertThrows(AssistantError::class.java) {
                runBlocking { client.ask(config,AssistantMode.SUGGEST,"演练") }
            }
            assertFalse(failure.message.orEmpty().contains("private"))
        }
        assertEquals(inputs.size,server.requestCount)
    }
}
