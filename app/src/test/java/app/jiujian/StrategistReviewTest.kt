package app.jiujian

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class StrategistReviewTest {
    private val today = 20700L
    private val a = Person(name = "甲", offers = listOf("摄影"))
    private val b = Person(name = "乙")
    private val book = Book().save(a).save(b)
    private val goal = StrategyGoal("门店试点", "签约", today, today+29, contact = a.id)
    private val desk = StrategyDesk(listOf(goal)).startWatching(book,today)
    private fun changes(d: StrategyDesk, data: Book, day: Long = today) =
        Situation(StrategyIndex(data,d,day),d.goals.single()).shifts.map { it.title }

    @Test fun comparisonShouldNotExposePrivateChoiceTitleToSimulatedActor() {
        val privateChoice = "内部底价三千，先报五千"
        val q = StrategyQuery(Counsel.COMPARE,"报价材料",listOf(privateChoice,"先不报价"))
        val result = buildJsonObject {
            put("quote","材料")
            put("summary","比较两种报价方式")
            putJsonArray("actions") {
                q.options.forEachIndexed { i,title -> addJsonObject {
                    put("title",title)
                    put("action",if (i == 0) "报五千" else "暂不报价")
                    for (field in listOf("test","upside","cost","risk","signal","exit")) put(field,"待核实")
                } }
            }
        }
        val step = parseCounsel(result,q).turn(0,"对方")
        val next = StrategyQuery(Counsel.NEXT,"对方只收到报价五千",turns = listOf(step))
        assertTrue(next.valid)
        assertFalse(next.payload, "内部底价三千" in next.payload)
    }

    @Test fun changingContactMustNotTransferThePreviousWait() {
        val wait = goal.result(Outcome.WAIT,today,"甲未回复")
        val changed = wait.revised(wait.switchTo(b.id,today),today,"调整协助人")
        val d = desk.put(wait,1).put(changed,2).startWatching(book,today)
        val titles = changes(d,book)
        assertFalse(titles.toString(),"等待期已到" in titles)
    }

    @Test fun readingAnAlertDoesNotDischargeAnOutstandingPromise() {
        val promise = Encounter(personId = a.id,day = today,kind = "我答应的",note = "发合同",category = Category.TASK)
        val data = book.record(promise)
        val i = StrategyIndex(data,desk,today)
        val expected = desk.brief(i).single().reason
        val read = desk.reviewed(i,goal)
        assertTrue(data.events.getValue(promise.id).pending)
        val after = read.brief(StrategyIndex(data,read,today)).single()
        assertEquals(after.action,expected,after.reason)
    }

    @Test fun markingShownChangesReadMustNotConsumeFutureWaitExpiry() {
        val wait = goal.result(Outcome.WAIT,today,"甲未回复")
        val d = desk.put(wait,1)
        val data = book.record(Encounter(personId = a.id,day = today,kind = "通话",note = "其他事项"))
        assertEquals(listOf("有新的单人互动"),changes(d,data))
        val read = d.reviewed(StrategyIndex(data,d,today),wait)
        assertTrue("等待期已到" in changes(read,data,wait.due))
    }

    @Test fun movingAnOfferToNeedsMustProduceASignal() {
        val data = book.save(book.people.getValue(a.id).copy(offers = emptyList(),needs = listOf("摄影")))
        assertTrue("供需资料已更新" in changes(desk,data))
    }

    @Test fun rejectNextRoundWhenNoTwoCharacterQuoteIsPossible() {
        val q = StrategyQuery(Counsel.NEXT,"好",turns = listOf(ForecastTurn("店长","同意","发演示")))
        assertFalse("parseCounsel requires at least two characters quoted from q.text",q.valid)
    }

    @Test fun changingActorDropsPreviousPrivateContextButRetainsSameActorContinuity() {
        val one = ForecastTurn("店长","内部方案","店长私下的谈话")
        val two = ForecastTurn("采购","店长的假设反应","提交报价")
        val three = ForecastTurn("采购","要求试用","确认试用期")
        val q = StrategyQuery(Counsel.NEXT,"已收到报价",turns = listOf(one,two,three))
        assertTrue(q.valid)
        assertFalse("店长" in q.payload)
        assertTrue("提交报价" in q.payload && "要求试用" in q.payload)
        assertFalse(q.copy(text = " 好 ").valid)
        assertFalse(q.copy(text = "😀").valid)
    }

    @Test fun legacyResourceBaselineDoesNotCreateFalseAlertsOrHideChanges() {
        val watch = desk.wisdom.watched.getValue(goal.id)
        val old = Situation(StrategyIndex(book,desk,today),goal).legacyResourceToken
        val legacy = desk.copy(wisdom = Wisdom(watched = mapOf(goal.id to watch.copy(resources = old))))
        val migrated = legacy.startWatching(book,today)
        assertTrue(changes(migrated,book).isEmpty())
        val data = book.save(book.people.getValue(a.id).copy(offers = listOf("仓储")))
        assertEquals(listOf("供需资料已更新"), changes(legacy.startWatching(data,today),data))
        val moved = book.save(book.people.getValue(a.id).copy(offers = emptyList(),needs = listOf("摄影")))
        assertEquals(listOf("供需资料已更新"), changes(migrated,moved))
    }

    @Test fun obligationClearsOnlyWhenCompletedOrSnoozed() {
        val task = Encounter(personId = a.id,day = today,kind = "我答应的",note = "发合同",category = Category.TASK)
        val data = book.record(task)
        val seen = desk.reviewed(StrategyIndex(data,desk,today),goal)
        assertTrue(changes(seen,data).isEmpty())
        val live = data.events.getValue(task.id)
        for (replacement in listOf(live.copy(done = true),live.copy(snooze = today+1))) {
            val revised = data.record(replacement)
            assertEquals("今天可推进",seen.brief(StrategyIndex(revised,seen,today)).single().reason)
        }
    }
}
