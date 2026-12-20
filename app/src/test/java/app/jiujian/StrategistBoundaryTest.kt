package app.jiujian

import org.junit.Assert.*
import org.junit.Test

// The network payloads below stay in memory. All people and terms are synthetic.
class StrategistBoundaryTest {
    private val now = 20700L
    private val person = Person(name = "甲")
    private val book = Book().save(person)
    private val goal = StrategyGoal("门店试点","签约",now,now+29,contact = person.id)
    private val desk = StrategyDesk(listOf(goal)).startWatching(book,now)
    private fun feedback(day: Long,response: String) = Encounter(personId=person.id,day=day,
        category=Category.NOTE,kind="下次聊",note=Intention(initiative="我主动",response=response).feedback())
    private fun task(kind:String,note:String) =
        Encounter(personId=person.id,day=now,kind=kind,note=note,category=Category.TASK)

    @Test fun uncertainSelfInitiatedNoteShouldNotRevokeExplicitContactStop() {
        val stopped = book.record(feedback(now,STOP))
        assertTrue(StrategyIndex(stopped,desk,now).blocked(goal))
        val next = stopped.record(feedback(now+1,"不确定"))
        val i = StrategyIndex(next,desk,now+1)
        assertTrue("brief after unrelated feedback = "+desk.brief(i).map { it.reason+" / "+it.action },i.blocked(goal))
    }

    @Test fun onlyExplicitConsentResumesContactAndDoesNotOverrideManualStrategyStop() {
        val notes = book.record(feedback(now,STOP)).record(feedback(now+1,"积极回应"))
        val date = java.time.LocalDate.ofEpochDay(now+1)
        val paused = contactBrief(person,notes.events.values.toList(),date)
        assertTrue(paused.contactPaused)
        assertTrue(practiceSeed(person,paused,date).stop)
        val resumed = notes.record(feedback(now+2,RESUME_CONTACT))
        assertTrue(StrategyIndex(resumed,desk,now+1).blocked(goal))
        assertFalse(StrategyIndex(resumed,desk,now+2).blocked(goal))
        assertTrue(StrategyIndex(resumed,desk.stop(person.id),now+2).blocked(goal))
        val active = contactBrief(person,resumed.events.values.toList(),date.plusDays(1))
        assertFalse(practiceSeed(person,active,date.plusDays(1)).stop)
    }

    @Test fun changingChallengeRoleClearsPrivateMaterial() {
        val s = CounselSession()
        s.open(Counsel.CHALLENGE)
        s.draft = "私人材料"
        s.selectRole("审批人")
        assertEquals("",s.draft)
        s.draft = "重新填写"
        s.selectRole("审批人")
        assertEquals("重新填写",s.draft)
    }

    @Test fun reschedulingAfterAReplyMustNotRestartAnOldWait() {
        val wait = goal.result(Outcome.WAIT,now,"等对方回复")
        val d = desk.put(wait,1)
        val data = book.record(feedback(now+1,"提出改期"))
        val index = StrategyIndex(data,d,now+1)
        val choice = Situation(index,wait).shifts.single()
        assertEquals(ShiftSource.FEEDBACK,choice.origin)
        val next = wait.revised(wait.replaceStep(choice.move,now+1),now+1,"响应局势变化 · "+choice.title)
        val accepted = d.put(next,wait.revision).reviewed(index,next,choice.origin).startWatching(data,now+1)
        val i = StrategyIndex(data,accepted,now+1)
        val titles = Situation(i,next).shifts.map { it.title }
        assertFalse("original wait due +3, today +1, current cards = $titles","等待期已到" in titles)
    }

    @Test fun snoozingOneTaskShouldNotHideAnotherDuePromise() {
        val linked = task("其他","整理报价单").copy(snooze=now+3)
        val promise = task("我答应的","今天交合同")
        val data = book.record(linked).record(promise)
        val g = goal.copy(task=linked.id)
        val d = StrategyDesk(listOf(g)).startWatching(data,now)
        val i = StrategyIndex(data,d,now)
        assertTrue(promise.remindOn(now))
        val title = requireNotNull(Situation(i,g).promise).title
        assertTrue("goal card = $title, daily brief = "+d.brief(i).map { it.reason }, d.brief(i).any { it.reason==title })
    }

    @Test fun switchingActorsDuringFirstRoundShouldNotReuseFilledMaterial() {
        val s = CounselSession()
        s.open(Counsel.COMPARE)
        s.reply = CounselReply("门店","演示",listOf(StrategyOption("准备报价",Milestone("报价","尝试"),"得","失","风险","机会","离开")))
        s.fork(0)
        s.edit(s.turns.single().copy(actor="店长"))
        s.edit(s.turns.single().copy(action="仅给店长的折扣"))
        s.draft = "门店私下的反馈"
        assertTrue(StrategyQuery(Counsel.NEXT,s.draft.orEmpty(),turns=s.turns).valid)
        // Change the role while editing the same round after receiving a response.
        s.reply = CounselReply("门店","演示",emptyList())
        s.reply = null // "修改本轮材料"
        s.edit(s.turns.single().copy(actor="竞争者"))
        val q = StrategyQuery(Counsel.NEXT,s.draft.orEmpty(),turns=s.turns)
        assertFalse(q.valid)
        assertEquals("",s.draft)
        assertEquals("",s.turns.single().action)
    }

    @Test fun removingLatestFeedbackShouldNotTurnAnOldPositiveReplyIntoANewOpportunity() {
        val old = feedback(now-6,"积极回应")
        val recent = feedback(now-5,"提出改期")
        val before = book.record(old).record(recent)
        val d = StrategyDesk(listOf(goal)).startWatching(before,now)
        val data = before.record(before.events.getValue(recent.id).copy(trashed=true))
        val i = StrategyIndex(data,d,now)
        val titles = Situation(i,goal).shifts.map { it.title }
        assertFalse(titles.toString(),"出现沟通机会" in titles)
    }

    @Test fun anAdoptedActionShouldNotBeReplacedInTheBriefOnTheReceivingDevice() {
        val wait = goal.result(Outcome.WAIT,now,"等待回复")
        val d = desk.put(wait,1)
        val day = wait.due
        val index = StrategyIndex(book,d,day)
        assertEquals(ShiftSource.RESULT,Situation(index,wait).shifts.single().origin)
        val step = Milestone("提交新渠道的申请表","取得回执")
        val next = wait.revised(wait.replaceStep(step,day),day,"调整当前行动")
        val sender = d.put(next,wait.revision).reviewed(index,next,ShiftSource.RESULT)
        val local = sender.brief(StrategyIndex(book,sender,day)).single()
        assertEquals(step.action,local.action)
        val config = Cloud(url = "https://example.org/",user="test",secret="demo",password="only-for-test")
        val data = DeviceData(book,config,1)
        val remote = readMemory(sender.shared().encrypt(config.password),config.password)
        val sync = MemoryPreview(data,remote,null,null).resolve(emptyMap())
        val received = sync.strategy.startWatching(book,day)
        assertEquals(next.current,received.goals.single().current)
        val other = received.brief(StrategyIndex(book,received,day)).single()
        assertEquals(other.reason,local.action,other.action)
    }
}
