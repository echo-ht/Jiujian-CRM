package app.jiujian

import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class RelationshipToolsTest {
    private val date = LocalDate.of(2026,12,16)
    private val day = date.toEpochDay()
    private val book = Book().save(Person(id = "a",name = "张总",needs = listOf("办公室装修团队"),notes = "绝密备注"))
        .save(Person(id = "b",name = "李工",offers = listOf("商业空间设计"),phone = "2025550136"))
    private val person = book.people.getValue("a")
    private val note = Encounter(personId = "a",day = day,kind = "消息",note = "准备在深圳开分公司")
    private val text = "张总：准备在深圳开分公司\n正在寻找办公室装修团队\n我：周五前介绍一位设计师\n下次聊深圳进展"

    @Test fun reviewedChatCommitsOnlySelectedFieldsAndDeduplicates() {
        val chat = localChat(text,date)
        assertEquals("张总",chat.name)
        assertEquals("办公室装修团队",chat.fields[ChatPart.NEED])
        assertEquals(day+2,chat.due)
        val fields = chat.chosen(setOf(ChatPart.UPDATE,ChatPart.PROMISE,ChatPart.NEED))
        val tx = ChatImport(person,false,day,fields,chat.due,day)
        val next = tx.apply(book).checkData()
        assertEquals(2,next.events.size)
        assertEquals("我答应的",next.events.values.single { it.pending }.kind)
        assertEquals(day+2,next.events.values.single { it.pending }.day)
        assertFalse("下次聊" in codec.encodeToString(next))
        assertEquals(next,tx.apply(next))
        assertTrue(book.events.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { tx.apply(book.save(person.copy(trashed = true))) }
        assertThrows(IllegalArgumentException::class.java) { tx.copy(due = null).apply(book) }
    }

    @Test fun newContactAppendsResourcesAndKeepsSuggestionOutOfPromises() {
        val fields = mapOf(ChatPart.OFFER to "设计、设计",ChatPart.NEED to "场地",ChatPart.TOPIC to "项目进展",ChatPart.ACTION to "核实需求")
        val created = ChatImport(Person(id = "new",name = "阿南"),true,day,fields,null,day+1).apply(book)
        val p = created.people.getValue("new")
        assertEquals(listOf("设计"),p.offers)
        assertEquals(listOf("场地"),p.needs)
        assertEquals("项目进展",p.topics)
        assertEquals("其他",created.events.values.single().kind)
        val revised = ChatImport(person,false,day,fields,null,day+1).apply(book)
        assertEquals(person.needs+"场地",revised.people.getValue("a").needs)
        assertEquals(person.notes,revised.people.getValue("a").notes)
    }

    @Test fun noGroupPrivateFeedbackOrFutureEntryCanBecomeDossierEvidence() {
        val b = book.record(note).record(note.copy(id = "g",others = listOf("b")))
            .record(note.copy(id = "f",day = day+1)).record(note.copy(id = "s",note = FEEDBACK+STOP))
            .record(note.copy(id = "analysis",note = ANALYSIS+"草稿"))
        val source = b.dossierRows("a",day).single()
        assertEquals(note.id,source.id)
        assertEquals("工作变化",source.changeLabel())
        assertFalse("绝密备注" in dossierInput(listOf(source)))
        assertThrows(IllegalArgumentException::class.java) { dossierInput(listOf(b.events.getValue("g"))) }
        assertTrue(b.dossierRows("b",day).isEmpty())
    }

    @Test fun changingDeletingOrReassigningSourceRemovesFactsAndNoFactsGoToCloud() {
        val b = book.record(note)
        val source = b.events.getValue(note.id)
        val fact = source.localFact().copy(text = "仅本机整理",state = FactState.CONFIRMED)
        val desk = StrategyDesk(wisdom = Wisdom().keepFact(b,fact))
        val data = DeviceData(book = b,strategy = desk)
        assertEquals(data,codec.decodeFromString<DeviceData>(codec.encodeToString(data)))
        assertFalse("仅本机整理" in codec.encodeToString(desk.shared()))
        assertTrue(fact.current(day+179))
        assertFalse(fact.current(day+180))
        for (replacement in listOf(source.copy(trashed = true),source.copy(deleted = true),
            source.copy(personId = "b"),source.copy(note = "其他内容"))) {
            assertTrue(data.copy(book = b.record(replacement)).pruneFacts().strategy.wisdom.facts.isEmpty())
        }
        assertFalse(fact.valid(b.save(person.copy(trashed = true))))
    }

    @Test fun strategistCanOnlyRetrieveVerifiedCurrentAndTraceableSummaries() {
        val b = book.record(note)
        val source = b.events.getValue(note.id)
        val g = StrategyGoal("设计","签单",day,day+30,contact = person.id)
        val fact = source.localFact().copy(text = "已核实的项目",state = FactState.CONFIRMED)
        fun hits(value: ProfileFact,at: Long = day,from: Book = b): Int {
            val desk = StrategyDesk(wisdom = Wisdom(facts = listOf(value)))
            return StrategyIndex(from,desk,at).evidence(g,false).count { it.text == fact.text }
        }
        assertEquals(1,hits(fact))
        assertEquals(0,hits(fact.copy(state = FactState.INFERRED)))
        assertEquals(0,hits(fact.copy(state = FactState.EXPIRED)))
        assertEquals(0,hits(fact,day+180))
        assertEquals(0,hits(fact,from = b.record(source.copy(note = "已变化"))))
    }

    @Test fun rejectUntraceableOrTruncatedAiQuotes() {
        val s = listOf(note.copy(note = "深圳"+"字".repeat(510)+"杭州"))
        fun parse(q: String,i: Int) = parseDossier(Json.parseToJsonElement(
            """{"items":[{"text":"新地点","refs":[{"index":$i,"quote":"$q"}]}]}""").jsonObject,s,day)
        assertEquals(FactState.INFERRED,parse("深圳",1).single().state)
        assertThrows(IllegalArgumentException::class.java) { parse("杭州",1) }
        assertThrows(IllegalArgumentException::class.java) { parse("北京",1) }
        assertTrue(runCatching { parse("深圳",2) }.isFailure)
        assertTrue(runCatching { parseChat(Json.parseToJsonElement("""{"summary":123}""").jsonObject) }.isFailure)
    }

    @Test fun localIntroductionsAreDirectionalAnonymousAndRespectStops() {
        val desk = StrategyDesk()
        val m = introductions(book,desk,day).single()
        assertEquals("a",m.seeker.id)
        assertEquals("b",m.provider.id)
        assertTrue("可能相关" in m.reason)
        for (message in listOf(m.message(true),m.message(false))) {
            assertFalse(listOf("张总","李工","2025550136","绝密备注","办公室装修团队").any { it in message })
        }
        assertTrue(introductions(book,desk.stop("b"),day).isEmpty())
        assertTrue(introductions(book.record(note.copy(category = Category.NOTE,note = FEEDBACK+STOP)),desk,day).isEmpty())
        assertTrue(introductions(book.save(person.copy(trashed = true)),desk,day).isEmpty())
        val changed = book.save(person.copy(needs = listOf("商业空间设计"),offers = listOf("商业空间设计")))
        assertNotEquals(m.token,introductions(changed,desk,day).single().token)
        assertTrue(introductions(book.save(person.copy(needs = listOf("不再需要装修"))),desk,day).isEmpty())
    }

    @Test fun bothProtocolsSendOnlyReviewedTextAndReturnDrafts() {
        val server = MockWebServer()
        server.start()
        val transport = OkHttpClient.Builder().addInterceptor { c ->
            c.proceed(c.request().newBuilder().url(server.url(c.request().url.encodedPath)).build())
        }.build()
        try {
            val client = AssistantClient(transport)
            for (api in listOf(AssistantProtocol.CHAT,AssistantProtocol.RESPONSES)) {
                val config = AssistantConfig(true,OPENAI_BASE,"demo",protocol = api)
                fun send(reply: String) {
                    val response = buildJsonObject {
                        if (api == AssistantProtocol.RESPONSES) put("output_text",reply)
                        else putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content",reply) } } }
                    }
                    server.enqueue(MockResponse().setBody(response.toString()))
                }
                send("""{"summary":"筹备开店","promise":"介绍设计师","due":"2026-12-18"}""")
                assertEquals(day+2,runBlocking { client.chatReview(config,"开店，介绍设计师",date) }.due)
                val chat = server.takeRequest().body.readUtf8()
                assertTrue("开店，介绍设计师" in chat && "张总" !in chat && "image_url" !in chat)
                send("""{"items":[{"text":"拟扩张","refs":[{"index":1,"quote":"深圳"}]}]}""")
                val fact = runBlocking { client.dossier(config,listOf(note),day) }.single()
                assertEquals("拟扩张",fact.text)
                val sent = server.takeRequest().body.readUtf8()
                assertTrue(note.note in sent && person.notes !in sent && "张总" !in sent)
            }
        } finally {
            transport.dispatcher.executorService.shutdown()
            transport.connectionPool.evictAll()
            server.shutdown()
        }
    }
}
