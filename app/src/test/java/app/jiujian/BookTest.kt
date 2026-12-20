package app.jiujian

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class BookTest {
    private val friend = Person(name = "周岚", tags = listOf("大学"), created = 10, interval = 7)
    private val base = Book().save(friend)
    private val contact = base.people.getValue(friend.id)
    private fun event(day: Long) = Encounter(personId = friend.id, kind = "见面", day = day, note = "下周一起去书店")

    @Test fun cadenceFollowsLatestDayNotInsertionOrder() {
        assertEquals(17L, base.profiles().single().due)
        val changed = base.record(event(30)).record(event(15))
        assertEquals(37L, changed.profiles().single().due)
        assertEquals(listOf(30L,15L), changed.timeline().map { it.day })
        assertTrue(friend.matches("大学"))
        assertFalse(friend.matches("朋友"))
    }

    @Test fun oneTimePlanIsConsumedWhenCompleted() {
        val planned = base.save(contact.copy(firstDue = 18, interval = 0)).record(event(14))
        assertEquals(18L, planned.profiles().single().due)
        assertNull(planned.record(event(18)).profiles().single().due)
    }

    @Test fun birthdayHandlesLeapDayAndYearBoundary() {
        val p = friend.copy(birthday = "02-29")
        assertEquals("2027-02-28", p.nextBirthday(LocalDate.parse("2026-12-30")).toString())
        assertEquals("2028-02-29", p.nextBirthday(LocalDate.parse("2027-03-01")).toString())
    }

    @Test fun mergePreservesIndependentChangesAndIsIdempotent() {
        val a = base.record(event(50)).save(contact.copy(notes = "共同爱好"))
        val b = base.record(event(60))
        val merged = a.merge(b)
        assertEquals(b.merge(a), merged)
        assertEquals(merged, merged.merge(a))
        assertEquals(2, merged.timeline().size)
        assertEquals("共同爱好", merged.profiles().single().person.notes)
    }

    @Test fun tieBreakAndTombstonesAreDeterministic() {
        val a = base.copy(people = mapOf(friend.id to contact.copy(revision = "a")))
        val b = base.copy(people = mapOf(friend.id to contact.copy(revision = "b", name = "新名")))
        assertEquals("新名", b.merge(a).profiles().single().person.name)
        val e = event(100)
        val removed = base.record(e).let { it.record(it.events.getValue(e.id).copy(deleted = true)) }
        assertTrue(base.record(e).merge(removed).timeline().isEmpty())
        val gone = base.remove(contact).merge(b.record(e))
        assertTrue(gone.profiles().isEmpty())
        assertTrue(gone.events.isEmpty())
        assertFalse(gone.people.getValue(friend.id).name.isNotBlank())
    }
}
