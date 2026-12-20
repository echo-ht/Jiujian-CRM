package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

// Snapshot of reviewed sources, never a copy of the contact text or the proposed action.
@Serializable
data class Watch(val contact: String,val talk: String,val feedback: String,val network: String,
                 val resources: String,val outcome: String,val verified: String,val promises: String,
                 val deadline: Long?,val talkDay: Long?,val feedbackDay: Long?)

internal enum class ShiftSource { PROMISE, FEEDBACK, RESULT, DEADLINE, NETWORK, RESOURCES, TALK, CHANNEL }

internal data class Shift(val origin: ShiftSource,val title: String,val source: String,val move: Milestone,val priority: Int = 2,
                          val independent: Boolean = false)

private fun Encounter?.token() = this?.let { it.id+"/"+it.revision }.orEmpty()
private fun List<String>.fingerprint() = if (isEmpty()) "" else codec.encodeToString(this).toByteArray().sha()

internal class Situation(private val index: StrategyIndex,private val g: StrategyGoal) {
    private val today = index.day
    private val pid = g.contact
    private val previous = index.desk.wisdom.watched[g.id]?.takeIf { it.contact == pid }
    private val person = index.people[pid]
    private val rows = index.rows[pid].orEmpty()
    private val talk = rows.firstOrNull { it.category == Category.TALK }
    private val feedback = rows.firstOrNull { it.category == Category.NOTE && it.note.startsWith(FEEDBACK) }
    private val promises = index.promises[pid].orEmpty().filter { it.id != g.task }
    private val outcome = g.pendingResult()
    private val verified = g.channels.filter { it.verified != null }
    // 2.0.0 hashed a flat list, so an offer could silently become a request.
    private val resources = person?.let { p ->
        listOf(p.offers,p.needs,listOf(p.extra["资源"].orEmpty())).map { it.filter(String::isNotBlank) }
    }.orEmpty()
    val resourceToken = "v2/" + resources.map { it.fingerprint() }.fingerprint()
    val legacyResourceToken get() = resources.flatten().fingerprint()
    val snapshot = Watch(pid,talk.token(),feedback.token(),index.network[pid].orEmpty().sorted().fingerprint(),
        resourceToken,outcome?.digest().orEmpty(),
        verified.map { it.url+"/"+it.verified }.fingerprint(),promises.map { it.token() }.sorted().fingerprint(),
        g.finish.takeIf { it-today in 0..2 },talk?.day,feedback?.day)

    private fun recent(e: Encounter) = e.day >= maxOf(g.routeStart,today-6)
    // Acknowledgement hides the card, but the daily agenda must still respect the obligation.
    val promise by lazy {
        if (promises.isEmpty() || !g.active || index.blocked(g) || g.finish < today) null else
            Shift(ShiftSource.PROMISE,"还有承诺待兑现","同一人另有 ${promises.size} 项承诺已到提醒时间，最早到期日 ${LocalDate.ofEpochDay(promises.minOf { it.day })}。",
                Milestone("先到待办核对并兑现已有承诺，再评估本次请求。","已有承诺履行或双方确认新时间"),0)
    }
    private fun changes(): List<Shift> = buildList {
        if (!g.active || index.blocked(g) || g.finish < today) return@buildList
        if (snapshot.promises != previous?.promises) promise?.let { add(it) }
        if (feedback != null && (previous?.let { snapshot.feedback != it.feedback && feedback.day >= (it.feedbackDay ?: g.routeStart) } ?: recent(feedback))) {
            val response = feedback.note.lineSequence().first().substringAfterLast(" · ")
            val source = "${LocalDate.ofEpochDay(feedback.day)} · 联系反馈"
            when (response) {
                "积极回应" -> add(Shift(ShiftSource.FEEDBACK,"出现沟通机会",source+" · 积极回应",
                    Milestone("核实对方愿意参与的范围和可用时间，不把积极回应当成承诺。","对方明确范围和时间，或已选择备选渠道"),1))
                "礼貌婉拒","尚未回复" -> add(Shift(ShiftSource.FEEDBACK,"暂缓新的请托",source+" · $response",
                    Milestone("暂停请托，先整理公开入口和独立办理条件。","找到一个不依赖该联系人的可用入口"),1,true))
                "提出改期" -> add(Shift(ShiftSource.FEEDBACK,"原时间可能有变",source+" · 提出改期",
                    Milestone("先核对对方提出的新时间，再调整检查日并预留备选。","确认新时间不晚于截止日"),1))
            }
        }
        if (outcome != null && snapshot.outcome != previous?.outcome) {
            val entry = outcome
            val source = "${LocalDate.ofEpochDay(entry.day)} · ${entry.kind}"
            when (entry.kind) {
                Outcome.CHANGE.label -> add(Shift(ShiftSource.RESULT,"条件变化需重估",source,
                    Milestone("列出变化前后的成本与交付差异，重新核对验收范围。","确认新条件可接受，或停止追加投入"),1))
                Outcome.WAIT.label -> if (today >= g.due) add(Shift(ShiftSource.RESULT,"等待期已到",source,
                    Milestone("先查收回复。仍无回应就核实公开渠道，暂不追问。","核实一个备用入口或收到明确回复")))
            }
        }
        if (snapshot.deadline != null && previous?.deadline != g.finish) {
            add(Shift(ShiftSource.DEADLINE,"只剩 ${g.finish-today} 天", "目标截止日 · ${LocalDate.ofEpochDay(g.finish)}",
                Milestone("优先保留截止前可以完成的最小交付，暂停非必要投入。","按成事标准核实可交付部分，决定完成、延期或退出"),1))
        }
        if (person != null && previous != null) {
            if (previous.network != snapshot.network)
                add(Shift(ShiftSource.NETWORK,"关系图有变化","协助人的有效关系或关系类型发生变化。",
                    Milestone("核实原路径依赖的角色是否仍合适，准备独立备选。","确认角色与授权范围，不把关系当作背书")))
            if (previous.resources != snapshot.resources && (previous.resources.startsWith("v2/") || previous.resources != legacyResourceToken))
                add(Shift(ShiftSource.RESOURCES,"供需资料已更新","协助人的资源或需求记录发生变化。",
                    Milestone("重新核对能交换的资源和各自成本，明确不包含的交付。","确认资源仍可用且双方都能接受")))
        }
        if (talk != null && (previous?.let { snapshot.talk != it.talk && talk.day >= (it.talkDay ?: g.routeStart) } ?: recent(talk)))
            add(Shift(ShiftSource.TALK,"有新的单人互动","${LocalDate.ofEpochDay(talk.day)} · ${talk.kind}，是否与本目标有关待核实。",
                Milestone("核对最新互动中的约定、负责人和期限。","把已确认事项和仍待核实的假设分开记录")))
        if (verified.isNotEmpty() && previous != null && previous.verified != snapshot.verified)
            add(Shift(ShiftSource.CHANNEL,"可复查独立入口","当前已核实 ${verified.size} 个公开渠道。",
                Milestone("查看已核实入口的材料清单和时间窗口。","找到符合条件且来得及申请的入口")))
    }

    val shifts by lazy { changes().sortedBy { it.priority } }
}

internal fun StrategyDesk.reviewed(index: StrategyIndex,g: StrategyGoal,only: ShiftSource? = null): StrategyDesk {
    require(goals.any { it == g })
    val situation = Situation(index,g)
    val latest = situation.snapshot
    // A future wait expiry, for example, has no visible card to dismiss yet.
    val sources = if (only != null) listOf(only) else situation.shifts.map { it.origin }
    val baseline = wisdom.watched[g.id] ?: latest.copy(promises = "",deadline = null,outcome = "")
    val stamp = sources.fold(baseline) { old,source ->
        when (source) {
            ShiftSource.PROMISE -> old.copy(promises = latest.promises)
            ShiftSource.FEEDBACK -> old.copy(feedback = latest.feedback,feedbackDay = latest.feedbackDay)
            ShiftSource.RESULT -> old.copy(outcome = latest.outcome)
            ShiftSource.DEADLINE -> old.copy(deadline = latest.deadline)
            ShiftSource.NETWORK -> old.copy(network = latest.network)
            ShiftSource.RESOURCES -> old.copy(resources = latest.resources)
            ShiftSource.TALK -> old.copy(talk = latest.talk,talkDay = latest.talkDay)
            ShiftSource.CHANNEL -> old.copy(verified = latest.verified)
        }
    }
    return copy(wisdom = wisdom.copy(watched = wisdom.watched + (g.id to stamp)))
}

// New goals and changes of collaborator start from the current state, not old activity.
internal fun StrategyDesk.startWatching(book: Book,day: Long): StrategyDesk {
    val changed = goals.filter { g ->
        val old = wisdom.watched[g.id]
        old == null || old.contact != g.contact || !old.resources.startsWith("v2/")
    }
    if (changed.isEmpty()) return this
    val index = StrategyIndex(book,this,day)
    val stamps = changed.associate { g ->
        // Existing contact history establishes a baseline. Current deadlines, promises and
        // changes to the goal itself still need attention on the first day.
        val situation = Situation(index,g)
        val old = wisdom.watched[g.id]
        val stamp = when {
            old == null || old.contact != g.contact -> situation.snapshot.copy(promises = "",deadline = null,outcome = "")
            old.resources == situation.legacyResourceToken -> old.copy(resources = situation.resourceToken)
            else -> old.copy(resources = "v2/pending")
        }
        g.id to stamp
    }
    return copy(wisdom = wisdom.copy(watched = wisdom.watched+stamps))
}
