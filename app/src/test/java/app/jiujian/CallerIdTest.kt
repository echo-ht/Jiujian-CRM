package app.jiujian

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

// Synthetic parser fixtures only. These unit tests never open a dialer or call a number.
class CallerIdTest {
    private val today = LocalDate.of(2026, 12, 13)
    private val day = today.toEpochDay()

    @Test
    fun normalizePhoneHandlesChinaInternationalAndIpPrefixes() {
        assertEquals("13812345678", normalizePhone("+86 138-1234-5678"))
        assertEquals("13812345678", normalizePhone("0086 138 1234 5678"))
        assertEquals("13812345678", normalizePhone("tel:1795113812345678"))
        assertEquals("13812345678", normalizePhone("013812345678"))
        assertEquals("02188886666", normalizePhone("+86-021-88886666"))
        assertEquals("02188886666", normalizePhone("+86 21 88886666"))
        assertEquals("01088886666", normalizePhone("0086 10 88886666"))
        assertEquals("057188886666", normalizePhone("+86 571 88886666"))
        assertEquals("4008886666", normalizePhone("+86 400 888 6666"))
        assertEquals("88886666", normalizePhone("8888-6666"))
        assertEquals("", normalizePhone("   "))
    }

    @Test
    fun personPhonesExtractsMultipleNumbersAndExtraPhoneFields() {
        val p = Person(
            name = "顾言",
            phone = "138-0013-8000，13900139000 / 138-0013-8000",
            extra = mapOf(
                "备用电话" to "021-66668888",
                "Work Phone" to "+86 18611112222",
                "邮箱" to "gu@example.com",
                "学校" to "复旦 2018"
            )
        )
        assertEquals(
            listOf("138-0013-8000", "13900139000", "021-66668888", "+86 18611112222"),
            personPhones(p)
        )
    }

    @Test
    fun matchCallerResolvesActiveContactWithRichBriefAndIgnoresDeletedOrTrashed() {
        val active = Person(
            id = "a",
            name = "林溪",
            segment = "同学",
            company = "设计工作室",
            city = "上海",
            phone = "+86 138-1234-5678",
            tags = listOf("摄影", "户外", "咖啡"),
            topics = "问问摄影展筹备进度"
        )
        val trashed = Person(id = "b", name = "回收站联系人", phone = "13900001111", trashed = true)
        val deleted = Person(id = "c", name = "已删除联系人", phone = "13700002222", deleted = true)
        val book = Book().addAll(listOf(active))
            .save(trashed)
            .save(deleted)
            .record(Encounter(personId = "a", day = day - 1, kind = "见面", note = "一起喝手冲咖啡"))
            .record(Encounter(personId = "a", day = day + 2, kind = "我答应的", note = "发一份展厅资料", category = Category.TASK))

        val card = matchCaller(book,"13812345678",today,includeBrief = true)!!
        assertEquals(listOf("a"),card.ids)
        assertEquals("林溪",card.name)
        assertEquals(4,card.details.size)
        assertTrue(card.details[1].contains("昨天"))
        assertTrue(card.details[3].contains("发一份展厅资料"))
        assertTrue(matchCaller(book,"13812345678",today)!!.details.isEmpty())
        assertNull(matchCaller(book,"13900001111",today))
        assertNull(matchCaller(book,"13700002222",today))
        assertNull(matchCaller(book,"110",today))
    }

    @Test fun noGuessForSharedPhonesOrCitySuffixes() {
        val a = Person(id="a",name="A",phone="13800001111",topics="Private",favorite=true)
        val b = Person(id="b",name="B",phone="+86 13800001111")
        val c = Person(id="c",name="C",extra=mapOf("座机" to "88886666"))
        val book = Book().addAll(listOf(a,b,c))
        val shared = matchCaller(book,"008613800001111",today,true)!!
        assertEquals(setOf("a","b"),shared.ids.toSet())
        assertTrue(shared.name.isBlank() && shared.details.isEmpty())
        assertEquals("2 位联系人共用此号码",CallerVisibility(true,false,true).display(shared,false).title)
        assertNull(matchCaller(book,"021-88886666"))
        assertEquals("C",matchCaller(book,"88886666")!!.name)
        assertNull(matchCaller(book,"+1 3800001111"))
    }

    @Test fun onlyOrdinaryNumbersAndExplicitFields() {
        val p = Person(extra=mapOf("hotel" to "12345678","分机" to "2301","电话备注" to "2025550136","学校" to "2018"))
        assertTrue(personPhones(p).isEmpty())
        for (invalid in listOf("Room 2301","2025550136 转 99","2025550136-99","*123#","abc1234567",
                "13800138000 13900139000","++8613812345678","2025550136;123","12345678901234567")) {
            assertNull(invalid,dialDigits(invalid))
        }
        assertEquals("13812345678",dialDigits("１３８ １２３４ ５６７８"))
        assertEquals("2025550136",dialDigits("(202) 555-0136"))
        assertEquals(listOf("202-555-0136"),personPhones(Person(phone="202-555-0136，2025550136")))
    }

    @Test fun screenStateChoosesOnlyTheMatchingNamePreferenceAndNeverShowsALockedBrief() {
        val card = CallerCard(listOf("a"),"A",listOf("private"))
        val values = listOf(false,true)
        for (name in values) for (lockName in values) for (brief in values) for (locked in values) {
            val display = CallerVisibility(name,lockName,brief).display(card,locked)
            val named = if (locked) lockName else name
            assertEquals(if (named) "A" else "久见联系人来电",display.title)
            assertEquals(if (brief && !locked) card.details else emptyList<String>(),display.details)
        }
    }

    @Test fun followupHasItsOwnNamePreference() {
        val card = CallerCard(listOf("a"),"A")
        assertEquals("通话已结束",followupTitle(card,false,false))
        assertEquals("通话已结束",followupTitle(card,true,true))
        assertEquals("刚与 A 通话",followupTitle(card,true,false))
        assertEquals("共用号码 · 请选择通话对象",followupTitle(CallerCard(listOf("a","b")),true,false))
    }
}
