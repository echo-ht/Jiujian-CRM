package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class UpgradeTest {
    private val a = Person(id = "a",name = "小林",segment = "同事",offers = listOf(" 摄影 ","UI 设计"),needs = listOf("摄影"))
    private val b = Person(id = "b",name = "张三",needs = listOf("摄影","ui设计","摄影"))
    private val base = Book().save(a).save(b)
    private val today = LocalDate.of(2026,12,30)

    @Test fun parseRelativeDatesAndMoney() {
        fun parse(s: String) = parsePhrase(s,listOf(a,b),today)
        val call = parse("明天提醒我给张三打电话")
        assertEquals(today.plusDays(1),call.date)
        assertEquals(Category.TASK,call.category)
        assertEquals(b,call.candidates.single())
        assertEquals("2027-01-08",parse("下周五约张三吃饭").date.toString())
        assertEquals("2026-12-27",parse("上周日和小林聚餐").date.toString())
        assertEquals("2026-12-20",parse("上上周日和小林聚餐").date.toString())
        assertEquals("2027-01-02",parse("3天后联系张三").date.toString())
        val gift = parse("昨天送给小林一个礼物 19.90元")
        assertEquals("19.90",gift.amount)
        assertEquals("送出",gift.kind)
        assertEquals(2,parse("2026-12-23和小林、张三聚餐").candidates.size)
        assertTrue(parse("2月30日见面").warning.isNotEmpty())
        assertTrue(parse("打电话").candidates.isEmpty())
    }

    @Test fun searchAndResourceDirection() {
        assertTrue(a.matches("分类:同事 资源:摄影"))
        assertTrue(b.matches("需求:摄影"))
        val match = findMatches(listOf(a,b)).single()
        assertEquals(a,match.provider)
        assertEquals(b,match.seeker)
        assertEquals(2,match.topics.size)
        assertTrue(findMatches(listOf(a,b.copy(trashed = true))).isEmpty())
        assertTrue(findMatches(listOf(a,b),"无关").isEmpty())
        val old = codec.decodeFromString<Book>("""{"version":7,"people":{"p":{"id":"p","name":"林"}}}""").checkData()
        assertEquals(8,old.version)
        assertTrue(old.people.getValue("p").offers.isEmpty())
        val merged = base.combine(base.people.getValue("a"),base.people.getValue("b"))
        assertTrue("ui设计" in merged.people.getValue("a").needs)
    }

    @Test fun giftFiltering() {
        val p = a.copy(interests = listOf("摄影","咖啡"),wishes = listOf("速写本","书签"),avoid = listOf("咖啡"))
        val last = Encounter(personId = p.id,kind = "送出",category = Category.GIFT,day = 0,note = "送了速写本")
        assertEquals(listOf("书签","摄影集"),presents(p,listOf(last)).map { it.name })
        assertEquals(3,presents(p,listOf(last.copy(kind = "收到"))).size)
    }

    @Test fun conflictIsPerRevisionAndIndependentOfClockSkew() {
        val p = base.people.getValue("a")
        val left = base.save(p.copy(phone = "123"))
        val right = base.save(p.copy(city = "海口"))
        val diff = assertThrows(ReviewRequired::class.java) { left.reconcile(right,base.tokens()) }.conflicts.single()
        assertTrue(diff.local.contains("123") && diff.remote.contains("海口"))
        val choice = mapOf(diff.key to Decision(diff,true))
        val merged = left.reconcile(right,base.tokens(),choice)
        assertEquals("123",merged.people.getValue("a").phone)
        assertEquals(merged,merged.merge(right))
        val changed = right.save(right.people.getValue("a").copy(city = "北京"))
        assertThrows(ReviewRequired::class.java) { left.reconcile(changed,base.tokens(),choice) }
        val clockBehind = right.copy(people = right.people + ("a" to right.people.getValue("a").copy(changed = 1L)))
        val resolved = base.reconcile(clockBehind,base.tokens())
        assertEquals("海口",resolved.people.getValue("a").city)
        assertEquals(resolved,resolved.merge(base))
        assertTrue(left.reconcile(base.remove(p),base.tokens()).people.getValue("a").deleted)
    }

    @Test fun conflictPresentationKeepsUserDefinedFieldNames() {
        val p = base.people.getValue("a")
        val changed = base.save(p.copy(extra = mapOf("photo" to "产品照","key" to "示例","day" to "12345")))
        val diff = assertThrows(ReviewRequired::class.java) { base.reconcile(changed,emptyMap()) }.conflicts.single()
        assertTrue(diff.remote.contains("photo 产品照"))
        assertTrue(diff.remote.contains("day 12345"))
    }

    @Test fun independentDecisionsForTaskAndBond() {
        val task = Encounter(personId = "a",day = 1,kind = "约见",category = Category.TASK,note = "见面")
        val common = base.record(task).connect(Bond("a","b","朋友"))
        val event = common.timeline().single()
        val bond = common.bonds.values.single()
        val x = common.record(event.copy(day = 2)).connect(bond.copy(role = "同事"))
        val y = common.record(event.copy(note = "看展")).connect(bond.copy(deleted = true))
        val diff = assertThrows(ReviewRequired::class.java) { x.reconcile(y,common.tokens()) }.conflicts
        assertEquals(2,diff.size)
        val result = x.reconcile(y,common.tokens(),diff.associate { it.key to Decision(it,it.key.startsWith("b")) })
        assertEquals("看展",result.timeline().single().note)
        assertEquals("同事",result.bonds.values.single().role)
    }

    @Test fun historyRoundTripAndRollback() {
        fun DeviceData.update(next: Book) = copy(book = next,versions = historyFor(next,"修改"))
        val before = DeviceData(book = base)
        val one = before.update(base.save(base.people.getValue("b").copy(notes = "更新")))
        val two = one.update(one.book.save(Person(name = "陈",id = "c")).connect(Bond("a","b","同事"))
            .record(Encounter(personId = "a",day = 1,kind = "见面",note = "散步")))
        val loaded = codec.decodeFromString<DeviceData>(codec.encodeToString(two))
        val old = loaded.version(loaded.versions.last().id)
        assertEquals(base,old)
        val rollback = loaded.book.restore(old)
        assertTrue(rollback.people.getValue("c").trashed)
        assertTrue(rollback.timeline().isEmpty())
        assertTrue(rollback.links("a").isEmpty())
        assertEquals("",rollback.people.getValue("b").notes)
        assertEquals(rollback,rollback.merge(loaded.book))
        assertEquals(loaded.book,loaded.update(rollback).let { it.version(it.versions.first().id) })
        assertTrue(two.update(two.book.remove(two.book.people.getValue("a"))).versions.isEmpty())
    }

    @Test fun limitHistoryAndProtectAttachments() {
        val disk = MediaStore(java.nio.file.Files.createTempDirectory("history").toFile())
        val photo = disk.add("sample".toByteArray(),"avatar.jpg",true)
        val old = base.save(base.people.getValue("a").copy(avatar = photo))
        val now = old.save(old.people.getValue("a").copy(avatar = null))
        var device = DeviceData(book = now,versions = DeviceData(book = old).historyFor(now,"头像"))
        disk.clean(now,device.retained())
        assertTrue(disk.exists(photo))
        repeat(21) { i ->
            val next = device.book.save(device.book.people.getValue("a").copy(notes = i.toString()))
            device = device.copy(book = next,versions = device.historyFor(next,"修改"))
        }
        assertEquals(20,device.versions.size)
        disk.clean(device.book,device.retained())
        assertFalse(disk.exists(photo))
    }
}
