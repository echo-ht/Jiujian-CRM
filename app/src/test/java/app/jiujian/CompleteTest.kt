package app.jiujian

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CompleteTest {
    @get:Rule val temp = TemporaryFolder()
    private val now = LocalDate.of(2026,8,1)
    private val day = now.toEpochDay()
    private val lin = Person(id = "a",name = "林溪",phone = "12345",company = "设计工作室",city = "上海",
        wechat = "lin123",notes = "私人说明",tags = listOf("大学同学"))
    private val gu = Person(id = "b",name = "顾言")
    private val call = Encounter(id = "talk",personId = "a",day = day-2,kind = "通话",note = "讨论摄影展")
    private val group = call.copy(id = "group",others = listOf("b"),note = "别人的信息")
    private val book = Book().addAll(listOf(lin,gu)).record(call).record(group)

    @Test fun privateByDefaultEvenWhenGroupParticipantsAreInTrash() {
        val b = book.save(book.people.getValue("b").copy(trashed = true))
        val brief = contactBrief(lin,b.events.values.toList(),now)
        assertEquals(1,brief.group)
        assertEquals(1,brief.solo)
        assertEquals("talk",brief.clips.single().id)
        val input = Intention().preview(brief,now,emptySet())
        for (secret in listOf(lin.name,lin.phone,lin.company,lin.wechat,lin.notes,lin.city,call.note,group.note))
            assertFalse(input.contains(secret))
        val selected = Intention().preview(brief,now,setOf("talk","group"))
        assertTrue(call.note in selected)
        assertFalse(group.note in selected)
    }

    @Test fun trendsCountVisiblePastTalksAndExcludeGeneratedAdvice() {
        val all = listOf(call,group,call.copy(day = day-89),call.copy(day = day-90),
            call.copy(day = day-179),call.copy(day = day-180),call.copy(day = day+1),
            call.copy(trashed = true),call.copy(deleted = true),call.copy(category = Category.GIFT,kind = "我帮忙"),
            call.copy(category = Category.NOTE,note = ANALYSIS+"旧分析"),
            call.copy(category = Category.NOTE,note = Intention(response = STOP).feedback()))
        val b = contactBrief(lin,all,now)
        assertEquals(3,b.recent)
        assertEquals(2,b.previous)
        assertEquals(1,b.helped)
        assertEquals("联系增多",b.trend)
        assertTrue(b.lastFeedback!!.contains(STOP))
        assertFalse(b.clips.any { it.note.contains("旧分析") })
        assertEquals("记录有限",contactBrief(lin,emptyList(),now).trend)
    }

    private val reply = Json.parseToJsonElement("""{"quote":"摄影展","closeness":"依据不足","attitude":"可能在忙",
        "strength":"有场地","constraint":"时间短","exchange":"分工","question":"哪天方便",
        "action":"先询问","days":3,"casual":"最近好吗","direct":"聊一聊吗","fallback":"等对方主动"}""").jsonObject

    @Test fun invalidEvidenceOrDatesCannotBecomeDrafts() {
        assertEquals(3,parseAdvice(reply,call.note).days)
        assertThrows(IllegalArgumentException::class.java) { parseAdvice(reply,"没有提及") }
        for (bad in listOf(JsonPrimitive(91),JsonPrimitive(-2),JsonPrimitive("3"))) {
            assertThrows(IllegalArgumentException::class.java) { parseAdvice(JsonObject(reply + ("days" to bad)),call.note) }
        }
        val plain = Intention().preview(contactBrief(lin,listOf(call),now),now,emptySet())
        val unsupported = parseAdvice(JsonObject(reply + ("quote" to JsonPrimitive("互动"))),plain)
        assertTrue(unsupported.attitude.contains("依据不足"))
        val stopped = parseAdvice(reply,call.note+STOP)
        assertEquals(-1,stopped.days)
        assertTrue(stopped.casual.isEmpty() && stopped.direct.isEmpty())
        assertFalse(stopped.note(now,"感谢").contains("先询问"))
    }

    @Test fun localQueriesFilterEventsAndLeaveExistingFieldsIntact() {
        val past = call.copy(day = now.minusYears(1).toEpochDay(),kind = "聚餐")
        fun hits(query: String,talk: Encounter = call): Boolean {
            val request = peopleQuery(query,now,listOf("上海"),listOf(talk))
            return request.accepts(DirectoryEntry(Profile(lin,talk)))
        }
        assertTrue(hits("上海做设计的朋友"))
        assertTrue(hits("认识做设计的人吗"))
        assertTrue(hits("城市:上海 标签:大学"))
        assertTrue(hits("足迹：摄影"))
        assertFalse(hits("足迹：摄影",call.copy(trashed = true)))
        assertTrue(hits("上次和林溪聊了什么"))
        assertTrue(hits("去年一起吃过饭的人",past))
        assertFalse(hits("去年一起吃过饭的人"))
        assertTrue(hits("半年没联系的大学同学",past))
        assertFalse(hits("半年没联系的大学同学"))
    }

    @Test fun readOnlyVerificationChecksEveryObjectAndRetainedMedia() {
        val source = MediaStore(temp.newFolder())
        val ref = source.add("private".toByteArray(),"照片.jpg",true)
        val saved = book.save(book.people.getValue("a").copy(avatar = ref))
        val out = ByteArrayOutputStream()
        val pass = "vault-passphrase"
        PortableBackup.write(out,saved,pass,source)
        val raw = out.toByteArray()
        assertEquals(saved,PortableBackup.verify(raw.inputStream(),pass))
        assertThrows(Exception::class.java) { PortableBackup.verify(raw.inputStream(),"wrong") }
        assertThrows(Exception::class.java) { PortableBackup.verify((raw + 1.toByte()).inputStream(),pass) }
        raw[raw.lastIndex] = (raw.last().toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { PortableBackup.verify(raw.inputStream(),pass) }
        val versions = DeviceData(book = saved).historyFor(book,"去除头像")
        val current = DeviceData(book = book,versions = versions)
        assertTrue(checkLocal(current,source).contains("未发现"))
        assertTrue(checkLocal(current,MediaStore(temp.newFolder())).contains("照片.jpg"))
        assertEquals("private",source.read(ref).decodeToString())
    }

    @Test fun backupAgeAndChangesUseLastSuccessfulBaseline() {
        val data = DeviceData(book = book,logs = listOf(Operation("手动备份",false,""),
            Operation("自动备份",true,"",now.minusDays(32).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())))
        assertTrue(data.backupStatus(now,ZoneOffset.UTC).contains("32 天"))
        val local = book.save(book.people.getValue("a").copy(city = "北京"))
        val remote = book.save(book.people.getValue("a").copy(city = "深圳")).save(Person(name = "陈"))
        assertTrue(compareCopies(local,remote,book.tokens()).contains("云端 1 项，双方版本不同 1 项"))
    }
}
