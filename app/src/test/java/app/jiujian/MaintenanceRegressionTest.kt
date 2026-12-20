package app.jiujian

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

/** Maintenance regressions first reproduced on 57e7be1.
 *  Uses synthetic records and does not access the network, a device or a real vault.
 */
class MaintenanceRegressionTest {
    private val today = LocalDate.of(2026, 12, 17)
    private val day = today.toEpochDay()
    private val a = Person(id = "a", name = "小甲")
    private val b = Person(id = "b", name = "小乙")
    private val base = Book().save(a).save(b)

    private fun rewind(before: Book, after: Book): Book {
        val history = DeviceData(book = before).historyFor(after, "编辑资料")
        val snapshot = DeviceData(book = after, versions = history).version(history.first().id)
        assertEquals(before, snapshot)
        return after.restore(snapshot)
    }

    @Test fun pinningEarlierConsentCannotReverseLaterStop() {
        fun feedback(id: String, response: String, time: Long) = Encounter(
            id, a.id, day, "其他", Intention(response = response).feedback(),
            category = Category.NOTE, changed = time, revision = id
        )
        val resume = feedback("resume", RESUME_CONTACT, 2L)
        val rows = listOf(feedback("initial", STOP, 1L), resume, feedback("later", STOP, 3L))
        val before = base.copy(events = rows.associateBy { it.id }).checkData()
        assertFalse(a.id in StrategyIndex(before, StrategyDesk(), day).people)
        val after = before.record(resume.copy(pinned = true), today)
        assertTrue(contactBrief(a, after.events.values.toList(), today).contactPaused)
        assertFalse(a.id in StrategyIndex(after, StrategyDesk(), day).people)
    }

    @Test fun completeAfterRestoreKeepsOneVisibleSuccessor() {
        val first = Encounter("month", a.id, day, "我答应的", "回访",
            category = Category.TASK, cadence = Cadence.MONTHLY)
        fun finish(v: Book) = v.record(v.events.getValue(first.id).copy(done = true), today)
        val before = base.record(first, today)
        val restored = rewind(before, finish(before))
        assertTrue(restored.events.getValue(first.id).pending)
        val dates = finish(restored).timeline().filter { it.pending }.map { it.day }
        assertEquals(listOf(today.plusMonths(1).toEpochDay()), dates)
    }

    @Test fun restoredMeetingCanRecordCorrectedAttendance() {
        val before = base.record(Encounter("p", a.id, day, PARTY, "聚餐",
            others = listOf(b.id), category = Category.TASK), today)
        val plan = before.events.getValue("p")
        val completed = before.finishMeeting(plan, plan.participants, "已到场", today)
        val restored = rewind(before, completed)
        val pending = restored.events.getValue(plan.id)
        assertTrue(pending.pending)
        val corrected = restored.finishMeeting(pending, listOf(b.id), "重新核对", today)
        assertEquals(listOf(b.id), corrected.timeline().single { it.category == Category.TALK }.participants)
    }

    @Test fun cancellingQuoteDoesNotCancelTeamSearch() {
        val review = localChat("甲：需要摄影团队。\n我：明天发给你摄影报价。\n甲：摄影报价不用发了。", today)
        assertEquals("", review.fields[ChatPart.PROMISE])
        assertEquals("摄影团队", review.fields[ChatPart.NEED])
    }

    @Test fun rescheduleSurvivesCompactionWithOriginalPromise() {
        val filler = (1..400).joinToString("\n") { "甲：第"+it+"张图看起来不错。" }
        for (verb in listOf("改到", "改为", "改成")) {
            val correction = "我：报价"+verb+"下周一，数量和折扣还要再核对。"
            val raw = "我：明天发给你报价。\n"+correction+"\n"+filler
            val window = raw.contextWindow(CHAT_LIMIT)
            assertTrue(window.valid)
            assertTrue(verb, correction in window.text)
            assertEquals(localChat(raw, today).due, localChat(window.text, today).due)
        }
    }

    @Test fun restoredTasksSurviveSyncWithoutRevivingUserDeletions() {
        val task = Encounter("repeat",a.id,day,"我答应的","回访",
            category = Category.TASK,cadence = Cadence.WEEKLY)
        val before = base.record(task,today)
        fun finish(book: Book) = book.record(book.events.getValue(task.id).copy(done = true),today)
        val done = finish(before)
        val restored = rewind(before,done)
        val synced = restored.reconcile(done,done.tokens())
        val redone = finish(synced)
        assertEquals(1,redone.merge(finish(restored)).timeline().count { it.pending })
        assertEquals(1,redone.reconcile(synced,synced.tokens()).timeline().count { it.pending })
        val next = done.timeline().single { it.pending }
        for (manual in listOf(next.copy(trashed = true),next.copy(deleted = true))) {
            val deleted = done.record(manual,today)
            val retry = finish(deleted.restore(before))
            assertFalse(retry.timeline().any { it.pending })
            assertFalse(retry.canGenerate(next.id))
        }
    }

    @Test fun contactBoundaryAndNecessaryRemindersSurviveBackupAndRestore() {
        fun feedback(response: String) = Encounter(personId=a.id,day=day,kind="其他",
            category=Category.NOTE,note=Intention(response=response).feedback())
        val consent = feedback(RESUME_CONTACT)
        val stopped = base.save(base.people.getValue(a.id).copy(favorite=true,topics="占位"))
            .record(feedback(STOP)).record(consent).record(feedback(STOP))
        assertTrue(suggestions(stopped,today).isEmpty())
        val older = stopped.events.getValue(consent.id)
        val edited = stopped.record(older.copy(location="旧地点"))
        val restored = edited.restore(stopped)
        val saved = CloudFile.decrypt(CloudFile.encrypt(restored,"maintenance"),"maintenance")
        assertTrue(saved.events.values.toList().contactPaused())
        val due = saved.record(Encounter(personId=a.id,day=day,kind="其他",category=Category.TASK,note="到期"))
        val reminder = suggestions(due,today).single()
        assertTrue(reminder.paused)
        assertEquals(listOf("有待办需要跟进"),reminder.reasons)
        assertFalse(due.record(feedback(RESUME_CONTACT)).events.values.toList().contactPaused())
    }

    @Test fun correctionsKeepUnrelatedAndTentativeItems() {
        val start = "甲：需要装修团队。\n我：明天发给你合同。\n"
        val found = localChat(start + "甲：已经找到了。",today)
        assertEquals("",found.fields[ChatPart.NEED])
        assertEquals(day+1,found.due)
        for (end in listOf("甲：可能不需要装修团队了。","甲：取消吧。","乙：已经找到装修团队了。")) {
            val review = localChat(start+end,today)
            assertEquals("装修团队",review.fields[ChatPart.NEED])
            assertEquals(day+1,review.due)
        }
    }

    @Test fun portableSizeIncludesEnvelopeAndPreservesLegacyDefaults() {
        val book = base.record(Encounter(personId=a.id,day=day,kind="见面",note="中文🙂"))
        val bytes = CloudFile.encrypt(book,"maintenance")
        assertEquals(bytes.size.toLong(),CloudFile.size(book))
        assertEquals(book,CloudFile.decrypt(bytes,"maintenance"))
        val json = CloudFile.decryptBytes(bytes,"maintenance","JIUJIAN1".toByteArray()).decodeToString()
        assertTrue("\"created\"" in json && "\"version\":8" in json)
        checkBackupSize(BACKUP_LIMIT.toLong())
        assertThrows(BackupTooLarge::class.java) { checkBackupSize(BACKUP_LIMIT+1L) }
    }
}
