package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class ConnectionsTest {
    private val family = Relative("姐姐","顾言","02-29","在杭州")
    private val a = Person(id = "a",name = "张三",company = "云端",tags = listOf("跑团"),city = "深圳",
        family = listOf(family),interests = splitInterests("摄影， 跑步、摄影, "))

    @Test fun combinationsAndPinyin() {
        assertEquals(listOf("摄影","跑步"),a.interests)
        assertTrue(a.matches("zhangsan"))
        assertTrue(a.matches("姓名：ZS 城市:深圳 公司:云 标签:跑团 兴趣:摄影 家人:guYan"))
        assertFalse(a.matches("ZS 城市:杭州"))
        assertTrue(a.matches("姐姐 杭州"))
        assertTrue("单明".matchesName("shanming"))
        assertTrue("吕小华".matchesName("Lüxiaohua"))
        assertTrue("John 顾".matchesName("jg"))
        assertTrue(Encounter(personId = "a",day = 1,kind = "见面",note = "露营").matches("zs 露营",mapOf("a" to a)))
    }

    @Test fun migrationFamilyAndMerge() {
        val old = codec.decodeFromString<Book>("""{"version":5,"people":{"old":{"id":"old","name":"王"}}}""").checkData()
        assertEquals(8,old.version)
        assertTrue(old.people.getValue("old").family.isEmpty())
        val day = LocalDate.of(2025,2,28)
        val book = Book().save(a).save(Person(id = "b",name = a.name,interests = listOf("跑步","骑行"),family = listOf(family)))
        val combined = book.combine(book.people.getValue("a"),book.people.getValue("b")).checkData()
        assertEquals(listOf("摄影","跑步","骑行"),combined.people.getValue("a").interests)
        assertEquals("姐姐 顾言 的生日",combined.anniversaries(day,day).single().title)
        assertEquals(LocalDate.of(2028,2,29),family.nextBirthday(LocalDate.of(2027,3,1)))
        assertThrows(IllegalArgumentException::class.java) {
            Book().save(a.copy(family = listOf(family.copy(birthday = "02-30")))).checkData()
        }
        assertEquals(combined,codec.decodeFromString<Book>(codec.encodeToString(combined)).checkData())
    }

    @Test fun graphWithCyclesAndHiddenEdges() {
        var book = listOf("a","b","c","d","e","f","g").fold(Book()) { acc,id -> acc.save(Person(id = id,name = id)) }
            .connect(Bond("a","b","介绍人","被介绍人")).connect(Bond("b","c","朋友"))
            .connect(Bond("a","d","同学")).connect(Bond("d","b","朋友")).connect(Bond("e","f","同事"))
            .connect(Bond("c","e","朋友",deleted = true))
        val graph = Relations(book)
        assertEquals(listOf(4,2),graph.circles.map { it.size })
        assertEquals(1,graph.isolated)
        assertEquals(listOf("a","b","c"),graph.shortest("a","c"))
        assertEquals(listOf("b"),graph.common("a","c"))
        assertEquals("被介绍人",graph.label("b","a"))
        assertTrue(graph.shortest("a","f").isEmpty())
        book = book.save(book.people.getValue("b").copy(trashed = true))
        assertTrue(Relations(book).shortest("a","c").isEmpty())
        assertEquals(2,Relations(book).isolated)
    }

    @Test fun templatesStayLocalAndPreserveDraft() {
        assertTrue(presets.all { it.valid() })
        val template = RecordTemplate(title = "回顾",body = "{日期} 和{姓名}聊天")
        assertEquals("原文\n2026-01-02 和张三聊天",appendText("原文",template.render(a,LocalDate.of(2026,1,2))))
        assertFalse(template.copy(kind = "毕业").valid())
        val device = DeviceData(book = Book().save(a), templates = listOf(template),
            assistant = AssistantConfig(true,"https://example.org/chat","model","test-only"))
        assertEquals(device,codec.decodeFromString<DeviceData>(codec.encodeToString(device)))
        val export = codec.encodeToString(device.book)
        assertFalse(export.contains("test-only") || export.contains("回顾"))
        assertTrue(export.contains("姐姐"))
    }
}
