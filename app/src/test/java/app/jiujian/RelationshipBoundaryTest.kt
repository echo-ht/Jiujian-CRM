package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.encodeToString
import org.junit.Test
import org.junit.Assert.*

class RelationshipBoundaryTest {
    private val date = LocalDate.of(2026,12,16)
    private val day = date.toEpochDay()
    private val a = Person(id="a", name="张总", changed=1)
    private val b = Person(id="b", name="李工", changed=2, offers=listOf("装修"))
    private val book = Book(people = mapOf(a.id to a,b.id to b))
    private val source = Encounter(personId="a",day=day,kind="消息",note="准备在深圳开分公司")
    private val stored = book.record(source)
    private val row = stored.events.getValue(source.id)
    private val fact = row.localFact().copy(text="手动核对过的筹备进度",state=FactState.CONFIRMED)
    private val data = DeviceData(book=stored,strategy=StrategyDesk(wisdom=Wisdom().keepFact(stored,fact)))
    @Test fun restoreContactWithIntactSource() {
        val trash = data.copy(book=stored.save(a.copy(trashed=true))).pruneFacts()
        assertFalse(fact.valid(trash.book))
        val restored = trash.copy(book=trash.book.save(trash.book.people.getValue(a.id).copy(trashed=false))).pruneFacts()
        assertEquals(row,restored.book.events.getValue(row.id))
        assertTrue(fact.valid(restored.book))
        assertTrue("restored facts: "+restored.strategy.wisdom.facts, fact in restored.strategy.wisdom.facts)
    }
    @Test fun changingFavoriteAloneShouldNotUndoDismissal() {
        val matches = book.copy(people=mapOf("a" to a.copy(needs=listOf("装修"),offers=listOf("摄影")),
                                             "b" to b.copy(needs=listOf("摄影"))))
        val first = introductions(matches,StrategyDesk(),day).single()
        val desk = StrategyDesk(wisdom=Wisdom(dismissedMatches=setOf(first.token)))
        val edited = matches.save(matches.people.getValue("a").copy(favorite=true))
        val next = introductions(edited,desk,day).single()
        assertTrue("hidden ${first.seeker.name} needs ${first.need}, now showing ${next.seeker.name} needs ${next.need}",next.token in desk.wisdom.dismissedMatches)
    }
    @Test fun skipAcknowledgementBeforePromise() {
        val draft = localChat("我：收到。\n张总：那拜托了。\n我：明天发给你报价",date)
        assertEquals("明天发给你报价", draft.fields[ChatPart.PROMISE])
        assertEquals(day+1,draft.due)
    }
    @Test fun questionIsNotPromise() {
        val draft = localChat("我：明天方便吗？",date)
        assertEquals("suggested due: ${draft.due}","",draft.fields[ChatPart.PROMISE])
        assertNull(draft.due)
    }
    @Test fun excludeSelfFromContactUpdate() {
        val draft = localChat("我：最近刚入职。\n张总：我最近升职了。",date)
        assertEquals("张总：我最近升职了",draft.fields[ChatPart.UPDATE])
    }
    @Test fun resolvedNeedDoesNotBecomeIntroduction() {
        val draft = localChat("张总：找到装修团队了",date)
        val fields = draft.chosen(setOf(ChatPart.NEED))
        if (fields.isEmpty()) return
        val updated = ChatImport(a,false,day,fields,null,day).apply(book)
        val results = introductions(updated,StrategyDesk(),day)
        assertTrue("saved ${updated.people.getValue(a.id).needs}, matches: ${results.map{ it.reason }}",results.isEmpty())
    }
    @Test fun ignoresTimeBeforeSpeakerName() {
        assertEquals("张总",localChat("09:30\n张总：你好",date).name)
    }
    @Test fun purgingOneParticipantCannotTurnGroupIntoPrivateEvidence() {
        val group = source.copy(others=listOf(b.id),note="李工最近升职，张总表示祝贺")
        val trash = book.record(group).save(b.copy(trashed=true))
        assertTrue(trash.dossierRows(a.id,day).isEmpty())
        val after = trash.remove(trash.people.getValue(b.id)).checkData()
        val rows = after.dossierRows(a.id,day)
        val index = StrategyIndex(after,StrategyDesk(),day)
        val goal = StrategyGoal("设计","签单",day,day+30,contact=a.id)
        val evidence = index.evidence(goal,false).filter { it.text == group.note }
        val preview = if (rows.isEmpty()) "" else dossierInput(rows)
        assertTrue("dossier preview: $preview, strategy evidence: ${evidence.map{it.text}}",
            rows.isEmpty() && evidence.isEmpty())
    }
    @Test fun pinOnlyShouldPreserveVerifiedSummary() {
        val updated = stored.record(row.copy(pinned=true))
        assertEquals(row.note,updated.events.getValue(row.id).note)
        val kept = data.copy(book=updated).pruneFacts().strategy.wisdom.facts
        assertTrue("after pinning: $kept",fact in kept)
    }
    @Test fun explicitNextYearCannotProducePastDue() {
        val draft = localChat("我：明年1月5日发给你报价",date)
        val due = draft.due?.let { LocalDate.ofEpochDay(it) }
        assertEquals(LocalDate.of(2027,1,5),due)
    }

    @Test fun oldFactsMigrateOnlyAgainstTheExactOldSource() {
        val stamp = listOf(row.revision,row.day,row.category,row.kind,row.note).joinToString("\u0000").toByteArray().sha()
        val legacy = fact.copy(refs=listOf(fact.refs.single().copy(stamp=stamp)))
        val old = data.copy(strategy=StrategyDesk(wisdom=Wisdom(facts=listOf(legacy))))
        val loaded = codec.decodeFromString<DeviceData>(codec.encodeToString(old)).pruneFacts()
        assertEquals(fact,loaded.strategy.wisdom.facts.single())
        assertEquals(loaded,loaded.pruneFacts())
        val pinned = loaded.copy(book=stored.record(row.copy(pinned=true))).pruneFacts()
        assertEquals(fact,pinned.strategy.wisdom.facts.single())
        val changed = stored.record(row.copy(note=row.note+"，计划取消"))
        for (d in listOf(old,loaded)) assertTrue(d.copy(book=changed).pruneFacts().strategy.wisdom.facts.isEmpty())
        assertTrue(old.copy(book=stored.record(row.copy(note=row.note))).pruneFacts().strategy.wisdom.facts.isEmpty())
        assertTrue(loaded.copy(book=stored.remove(a)).pruneFacts().strategy.wisdom.facts.isEmpty())
    }

    @Test fun groupOriginSurvivesEditsSyncAndParticipantMerge() {
        val original = book.record(source.copy(others=listOf(b.id)))
        val removed = original.remove(b)
        for (current in listOf(removed,original.merge(removed),removed.reconcile(original,original.tokens()),
            original.combine(a,b),original.record(original.events.getValue(source.id).copy(others=emptyList())))) {
            val loaded = codec.decodeFromString<Book>(codec.encodeToString(current)).checkData()
            val entry = loaded.timeline().single()
            assertEquals(listOf(a.id),entry.participants)
            val edited = loaded.record(entry.copy(pinned=true))
            assertTrue(edited.dossierRows(a.id,day).isEmpty())
            assertTrue(StrategyIndex(edited,StrategyDesk(),day).clips(a.id).isEmpty())
            assertTrue(contactBrief(a,edited.timeline(),date).clips.isEmpty())
            assertThrows(IllegalArgumentException::class.java) { dossierInput(edited.timeline()) }
            assertEquals(2,ChatImport(a,false,day,mapOf(ChatPart.SUMMARY to row.note),null,day)
                .copy(contact=edited.people.getValue(a.id)).apply(edited).events.size)
        }
    }

    @Test fun oldReverseDismissalSurvivesUpgrade() {
        val left = a.copy(needs=listOf("装修"),offers=listOf("摄影"))
        val right = b.copy(needs=listOf("摄影"))
        val matches = Book(people=mapOf("b" to right,"a" to left))
        val legacy = Introduction(right,left,"摄影","摄影","=摄影")
        val desk = StrategyDesk(wisdom=Wisdom(dismissedMatches=setOf(legacy.token)))
        assertEquals(legacy.token,introductions(matches,desk,day).single().token)
        assertEquals(legacy.token,introductions(matches.save(left.copy(notes="新备注")),desk,day).single().token)
        assertNotEquals(legacy.token,introductions(matches.save(right.copy(needs=emptyList())),desk,day).single().token)
    }

    @Test fun parseOnlyExplicitUnresolvedResourcesAndCommitments() {
        val draft = localChat("09:30 我：最近刚入职。准备搬家。明天发给你行吗？\n09:31 张总：我最近升职了。需要摄影。\n我：后天发给你报价",date)
        assertEquals("张总",draft.name)
        assertEquals("张总：我最近升职了",draft.fields[ChatPart.UPDATE])
        assertEquals("摄影",draft.fields[ChatPart.NEED])
        assertEquals("后天发给你报价",draft.fields[ChatPart.PROMISE])
        assertEquals(day+2,draft.due)
        for (text in listOf("找到装修团队了","已经找到装修团队","不需要装修","装修已解决")) {
            assertTrue(localChat("张总："+text,date).fields.getValue(ChatPart.NEED).isEmpty())
            assertTrue(introductions(book.save(a.copy(needs=listOf(text))),StrategyDesk(),day).isEmpty())
        }
        assertEquals("",localChat("张总：我明天发给你资料",date).fields[ChatPart.PROMISE])
        assertEquals("",localChat("我：明天不能发给你资料",date).fields[ChatPart.PROMISE])
        assertEquals("明天发给你",localChat("我：方便吗？明天发给你",date).fields[ChatPart.PROMISE])
        assertTrue(introductions(book.save(a.copy(needs=listOf("到装修团队了"))),StrategyDesk(),day).isEmpty())
        assertNull(localChat("我：明年2月30日发给你",date).due)
    }
}
