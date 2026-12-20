package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.Serializable

enum class Pace(val label: String) {
    LATE("已逾期"), SOON("七天内到期"), QUIET("久未联系"), FIRST("尚无互动"), STEADY("按计划"), RECENT("近期联系")
}

enum class GroupRule(val label: String) {
    ANY("不限"), DUE("该联系了"), TASK("有待办"), QUIET("久未联系"), NEW("新建档案"),
    FIRST("尚无互动"), MOMENT("生日或纪念日"), ACTIVE("常联系")
}

data class Rhythm(
    val profile: Profile, val pace: Pace, val gap: Long?, val recent: Int, val previous: Int,
    val tasks: Int, val upcoming: Boolean, val age: Long, val dueIn: Long?
) {
    val person get() = profile.person
    fun accepts(rule: GroupRule) = when (rule) {
        GroupRule.ANY -> true
        GroupRule.DUE -> dueIn != null && dueIn <= 0
        GroupRule.TASK -> tasks > 0
        GroupRule.QUIET -> gap != null && gap >= 90
        GroupRule.NEW -> age in 0L..29L
        GroupRule.FIRST -> gap == null
        GroupRule.MOMENT -> upcoming
        GroupRule.ACTIVE -> recent >= 3
    }
    val reason get() = when (pace) {
        Pace.LATE -> "超过计划 ${-dueIn!!} 天"
        Pace.SOON -> if (dueIn == 0L) "今天联系" else "$dueIn 天后联系"
        Pace.STEADY -> "距下次联系 $dueIn 天"
        Pace.FIRST -> "还没有互动记录"
        else -> if (gap == 0L) "今天联系过" else "上次互动在 $gap 天前"
    }
}

// One shared event counts once per active participant, regardless of the event owner.
fun rhythms(profiles: List<Profile>, timeline: List<Encounter>, today: LocalDate): List<Rhythm> {
    val day = today.toEpochDay()
    val stats = mutableMapOf<String,IntArray>()
    for (event in timeline) {
        val age = day - event.day
        val slot = when {
            event.pending -> 2
            event.category != Category.TALK -> continue
            age in 0..29 -> 0
            age in 30..59 -> 1
            else -> continue
        }
        for (id in event.participants) stats.getOrPut(id) { IntArray(3) }[slot]++
    }
    return profiles.map { profile ->
        val p = profile.person
        val gap = profile.latest?.let { day - it.day }
        val due = profile.due?.minus(day)
        val pace = when {
            due != null && due < 0 -> Pace.LATE
            due != null && due <= 7 -> Pace.SOON
            due != null -> Pace.STEADY
            gap == null -> Pace.FIRST
            gap >= 90 -> Pace.QUIET
            else -> Pace.RECENT
        }
        val counts = stats[p.id] ?: IntArray(3)
        val upcoming = p.nextBirthday(today)?.toEpochDay() in day..day+7 ||
            p.anniversaries.any { it.next(today).toEpochDay() <= day+7 } ||
            p.family.any { it.nextBirthday(today)?.toEpochDay() in day..day+7 }
        Rhythm(profile,pace,gap,counts[0],counts[1],counts[2],upcoming,day-p.created,due)
    }
}

@Serializable
data class SmartGroup(
    val id: String = uid(), val name: String, val rule: GroupRule = GroupRule.ANY,
    val tag: String = "", val city: String = "", val favorite: Boolean = false
) {
    fun matches(r: Rhythm) = r.accepts(rule) && (tag.isEmpty() || tag in r.person.tags) &&
        (city.isEmpty() || r.person.city == city) && (!favorite || r.person.favorite)

    val summary get() = listOf(rule.label,city,tag,if (favorite) "星标" else "").filter { it.isNotEmpty() }.joinToString(" · ")
}

data class AnnualReport(
    val months: List<Int>, val reach: List<Pair<String,Int>>, val newPeople: Int,
    val places: List<Pair<String,Int>>, val kinds: List<Pair<String,Int>>,
    val days: Int, val groupTalks: Int, val completed: Int, val taskCount: Int
) {
    val total get() = months.sum()
}

private fun List<String>.ranked() = groupingBy { it }.eachCount().toList()
    .sortedWith(compareByDescending<Pair<String,Int>> { it.second }.thenBy { it.first })

fun annualReport(timeline: List<Encounter>, year: Int): AnnualReport {
    val first = LocalDate.of(year,1,1)
    val range = first.toEpochDay() until first.plusYears(1).toEpochDay()
    val events = timeline.filter { it.day in range }
    val talks = events.filter { it.category == Category.TALK }
    val before = timeline.filter { it.category == Category.TALK && it.day < range.first }
        .flatMap { it.participants }.toHashSet()
    val reach = talks.flatMap { it.participants }.ranked()
    val months = MutableList(12) { 0 }
    for (event in talks) months[LocalDate.ofEpochDay(event.day).monthValue-1]++
    val tasks = events.filter { it.category == Category.TASK }
    return AnnualReport(months,reach,reach.count { it.first !in before },
        talks.map { it.location.trim() }.filter { it.isNotBlank() }.ranked(),talks.map { it.kind }.ranked(),
        talks.map { it.day }.distinct().size,talks.count { it.others.isNotEmpty() },tasks.count { it.done },tasks.size)
}
