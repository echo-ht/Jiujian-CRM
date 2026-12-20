package app.jiujian

import java.time.LocalDate
import java.time.MonthDay
import java.util.UUID
import kotlinx.serialization.Serializable

const val PARTY = "聚会"
const val GREETING = "节日问候"

@Serializable
enum class Reply(val label: String) {
    PLANNED("待邀请"), SENT("已邀请"), NO("婉拒"), YES("确认")
}

fun Encounter.reply(id: String) = replies[id] ?: Reply.PLANNED
fun Encounter.meetingId() = UUID.nameUUIDFromBytes("meeting:$id".toByteArray()).toString()

// Save the task and the actual interaction together. Two offline confirmations
// of one event address the same interaction, even if the guest lists differ.
fun Book.finishMeeting(plan: Encounter, attendees: List<String>, detail: String, today: LocalDate): Book {
    require(plan.gathering && plan.pending && plan.day <= today.toEpochDay())
    require(attendees.isNotEmpty() && attendees.distinct() == attendees)
    val invited = plan.participants.toSet()
    require(attendees.all { it in invited && people[it]?.active == true })
    val talk = Encounter(id = plan.meetingId(),personId = attendees.first(),others = attendees.drop(1),
        kind = "见面",day = plan.day,location = plan.location,note = appendText(plan.note,detail.trim()))
    return record(plan.copy(done = true),today).generate(talk,today)
}

enum class Festival(val title: String,val lunar: String? = null) {
    SPRING("春节","01-01"), MOON("中秋","08-15"), DRAGON("端午","05-05"), NEW_YEAR("元旦"),
    BIRTHDAY("生日"), CUSTOM("自定义");

    fun next(today: LocalDate, person: Person, custom: LocalDate): LocalDate? = when (this) {
        BIRTHDAY -> person.nextBirthday(today)
        NEW_YEAR -> MonthDay.of(1,1).atYear(today.year).takeIf { it >= today } ?: LocalDate.of(today.year+1,1,1)
        CUSTOM -> custom
        else -> LunarDates.next(requireNotNull(lunar),today)
    }
}

fun greetingTask(person: Person,date: LocalDate,title: String,body: String,lead: Int): Encounter {
    val key = "greeting:${person.id}:${date}:${title.trim()}"
    return Encounter(id = UUID.nameUUIDFromBytes(key.toByteArray()).toString(),
        category = Category.TASK,kind = GREETING,personId = person.id,day = date.toEpochDay(),lead = lead,
        note = appendText(title.trim() + "问候",body.trim().replace("{姓名}",person.name)))
}

fun Book.addGreetings(tasks: List<Encounter>): Book {
    val rows = tasks.filter { it.id !in events }.distinctBy { it.id }
    require(rows.all { it.category == Category.TASK && it.kind == GREETING && people[it.personId]?.active == true })
    return copy(events = events + rows.associate { it.id to it.copy(revision = uid()) })
}
