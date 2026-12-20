package app.jiujian

import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable
enum class Cadence(val label: String) {
    NONE("不重复"), DAILY("每天"), WEEKLY("每周"), MONTHLY("每月"), YEARLY("每年")
}

internal fun Encounter.successorId() = UUID.nameUUIDFromBytes("jiujian:next:$id".toByteArray()).toString()

// Advance to the first scheduled date strictly after both the deadline and completion.
// Remember the intended day so 31 Jan -> 28 Feb -> 31 Mar and leap days recover.
fun Encounter.following(today: LocalDate): Encounter {
    require(category == Category.TASK && cadence != Cadence.NONE)
    val start = LocalDate.ofEpochDay(day)
    val after = maxOf(today,start)
    val anchor = anchorDay ?: start.dayOfMonth
    fun at(month: YearMonth) = month.atDay(minOf(month.lengthOfMonth(),anchor))
    val next = when (cadence) {
        Cadence.NONE -> error("Not recurring")
        Cadence.DAILY -> after.plusDays(1)
        Cadence.WEEKLY -> start.plusWeeks((after.toEpochDay()-day)/7+1)
        Cadence.MONTHLY -> {
            val month = YearMonth.from(after)
            at(month).takeIf { it > after } ?: at(month.plusMonths(1))
        }
        Cadence.YEARLY -> {
            val month = YearMonth.of(after.year,start.monthValue)
            at(month).takeIf { it > after } ?: at(month.plusYears(1))
        }
    }
    return copy(id = successorId(),day = next.toEpochDay(),anchorDay = anchor,done = false,snooze = null,revision = nextRevision(),changed = 0)
}

fun Encounter.remindOn(day: Long) = pending && this.day - lead <= day && (snooze == null || day >= snooze)
fun Encounter.loanDue(day: Long) = loan && settled == null && repayBy != null && repayBy <= day && !trashed && !deleted

fun Encounter.validatePlan() {
    require(!gathering || cadence == Cadence.NONE)
    require(replies.isEmpty() || (gathering && !deleted && participants.toSet().containsAll(replies.keys)))
    require(lead in listOf(0,1,3,7))
    require(anchorDay == null || anchorDay in 1..31)
    require(snooze == null || snooze in -365000..365000)
    require(category == Category.TASK || (cadence == Cadence.NONE && anchorDay == null && lead == 0 && snooze == null))
    require(loan || (settled == null && repayBy == null))
    require(repayBy == null || repayBy in day..365000L)
    require(settled == null || settled in day..365000L)
}

data class Ledger(val sent: Long, val received: Long, val outgoing: Long, val incoming: Long,
                  val openLoans: Int, val completed: Int, val due: Int)

fun ledger(rows: List<Encounter>,day: Long): Ledger {
    val gifts = rows.filter { it.category == Category.GIFT && !it.trashed && !it.deleted }
    val loans = gifts.filter { it.loan }
    val open = loans.filter { it.settled == null }
    fun List<Encounter>.total(kind: String) = filter { it.kind == kind }.sumOf { it.cents ?: 0L }
    return Ledger(gifts.total("送出"),gifts.total("收到"),open.total("借出"),open.total("借入"),
        open.size,loans.size-open.size,open.count { it.loanDue(day) })
}

data class Suggestion(val person: Person, val reasons: List<String>, val last: Encounter?, val priority: Int,
                      val paused: Boolean = false)

fun suggestions(book: Book, today: LocalDate): List<Suggestion> {
    val day = today.toEpochDay()
    val timeline = book.timeline()
    val paused = book.events.values.filter { !it.deleted && !it.trashed && it.day <= day && it.feedback && it.singlePerson }
        .groupBy { it.personId }.filterValues { it.contactPaused() }.keys
    val urgent = timeline.filter { it.remindOn(day) || it.loanDue(day) }
        .flatMap { e -> e.participants.map { it to e } }.groupBy({ it.first },{ it.second })
    return rhythms(book.profiles(timeline),timeline,today).mapNotNull { r ->
        val p = r.person
        val reasons = mutableListOf<String>()
        var priority = 0
        fun consider(weight: Int, hint: String) {
            reasons.add(hint)
            priority = maxOf(priority,weight)
        }
        val pending = urgent[p.id].orEmpty()
        if (pending.any { it.loan }) consider(92,"借还已到约定日期")
        if (pending.any { it.pending }) consider(90,"有待办需要跟进")
        if (p.id in paused) return@mapNotNull if (reasons.isEmpty()) null
            else Suggestion(p,reasons,null,priority,paused = true)
        val birthday = p.nextBirthday(today)
        if (birthday != null && birthday <= today.plusDays(7))
            consider(if (birthday == today) 100 else 55,if (birthday == today) "今天生日" else "${birthday.toEpochDay()-day} 天后生日")
        p.anniversaries.forEach {
            val date = it.next(today)
            if (date <= today.plusDays(7)) consider(if (date == today) 99 else 54,
                (if (date == today) "今天" else "${date.toEpochDay()-day} 天后") + " · " + it.title(date))
        }
        p.family.forEach { member ->
            val date = member.nextBirthday(today)
            if (date != null && date <= today.plusDays(7)) consider(if (date == today) 98 else 53,
                "${member.role} ${member.name} · " + if (date == today) "今天生日" else "${date.toEpochDay()-day} 天后生日")
        }
        if (r.dueIn != null && r.dueIn <= 7) consider(if (r.dueIn <= 0) 85 else 52,r.reason)
        if (r.dueIn == null && r.gap != 0L) {
            if (r.previous >= 2 && r.recent == 0) consider(48,"前 30 天互动 ${r.previous} 次，近 30 天没有联系")
            if (r.gap != null && r.gap >= 90) consider(42,"已有 ${r.gap} 天没联系")
            if (p.favorite && r.gap == null) consider(32,"星标朋友，还没记过互动")
            if (p.favorite && r.gap != null && r.gap in 30..89) consider(35,"星标朋友，${r.gap} 天没联系")
        }
        if (reasons.isEmpty()) null else Suggestion(p,reasons,r.profile.latest,priority)
    }.sortedWith(compareByDescending<Suggestion> { it.priority }.thenByDescending { it.person.favorite }
        .thenBy { it.last?.day }.thenBy { it.person.name })
}
