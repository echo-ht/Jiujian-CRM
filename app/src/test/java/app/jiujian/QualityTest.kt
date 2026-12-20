package app.jiujian

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class QualityTest {
    private val today = LocalDate.of(2026,12,13)

    @Test fun historicalSchemasKeepBasicDataAndRejectUnknownVersions() {
        fun read(v: Int) = codec.decodeFromString<DeviceData>("""{"book":{"version":$v,
            "people":{"a":{"id":"a","name":"林溪","interval":7}},
            "events":{"e":{"id":"e","personId":"a","day":20000,"kind":"通话","note":"旧记录"}}}}""").book.checkData()
        for (v in 1..8) {
            val book = read(v)
            assertEquals(8,book.version)
            assertEquals(20007L,book.profiles().single().due)
            assertEquals("旧记录",book.timeline().single().note)
        }
        for (v in listOf(0,9)) assertThrows(IllegalArgumentException::class.java) { read(v) }
    }

    @Test fun primaryContactKeepsOneCoherentPlanInEitherOrder() {
        val a = Person(id = "a",name = "小林",firstDue = 20200)
        val b = Person(id = "b",name = "林溪",interval = 7)
        val book = Book(people = listOf(a,b).associateBy { it.id })
            .record(Encounter(personId = "a",day = 20000,kind = "通话",note = ""))
        val weekly = book.combine(b,a).checkData().profiles().single()
        assertEquals(20007L,weekly.due)
        assertNull(weekly.person.firstDue)
        val once = book.combine(a,b).profiles().single()
        assertEquals(20200L,once.due)
        assertEquals(0,once.person.interval)
        val later = book.record(Encounter(personId = "b",day = 20200,kind = "见面",note = ""))
        assertEquals(20207L,later.combine(a,b).profiles().single().due)
    }

    @Test fun malformedRowsAndInvalidNestedDataNeverEnterPreview() {
        for (raw in listOf("姓名,name\nA,B","姓名\nA,B","姓名\n\"A\"B","姓名\nA\"B\"","姓名\n\"A",
            """[{"name":"A","interval":3651}]""","""[{"name":"A","interests":[" "]}]""",
            """[{"name":"A","anniversaries":[{"label":"相识","day":999999}]}]""")) {
            assertThrows(raw,IllegalArgumentException::class.java) { readContacts(raw) }
        }
        val p = Person(name = "A")
        assertThrows(IllegalArgumentException::class.java) { Book().addAll(listOf(p,p.copy(name = "B"))) }
    }

    @Test fun quotedCsvAndFoldedPhoneCardsPreserveValues() {
        val csv = "\uFEFF姓名,备注\r\n\"林,溪\",\"一行\r\n\"\"引号\"\"\" \r\n"
        val p = readContacts(csv).single()
        assertEquals("林,溪",p.name)
        assertEquals("一行\n\"引号\"",p.notes)
        val card = "BEGIN:VCARD\r\nFN:林溪\r\nitem1.TEL;TYPE=CELL:tel:+86130\r\n 12345678\r\nEND:VCARD"
        assertEquals("+8613012345678",readContacts(card).single().phone)
    }

    @Test fun giftsNeverSilentlyTruncateAmountsOrDates() {
        fun parse(s: String) = parsePhrase("收到礼物，$s",emptyList(),today)
        assertEquals("1200.50",parse("￥1,200.50").amount)
        assertEquals("1200",parse("1，200 元").amount)
        assertEquals("99",parse("99元").amount)
        for (text in listOf("￥19.999","-20元","12,34元","1000000000元")) {
            assertEquals("",parse(text).amount)
            assertTrue(parse(text).warning.contains("金额"))
        }
        val invalid = parse("9999-12-31")
        assertEquals(today,invalid.date)
        assertTrue(invalid.warning.contains("日期"))
        assertEquals(today,parse("1234天后").date)
    }

    @Test fun hostChangesDiscardCachedCredentials() {
        val c = Cloud(url = "https://example.org/users/",user = "lin",secret = "key",password = "passphrase",auto = true)
        val path = "https://EXAMPLE.org:443/friends"
        assertEquals(c.copy(url = path),c.withEndpoint(path))
        for (next in listOf("","https://example.org.evil.test","https://example.org:8443","http://example.org","https://")) {
            assertEquals(Cloud(url = next),c.withEndpoint(next))
        }
    }

    @Test fun batchOperationsAreAtomicAndPreserveCustomDates() {
        val a = Person(id = "a",name = "A",firstDue = 21000)
        val b = Person(id = "b",name = "B")
        val original = Book(people = listOf(a,b).associateBy { it.id })
        fun Book.change(action: BatchAction,value: String = "") = batch(people.values.toList(),action,value)
        val updated = original.change(BatchAction.STAR).change(BatchAction.TAG,"校友")
            .change(BatchAction.SEGMENT,"朋友").change(BatchAction.INTERVAL,"14")
        assertTrue(updated.people.values.all { it.favorite && it.tags == listOf("校友") && it.segment == "朋友" && it.interval == 14 })
        assertEquals(21000L,updated.people["a"]?.firstDue)
        val clean = updated.change(BatchAction.UNSTAR).change(BatchAction.REMOVE,"校友")
        assertTrue(clean.people.values.all { !it.favorite && it.tags.isEmpty() })
        assertThrows(IllegalArgumentException::class.java) { updated.batch(listOf(updated.people.getValue("a"),b),BatchAction.UNSTAR,"") }
        assertThrows(IllegalArgumentException::class.java) { updated.change(BatchAction.INTERVAL,"3651") }
        assertTrue(updated.people.values.all { it.favorite })
    }

    @Test fun allDirectoryOrdersAndCombinedFields() {
        val a = Person(id = "a",name = "Amy",created = 10,firstDue = 50,segment = "校友",tags = listOf("同城"),
            city = "南京",offers = listOf("设计"),needs = listOf("摄影"))
        val b = Person(id = "b",name = "Bob",created = 20,favorite = true)
        val rows = Book(people = mapOf("a" to a,"b" to b))
            .record(Encounter(personId = "a",day = 30,kind = "通话",note = "")).profiles().map(::DirectoryEntry)
        for (o in DirectoryOrder.entries) {
            val expected = if (o in setOf(DirectoryOrder.NEW,DirectoryOrder.STAR,DirectoryOrder.OLD)) b else a
            assertEquals(expected,o.sort(rows).first().profile.person)
        }
        assertTrue(a.matches("城市:南京 标签：同城 分类:校友 资源:设计 需求:摄影"))
        assertFalse(a.matches("姓名:amy 资源:摄影"))
    }

    @Test fun mutualContactsMatchGraphIncludingEqualNames() {
        val book = Book().addAll(listOf("a","b","c","d","e").map { Person(id = it,name = "同名") })
            .connect(Bond("a","d","朋友")).connect(Bond("a","c","同学")).connect(Bond("a","b","朋友"))
            .connect(Bond("b","d","同事")).connect(Bond("b","c","朋友")).connect(Bond("c","e","同事"))
        val graph = Relations(book)
        val neighbors = graph.neighbors("a").toSet()
        val mutual = book.mutualContacts(neighbors)
        for (id in neighbors) assertEquals(graph.common("a",id),mutual[id].orEmpty())
    }

    @Test fun largeGatheringRetainsHiddenRepliesAndExcludesThemFromAttendance() {
        val ids = (1..2000).map { it.toString() }
        val people = ids.associateWith { Person(id = it,name = "来宾$it",trashed = it == "1") }
        val plan = Encounter(personId = "1",others = ids.drop(1),day = today.toEpochDay(),kind = PARTY,note = "重聚",
            category = Category.TASK,replies = ids.associateWith { Reply.YES })
        val book = Book(people = people).record(plan).checkData()
        val visible = book.timeline().single()
        assertEquals(1999,visible.replies.size)
        assertFalse("1" in visible.replies)
        assertThrows(IllegalArgumentException::class.java) { book.finishMeeting(visible,ids,"",today) }
        val done = book.finishMeeting(visible,visible.participants,"",today).checkData()
        assertEquals(Reply.YES,done.events.getValue(plan.id).reply("1"))
        assertEquals(ids.drop(1),done.events.getValue(plan.meetingId()).participants)
    }
}
