package app.jiujian

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.MonthDay

@Serializable
data class Experience(
    val organization: String,
    val role: String,
    val start: Long,
    val end: Long? = null,
    val education: Boolean = false
) {
    fun check() {
        require(organization.isNotBlank() && start in -365000..365000 && (end == null || end in start..365000L))
    }
}

@Serializable
data class Anniversary(val label: String, val day: Long) {
    fun next(today: LocalDate): LocalDate {
        val start = LocalDate.ofEpochDay(day)
        val md = MonthDay.from(start)
        val current = md.atYear(maxOf(today.year,start.year))
        return if (current < today) md.atYear(today.year + 1) else current
    }
    fun title(on: LocalDate): String {
        val years = on.year - LocalDate.ofEpochDay(day).year
        return if (years > 0) "$label · $years 周年" else label
    }
}

data class Occasion(val person: Person, val date: LocalDate, val title: String)

fun Book.anniversaries(from: LocalDate, through: LocalDate): List<Occasion> =
    people.values.filter { it.active }.flatMap { p ->
        p.anniversaries.mapNotNull { a ->
            val date = a.next(from)
            if (date > through) null else Occasion(p,date,a.title(date))
        } + p.family.mapNotNull { member ->
            val date = member.nextBirthday(from) ?: return@mapNotNull null
            if (date > through) null else Occasion(p,date,"${member.role} ${member.name} 的生日")
        }
    }.sortedBy { it.date }
