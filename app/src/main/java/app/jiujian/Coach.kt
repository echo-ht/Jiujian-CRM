package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.json.*

// Facts are computed locally. Never serialize a Person or an Encounter into an AI request.
internal data class ContactBrief(
    val recent: Int, val previous: Int, val solo: Int, val group: Int,
    val last: Encounter?, val lastSolo: Encounter?, val pending: List<Encounter>, val due: Long?,
    val helped: Int, val receivedHelp: Int, val clips: List<Encounter>, val lastFeedback: String?, val contactPaused: Boolean
) {
    val promises = pending.filter { it.singlePerson && it.kind == "我答应的" }
    fun opener(person: Person) = buildList {
        val talk = lastSolo
        if (talk != null) add("上次单人互动  ${LocalDate.ofEpochDay(talk.day)}  ${talk.note}")
        if (person.topics.isNotBlank()) add("可用话题  ${person.topics}")
        if (person.interests.isNotEmpty()) add("对方兴趣  ${person.interests.joinToString("、")}")
    }.joinToString("\n")

    val trend get() = when {
        recent + previous < 3 -> "记录有限"
        recent > previous -> "联系增多"
        recent < previous -> "联系减少"
        else -> "频次持平"
    }
    fun summary(today: LocalDate) = buildString {
        appendLine("今天 $today。仅统计已记录的互动，可能不完整。")
        appendLine("近90天互动 $recent 次，其中单独 $solo 次、多人 $group 次。此前90天 $previous 次。")
        appendLine(last?.let { "距最近一次互动 ${today.toEpochDay()-it.day} 天。" } ?: "尚无互动记录。")
        appendLine("近90天单独往来中，我帮忙 $helped 次，受帮助 $receivedHelp 次。未完成待办 ${pending.size} 项。")
        if (promises.isNotEmpty()) appendLine("其中我答应的单人事项 ${promises.size} 项，未标记完成，请先核对。")
        due?.let { appendLine("已有联系计划 ${LocalDate.ofEpochDay(it)}。") }
    }.trim()
}

internal const val FEEDBACK = "联系反馈 · "
internal const val STOP = "明确不希望联系"
internal const val RESUME_CONTACT = "已明确同意恢复联系"

// Only explicit, single-person consent changes a stop. A later unknown response,
// a polite reply or a new message initiated by me is not consent.
private fun String.contactBoundary(): Boolean? = when {
    STOP in this -> true
    substringAfterLast(" · ") == RESUME_CONTACT -> false
    else -> null
}

internal val recentEvidence = compareByDescending<Encounter> { it.day }.thenByDescending { it.occurred }
    .thenByDescending { it.feedback && STOP in it.note.lineSequence().first() }

internal fun List<Encounter>.contactPaused(): Boolean {
    val boundary = filter { it.singlePerson && it.category == Category.NOTE && it.note.startsWith(FEEDBACK) }
        .mapNotNull { event ->
            val value = event.note.lineSequence().first().removePrefix(FEEDBACK)
            value.contactBoundary()?.let { event to it }
        }.maxWithOrNull(compareBy({ it.first.day },{ it.first.occurred },{ it.second }))
    return boundary?.second == true
}

internal val goals = listOf("恢复联系","维持关系","寻求帮助","推进合作","修复分歧","表达感谢","设定边界")
internal val initiatives = listOf("未记录","我主动","对方主动","双方约好")
internal val responses = listOf("不确定","积极回应","提出改期","礼貌婉拒","尚未回复",STOP)

internal fun contactBrief(person: Person, timeline: List<Encounter>, today: LocalDate): ContactBrief {
    val day = today.toEpochDay()
    val rows = timeline.filter { !it.deleted && !it.trashed && person.active && person.id in it.participants }
    val past = rows.filter { it.day <= day }.sortedWith(recentEvidence)
    val talks = past.filter { it.category == Category.TALK }
    val current = talks.filter { it.day >= day-89 }
    val solo = current.count { it.singlePerson }
    val help = past.filter { it.day >= day-89 && it.category == Category.GIFT && it.singlePerson }
    return ContactBrief(current.size,talks.count { it.day in (day-179)..(day-90) },solo,current.size-solo,
        talks.firstOrNull(),talks.firstOrNull { it.singlePerson && it.note.isNotBlank() && !it.aiDraft },
        rows.filter { it.pending }.sortedBy { it.day },Profile(person,talks.firstOrNull()).due,
        help.count { it.kind == "我帮忙" },help.count { it.kind == "受帮助" },
        past.filter { it.singlePerson && (it.category == Category.TALK || it.category == Category.NOTE) &&
            it.note.isNotBlank() && !it.aiDraft }.take(6),
        past.firstOrNull { it.singlePerson && it.category == Category.NOTE && it.note.startsWith(FEEDBACK) }
            ?.note?.lineSequence()?.first()?.removePrefix(FEEDBACK),past.contactPaused())
}

internal data class Intention(val goal: String = goals.first(),val initiative: String = initiatives.first(),
    val response: String = responses.first(),val situation: String = "",val offer: String = "",val alternative: String = "") {
    fun feedback() = "$FEEDBACK$initiative · $response"
    fun preview(facts: ContactBrief,today: LocalDate,selected: Set<String>,tails: Set<String> = emptySet()) = buildString {
        appendLine("本次目的  $goal")
        appendLine(facts.summary(today))
        if (initiative != initiatives.first()) appendLine("发起情况  $initiative")
        if (response != responses.first()) appendLine("对方反应  $response")
        if (situation.isNotBlank()) appendLine("我观察到的情况  $situation")
        if (offer.isNotBlank()) appendLine("我能提供的帮助  $offer")
        if (alternative.isNotBlank()) appendLine("我的备选和底线  $alternative")
        for (e in facts.promises.take(3).filter { it.id in selected }) appendLine(e.promiseText())
        for (e in facts.clips.filter { it.id in selected }) {
            appendLine("${LocalDate.ofEpochDay(e.day)}  ${e.kind}  ${e.note.excerpt(500,e.id in tails)}")
        }
    }.trim()
}

internal fun Encounter.promiseText() = "我的承诺  ${LocalDate.ofEpochDay(day)}  $PROMISE_STATUS  $note"
internal const val OPENER_DRAFT = "AI 拟稿 · 未确认发送\n"
internal val Encounter.aiDraft get() = note.trimStart().let { it.startsWith(ANALYSIS) || it.startsWith(OPENER_DRAFT.trimEnd()) }
internal const val ANALYSIS = "关系分析草稿 · "
data class Advice(val quote: String,val closeness: String,val attitude: String,val strength: String,
    val constraint: String,val exchange: String,val question: String,val action: String,val days: Int,
    val casual: String,val direct: String,val fallback: String) {
    fun note(today: LocalDate,goal: String) = """$ANALYSIS$today · $goal
AI 推测，请结合实际核对
亲疏  $closeness
态度  $attitude
有利条件  $strength
限制  $constraint
互惠  $exchange
待确认  $question
下一步  $action
若未回应  $fallback"""
}

private val feedbackLine = Regex("""^(\d{4}-\d{2}-\d{2})\s+\S+\s+联系反馈 · (.+)$""")
private val coachSummary = Regex("""^(?:本次目的|发起情况|我能提供的帮助|我的备选和底线|今天\s+\d{4}-|近90天|距最近一次互动|尚无互动记录|其中我答应的单人事项|已有联系计划|互动\s*\d+|见过.{1,6}次)""")
private const val PROMISE_STATUS = "未标记完成，请核实"

// Evaluate only what survived editing and compaction. Feedback clips are
// newest-first within the same date, as sorted by contactBrief.
private class CoachEvidence(input: String) {
    var stopped = false
        private set
    var interpersonal = false
        private set
    var promise = false
        private set
    init {
        var latest: String? = null
        var paused = false
        for (line in input.lineSequence().map { it.trim() }) {
            val feedback = feedbackLine.matchEntire(line)
            if (feedback != null) {
                val (day,value) = feedback.destructured
                val boundary = value.contactBoundary()
                if (boundary != null && (latest == null || day > latest)) {
                    latest = day
                    paused = boundary
                }
            } else if (STOP in line) stopped = true
            when {
                line.startsWith("我的承诺") -> {
                    val body = line.removePrefix("我的承诺").substringAfter(PROMISE_STATUS).trim()
                    if (body.canQuote() && body != EXCERPT) promise = true
                }
                !coachSummary.containsMatchIn(line) && line.evidenceBody().canQuote() -> interpersonal = true
            }
        }
        stopped = stopped || paused
    }
}

internal fun parseAdvice(fields: JsonObject,input: String): Advice {
    fun field(key: String): String {
        val item = fields.getValue(key).jsonPrimitive
        val s = item.content.trim()
        require(item.isString && s.length <= 300 && s.isNotBlank())
        return s
    }
    val quote = field("quote")
    require(quote.length in 2..120 && input.supportsQuote(quote))
    val delay = fields.getValue("days").jsonPrimitive
    require(!delay.isString && delay.int in -1..90)
    val evidence = CoachEvidence(input)
    val stopped = evidence.stopped
    val countsOnly = !evidence.interpersonal && !evidence.promise
    val pause = stopped || delay.int == -1 || countsOnly
    val closeness = field("closeness")
    val attitude = field("attitude")
    return Advice(quote,if (!evidence.interpersonal) "依据不足，互动统计和自己的承诺不能证明亲疏。" else closeness,
        if (!evidence.interpersonal) "依据不足，请补充对方实际说过的话或做过的事。" else attitude,field("strength"),field("constraint"),
        field("exchange"),field("question"),when {
            stopped -> "先暂停联系，尊重对方的选择。"
            countsOnly && delay.int >= 0 -> "先核对上次谈了什么、是否约过下一步，再决定要不要联系。"
            else -> field("action")
        },
        if (pause) -1 else delay.int,if (pause) "" else field("casual"),if (pause) "" else field("direct"),
        when {
            stopped -> "不再追问，等对方主动表示愿意再谈。"
            countsOnly && delay.int >= 0 -> "没有新的依据时，先不安排联系。"
            else -> field("fallback")
        })
}
