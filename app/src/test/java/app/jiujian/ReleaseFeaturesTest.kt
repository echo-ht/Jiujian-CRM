package app.jiujian

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ReleaseFeaturesTest {
    @Test fun weeklyCountsDistinctPeopleAndHonorsManualDates() {
        val today = LocalDate.of(2026,1,1)
        val day = today.toEpochDay()
        val a = Person(name = "沈知夏",birthday = "01-07")
        val b = Person(name = "顾言",firstDue = day+2)
        var book = Book().save(a).save(b)
        for (delta in listOf(0,0,7,14)) {
            book = book.record(Encounter(personId = a.id,others = listOf(b.id),day = day-delta,kind = "见面",note = ""))
        }
        book = book.record(Encounter(personId = b.id,day = day-1,kind = "约见",note = "",category = Category.TASK,snooze = day+7))
        val rows = book.timeline()
        val report = weekly(book,book.profiles(rows),rows,today)
        assertEquals(listOf(0,0,0,2,0,0,0),report.daily)
        assertEquals(2,report.reached)
        assertEquals(2,report.previous)
        assertEquals(1,report.occasions)
        assertEquals(1,report.due)
        assertEquals(0,report.tasks)
        val plan = report.plans.single()
        assertEquals(a.id,plan.profile.person.id)
        assertEquals(day+7,plan.due)
        assertEquals(3,plan.samples)
    }

    @Test fun ignoresFutureTalksAndDoesNotInferFromRepeatedMessages() {
        val today = LocalDate.of(2025,12,29)
        val p = Person(name = "林溪")
        var book = Book().save(p)
        for (delta in listOf(-1,-1,-1,0,1)) {
            book = book.record(Encounter(personId = p.id,day = today.toEpochDay()+delta,kind = "消息",note = ""))
        }
        val report = weekly(book,book.profiles(),book.timeline(),today)
        assertTrue(report.plans.isEmpty())
        assertEquals(1,report.daily.sum())
        assertEquals(1,report.previous)
    }

    @Test fun batchIsAtomicSkipsNoOpsAndRejectsStaleSelections() {
        val a = Person(name = "顾言",tags = listOf("摄影"))
        val b = Person(name = "林溪",firstDue = 20000)
        val book = Book().save(a).save(b)
        val both = book.people.values.toList()
        val tagged = book.batch(both,BatchAction.TAG,"摄影")
        assertSame(both.first(),tagged.people[a.id])
        assertNotEquals(both.last().revision,tagged.people[b.id]!!.revision)
        assertThrows(IllegalArgumentException::class.java) { tagged.batch(both,BatchAction.STAR,"") }
        assertFalse(tagged.people.values.any { it.favorite })
        assertThrows(IllegalArgumentException::class.java) { book.batch(both,BatchAction.INTERVAL,"0") }
        val planned = book.batch(both,BatchAction.INTERVAL,"60")
        assertEquals(20000L,planned.people.getValue(b.id).firstDue)
        assertEquals(60,planned.people.getValue(a.id).interval)
    }

    @Test fun largeDirectorySearchAndFilteredBatch() {
        val people = (1..5000).associate { i ->
            "$i" to Person(id = "$i",name = "单明$i",city = if (i%10 == 0) "深圳" else "上海",tags = listOf("摄影"),
                firstDue = if (i == 9) 3 else null)
        }
        val book = Book(people = people)
        val index = book.profiles().map(::DirectoryEntry)
        val terms = searchTerms("姓名：sm 城市:深圳 摄影")
        val filtered = DirectoryOrder.NAME.sort(index).filter { it.matches(terms) }
        assertEquals(500,filtered.size)
        assertEquals("9",DirectoryOrder.DUE.sort(index).first().profile.person.id)
        val starred = book.batch(filtered.map { it.profile.person },BatchAction.STAR,"").checkData()
        assertEquals(500,starred.people.values.count { it.favorite })
        assertTrue(starred.people.values.all { it.favorite == (it.city == "深圳") })
    }

    @Test fun updatesUseNumericVersionsAndTokenStaysOutOfBook() {
        assertTrue(newer("v1.10.0","1.9.9"))
        assertFalse(newer("v1.0.0","1.0.0"))
        assertFalse(newer("v0.99.0","1.0.0"))
        assertThrows(IllegalArgumentException::class.java) { newer("v2.0.0-rc","1.0.0") }
        val data = DeviceData(updateToken = "test-only")
        val restored = decodeDeviceData(codec.encodeToString(DeviceData.serializer(),data).toByteArray())
        assertEquals(data.book,restored.book)
        assertTrue(restored.updateToken.isEmpty())
        assertFalse(codec.encodeToString(Book.serializer(),data.book).contains("test-only"))
    }

    @Test fun lockedNotificationsHideCounts() {
        val text = "3 人待联系"
        assertEquals(text,reminderText(text,false))
        assertEquals("打开久见查看今日提醒",reminderText(text,true))
    }

    @Test fun resourceSearchKeepsAllTopicsAndBoundsDenseResults() {
        val providers = List(600) { Person(name = "服务商$it",offers = listOf("摄影","绘画")) }
        val seeker = Person(name = "林溪",needs = listOf("绘画","摄影","摄 影"))
        val all = providers + seeker
        assertEquals(500,findMatches(all).size)
        assertTrue(findMatches(all,"无匹配").isEmpty())
        assertEquals(listOf("绘画","摄影"),findMatches(all,"服务商511").single().topics)
        assertEquals(500,findMatches(all,"林溪").size)
    }

    @Test fun lunarNewYearAndShortMonthAreConsistentAcrossDevices() {
        val today = LocalDate.of(2026,12,13)
        val spring = LocalDate.of(2027,2,6)
        val friend = Person(name = "林溪",birthday = "01-01",lunar = true)
        assertEquals(spring,Festival.SPRING.next(today,friend,today))
        assertEquals(spring,friend.nextBirthday(spring))
        assertEquals(spring.minusDays(1),LunarDates.next("12-30",today))
        assertEquals(LocalDate.of(2027,6,9),Festival.DRAGON.next(today,friend,today))
        assertEquals(LocalDate.of(2027,9,15),Festival.MOON.next(today,friend,today))
        assertEquals(LocalDate.of(2026,7,14),LunarDates.next("06-01",LocalDate.of(2025,7,25)))
    }

    @Test fun lunarTableHasContinuousYearsAndFullReminderCoverage() {
        for ((current,next) in lunarYears.zipWithNext()) {
            val (date,months) = current
            assertEquals(12,months.count { it > 0 })
            assertTrue(months.all { kotlin.math.abs(it) in 29..30 })
            assertEquals(LocalDate.parse(next.first),LocalDate.parse(date).plusDays(months.sumOf { kotlin.math.abs(it).toLong() }))
        }
        for (year in 2021..2050) for (month in 1..12) {
            val from = LocalDate.of(year,12,31)
            val due = requireNotNull(LunarDates.next(month.toString().padStart(2,'0')+"-30",from))
            assertTrue(due in from..from.plusDays(385))
        }
    }
}
