package app.jiujian

import org.junit.Assert.*
import org.junit.Test

class RelationshipsTest {
    private val init = Book().save(Person(id = "a", name = "方", city = "上海", interval = 10, created = 5, extra = mapOf("擅长" to "设计")))
        .save(Person(id = "b", name = "安", interval = 7, created = 2))
    private val chat = Encounter(personId = "a", others = listOf("b"), day = 10, kind = "聚餐", note = "下次去书店", location = "西湖")
    private val task = Encounter(personId = "a", day = 13, kind = "我答应的", note = "发资料", category = Category.TASK)

    @Test fun upgradesV1WithoutMovingReminder() {
        val raw = """{"version":1,"people":{"a":{"id":"a","name":"方","interval":30,"created":1,"revision":"r"}},
            "events":{"e":{"id":"e","personId":"a","day":10,"kind":"见面","note":"旧记录","changed":12}}}"""
        val book = codec.decodeFromString<Book>(raw).checkData()
        assertEquals(8,book.version)
        assertEquals(Category.TALK, book.timeline().single().category)
        assertEquals(40L, book.profiles().single().due)
        assertThrows(IllegalArgumentException::class.java) { book.copy(version = 9).checkData() }
    }

    @Test fun oneSharedEntryAffectsBothCadencesAndCanBeEditedOnce() {
        val added = init.record(chat)
        val book = added.record(added.events.getValue(chat.id).copy(note = "咖啡馆"))
        assertEquals(1,book.timeline().size)
        assertEquals(setOf(17L,20L), book.profiles().map { it.due }.toSet())
        assertTrue(book.profiles().all { it.latest?.note == "咖啡馆" })
        assertTrue(book.timeline().single().matches("安 西湖",book.people))
        assertTrue(book.people.getValue("a").matches("设计 上海"))
    }

    @Test fun deletionOnOneDeviceKeepsOtherAttendee() {
        val book = init.record(chat).connect(Bond("a","b","朋友"))
        val removed = book.remove(book.people.getValue("a"))
        val merged = book.merge(removed)
        assertEquals(removed.merge(book),merged)
        assertEquals(listOf("b"),merged.timeline().single().participants)
        assertTrue(merged.links("b").isEmpty())
        assertTrue(merged.remove(merged.people.getValue("b")).merge(book).events.isEmpty())
    }

    @Test fun independentPromisesAndEditsConverge() {
        val first = init.record(task).record(chat.copy(day = 14))
        val current = first.events.getValue(task.id)
        assertTrue(current.pending)
        val done = first.record(current.copy(done = true))
        assertFalse(first.merge(done).events.getValue(task.id).pending)
        assertEquals(done,done.merge(first))
        assertThrows(IllegalArgumentException::class.java) { done.record(current) }
        assertEquals(24L,done.profiles().first { it.person.id == "a" }.due)
    }

    @Test fun ledgerIsExactAndSeparateFromContactFrequency() {
        assertEquals(101L, parseCents("1.01"))
        assertEquals("¥0.10",money(10))
        assertNull(parseCents("0.005"))
        assertNull(parseCents("-1"))
        val gift = task.copy(category = Category.GIFT, kind = "收到", cents = parseCents("888"))
        val book = init.record(gift).checkData()
        assertTrue(book.profiles().all { it.latest == null })
        assertThrows(IllegalArgumentException::class.java) { init.record(gift.copy(others = listOf("b"))).checkData() }
    }

    @Test fun inverseRolesReversibleAndEncrypted() {
        val book = init.connect(Bond("a","b","介绍人","被介绍人")).record(task).record(chat)
        val edge = book.links("b").single()
        assertEquals("被介绍人",edge.label("b"))
        assertEquals(book,CloudFile.decrypt(CloudFile.encrypt(book,"round-trip"),"round-trip"))
        val removed = book.connect(edge.copy(deleted = true))
        assertTrue(book.merge(removed).links("a").isEmpty())
        assertEquals("朋友",removed.connect(Bond("b","a","朋友")).merge(book).links("a").single().role)
    }
}
