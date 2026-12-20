package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.Serializable

// Kept outside Book. Only the separate, manually reviewed memory sync may share goals.
@Serializable
data class StrategyDesk(val goals: List<StrategyGoal> = emptyList(),val digest: Boolean = true,
                        val stopped: Set<String> = emptySet(),val removed: Set<String> = emptySet(),
                        val stops: Set<ContactStop> = emptySet(),val resumed: Set<String> = emptySet(),
                        val wisdom: Wisdom = Wisdom()) {
    // Older installations only have a person set. Derive a stable initial stop once.
    internal fun activeStops(): Set<ContactStop> {
        val known = stops.mapTo(mutableSetOf()) { it.person }
        return stops + (stopped-known).map { ContactStop(it,"legacy/"+it) }
    }

    internal fun stop(id: String) = copy(stopped = stopped+id,stops = activeStops()+ContactStop(id,uid()))

    internal fun resume(id: String): StrategyDesk {
        val (released,keep) = activeStops().partition { it.person == id }
        return copy(stopped = stopped-id,stops = keep.toSet(),resumed = resumed+released.map { it.token })
    }

    internal fun remove(goal: StrategyGoal): StrategyDesk {
        val remaining = goals.filterNot { it.id == goal.id }
        return copy(goals = remaining,removed = removed+goal.id,wisdom = wisdom.retained(remaining))
    }

    internal fun put(goal: StrategyGoal,expected: Int): StrategyDesk {
        require(goal.id !in removed)
        val old = goals.firstOrNull { it.id == goal.id }
        require((old?.revision ?: 0) == expected && goal.revision == expected + 1)
        require(goal.title.isNotBlank() && goal.success.isNotBlank() && goal.finish >= goal.start)
        require(goal.steps.size == 4 && goal.stage in goal.steps.indices)
        require(goal.steps.all { it.action.isNotBlank() && it.test.isNotBlank() })
        require(goal.contact.isEmpty() || goal.contact !in goal.refused)
        require(goal.task.isEmpty() || goals.none { it.id != goal.id && it.task == goal.task })
        return copy(goals = listOf(goal) + goals.filterNot { it.id == goal.id })
    }
}

@Serializable
data class Milestone(val action: String,val test: String)

@Serializable
data class GoalLog(val day: Long,val kind: String,val detail: String,val prior: String = "")

@Serializable
enum class GoalStatus(val label: String) { ACTIVE("推进中"), PAUSED("已暂停"), WON("已达成"), CLOSED("已结束") }

internal val stageNames = listOf("确认入口","核实需求","商定条件","验收复盘")

internal fun baseSteps(title: String,success: String,throughContact: Boolean) = listOf(
    if (throughContact) Milestone("先整理一页材料，询问对方是否方便提供建议，同时准备公开渠道。","确认对方愿意参与的范围，或找到独立入口")
    else Milestone("围绕「$title」查找官网、行业组织或公开招募信息，列出两个入口，先核实一个。","确认一个可用渠道及办理条件"),
    Milestone("核实谁能决定、需要的材料和最长等待时间。","确认关键条件、负责人与时间窗口"),
    Milestone("准备一个小范围可行方案，确认双方投入、验收口径与退出条件。","关键条件已确认，未超出自己的底线"),
    Milestone("对照目标核实结果，兑现承诺并总结得失。",success)
)

@Serializable
data class StrategyGoal(
    val title: String,val success: String,val start: Long,val finish: Long,
    val resources: String = "",val limits: String = "",val contact: String = "",
    val id: String = uid(),val revision: Int = 1,val status: GoalStatus = GoalStatus.ACTIVE,
    val stage: Int = 0,val steps: List<Milestone> = baseSteps(title,success,contact.isNotEmpty()),
    val due: Long = start,val task: String = "",val refused: Set<String> = emptySet(),
    val history: List<GoalLog> = emptyList(),val routeStart: Long = start,
    val channels: List<PublicChannel> = emptyList()
) {
    internal val current get() = steps[stage]
    internal val active get() = status == GoalStatus.ACTIVE
    internal fun checkpoint(index: Int) = routeStart + (finish-routeStart)*listOf(10,33,67,100)[index]/100
    internal fun revised(next: StrategyGoal,day: Long,kind: String,detail: String = ""): StrategyGoal {
        require(next.id == id && next.revision == revision)
        val before = if (current != next.current || next.contact != contact || next.stage != stage)
            current.action else ""
        return next.copy(revision = revision+1,history = history + GoalLog(day,kind,detail,before))
    }

    // Existing synced logs carry the route boundary as a kind. A day alone cannot
    // distinguish two collaborators selected on the same day.
    private fun routeHistory(): List<GoalLog> {
        val boundary = history.indexOfLast { it.kind == "调整协助人" || it.kind == "从档案调整路径" ||
            it.kind == "转为独立推进" || it.kind == "响应局势变化 · 暂缓新的请托" ||
            it.kind == Outcome.DECLINE.label || it.kind == Outcome.STOP.label }
        return history.drop(boundary+1).filter { it.day >= routeStart }
    }

    internal fun routeFeedback() = routeHistory().filter { it.real() }

    // A replacement plan supersedes the earlier check-in, even on a device
    // that has never seen the original reminder. Keep the feedback for review.
    internal fun pendingResult(): GoalLog? {
        val latest = routeHistory().lastOrNull {
            it.real() || it.kind == "调整当前行动" || it.kind == "采纳周期计划" ||
                it.kind == "关联已有待办" || it.kind.startsWith("响应局势变化 · ")
        }
        return latest?.takeIf { it.real() }
    }

    internal fun switchTo(person: String,day: Long): StrategyGoal {
        require(person.isEmpty() || person !in refused)
        return copy(contact = person,task = "",stage = 0,routeStart = day.coerceIn(start,finish),steps = baseSteps(title,success,person.isNotEmpty()),due = day)
    }

    internal fun replaceStep(step: Milestone,day: Long) =
        copy(steps = steps.toMutableList().apply { set(stage,step) },due = day,task = "")

    internal fun result(outcome: Outcome,day: Long,note: String): StrategyGoal {
        require(active)
        val next = when (outcome) {
            Outcome.PASS -> if (stage == steps.lastIndex) copy(status = GoalStatus.WON,task = "")
                else copy(stage = stage+1,due = maxOf(day,checkpoint(stage)+1).coerceAtMost(finish),task = "")
            Outcome.WAIT -> replaceStep(current.copy(action = "查看是否有新回复。若仍无回应，核实替代渠道，暂不追问。"),minOf(day+3,finish))
            Outcome.DECLINE,Outcome.STOP -> switchTo("",day).copy(refused = refused + listOf(contact).filter(String::isNotBlank))
            Outcome.CHANGE -> replaceStep(current.copy(action = "核实新条件对预算、期限和已作承诺的影响，再调整行动。"),day)
            Outcome.EXIT -> copy(status = GoalStatus.CLOSED,task = "")
        }
        return revised(next,day,outcome.label,note)
    }
}

internal enum class Outcome(val label: String) {
    PASS("达到阶段条件"),WAIT("暂未回复"),CHANGE("条件有变"),DECLINE("本次被拒"),STOP("对方不希望联系"),EXIT("结束并复盘")
}

// Use original, single-person records only. A group event filtered down to one survivor
// must not be interpreted as a private statement or evidence of consent.
internal class StrategyIndex(val book: Book,val desk: StrategyDesk,val day: Long) {
    internal val rows = book.events.values.asSequence().filter {
        !it.deleted && !it.trashed && it.day <= day && it.singlePerson &&
            (it.category == Category.TALK || it.category == Category.NOTE) && !it.aiDraft
    }.sortedWith(recentEvidence).groupBy { it.personId }
    val people = book.people.filter { (id,p) ->
        p.active && id !in desk.stopped && !rows[id].orEmpty().contactPaused()
    }
    internal val promises by lazy {
        val linked = desk.goals.filter { it.active }.map { it.task }.toSet()
        book.events.values.filter { it.kind == "我答应的" && it.singlePerson && it.remindOn(day) && it.id !in linked }
            .groupBy { it.personId }
    }
    internal val network by lazy {
        book.bonds.values.filter { !it.deleted && it.from in people && it.to in people }
            .flatMap { b -> listOf(b.from to (b.to+"/"+b.label(b.from)),b.to to (b.from+"/"+b.label(b.to))) }
            .groupBy({ it.first },{ it.second })
    }
    private val graph by lazy { Relations(book) }
    fun blocked(g: StrategyGoal) = g.contact.isNotEmpty() && (g.contact !in people || g.contact in g.refused)
    fun linked(g: StrategyGoal) = book.events[g.task]?.takeIf {
        !it.deleted && !it.trashed && it.category == Category.TASK && it.personId == g.contact && it.singlePerson
    }
    fun clips(id: String) = if (id !in people) emptyList() else rows[id].orEmpty()
        .filter { it.note.isNotBlank() }.take(5)

    fun matches(g: StrategyGoal): List<Lead> {
        val words = Regex("""[\u3400-\u9fff]{2,}|[a-zA-Z0-9]{2,}""").findAll(g.title+" "+g.resources)
            .map { it.value }.flatMap { word ->
                if (word.first().code > 127) word.windowed(2).asSequence() else sequenceOf(word)
            }.distinct().take(80).toList()
        fun hit(text: String) = words.firstOrNull { text.contains(it,true) }
        val candidates = people.values.filter { it.id !in g.refused && it.id != g.contact }
        val direct = candidates.mapNotNull { p ->
            val resource = hit((p.offers+p.needs+p.extra["资源"].orEmpty()).joinToString(" "))
            val profile = hit((p.tags + listOf(p.company,p.city,p.topics) + p.interests).joinToString(" "))
            val clip = rows[p.id].orEmpty().take(8).firstOrNull { hit(it.note) != null }
            val reason = when {
                resource != null -> "资源或需求含「$resource」"
                profile != null -> "档案含「$profile」"
                clip != null -> "${LocalDate.ofEpochDay(clip.day)} 记录含「${hit(clip.note)}」"
                else -> return@mapNotNull null
            }
            Lead(p,reason,if (resource != null) 3 else if (profile != null) 2 else 1)
        }.sortedByDescending { it.weight }
        val visited = (direct.map { it.person.id } + g.contact + g.refused).toMutableSet()
        val via = mutableListOf<Lead>()
        for (lead in direct.take(4)) {
            val p = lead.person
            for (id in graph.neighbors(p.id)) {
                val other = people[id] ?: continue
                if (visited.add(id)) via.add(Lead(other,"与${p.name}有档案关系 · ${graph.label(p.id,id)}，引荐意愿未知",0))
                if (via.size >= 3) break
            }
            if (via.size >= 3) break
        }
        return direct.take(5)+via
    }
}

internal data class Lead(val person: Person,val reason: String,val weight: Int)
internal data class BriefRow(val goal: StrategyGoal,val reason: String,val due: Long,val priority: Int,
                             val action: String,val conflicts: List<String> = emptyList(),
                             val test: String = goal.current.test,val forAnalysis: String = action)

internal fun StrategyDesk.brief(index: StrategyIndex): List<BriefRow> {
    val day = index.day
    val entries = goals.mapNotNull { g ->
        if (!g.active || index.blocked(g)) return@mapNotNull null
        val task = index.linked(g)
        val due = task?.let { maxOf(it.day-it.lead,it.snooze ?: Long.MIN_VALUE) } ?: g.due
        val situation = Situation(index,g)
        val linkedPromiseDue = task?.kind == "我答应的" && task.pending && due <= day
        val showChanges = (g.task.isEmpty() || task?.pending == true) && (task?.snooze ?: Long.MIN_VALUE) <= day
        // Snoozing one task must not snooze another promise to this person.
        val change = situation.promise ?: if (showChanges) situation.shifts.firstOrNull() else null
        if (change != null && !linkedPromiseDue) {
            return@mapNotNull BriefRow(g,change.title,day,change.priority,change.move.action,test = change.move.test)
        }
        val (reason,rank) = when {
            g.finish < day -> "已到期，请复盘或调整期限" to 0
            g.task.isNotEmpty() && task == null -> "关联待办已移除，请核对" to 1
            task?.done == true -> "待办已完成，请核实阶段结果" to 1
            due > day -> return@mapNotNull null
            task?.kind == "我答应的" -> "优先兑现承诺" to 0
            g.finish-day <= 2 -> "目标即将到期" to 1
            g.history.lastOrNull()?.kind == Outcome.WAIT.label -> "检查备选渠道，避免反复催问" to 2
            due < day -> "行动已逾期 ${day-due} 天" to 2
            else -> "今天可推进" to 3
        }
        val action = when {
            g.finish < day -> "核对实际结果，决定延期还是结束。"
            g.task.isNotEmpty() && task == null -> "请核实原待办是否仍需处理。"
            task?.done == true -> "记录实际结果，确认是否达到阶段条件。"
            task != null -> task.note.ifBlank { task.kind }
            else -> g.current.action
        }
        val safeAction = when {
            task?.pending != true || g.finish < day -> action
            task.kind == "我答应的" -> "先核对并兑现已到期的承诺，暂缓新的请托。"
            else -> "先核对当前关联的待办，内容未提供。"
        }
        BriefRow(g,reason,due,rank,action,forAnalysis = safeAction)
    }.sortedWith(compareBy<BriefRow> { it.priority }.thenBy { it.goal.finish }.thenBy { it.due })
    return entries.groupBy { it.goal.contact.ifBlank { "independent/"+it.goal.id } }.values.map { group ->
        group.first().copy(conflicts = group.drop(1).map { it.goal.title })
    }
}
