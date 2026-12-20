package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

// Device-only, including derived fingerprints. Never part of SharedMemory or Book.
@Serializable
data class SelfProfile(val strengths: String = "",val resources: String = "",
                       val style: String = "",val pace: String = "") {
    internal fun fields() = listOf("擅长" to strengths,"长期资源" to resources,
        "沟通偏好" to style,"时间与风险偏好" to pace).filter { it.second.isNotBlank() }
}

@Serializable
enum class LessonType(val label: String) { WORKED("有效做法"), FAILED("失败教训"), CONDITIONAL("有条件适用") }

@Serializable
data class Lesson(val goal: String,val row: Int,val fingerprint: String,val day: Long,
                  val type: LessonType,val condition: String,val advice: String) {
    internal fun matches(g: StrategyGoal): Boolean {
        if (goal != g.id) return false
        val log = g.history.getOrNull(row) ?: return false
        return log.day == day && log.real() && log.digest() == fingerprint
    }
    internal fun excerpt() = "过往经验（${LocalDate.ofEpochDay(day)}，${type.label}，仅供参考）· ${condition} · $advice"
}

internal fun GoalLog.real() = Outcome.entries.any { it.label == kind }
internal fun GoalLog.digest() = codec.encodeToString(this).toByteArray().sha()

@Serializable
data class Wisdom(val profile: SelfProfile = SelfProfile(),val lessons: List<Lesson> = emptyList(),
                  val watched: Map<String,Watch> = emptyMap(),
                  val facts: List<ProfileFact> = emptyList(),val dismissedMatches: Set<String> = emptySet()) {
    internal fun put(g: StrategyGoal,row: Int,type: LessonType,condition: String,advice: String): Wisdom {
        val log = g.history[row]
        require(log.real() && condition.isNotBlank() && advice.isNotBlank())
        require(condition.length <= 120 && advice.length <= 300)
        val lesson = Lesson(g.id,row,log.digest(),log.day,type,condition.trim(),advice.trim())
        return copy(lessons = listOf(lesson)+lessons.filterNot { it.goal == g.id && it.row == row })
    }

    internal fun retained(goals: List<StrategyGoal>): Wisdom {
        val byId = goals.associateBy { it.id }
        return copy(lessons = lessons.filter { l -> byId[l.goal]?.let(l::matches) == true },
            watched = watched.filter { (id,w) -> byId[id]?.contact == w.contact })
    }

    internal fun relevant(g: StrategyGoal): List<Lesson> {
        val entries = lessons.filter { it.goal != g.id }
        val docs = entries.mapIndexed { i,l -> Evidence("",i.toString(),l.fingerprint,l.type.label,l.condition+" "+l.advice) }
        return rankEvidence(g.title+" "+g.resources+" "+g.success,docs).map { entries[it.evidence.source.toInt()] }
    }
}
