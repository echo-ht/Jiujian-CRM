package app.jiujian

import org.junit.Assert.*
import org.junit.Test

class DirectoryTest {
    private val a = Person(id = "a",name = "叶青",phone = "+86 000-0000-0000",tags = listOf("同学"))
    private val b = Person(id = "b",name = "小叶",phone = "00000000000",city = "苏州")
    private val c = Person(id = "c",name = "陆溪")
    private val group = Encounter(personId = "a",others = listOf("b","c"),kind = "聚餐",note = "火锅",day = 10)
    private val base = Book().addAll(listOf(a,b,c)).connect(Bond("b","c","同事"))
        .record(group).record(Encounter(personId = "b",kind = "约见",category = Category.TASK,note = "看展",day = 12))

    @Test fun recycleKeepsHistoryAndSurvivesSync() {
        val hidden = base.save(base.people.getValue("b").copy(trashed = true))
        val synced = base.merge(hidden)
        assertEquals(2,synced.profiles().size)
        assertEquals(listOf("a","c"),synced.timeline().single().participants)
        assertTrue(synced.links("c").isEmpty())
        val edited = synced.record(synced.timeline().single().copy(note = "聚会"))
        val restored = edited.save(edited.people.getValue("b").copy(trashed = false)).merge(hidden)
        assertEquals(2,restored.timeline().size)
        assertEquals(3,restored.events.getValue(group.id).participants.size)
        assertEquals("同事",restored.links("c").single().role)
        assertEquals(1,restored.timeline().count { it.pending })
    }

    @Test fun hiddenEntryCanBeRecoveredAndPurgeWins() {
        val hidden = base.record(base.events.getValue(group.id).copy(trashed = true))
        assertEquals(1,hidden.timeline().size)
        val restored = hidden.record(hidden.events.getValue(group.id).copy(trashed = false))
        assertEquals(2,restored.merge(hidden).timeline().size)
        val erased = hidden.record(hidden.events.getValue(group.id).copy(deleted = true))
        assertEquals("",erased.merge(restored).events.getValue(group.id).note)
        assertEquals(1,erased.merge(base).timeline().size)
    }

    @Test fun mergeRelinksAndDeduplicatesGroupEvenWithOfflineUpdates() {
        val pair = base.duplicates().single()
        assertEquals("电话",pair.reason)
        val merged = base.combine(pair.right,pair.left).checkData()
        assertEquals(2,merged.profiles().size)
        val kept = merged.people.getValue("a")
        assertEquals(b.name,kept.name)
        assertTrue(a.name in kept.notes)
        assertEquals(a.tags,kept.tags)
        assertEquals("c",merged.links("a").single().other("a"))
        assertEquals(listOf("a","c"),merged.events.getValue(group.id).participants)
        val late = base.record(Encounter(personId = "b",kind = "红包",day = 15,category = Category.GIFT,note = "结婚"))
        assertEquals(merged.merge(late),late.merge(merged))
        assertEquals("a",late.merge(merged).timeline().first().personId)
    }

    @Test fun clearTextRoundTripsAndCreatesNewIds() {
        val row = a.copy(notes = "第一行, \"第二行\"\n\\；; 第三行",company = "=SUM(A1)",city = "上海")
        for (f in ContactFormat.entries) {
            val encoded = writeContacts(listOf(row,c),f)
            if (f == ContactFormat.CSV) assertTrue(encoded.contains("'=SUM(A1)"))
            val parsed = readContacts(encoded)
            assertEquals(2,parsed.size)
            val first = parsed.first()
            assertNotEquals(row.id,first.id)
            assertEquals(row.name,first.name)
            assertEquals(row.phone,first.phone)
            assertEquals(row.company,first.company)
            assertEquals(row.notes,first.notes)
            assertEquals(row.city,first.city)
        }
    }

    @Test fun conservativelySkipCollisionsAndRejectPartialFiles() {
        val plan = base.planImport(listOf(a.copy(name = "阿青"),c,Person(name = "小红"),Person(name = "小红")))
        assertEquals(1,plan.fresh.size)
        assertEquals(3,plan.conflicts.size)
        assertThrows(IllegalArgumentException::class.java) { readContacts("姓名,电话\n小红,123\n,456") }
        assertThrows(IllegalArgumentException::class.java) { readContacts("BEGIN:VCARD\nFN:Joe") }
        assertThrows(IllegalArgumentException::class.java) { readContacts("name\n\"unclosed") }
        assertEquals("李小红", readContacts("BEGIN:VCARD\nFN:李小\n 红\nEND:VCARD").single().name)
    }

    @Test fun schemaTwoStillOpens() {
        val old = """{"version":2,"people":{"a":{"id":"a","name":"老朋友"}}}"""
        assertEquals("老朋友",codec.decodeFromString<Book>(old).checkData().profiles().single().person.name)
    }
}
