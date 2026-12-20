package app.jiujian

import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class PlanningTest {
    private val today = LocalDate.of(2024,2,29)
    private val day = today.toEpochDay()
    private val book = listOf("a","b","c").fold(Book()) { b,id -> b.save(Person(id = id,name = id)) }
    private val plan = Encounter(personId = "a",others = listOf("b","c"),kind = PARTY,category = Category.TASK,
        note = "春游",day = day,replies = mapOf("a" to Reply.NO,"b" to Reply.YES,"c" to Reply.SENT))

    @Test fun readMixedCardFields() {
        val card = readCard("上海光影有限公司\n王 明\n产品经理\n手机：+86 138 １２３４ 5678\n微信号: foo_bar\ntest@company.example")
        assertEquals(CardFields("王明","上海光影有限公司","+8613812345678","foo_bar","test@company.example"),card)
        assertEquals("01012345678",readCard("电话 010-12345678").phone)
        assertEquals("",readCard("经理\n上海市\n123456").name)
        assertEquals("Alex Lee",readCard("Name: Alex Lee").name)
    }

    @Test fun oneSharedTalkOnlyForActualAttendees() {
        val scheduled = book.record(plan).checkData()
        val original = scheduled.timeline().single()
        val end = scheduled.finishMeeting(original,listOf("b","c"),"看花",today).checkData()
        assertTrue(end.events.getValue(original.id).done)
        val talk = end.timeline().single { !it.gathering }
        assertEquals(listOf("b","c"),talk.participants)
        assertEquals("春游\n看花",talk.note)
        assertNull(end.profiles().first { it.person.id == "a" }.latest)
        val remote = scheduled.finishMeeting(original,listOf("b"),"散步",today)
        assertEquals(2,end.merge(remote).checkData().events.size)
        assertThrows(IllegalArgumentException::class.java) { scheduled.finishMeeting(original,listOf("b"),"",today.minusDays(1)) }
        assertThrows(IllegalArgumentException::class.java) { scheduled.finishMeeting(original,listOf("d"),"",today) }
    }

    @Test fun rsvpsSurviveTrashAndMergeAndAreClearedOnDeletion() {
        val start = book.record(plan)
        val hidden = start.save(start.people.getValue("b").copy(trashed = true))
        val visible = hidden.timeline().single()
        assertFalse("b" in visible.replies)
        assertEquals(Reply.YES,hidden.record(visible.copy(note = "改期")).events.getValue(plan.id).reply("b"))
        val combined = start.combine(start.people.getValue("a"),start.people.getValue("b")).checkData()
        assertEquals(Reply.YES,combined.timeline().single().reply("a"))
        val removed = start.remove(start.people.getValue("b")).checkData()
        assertFalse("b" in removed.events.getValue(plan.id).replies)
        assertTrue(start.record(start.events.getValue(plan.id).copy(deleted = true)).events.getValue(plan.id).replies.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { book.record(plan.copy(replies = mapOf("d" to Reply.NO))).checkData() }
    }

    @Test fun upgradeAndEncoding() {
        val old = codec.decodeFromString<Book>("""{"version":6,"people":{"a":{"id":"a","name":"Lin"}},"events":{"t":{"id":"t","personId":"a","day":1,"kind":"见面","note":""}}}""").checkData()
        assertEquals(8,old.version)
        assertTrue(old.timeline().single().replies.isEmpty())
        val planned = book.record(plan)
        assertEquals(planned,codec.decodeFromString<Book>(codec.encodeToString(planned)).checkData())
    }

    @Test fun personalizedAndDeduplicatedGreetings() {
        val p = book.people.getValue("a")
        assertNull(Festival.BIRTHDAY.next(today,p,today))
        assertEquals(LocalDate.of(2025,1,1),Festival.NEW_YEAR.next(today,p,today))
        assertEquals(today,Festival.BIRTHDAY.next(today,p.copy(birthday = "02-29"),today))
        val tasks = book.people.values.map { greetingTask(it,today,"元宵","{姓名}，快乐！",3) }
        val schedules = book.addGreetings(tasks).checkData()
        assertEquals(3,schedules.timeline().size)
        assertTrue(schedules.timeline().all { it.remindOn(day-3) && !it.remindOn(day-4) })
        assertEquals("元宵问候\na，快乐！",schedules.events.getValue(tasks.first().id).note)
        assertEquals(schedules,schedules.addGreetings(tasks))
        assertEquals(3,schedules.merge(book.addGreetings(tasks)).events.size)
    }

    @Test fun paceHonorsExplicitPlans() {
        fun state(p: Person) = rhythms(listOf(Profile(p,null)),emptyList(),today).single()
        val friend = book.people.getValue("b")
        assertEquals(Signal.UNKNOWN,state(friend).signal())
        assertEquals(Signal.STAR,state(friend.copy(favorite = true)).signal())
        assertEquals(Signal.LATE,state(friend.copy(firstDue = day-1)).signal())
        assertEquals(Signal.DROP,state(friend).copy(previous = 2,gap = 40).signal())
        assertEquals(Signal.STABLE,state(friend.copy(firstDue = day+1)).copy(previous = 2,gap = 40).signal())
        assertEquals(Signal.QUIET,state(friend).copy(gap = 90).signal())
    }

    @Test fun monthlyCountsRespectLeapMonthAndSharedEvents() {
        val talk = Encounter(personId = "a",day = day,kind = "见面",note = "")
        val rows = listOf(talk.copy(day = day-29),talk.copy(day = day-28),talk.copy(others = listOf("b")),
            talk.copy(day = day+1),talk.copy(trashed = true),plan.copy(done = true))
        val stats = monthlyStats(rows,YearMonth.from(today))
        assertEquals(29,stats.daily.size)
        assertEquals(2,stats.total)
        assertEquals(2,stats.contacts.size)
        assertEquals(1,stats.first)
        assertEquals(1,stats.groups)
        assertEquals(1,stats.previous)
        assertEquals(1,stats.completed)
    }
}
