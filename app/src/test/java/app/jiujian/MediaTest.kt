package app.jiujian

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaTest {
    @get:Rule val temp = TemporaryFolder()
    private val pass = "test-backup-password"
    private val data = "some private content".toByteArray()

    @Test fun encryptedBundleRestoresAllObjectsAndRejectsDamage() {
        val store = MediaStore(temp.newFolder())
        val photo = store.add(data,"face.jpg",true)
        val doc = store.add(data,"合同.txt",false)
        assertNotEquals(photo.id,doc.id)
        val person = Person(name = "小林",avatar = photo)
        val book = Book().save(person).record(Encounter(personId = person.id,day = 1,kind = "通话",
            note = "",files = listOf(doc,photo))).checkData()
        assertTrue(book.timeline().single().matches("合同 小林",book.people))
        val plain = writeContacts(book.people.values.toList(),ContactFormat.JSON)
        assertFalse(plain.contains(photo.key))
        assertNull(readContacts(plain).single().avatar)
        val bytes = ByteArrayOutputStream().also { PortableBackup.write(it,book,pass,store) }.toByteArray()
        assertFalse(bytes.decodeToString().contains("some private content"))
        assertFalse(bytes.decodeToString().contains(doc.name))
        val disk = MediaStore(temp.newFolder())
        assertEquals(book,PortableBackup.read(bytes.inputStream(),pass,disk))
        for (ref in book.media()) assertArrayEquals(data,disk.read(ref))
        assertThrows(Exception::class.java) { PortableBackup.read(bytes.copyOf(bytes.size-1).inputStream(),pass,disk) }
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { PortableBackup.read(bytes.inputStream(),pass,disk) }
        for (ref in book.media()) assertArrayEquals(data,disk.read(ref))
        assertThrows(Exception::class.java) { PortableBackup.read(CloudFile.encrypt(book,pass).inputStream(),pass,disk) }
        val old = Book(version = 3).save(Person(name = "旧资料"))
        assertEquals(old.checkData(),PortableBackup.read(CloudFile.encrypt(old,pass).inputStream(),pass,disk))
    }

    @Test fun oversizedCloudBookStillHasACompletePortableBackup() {
        val store = MediaStore(temp.newFolder())
        val ref = store.add(data,"附件.txt",false)
        val note = "回访".repeat(30000)
        val people = List(96) { Person(name="样例$it",notes=note) }
        val book = Book().addAll(people).record(Encounter(personId=people.first().id,day=10,
            kind="通话",note="核对",files=listOf(ref)))
        assertTrue(CloudFile.size(book) in (BOOK_LIMIT+1L)..BACKUP_LIMIT.toLong())
        val file = temp.newFile()
        file.outputStream().use { PortableBackup.write(it,book,pass,store) }
        val restored = MediaStore(temp.newFolder())
        assertEquals(book,file.inputStream().use { PortableBackup.read(it,pass,restored) })
        assertArrayEquals(data,restored.read(ref))
        val tooLarge = book.addAll(people.map { it.copy(id=uid()) })
        val empty = ByteArrayOutputStream()
        assertThrows(BackupTooLarge::class.java) { PortableBackup.write(empty,tooLarge,pass,store) }
        assertEquals(0,empty.size())
    }

    @Test fun retainTrashAndClearPermanentlyRemovedMedia() {
        val disk = MediaStore(temp.newFolder())
        val ref = disk.add(data,"dir/file.txt",false)
        val p = Person(name = "小林")
        val book = Book().save(p).record(Encounter(personId = p.id,day = 1,kind = "通话",
            note = "",files = listOf(ref),trashed = true))
        disk.clean(book)
        assertTrue(disk.exists(ref))
        val event = book.events.values.single()
        assertThrows(IllegalArgumentException::class.java) { book.record(event.copy(files = List(10) { ref })).checkData() }
        assertThrows(IllegalArgumentException::class.java) { ref.copy(id = "../bad").check() }
        val after = book.record(event.copy(deleted = true)).checkData()
        assertTrue(after.media().isEmpty())
        disk.clean(after)
        assertFalse(disk.exists(ref))
    }

    @Test fun anniversariesRespectLeapDaysStartAndVisibility() {
        val day = LocalDate.of(2024,2,29)
        val a = Anniversary("入职",day.toEpochDay())
        val p = Person(name = "林",history = listOf(Experience("晨光","设计师",a.day)),anniversaries = listOf(a))
        val book = Book().save(p).checkData()
        assertTrue(p.matches("设计 晨光 入职"))
        assertTrue(book.anniversaries(day.minusYears(1),day.minusDays(1)).isEmpty())
        val next = day.plusYears(1)
        val occasion = book.anniversaries(next,next).single()
        assertEquals("入职 · 1 周年",occasion.title)
        assertEquals(next.plusYears(1),a.next(next.plusDays(1)))
        assertEquals(day.plusYears(4),a.next(day.plusYears(3).plusDays(1)))
        assertTrue(book.save(book.people.getValue(p.id).copy(trashed = true)).anniversaries(next,next).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { Experience("单位","",5,4).check() }
    }
}
