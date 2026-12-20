package app.jiujian

import java.time.LocalDate
import java.time.YearMonth

enum class Signal(val title: String) {
    LATE("计划逾期"), DROP("互动减少"), QUIET("久未联系"), STAR("星标待联"), STABLE("节奏正常"), UNKNOWN("暂无记录");

    val warning get() = this != STABLE && this != UNKNOWN
}

fun Rhythm.signal(): Signal = when {
    dueIn != null && dueIn < 0 -> Signal.LATE
    dueIn != null -> if (gap == null) Signal.UNKNOWN else Signal.STABLE
    previous >= 2 && recent == 0 -> Signal.DROP
    gap != null && gap >= 90 -> Signal.QUIET
    person.favorite && (gap == null || gap >= 30) -> Signal.STAR
    gap == null -> Signal.UNKNOWN
    else -> Signal.STABLE
}

fun Rhythm.explain() = when (signal()) {
    Signal.DROP -> "此前 30 天互动 $previous 次，最近 30 天没有互动"
    Signal.STAR -> if (gap == null) "星标联系人，尚未记录互动" else "星标联系人，已有 $gap 天没联系"
    else -> reason
}

data class MonthlyStats(
    val daily: List<Int>,val previous: Int,val contacts: List<Pair<String,Int>>,val first: Int,
    val groups: Int,val completed: Int,val tasks: Int,val kinds: List<Pair<String,Int>>
) {
    val total get() = daily.sum()
    val activeDays get() = daily.count { it > 0 }
}

fun monthlyStats(rows: List<Encounter>,month: YearMonth): MonthlyStats {
    val from = month.atDay(1).toEpochDay()
    val last = month.minusMonths(1).atDay(1).toEpochDay()
    val days = MutableList(month.lengthOfMonth()) { 0 }
    val before = mutableSetOf<String>()
    val contacts = mutableMapOf<String,Int>()
    val kinds = mutableMapOf<String,Int>()
    var previous = 0
    var groups = 0
    var tasks = 0
    var completed = 0
    for (e in rows) {
        if (e.deleted || e.trashed || e.day >= from+days.size) continue
        if (e.category == Category.TASK && e.day >= from) {
            tasks++
            if (e.done) completed++
        }
        if (e.category != Category.TALK) continue
        if (e.day < from) {
            before.addAll(e.participants)
            if (e.day >= last) previous++
            continue
        }
        days[(e.day-from).toInt()]++
        if (e.others.isNotEmpty()) groups++
        for (id in e.participants) contacts[id] = (contacts[id] ?: 0)+1
        kinds[e.kind] = (kinds[e.kind] ?: 0)+1
    }
    return MonthlyStats(days,previous,contacts.toList().sortedByDescending { it.second },
        contacts.keys.count { it !in before },groups,completed,tasks,kinds.toList().sortedByDescending { it.second })
}
