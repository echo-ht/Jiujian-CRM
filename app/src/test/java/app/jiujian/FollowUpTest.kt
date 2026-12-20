package app.jiujian

import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class FollowUpTest {
    private val today = LocalDate.of(2026,1,31)
    private val day = today.toEpochDay()
    private val person = Person(name = "安")
    private val task = Encounter(personId = person.id,day = day,kind = "约见",category = Category.TASK,
        note = "回访",lead = 3,cadence = Cadence.MONTHLY)
    private val book = Book().save(person).record(task)
    private val item = book.timeline().single()

    @Test fun recurringCompletionConvergesAndPreservesMonthEnds() {
        val a = book.record(item.copy(done = true),today)
        val b = book.record(item.copy(done = true),today)
        val merged = a.merge(b).checkData()
        assertEquals(2,merged.timeline().size)
        assertEquals(merged,b.merge(a))
        val feb = merged.timeline().single { it.pending }
        assertEquals(today.plusMonths(1).toEpochDay(),feb.day)
        assertEquals(3,feb.lead)
        val mar = merged.record(feb.copy(done = true),today.plusMonths(1)).timeline().single { it.pending }
        assertEquals(today.plusMonths(2).toEpochDay(),mar.day)
        assertEquals(1,merged.record(merged.events.getValue(item.id).copy(note = "edited")).timeline().count { it.pending })
        val tombstone = merged.record(feb.copy(deleted = true))
        assertFalse(tombstone.merge(a).timeline().any { it.pending })
    }

    @Test fun skipsMissedCyclesAndRestoresLeapDay() {
        val leap = LocalDate.of(2024,2,29)
        val yearly = item.copy(day = leap.toEpochDay(),cadence = Cadence.YEARLY)
        val next = yearly.following(leap)
        assertEquals(leap.plusYears(1).toEpochDay(),next.day)
        assertEquals(leap.plusYears(4).toEpochDay(),next.following(leap.plusYears(3)).day)
        assertEquals(day+35,item.copy(cadence = Cadence.WEEKLY).following(today.plusDays(28)).day)
        assertEquals(day+2,item.copy(cadence = Cadence.DAILY).following(today.plusDays(1)).day)
    }

    @Test fun reminderDoesNotChangeDeadline() {
        assertFalse(item.remindOn(day-4))
        assertTrue(item.remindOn(day-3))
        val sleeping = item.copy(snooze = day+1)
        assertFalse(sleeping.remindOn(day))
        assertTrue(sleeping.remindOn(day+1))
        assertEquals(day,sleeping.day)
        assertNull(sleeping.following(today).snooze)
        assertFalse(item.copy(trashed = true).remindOn(day))
        assertThrows(IllegalArgumentException::class.java) { book.record(item.copy(lead = -1)) }
    }

    @Test fun loanAmountsNeverEnterGiftTotals() {
        val sent = Encounter(personId = person.id,day = day-1,category = Category.GIFT,kind = "送出",cents = 500,note = "花")
        val loan = sent.copy(id = uid(),kind = "借出",cents = 3000,repayBy = day)
        val got = sent.copy(id = uid(),kind = "收到",cents = 700)
        val result = book.record(sent).record(loan).record(got).checkData()
        assertEquals(Ledger(500,700,3000,0,1,0,1),ledger(result.timeline(),day))
        val returned = result.record(result.events.getValue(loan.id).copy(settled = day))
        assertEquals(Ledger(500,700,0,0,0,1,0),ledger(returned.timeline(),day))
        assertThrows(IllegalArgumentException::class.java) { book.record(loan.copy(repayBy = day-2)) }
        assertThrows(IllegalArgumentException::class.java) { book.record(sent.copy(settled = day)) }
    }

    @Test fun suggestionRankingUsesRecentSlumpAndHidesTrash() {
        val p = Person(name = "甲",birthday = "01-31")
        val q = Person(name = "乙")
        val hidden = Person(name = "丙",birthday = "01-31",trashed = true)
        val talk = Encounter(personId = q.id,day = day-31,kind = "电话",note = "")
        val history = book.save(p).save(q).save(hidden).record(talk).record(talk.copy(id = uid(),day = day-59))
        assertEquals(listOf(p.id,person.id,q.id),suggestions(history,today).map { it.person.id })
        val paused = history.record(item.copy(snooze = day+1))
        assertEquals(listOf(p.id,q.id),suggestions(paused,today).map { it.person.id })
    }

    @Test fun dailyBackupAndLogsStayOnDevice() {
        val zone = ZoneOffset.UTC
        val plan = BackupPlan("content://test","example-private",today.atStartOfDay(zone).toInstant().toEpochMilli())
        assertFalse(plan.due(today,zone))
        assertTrue(plan.due(today.plusDays(1),zone))
        assertFalse(plan.copy(pending = false).due(today.plusDays(1),zone))
        var local = DeviceData(book = book,automatic = plan)
        repeat(34) { local = local.logged("同步",true,it.toString()) }
        assertEquals(30,local.logs.size)
        assertEquals("33",local.logs.first().detail)
        assertEquals("4",local.logs.last().detail)
        assertFalse(codec.encodeToString(local.book).contains(plan.password))
        assertEquals(local,codec.decodeFromString<DeviceData>(codec.encodeToString(local)))
    }

    @Test fun v4TasksRemainOneOff() {
        val raw = """{"version":4,"people":{"p":{"id":"p","name":"安"}},"events":{"e":{"id":"e","personId":"p","day":12,"kind":"约见","category":"TASK","note":"聊聊"}}}"""
        val upgraded = codec.decodeFromString<Book>(raw).checkData()
        assertEquals(8,upgraded.version)
        val single = upgraded.timeline().single()
        assertEquals(Cadence.NONE,single.cadence)
        assertEquals(1,upgraded.record(single.copy(done = true)).events.size)
    }
}
