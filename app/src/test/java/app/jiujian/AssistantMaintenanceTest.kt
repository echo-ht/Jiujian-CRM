package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AssistantMaintenanceTest {
    private val now = LocalDate.of(2026,12,16)
    private val day = now.toEpochDay()
    private val p = Person(name = "甲")

    @Test fun brokenLinesCarrySpeakerAndTimestampThroughCompaction() {
        val message = "09:30\r\n张总：\r\n我明天发给你报价。"
        val draft = localChat(message,now)
        assertEquals("张总",draft.name)
        assertEquals("",draft.fields[ChatPart.PROMISE])
        assertNull(draft.due)
        assertEquals("",localChat("我明天发给你报价",now).fields[ChatPart.PROMISE])
        val mine = localChat("张总：\n我明天发给你报价。\n我：\n后天发给你合同",now)
        assertEquals("后天发给你合同",mine.fields[ChatPart.PROMISE])
        assertEquals(day+2,mine.due)
        val protected = "14:30\n甲：\n我答应周五发报价。"
        val raw = "\n我：刚刚看了合同。\n$protected\n" +
            List(85) { "张总：第$it 条"+"天气".repeat(45) }.joinToString("\n") + "\n"
        assertEquals(raw,chatMessages(raw).joinToString("\n"))
        val window = raw.contextWindow(CHAT_LIMIT)
        assertTrue(window.compressed && protected in window.text)
        assertEquals("",localChat(window.text,now).fields[ChatPart.PROMISE])
    }

    @Test fun closedTopicsCannotGenerateNewTasksOrIntroductions() {
        val draft = localChat("张总：需要装修团队。\n我：明天发给你报价。\n张总：装修团队已经找到了，报价也不用发了。\n我：好的，取消了。",now)
        assertNull(draft.due)
        val chosen = draft.chosen(setOf(ChatPart.NEED,ChatPart.PROMISE,ChatPart.SUMMARY))
        assertEquals(setOf(ChatPart.SUMMARY),chosen.keys)
        val book = Book().save(p.copy(needs = listOf("旧需求"))).save(Person(name="乙",offers=listOf("装修团队")))
        val saved = ChatImport(book.people.getValue(p.id),false,day,chosen,draft.due,day).apply(book)
        assertFalse(saved.events.values.any { it.pending })
        assertTrue(introductions(saved,StrategyDesk(),day).isEmpty())
        assertEquals(listOf("旧需求"),saved.people.getValue(p.id).needs)
    }

    @Test fun reschedulesDoNotCancelUnrelatedItems() {
        val chat = localChat("甲：需要摄影团队。\n我：明天发给你报价。\n甲：不需要装修团队了。\n我：报价改到后天。",now)
        assertEquals("摄影团队",chat.fields[ChatPart.NEED])
        assertEquals(day+2,chat.due)
        assertTrue("改到后天" in chat.fields.getValue(ChatPart.PROMISE))
        val cancelled = localChat("我：明天发给你合同。\n甲：不用发了。",now)
        assertNull(cancelled.due)
        assertEquals("",cancelled.fields[ChatPart.PROMISE])
        assertEquals("摄影",localChat("甲：需要摄影。摄影已解决。现在需要摄影。\n甲：需要摄影",now).fields[ChatPart.NEED])
    }

    @Test fun manualReviewKeepsIndicesWhenAllRoundsAreProtected() {
        val setup = PracticePlan(customScene,goal="私".repeat(600),limits="底".repeat(600))
        val rounds = List(13) { i -> Round("我会到第$i 场"+"甲".repeat(180),
            Reaction("乙".repeat(190),"我会","心理","其他","风险","改写","原因")) }
        rounds.indices.forEach { setup.request(rounds.take(it),rounds[it].mine) }
        assertThrows(IllegalArgumentException::class.java) { setup.request(rounds) }
        val selection = setup.request(rounds,selectedRounds = setOf(0,12))
        assertTrue("第13轮" in selection.text && EXCERPT in selection.text && "第2轮" !in selection.text)
        assertEquals(13,selection.lines.size)
        assertEquals("",selection.lines[1])
        fun review(turn: Int) = buildJsonObject {
            put("turn",turn)
            put("quote","我会")
            for (key in listOf("progress","strength","psychology","other","pitfall","alternative","reason","next","exercise"))
                put(key,"核对")
        }
        assertEquals(13,(parsePractice(review(13),selection) as Debrief).turn)
        assertThrows(IllegalArgumentException::class.java) { parsePractice(review(2),selection) }
        assertThrows(IllegalArgumentException::class.java) { setup.request(rounds,selectedRounds = emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { setup.request(rounds,"再练",setOf(0)) }
        assertEquals(13,rounds.size)
    }

    @Test fun boundedClipsMarkOmissionsAndPreserveCompleteUnicode() {
        val row = Encounter(personId=p.id,day=day,kind="通话",note="甲".repeat(499)+"🙂会面已取消")
        val facts = contactBrief(p,listOf(row),now)
        val head = Intention().preview(facts,now,setOf(row.id))
        val tail = Intention().preview(facts,now,setOf(row.id),setOf(row.id))
        assertTrue(EXCERPT in head && "已取消" !in head)
        assertTrue(EXCERPT in tail && "已取消" in tail)
        assertEquals("甲".repeat(499),row.note.safePrefix(500))
        assertEquals("乙".repeat(279),("🙂"+"乙".repeat(279)).safeSuffix(280))
        for (text in listOf(head,tail,dossierInput(listOf(row)))) assertEquals(text,text.toByteArray().decodeToString())
    }

    private fun advice(quote: String) = buildJsonObject {
        put("quote",quote)
        put("days",0)
        put("action","核实后按约发报价")
        for (field in listOf("closeness","attitude","strength","constraint","exchange","question","fallback","casual","direct"))
            put(field,"先核实")
    }

    @Test fun selectedCommitmentAllowsFulfilmentButCannotEstablishCloseness() {
        val task = Encounter(personId=p.id,day=day,kind="我答应的",note="今天发报价",category=Category.TASK)
        val facts = contactBrief(p,listOf(task),now)
        val selected = Intention().preview(facts,now,setOf(task.id))
        val result = parseAdvice(advice(task.note),selected)
        assertEquals(0,result.days)
        assertEquals("核实后按约发报价",result.action)
        assertTrue("依据不足" in result.closeness && "依据不足" in result.attitude)
        val counts = Intention().preview(facts,now,emptySet())
        for (input in listOf(counts,counts.replace("本次目的  ","本次目的 "),counts.substringAfter('\n'),
            selected.replace(task.note,""))) {
            assertEquals(-1,parseAdvice(advice("互动"),input).days)
        }
    }

    @Test fun onlyExplicitNewerConsentSupersedesHistoricalStop() {
        fun feedback(response: String,date: Long,changed: Long) = Encounter(personId=p.id,day=date,
            kind="下次聊",category=Category.NOTE,note=Intention(response=response).feedback(),changed=changed)
        val stop = feedback(STOP,day-2,100)
        val resume = feedback(RESUME_CONTACT,day-1,200)
        fun input(vararg rows: Encounter) = Intention().preview(contactBrief(p,rows.toList(),now),now,rows.map { it.id }.toSet())
        for (text in listOf(input(stop,resume),input(stop,resume.copy(day=stop.day)),
            input(stop,resume).lines().reversed().joinToString("\n"))) {
            assertEquals(0,parseAdvice(advice(RESUME_CONTACT),text).days)
        }
        for (text in listOf(input(stop,resume,feedback(STOP,day,300)),input(stop,feedback("积极回应",day,300)),
            input(stop,resume)+"\n对方反应  "+STOP)) {
            assertEquals(-1,parseAdvice(advice(STOP),text).days)
        }
    }

    @Test fun requestsAndQuotesUseSameEvidence() {
        for (text in listOf("目标 A",EXCERPT,"目标","甲\n乙","请仅从对方已知的情况提出质疑。")) {
            assertFalse(StrategyQuery(Counsel.CHALLENGE,"指定视角 · 对方\n$text").valid)
        }
        val q = StrategyQuery(Counsel.CHALLENGE,"指定视角 · 对方\n我看到本机有一条摘录")
        assertTrue(q.valid && q.supports("本机") && q.supports("摘录"))
        assertFalse(q.supports("对方"))
        assertFalse(EXCERPT.supportsQuote("摘录"))
        assertTrue("本机摘录".supportsQuote("摘录"))
    }
}
