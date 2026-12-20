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

class StrategyTest {
    private val now = LocalDate.of(2026,12,15).toEpochDay()
    private val friend = Person(name = "顾言",offers = listOf("门店培训"),notes = "私密观察")
    private val coworker = Person(name = "林夏")
    private val book = Book().save(friend).save(coworker).connect(Bond(friend.id,coworker.id,"前同事"))
    private val goal = StrategyGoal("签约门店合作","收到首款",now,now+29,"演示","最低三千",friend.id)
    private val desk = StrategyDesk().put(goal,0)

    @Test fun oldDataLoadsAndProjectsNeverGoIntoBook() {
        assertEquals(StrategyDesk(),codec.decodeFromString<DeviceData>("{}").strategy)
        val data = DeviceData(book = book,strategy = desk)
        assertEquals(data,codec.decodeFromString<DeviceData>(codec.encodeToString(data)))
        val exported = codec.encodeToString(data.book)
        assertFalse(exported.contains(goal.title))
        assertFalse(exported.contains(goal.limits))
        assertFalse(exported.contains("strategy"))
    }

    @Test fun offlineGoalProgressRequiresExplicitPassingAndRejectsDuplicateProposals() {
        val single = goal.switchTo("",now)
        val first = StrategyDesk().put(single,0)
        assertEquals(4,single.steps.size)
        assertEquals(0,single.stage)
        assertEquals(single.finish,single.checkpoint(3))
        val next = single.result(Outcome.PASS,now,"达成条件")
        val second = first.put(next,single.revision)
        assertThrows(IllegalArgumentException::class.java) { second.put(next,single.revision) }
        val overdue = second.brief(StrategyIndex(Book(),second,now+31)).single()
        assertEquals(1,overdue.goal.stage)
        assertTrue(overdue.reason.contains("复盘"))
        val won = (1..3).fold(next) { g,_ -> g.result(Outcome.PASS,now,"已核实") }
        assertEquals(GoalStatus.WON,won.status)
        assertEquals(4,won.history.size)
        assertTrue(StrategyDesk(listOf(won)).brief(StrategyIndex(Book(),desk,now)).isEmpty())
    }

    @Test fun silenceRefusalGlobalStopAndStaleSourcesHaveDifferentScopes() {
        val wait = goal.result(Outcome.WAIT,now,"无回应")
        assertTrue(wait.refused.isEmpty())
        val pending = desk.put(wait,1)
        assertTrue(pending.brief(StrategyIndex(book,pending,now)).isEmpty())
        assertEquals(1,pending.brief(StrategyIndex(book,pending,now+3)).size)
        val next = goal.result(Outcome.DECLINE,now,"拒绝")
        assertTrue(next.contact.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { next.switchTo(friend.id,now) }
        val index = StrategyIndex(book,desk,now)
        assertFalse(index.blocked(goal))
        assertTrue(index.matches(next).none { it.person.id == friend.id })
        val stopped = desk.copy(stopped = setOf(friend.id))
        assertTrue(stopped.brief(StrategyIndex(book,stopped,now)).isEmpty())
        assertTrue(StrategyIndex(book.save(book.people.getValue(friend.id).copy(trashed = true)),desk,now).blocked(goal))
        val stopBook = book.record(Encounter(personId = friend.id,day = now,kind = "其他",category = Category.NOTE,note = FEEDBACK+STOP))
        assertTrue(StrategyIndex(stopBook,desk,now).blocked(goal))
    }

    @Test fun retrievalIncludesResourcesIsolatedNodesAndIntroducersButNeverPrivateNotes() {
        val third = Person(name = "独立",notes = "门店",needs = listOf("门店软件"))
        val hidden = Person(name = "其他",notes = "门店")
        val stored = book.save(third).save(hidden)
        val candidates = StrategyIndex(stored,desk,now).matches(goal.switchTo("",now))
        assertEquals(setOf(friend.id,third.id,coworker.id),candidates.map { it.person.id }.toSet())
        assertTrue(candidates.last().reason.contains("引荐意愿未知"))
        val event = Encounter(personId = hidden.id,day = now,kind = "见面",note = "门店回访")
        val added = stored.record(event)
        assertTrue(StrategyIndex(added,desk,now).matches(goal).any { it.person.id == hidden.id })
        val removed = added.record(added.events.getValue(event.id).copy(deleted = true))
        assertTrue(StrategyIndex(removed,desk,now).matches(goal).none { it.person.id == hidden.id })
    }

    @Test fun lateSwitchKeepsFutureCheckpointsAndRespectsTheDeadline() {
        val switched = goal.result(Outcome.DECLINE,now+19,"改走公开渠道")
        val dates = switched.steps.indices.map(switched::checkpoint)
        assertEquals(dates.sorted(),dates)
        assertTrue(dates.all { it in (now+19)..goal.finish })
        assertEquals(goal.finish,dates.last())
        val waiting = goal.result(Outcome.WAIT,goal.finish-1,"")
        assertEquals(goal.finish,waiting.due)
        assertTrue(waiting.current.action.contains("暂不追问"))
        assertEquals(goal.current.action,waiting.history.last().prior)
    }

    @Test fun agendaReadsLinkedTaskLiveAndNeverRepeatsDeletedOrFinishedText() {
        val original = Encounter(personId = friend.id,day = now+3,kind = "其他",category = Category.TASK,
            note = "不要重复发送",snooze = now+1)
        val linked = goal.copy(task = original.id)
        val d = StrategyDesk(listOf(linked))
        val added = book.record(original)
        assertTrue(d.brief(StrategyIndex(added,d,now+1)).isEmpty())
        assertEquals(original.note,d.brief(StrategyIndex(added,d,now+3)).single().action)
        val stored = added.events.getValue(original.id)
        for (replacement in listOf(stored.copy(done = true),stored.copy(deleted = true))) {
            val changed = added.record(replacement)
            assertFalse(d.brief(StrategyIndex(changed,d,now+3)).single().action.contains(original.note))
        }
    }

    @Test fun dailyBriefPrioritizesPromisesAndMergesContactConflictsWithoutAdvancingGoals() {
        val task = Encounter(personId = friend.id,category = Category.TASK,day = now,kind = "我答应的",note = "材料")
        val linked = goal.copy(task = task.id)
        val other = goal.copy(id = uid(),title = "其他目标")
        val paused = goal.copy(id = uid(),status = GoalStatus.PAUSED)
        val together = StrategyDesk(listOf(other,paused,linked))
        val withTask = book.record(task)
        val row = together.brief(StrategyIndex(withTask,together,now)).single()
        assertEquals(linked,row.goal)
        assertEquals(listOf(other.title),row.conflicts)
        assertThrows(IllegalArgumentException::class.java) { together.put(linked.copy(id = uid()),0) }
        val done = withTask.record(withTask.events.getValue(task.id).copy(done = true))
        val after = together.brief(StrategyIndex(done,together,now)).single()
        assertEquals(0,after.goal.stage)
        assertTrue(after.reason.contains("核实"))
    }

    @Test fun internalTermsStayOutOfAnalysisAndPrivateHistoryStaysOutOfOpponentView() {
        val g = goal.result(Outcome.CHANGE,now,"内部评估")
        for (mode in Counsel.entries) {
            val text = g.contextFor(mode,now)
            assertFalse(text.contains(goal.limits))
            assertFalse(text.contains(friend.name))
            assertFalse(text.contains(friend.notes))
            if (mode == Counsel.CHALLENGE) {
                assertFalse(text.contains(g.title))
                assertFalse(text.contains("内部评估"))
                assertFalse(text.contains(g.resources))
            }
        }
    }

    private fun response(vararg titles: String) = buildJsonObject {
        put("quote","门店合作")
        put("summary","需核实采购权限")
        putJsonArray("actions") {
            titles.forEach { title -> addJsonObject {
                put("title",title)
                for (field in listOf("action","test","cost","risk","signal","exit","upside")) put(field,"书面确认")
            } }
        }
    }

    @Test fun comparisonRequiresTheExactAlternativesAndActualEvidence() {
        val q = StrategyQuery(Counsel.COMPARE,goal.title,listOf("直访","引荐"))
        assertEquals(2,parseCounsel(response("直访","引荐"),q).actions.size)
        assertThrows(IllegalArgumentException::class.java) { parseCounsel(response("引荐","直访"),q) }
        assertThrows(IllegalArgumentException::class.java) { parseCounsel(response("直访","引荐"),q.copy(text = "无关内容")) }
        assertThrows(IllegalArgumentException::class.java) { parseCounsel(response("直访"),q.copy(mode = Counsel.PLAN)) }
        assertFalse(q.copy(text = "A".repeat(6000)).valid)
        assertFalse(q.copy(options = listOf("一样","一样")).valid)
    }

    @Test fun bothProtocolsCarryOnlyReviewedMaterialsAndCanParseAPlan() {
        val server = MockWebServer()
        server.start()
        try {
            val client = AssistantClient(OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url(chain.request().url.encodedPath)).build())
            }.build())
            val q = StrategyQuery(Counsel.PLAN,"门店合作")
            val reply = response("入口","需求","条件","验收").toString()
            for (api in listOf(AssistantProtocol.CHAT,AssistantProtocol.RESPONSES)) {
                val config = AssistantConfig(true,OPENAI_BASE,"demo",protocol = api)
                val json = buildJsonObject {
                    if (api == AssistantProtocol.RESPONSES) put("output_text",reply)
                    else putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content",reply) } } }
                }
                server.enqueue(MockResponse().setBody(json.toString()))
                assertEquals(4,runBlocking { client.counsel(config,q) }.actions.size)
                val request = server.takeRequest()
                assertEquals("/v1"+api.suffix,request.path)
                val body = request.body.readUtf8()
                assertTrue(body.contains(q.text))
                assertFalse(body.contains(goal.limits))
            }
        } finally { server.shutdown() }
    }

    @Test fun bothProtocolsIsolateRolesAndBlockUnquotableRequests() {
        val server = MockWebServer()
        server.start()
        try {
            val client = AssistantClient(OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url(chain.request().url.encodedPath)).build())
            }.build())
            val path = listOf(ForecastTurn("店长","内部底价三千","只发给店长的内容"),
                ForecastTurn("采购","私下反应","确认公开报价"),ForecastTurn("采购","要清单","提交清单"))
            val reply = response("允许","拒绝").toString()
            for (api in listOf(AssistantProtocol.CHAT,AssistantProtocol.RESPONSES)) {
                val config = AssistantConfig(true,OPENAI_BASE,"demo",protocol = api)
                val json = buildJsonObject {
                    if (api == AssistantProtocol.RESPONSES) put("output_text",reply)
                    else putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content",reply) } } }
                }
                for (n in 1..3) {
                    val q = StrategyQuery(Counsel.NEXT,"门店合作",turns = path.take(n))
                    server.enqueue(MockResponse().setBody(json.toString()))
                    assertEquals(2,runBlocking { client.counsel(config,q) }.actions.size)
                    val body = server.takeRequest().body.readUtf8()
                    assertFalse("内部底价三千" in body)
                    assertTrue("门店合作" in body && path[n-1].action in body)
                    if (n > 1) assertFalse("店长" in body || "私下反应" in body)
                    if (n == 3) assertTrue("要清单" in body && "确认公开报价" in body)
                }
                val count = server.requestCount
                val short = StrategyQuery(Counsel.NEXT,"好",turns = path)
                assertThrows(IllegalArgumentException::class.java) { runBlocking { client.counsel(config,short) } }
                assertEquals(count,server.requestCount)
            }
        } finally { server.shutdown() }
    }
}
