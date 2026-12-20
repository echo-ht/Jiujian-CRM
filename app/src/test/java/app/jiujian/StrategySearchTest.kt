package app.jiujian

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class StrategySearchTest {
    private val day = 20500L
    private val goal = StrategyGoal("门店试点","签约",day,day+10,limits = "私密底线")
    private val p = Person(name = "顾言",notes = "私密备注")
    private val config = AssistantConfig(true,OPENAI_BASE,"demo",protocol = AssistantProtocol.RESPONSES)
    private fun withService(run: (AssistantClient,MockWebServer) -> Unit) {
        val server = MockWebServer()
        server.start()
        try {
            val client = AssistantClient(OkHttpClient.Builder().addInterceptor {
                it.proceed(it.request().newBuilder().url(server.url(it.request().url.encodedPath)).build())
            }.build())
            run(client,server)
        } finally { server.shutdown() }
    }

    @Test fun labeledParaphrasesRetrieveTheRightSourceInTopFive() {
        val examples = listOf("牵线门店试点" to "给几个商场做连锁培训","想找招聘岗位" to "可以内推",
            "项目融资" to "联系创投基金","找物流" to "仓储和运输","回款周期" to "约定账期","线下展会" to "参加博览会")
        val people = examples.map { Person(name = uid(),offers = listOf(it.second)) }
        val book = people.fold(Book()) { b,item -> b.save(item) }
        val index = StrategyIndex(book,StrategyDesk(),day)
        for ((i,pair) in examples.withIndex()) {
            val g = goal.copy(title = pair.first)
            assertFalse(index.matches(g).any { it.person.id == people[i].id })
            val hits = rankEvidence(g.title,index.evidence(g,true),true).take(5)
            assertEquals(people[i].id,hits.first().evidence.owner)
            assertEquals(pair.second,hits.first().evidence.text)
            assertEquals(1,hits.size)
        }
    }

    @Test fun oldOriginalCanBeFoundButForbiddenDeletedPrivateAndGroupRowsCannot() {
        val old = Encounter(personId = p.id,day = day-40,kind = "通话",note = "商场培训")
        val other = Person(name = "乙")
        var book = Book().save(p).save(other).record(old)
        repeat(10) { book = book.record(old.copy(id = uid(),day = day-it,note = "闲聊")) }
        book = book.record(old.copy(id = uid(),others = listOf(other.id))).record(old.copy(id = uid(),day = day+1))
            .record(old.copy(id = uid(),note = ANALYSIS+"商场"))
        fun find(b: Book,g: StrategyGoal = goal,d: StrategyDesk = StrategyDesk()) =
            rankEvidence("门店 私密备注",StrategyIndex(b,d,day).evidence(g,true))
        val hit = find(book).single().evidence
        assertEquals(old.id,hit.source)
        assertEquals(book.events.getValue(old.id).revision,hit.revision)
        assertTrue(find(book,goal.copy(refused = setOf(p.id))).isEmpty())
        assertTrue(find(book,d = StrategyDesk(stopped = setOf(p.id))).isEmpty())
        assertTrue(find(book.record(book.events.getValue(old.id).copy(deleted = true))).isEmpty())
        assertTrue(find(book.save(book.people.getValue(p.id).copy(trashed = true))).isEmpty())
        val changed = goal.result(Outcome.CHANGE,day,"试用期缩短")
        val local = StrategyIndex(book,StrategyDesk(listOf(changed)),day)
        assertEquals("试用期缩短",rankEvidence("试点",local.evidence(changed,false)).single().evidence.text)
        assertTrue(local.evidence(goal,false).isEmpty())
    }

    private val vectors = """{"data":[{"index":2,"embedding":[3,0]},{"index":0,"embedding":[1,0]},{"index":1,"embedding":[0,1]}]}"""
    @Test fun embeddingsAreReorderedByIndexAndCorruptBatchesAreRejected() = withService { client,server ->
        server.enqueue(MockResponse().setBody(vectors))
        val result = runBlocking { client.embed(config,"model","试点",listOf("甲","乙")) }
        assertEquals(listOf(0.0,1.0),result)
        val r = server.takeRequest()
        assertEquals("/v1/embeddings",r.path)
        assertEquals(listOf("试点","甲","乙"),Json.parseToJsonElement(r.body.readUtf8()).jsonObject.getValue("input").jsonArray.map { it.jsonPrimitive.content })
        assertNull(config.copy(protocol = AssistantProtocol.EXACT).embeddingUrl())
        for (invalid in listOf(vectors.replace("[3,0]","[0,0]"),vectors.replace("[3,0]","[1]"),
            vectors.replace("index\":2","index\":0"))) {
            assertThrows(IllegalArgumentException::class.java) { parseSimilarity(invalid,2) }
        }
    }

    private val search = """{"status":"completed","output":[{"type":"web_search_call","status":"completed"},
        {"type":"message","role":"assistant","status":"completed","content":[{"type":"output_text","text":"公开招募 [1]",
        "annotations":[{"type":"url_citation","start_index":5,"end_index":8,"title":"招募简章","url":"https://example.org/apply"}]}]}]}"""

    @Test fun webSearchOnlyUsesPublicQueryAndStructuredSources() = withService { client,server ->
        server.enqueue(MockResponse().setBody(search))
        val item = runBlocking { client.research(config,"公开招募",day) }.single()
        assertEquals("公开招募",item.summary)
        assertNull(item.link.verified)
        assertEquals("https://example.org/apply",item.link.url)
        val r = server.takeRequest()
        assertEquals("/v1/responses",r.path)
        val payload = Json.parseToJsonElement(r.body.readUtf8()).jsonObject
        assertEquals("公开招募",payload.getValue("input").jsonPrimitive.content)
        assertEquals("web_search",payload.getValue("tools").jsonArray.single().jsonObject.getValue("type").jsonPrimitive.content)
        assertFalse(payload.toString().contains(goal.limits))
        for (bad in listOf("http://example.org","https://127.0.0.1","https://foo@example.org","javascript:bad","https://host.local")) {
            assertThrows(IllegalArgumentException::class.java) { channelResults(search.replace("https://example.org",bad),day) }
        }
        for (bad in listOf("completed","web_search_call","url_citation")) {
            assertThrows(IllegalArgumentException::class.java) { channelResults(search.replace(bad,"invalid"),day) }
        }
    }
}
