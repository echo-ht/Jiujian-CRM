package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ContextWindowTest {
    private val date = LocalDate.of(2026,12,16)
    private val day = date.toEpochDay()
    private val lines = List(80) { "甲：闲聊第$it 段" + "天气不错🌤".repeat(16) }.toMutableList().apply {
        this[2] = "我：答应周五发报价。"
        this[5] = "甲：改期了，先不要联系。"
        this[8] = "我：已取消。"
    }

    @Test fun excerptKeepsBoundariesAndRecentMessagesWithoutModifyingSource() {
        val raw = lines.joinToString("\n")
        val window = raw.contextWindow(5800)
        assertTrue(window.valid && window.compressed && EXCERPT in window.text)
        assertEquals(raw.length,window.originalLength)
        assertEquals(window,raw.contextWindow(5800))
        assertEquals(lines.filterIndexed { i,_ -> i !in window.omitted },window.text.lines().filterNot { it == EXCERPT })
        for (i in listOf(0,2,5,8,78,79)) assertTrue(lines[i] in window.text)
        assertFalse(window.text.supportsQuote(EXCERPT))
        val small = "甲：你好\r\n我：你好🌤\n"
        assertEquals(small,small.contextWindow().text)
        assertFalse("原".repeat(6001).contextWindow().valid)
        assertFalse(lines.joinToString("\n") { "约定 $it" }.contextWindow().valid)
    }

    @Test(timeout = 2000) fun numericPasteDoesNotBacktrackOverUnboundedDates() {
        val raw = "开头\n" + "1".repeat(31000) + "\n12月31日前交\n最后两行\n结尾"
        val window = raw.contextWindow(5800)
        assertTrue(window.valid && window.compressed && "12月31日前交" in window.text)
    }

    @Test fun debriefUsesOriginalOrdinalsAndCannotQuoteOmittedTurns() {
        val plan = PracticePlan(customScene,goal = "私下练习",limits = "内部底价")
        val rounds = List(23) { i ->
            Round("说到第$i 件事" + "甲".repeat(190),Reaction("第$i 次回应" + "乙".repeat(190),
                "说到","点评","其他","风险","替代","原因"))
        }
        val step = plan.request(rounds,"这次先这样吧")
        assertTrue(step.text.endsWith("这次先这样吧\""))
        assertTrue("第24轮" in step.text && "第22轮" in step.text)
        assertFalse("内部底价" in step.text || "点评" in step.text)
        val review = plan.request(rounds)
        assertTrue("内部底价" in review.text && review.originalLength > 6000)
        fun response(i: Int) = buildJsonObject {
            put("turn",i+1)
            put("quote","说到第$i 件事")
            for (key in listOf("progress","strength","psychology","other","pitfall","alternative","reason","next","exercise"))
                put(key,"核对")
        }
        val omitted = review.lines.indexOf("")
        assertTrue(omitted > 0)
        assertThrows(IllegalArgumentException::class.java) { parsePractice(response(omitted),review) }
        assertEquals(23,(parsePractice(response(22),review) as Debrief).turn)
        assertFalse("第22轮" in plan.request(rounds.take(3),"重练").text)
    }

    @Test fun forecastCompactsOnlyThisRoleAndChecksOnlyVisibleEvidence() {
        val old = ForecastTurn("甲","旧选项","内部方案")
        val turns = listOf(old) + List(15) { ForecastTurn("乙","前序假设","步骤$it "+"丁".repeat(220)) }
        val query = StrategyQuery(Counsel.NEXT,lines.joinToString("\n"),turns = turns)
        assertTrue(query.valid && query.context.compressed)
        assertFalse("内部方案" in query.payload || "旧选项" in query.payload)
        assertTrue("步骤14 " in query.payload && "答应周五" in query.payload)
        assertFalse(query.supports("前序假设"))
        assertFalse(query.supports(lines[query.context.omitted.first()]))
        assertTrue(query.supports("答应周五"))
        assertFalse(StrategyQuery(Counsel.CHALLENGE,"指定视角 · 对方\n预算有限").supports("对方"))
        assertFalse("本次目的  恢复联系".supportsQuote("本次目的"))
    }

    @Test fun draftsAreNotFactsAndPromisesRequireSelection() {
        val p = Person(name = "甲")
        val talk = Encounter(personId = p.id,day = day-2,kind = "通话",note = "看展")
        val group = talk.copy(id = uid(),day = day,others = listOf("乙"),note = "乙要搬家")
        val task = talk.copy(id = uid(),category = Category.TASK,kind = "我答应的",note = "送画册")
        val draft = talk.copy(id = uid(),day = day,category = Category.NOTE,note = OPENER_DRAFT+"你好吗")
        val book = Book().save(p).record(talk).record(draft)
        val facts = contactBrief(p,listOf(talk,group,draft,task,talk.copy(day = day+1,note = "未来")),date)
        assertEquals("上次单人互动  2026-12-14  看展",facts.opener(p))
        assertFalse("送画册" in Intention().preview(facts,date,emptySet()))
        assertTrue("送画册" in Intention().preview(facts,date,setOf(task.id)))
        assertFalse(draft in facts.clips || draft in book.dossierRows(p.id,day) ||
            draft in StrategyIndex(book,StrategyDesk(),day).clips(p.id))
    }

    @Test fun pauseIsNotARefusalAndCountsDoNotAuthorizeScheduling() {
        val json = buildJsonObject {
            put("quote","互动")
            put("days",-1)
            put("action","先查原文")
            put("fallback","确认后再决定")
            for (key in listOf("closeness","attitude","strength","constraint","exchange","question","casual","direct"))
                put(key,"核实")
        }
        val plain = "本次目的  问候\n互动 3 次"
        val pause = parseAdvice(json,plain)
        assertEquals("先查原文",pause.action)
        assertTrue(pause.direct.isEmpty())
        val delay = parseAdvice(JsonObject(json + ("days" to JsonPrimitive(3))),plain)
        assertEquals(-1,delay.days)
        assertThrows(IllegalArgumentException::class.java) {
            parseAdvice(JsonObject(json + ("quote" to JsonPrimitive("本次目的"))),plain)
        }
    }

    @Test fun staleDueDatesAndEmptySearchHaveExplicitOutcomes() {
        fun due(whenDue: String,promise: String = "发报价") = parseChat(buildJsonObject {
            put("summary","讨论报价")
            put("promise",promise)
            put("due",whenDue)
        },date).due
        assertNull(due("2026-12-15"))
        assertNull(due("2026-12-17",""))
        assertEquals(day,due("2026-12-16"))
        val raw = """{"status":"completed","output":[{"type":"web_search_call","status":"completed"},
            {"type":"message","role":"assistant","status":"completed","content":[
            {"type":"output_text","text":"未找到可核实的入口","annotations":[]}]}]}"""
        assertTrue(channelResults(raw,day).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { channelResults(raw.replace("未找到","找到"),day) }
        assertThrows(IllegalArgumentException::class.java) { channelResults(raw.replace("web_search_call","other"),day) }
    }
}
