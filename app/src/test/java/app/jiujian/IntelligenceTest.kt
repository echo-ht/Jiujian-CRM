package app.jiujian

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class IntelligenceTest {
    private val now = 20700L
    private val p = Person(name = "顾言")
    private val other = Person(name = "林夏")
    private val book = Book().save(p).save(other)
    private val g = StrategyGoal("门店试点","收到首款",now,now+29,contact = p.id,due = now+10)
    private val desk = StrategyDesk(listOf(g)).startWatching(book,now)
    private fun changes(b: Book,d: StrategyDesk = desk,day: Long = now) =
        Situation(StrategyIndex(b,d,day),d.goals.single()).shifts
    private fun talk(note: String = "只答应看材料") = Encounter(personId = p.id,day = now,kind = "通话",note = note)
    private fun feedback(value: String) = talk(FEEDBACK+"我主动 · "+value).copy(category = Category.NOTE,kind = "其他")

    @Test fun legacyDeskAndCrossGoalLessonsStayPrivate() {
        val old = codec.decodeFromString<StrategyDesk>("""{"goals":[]}""")
        assertEquals(Wisdom(),old.wisdom)
        val source = g.result(Outcome.PASS,now,"内部反馈原文")
        val memory = Wisdom(SelfProfile("独有能力")).put(source,0,LessonType.WORKED,"连锁试用","先做通用样例")
        val another = g.copy(id = uid())
        val d = StrategyDesk(listOf(source,another),wisdom = memory)
        val back = codec.decodeFromString<StrategyDesk>(codec.encodeToString(d))
        assertEquals(memory,back.wisdom)
        assertTrue(memory.relevant(source).isEmpty())
        val excerpt = memory.relevant(another).single().excerpt()
        assertTrue("先做通用样例" in excerpt)
        assertFalse("内部反馈原文" in excerpt)
        assertFalse("独有能力" in another.contextFor(Counsel.OPTIONS,now))
        val shared = codec.encodeToString(d.shared())
        assertFalse("独有能力" in shared || "先做通用样例" in shared)
        assertTrue(d.remove(source).wisdom.lessons.isEmpty())
        assertEquals(memory.profile,d.remove(source).wisdom.profile)
    }

    @Test fun changedSourceAndDeletionOnOtherDevicePurgeLessons() {
        val a = g.result(Outcome.CHANGE,now,"条件甲")
        val b = g.result(Outcome.CHANGE,now,"条件乙")
        val d = desk.put(a,1).copy(wisdom = desk.wisdom.put(a,0,LessonType.FAILED,"试点","别提前定制"))
        val cfg = Cloud(url = "https://example.org/",user = "test",secret = "demo",password = "only-for-test")
        val data = DeviceData(book,cfg,1,strategy = d)
        for (remote in listOf(StrategyDesk(listOf(b)),d.remove(a))) {
            val result = MemoryPreview(data,remote.shared(),null,null).resolve(mapOf(g.id to false))
            assertTrue(result.strategy.wisdom.lessons.isEmpty())
        }
        val revised = a.revised(a,now,"调整目标与条件")
        assertEquals(1,d.wisdom.retained(listOf(revised)).lessons.size)
        assertThrows(IllegalArgumentException::class.java) {
            Wisdom().put(revised,1,LessonType.WORKED,"模拟","不可用")
        }
    }

    @Test fun interactionTriggersActionBeforeDueAndCanBeReadOncePerRevision() {
        val e = talk()
        val latest = book.record(e)
        val index = StrategyIndex(latest,desk,now)
        val row = desk.brief(index).single()
        assertEquals("有新的单人互动",row.reason)
        assertFalse(e.note in row.action)
        assertEquals(g,desk.goals.single())
        val seen = desk.reviewed(index,g)
        assertTrue(changes(latest,seen).isEmpty())
        val edited = latest.record(latest.events.getValue(e.id).copy(note = "修正"))
        assertEquals(1,changes(edited,seen).size)
        assertTrue(changes(edited.record(edited.events.getValue(e.id).copy(deleted = true)),seen).isEmpty())
    }

    @Test fun groupFutureArchivedAndStaleRowsAreNotFreshSignals() {
        for (e in listOf(talk().copy(others = listOf(other.id)),talk().copy(day = now+1),
                talk().copy(day = now-3),talk().copy(trashed = true),talk(ANALYSIS+"草稿")))
            assertTrue(changes(book.record(e)).isEmpty())
        val recent = book.record(talk())
        assertTrue(changes(recent,StrategyDesk(listOf(g)).startWatching(recent,now)).isEmpty())
        assertTrue(changes(recent.save(recent.people.getValue(p.id).copy(trashed = true))).isEmpty())
        assertTrue(changes(recent,desk.stop(p.id)).isEmpty())
        assertTrue(changes(recent,desk.copy(goals = listOf(g.copy(status = GoalStatus.PAUSED)))).isEmpty())
    }

    @Test fun opportunitiesDelaysAndDeclinesLeadToDifferentProposals() {
        assertEquals("出现沟通机会",changes(book.record(feedback("积极回应"))).single().title)
        assertTrue(changes(book.record(feedback("礼貌婉拒"))).single().independent)
        assertEquals("原时间可能有变",changes(book.record(feedback("提出改期"))).single().title)
        assertTrue(changes(book.record(feedback(STOP))).isEmpty())
        val change = g.result(Outcome.CHANGE,now,"涨价")
        assertEquals("条件变化需重估",changes(book,desk.put(change,1)).single().title)
        val wait = desk.put(g.result(Outcome.WAIT,now,"无回应"),1)
        assertTrue(changes(book,wait).isEmpty())
        assertEquals("等待期已到",changes(book,wait,now+3).single().title)
    }

    @Test fun networkChangesIgnorePrivateProfileEdits() {
        val note = book.save(book.people.getValue(p.id).copy(notes = "私密"))
        assertTrue(changes(note).isEmpty())
        val supply = note.save(note.people.getValue(p.id).copy(offers = listOf("仓储")))
        assertEquals("供需资料已更新",changes(supply).single().title)
        val linked = book.connect(Bond(p.id,other.id,"同事"))
        assertEquals("关系图有变化",changes(linked).single().title)
        val seen = desk.reviewed(StrategyIndex(linked,desk,now),g)
        val removed = linked.connect(linked.bonds.values.single().copy(deleted = true))
        assertEquals(1,changes(removed,seen).size)
    }

    @Test fun deadlineAndVerifiedChannelAreReviewedIndependentlyOfContacts() {
        val independent = g.switchTo("",now).copy(due = g.finish)
        val local = StrategyDesk(listOf(independent)).startWatching(book,now)
        val near = StrategyIndex(book,local,g.finish-2)
        assertTrue(local.brief(near).single().reason.contains("只剩"))
        val seen = local.reviewed(near,independent)
        assertTrue(seen.brief(StrategyIndex(book,seen,g.finish-1)).isEmpty())
        val channel = PublicChannel("报名","https://example.org/apply",now,now)
        val updated = local.copy(goals = listOf(independent.copy(channels = listOf(channel))))
        assertEquals("可复查独立入口",changes(book,updated).single().title)
    }

    @Test fun promisePrecedesOpportunityWithoutSendingThePromiseText() {
        val promise = talk("敏感承诺").copy(category = Category.TASK,kind = "我答应的")
        val b = book.record(feedback("积极回应")).record(promise)
        val row = desk.brief(StrategyIndex(b,desk,now)).single()
        assertEquals("还有承诺待兑现",row.reason)
        val linked = desk.copy(goals = listOf(g.copy(task = promise.id)))
        val task = linked.brief(StrategyIndex(b,linked,now)).single()
        assertEquals("优先兑现承诺",task.reason)
        assertFalse(task.forAnalysis.contains("敏感承诺"))
        val later = b.record(b.events.getValue(promise.id).copy(snooze = now+2))
        assertTrue(linked.brief(StrategyIndex(later,linked,now)).isEmpty())
    }

    private fun reply(n: Int,quote: String = "看材料") = buildJsonObject {
        put("quote",quote)
        put("summary","先验证")
        putJsonObject("lenses") {
            for (k in listOf("psychology","bargain","game","relationship")) put(k,"核对")
        }
        putJsonArray("actions") {
            repeat(n) { i -> addJsonObject {
                put("title","分支$i")
                put("action","动作$i")
                for (k in listOf("test","upside","cost","risk","signal","exit")) put(k,"待核实")
            } }
        }
    }

    @Test fun jointAnalysisRequiresThreeDistinctOptionsAndFourLenses() {
        val q = StrategyQuery(Counsel.OPTIONS,"只答应看材料")
        val parsed = parseCounsel(reply(3),q)
        assertNotNull(parsed.lenses)
        val placeholder = Json.parseToJsonElement(reply(3).toString().replace("动作1","待核实")).jsonObject
        assertThrows(IllegalArgumentException::class.java) { parseCounsel(placeholder,q) }
        assertThrows(IllegalArgumentException::class.java) { parseCounsel(reply(2),q) }
        assertThrows(NoSuchElementException::class.java) { parseCounsel(JsonObject(reply(3)-"lenses"),q) }
        assertEquals("动作1",parsed.turn(1,"对方").action)
    }

    @Test fun scenarioUsesOriginalEvidenceAndEnforcesBranchBoundaries() {
        val t = ForecastTurn("采购方","可能拒绝","核实预算")
        val q = StrategyQuery(Counsel.NEXT,"同意看材料",turns = listOf(t.copy(previous = "内部方案"),t))
        assertTrue(q.valid && "可能拒绝" in q.payload)
        assertEquals(2,parseCounsel(reply(2),q).actions.size)
        assertThrows(IllegalArgumentException::class.java) { parseCounsel(reply(2,"可能拒绝"),q) }
        assertThrows(IllegalArgumentException::class.java) { parseCounsel(reply(3),q) }
        assertFalse(q.copy(turns = emptyList()).valid)
        assertFalse(q.copy(turns = List(MAX_FORECAST + 1) { t }).valid)
        assertFalse(q.copy(turns = listOf(t.copy(actor = ""))).valid)
        assertFalse(q.copy(text = "量".repeat(5999)).valid)
    }

    @Test fun adoptingOneChangeKeepsOtherPendingSignals() {
        val b = book.record(talk()).record(feedback("积极回应"))
        val i = StrategyIndex(b,desk,now)
        val both = Situation(i,g).shifts
        assertEquals(2,both.size)
        val accepted = desk.reviewed(i,g,ShiftSource.FEEDBACK)
        assertEquals(ShiftSource.TALK,changes(b,accepted).single().origin)
    }
}
