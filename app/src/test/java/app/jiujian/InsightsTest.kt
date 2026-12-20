package app.jiujian

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class InsightsTest {
    private val today = LocalDate.of(2026,1,2)
    private val day = today.toEpochDay()
    private val p = Person(name = "甲",city = "杭州",tags = listOf("同学"),favorite = true,created = day-29)
    private val q = Person(name = "乙",created = day-30,firstDue = day-1)
    private val base = Book().save(p).save(q)
    private fun talk(age: Long,group: Boolean = false) = Encounter(personId = p.id,
        others = if (group) listOf(q.id) else emptyList(),day = day-age,kind = "见面",note = "",location = "公园")
    private fun Book.stats() = rhythms(profiles(),timeline(),today).associateBy { it.person.id }

    @Test fun windowsAndDynamicGroupMembership() {
        var book = base
        for (d in listOf(0L,1L,29L,30L,59L,60L)) book = book.record(talk(d,d == 29L))
        val stats = book.stats()
        val a = stats.getValue(p.id)
        val b = stats.getValue(q.id)
        assertEquals(3,a.recent)
        assertEquals(2,a.previous)
        assertEquals(1,b.recent)
        assertEquals(Pace.LATE,b.pace)
        assertTrue(a.accepts(GroupRule.NEW))
        assertFalse(b.accepts(GroupRule.NEW))
        val group = SmartGroup(name = "朋友",rule = GroupRule.ACTIVE,city = "杭州",favorite = true,tag = "同学")
        assertTrue(group.matches(a))
        assertFalse(group.copy(city = "上海").matches(a))
        assertFalse(group.copy(tag = "同事").matches(a))
        assertFalse(group.matches(b))
        val trashed = book.record(book.timeline().first().copy(trashed = true))
        assertFalse(group.matches(trashed.stats().getValue(p.id)))
    }

    @Test fun plansTakePriorityButQuietRuleStillMatches() {
        val book = base.record(talk(90))
        assertEquals(Pace.QUIET,book.stats().getValue(p.id).pace)
        val planned = book.save(book.people.getValue(p.id).copy(interval = 120))
        val rhythm = planned.stats().getValue(p.id)
        assertEquals(Pace.STEADY,rhythm.pace)
        assertTrue(rhythm.accepts(GroupRule.QUIET))
        val now = book.save(book.people.getValue(p.id).copy(interval = 90))
        assertTrue(now.stats().getValue(p.id).accepts(GroupRule.DUE))
        assertEquals(Pace.SOON,now.stats().getValue(p.id).pace)
    }

    @Test fun tasksAndDatesAndHiddenParticipants() {
        val event = talk(-1,true).copy(category = Category.TASK)
        val book = base.record(event).save(base.people.getValue(p.id).copy(birthday = "01-09"))
        val a = book.stats().getValue(p.id)
        assertTrue(a.accepts(GroupRule.MOMENT))
        assertTrue(a.accepts(GroupRule.FIRST))
        assertTrue(a.accepts(GroupRule.TASK))
        assertEquals(1,book.stats().getValue(q.id).tasks)
        val done = book.record(book.timeline().single().copy(done = true))
        assertFalse(done.stats().getValue(p.id).accepts(GroupRule.TASK))
        val hidden = done.save(done.people.getValue(q.id).copy(trashed = true))
        assertFalse(hidden.stats().containsKey(q.id))
    }

    @Test fun annualMetricsSeparateSharedEncountersAndPeople() {
        val book = base.record(talk(2)).record(talk(1,true)).record(talk(0))
            .record(talk(1).copy(trashed = true)).record(talk(1).copy(category = Category.TASK,done = true))
        val report = annualReport(book.timeline(),2026)
        assertEquals(2,report.total)
        assertEquals(1,report.groupTalks)
        assertEquals(2,report.days)
        assertEquals(1,report.newPeople)
        assertEquals(2,report.reach.size)
        assertEquals(p.id to 2,report.reach.first())
        assertEquals(2,report.months.first())
        assertEquals(1,report.completed)
        assertEquals(listOf("公园" to 2),report.places)
        assertEquals(1,annualReport(book.timeline(),2025).months.last())
        assertEquals(0,annualReport(book.timeline(),2024).total)
    }
}
