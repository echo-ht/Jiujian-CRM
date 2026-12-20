@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package app.jiujian

import java.time.LocalDate
import java.time.MonthDay
import java.util.UUID
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable

fun uid() = UUID.randomUUID().toString()
internal fun nextStamp(last: Long) = maxOf(System.currentTimeMillis(), last + 1)

@Serializable
data class Person(
    @EncodeDefault val id: String = uid(),
    val name: String = "",
    val company: String = "",
    val phone: String = "",
    val wechat: String = "",
    val tags: List<String> = emptyList(),
    val notes: String = "",
    val birthday: String = "",
    val interval: Int = 0,
    val firstDue: Long? = null,
    @EncodeDefault val created: Long = LocalDate.now().toEpochDay(),
    val favorite: Boolean = false,
    val changed: Long = 0,
    @EncodeDefault val revision: String = uid(),
    val deleted: Boolean = false,
    val lunar: Boolean = false,
    val met: Long? = null,
    val city: String = "",
    val context: String = "",
    val likes: String = "",
    val topics: String = "",
    val extra: Map<String, String> = emptyMap(),
    val trashed: Boolean = false,
    val mergedInto: String? = null,
    val avatar: MediaRef? = null,
    val history: List<Experience> = emptyList(),
    val anniversaries: List<Anniversary> = emptyList(),
    val interests: List<String> = emptyList(),
    val family: List<Relative> = emptyList(),
    val segment: String = "",
    val offers: List<String> = emptyList(),
    val needs: List<String> = emptyList(),
    val wishes: List<String> = emptyList(),
    val avoid: List<String> = emptyList()
) {
    val active get() = !deleted && !trashed

    fun matches(query: String) = find(query)

    fun nextBirthday(today: LocalDate): LocalDate? {
        if (birthday.isBlank()) return null
        if (lunar) return LunarDates.next(birthday, today)
        val date = MonthDay.parse("--$birthday")
        return date.atYear(today.year).takeUnless { it < today } ?: date.atYear(today.year + 1)
    }
}

fun validBirthday(value: String, lunar: Boolean): Boolean = value.isBlank() || if (lunar)
    value.matches(Regex("(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|30)"))
else runCatching { MonthDay.parse("--$value") }.isSuccess

@Serializable
enum class Category(val label: String, val choices: List<String>) {
    TALK("互动", listOf("见面", "通话", "消息", "邮件", "聚餐", "初次相识", "其他")),
    LIFE("大事记", listOf("里程碑", "毕业", "工作", "升职", "创业", "搬家", "结婚", "生子", "旅行", "退休", "其他")),
    GIFT("礼簿", listOf("送出", "收到", "我帮忙", "受帮助", "借出", "借入")),
    TASK("待办", listOf("我答应的", "等对方的", "约见", "其他", GREETING)),
    NOTE("随记", listOf("灵感", "下次聊", "喜好", "其他"))
}

private const val GROUP_REVISION = "group:"

@Serializable
data class Encounter(
    @EncodeDefault val id: String = uid(),
    val personId: String,
    val day: Long,
    val kind: String,
    val note: String,
    @EncodeDefault val changed: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val category: Category = Category.TALK,
    val others: List<String> = emptyList(),
    val location: String = "",
    val cents: Long? = null,
    val done: Boolean = false,
    val pinned: Boolean = false,
    val files: List<MediaRef> = emptyList(),
    val trashed: Boolean = false,
    val revision: String = "",
    val cadence: Cadence = Cadence.NONE,
    val anchorDay: Int? = null,
    val lead: Int = 0,
    val snooze: Long? = null,
    val repayBy: Long? = null,
    val settled: Long? = null,
    val replies: Map<String,Reply> = emptyMap()
) {
    // A group can shrink to one person on purge or merge. Keep its origin in the
    // opaque revision so v8 readers need no new JSON field or deleted contact IDs.
    internal val singlePerson get() = others.isEmpty() && !revision.startsWith(GROUP_REVISION)
    // Keep v8's opaque revision field readable by earlier builds. The feedback
    // clock is stable across pinning, conflict resolution and history restore.
    private val revisionBody get() = revision.removePrefix(GROUP_REVISION)
    internal val rolledBack get() = trashed && !deleted && revisionBody.startsWith("undo:")
    internal val feedback get() = category == Category.NOTE && note.startsWith(FEEDBACK)
    internal val occurred get() = if (feedback && revisionBody.removePrefix("undo:").startsWith("feedback:"))
        revisionBody.removePrefix("undo:").removePrefix("feedback:").substringBefore(':').toLongOrNull()
            ?.takeIf { it in 0..changed } ?: changed
    else changed

    internal fun nextRevision(undo: Boolean = rolledBack, clock: Long = occurred, group: Boolean = !singlePerson) = buildString {
        if (group) append(GROUP_REVISION)
        if (undo) append("undo:")
        if (feedback && !deleted) append("feedback:$clock:")
        append(uid())
    }

    val gathering get() = category == Category.TASK && kind == PARTY
    val loan get() = category == Category.GIFT && kind in listOf("借入","借出")
    val participants get() = listOf(personId) + others
    val pending get() = category == Category.TASK && !done && !deleted && !trashed

    fun withoutDeleted(people: Map<String,Person>, visible: Boolean = false): Encounter? {
        fun included(id: String) = if (visible) people[id]?.active == true else people[id]?.deleted == false
        if (included(personId) && others.all(::included)) return this
        val live = participants.filter(::included)
        if (live.isEmpty()) return null
        return copy(personId = live.first(),others = live.drop(1),replies = replies.filterKeys(::included))
    }

    fun matches(text: String, people: Map<String,Person>): Boolean {
        if (text.isBlank()) return true
        val fields = listOf(note, kind, location, category.label) + files.map { it.name }
        val names = participants.mapNotNull { people[it]?.name }
        return text.trim().split(Regex("\\s+")).all { word -> fields.any { it.contains(word, true) } || names.any { it.matchesName(word) } }
    }
}

@Serializable
data class Bond(
    val from: String,
    val to: String,
    val role: String,
    val reverse: String = role,
    val note: String = "",
    val deleted: Boolean = false,
    val changed: Long = 0,
    val revision: String = ""
) {
    // A single edge is shared by both profiles. The pair also deduplicates concurrent creates.
    val key get() = listOf(from, to).sorted().joinToString(":")
    fun other(id: String) = if (id == from) to else from
    fun label(id: String) = if (id == from) role else reverse
}

data class Profile(val person: Person, val latest: Encounter?) {
    val due: Long? = when {
        person.firstDue != null && (latest == null || latest.day < person.firstDue) -> person.firstDue
        person.interval > 0 -> (latest?.day ?: person.created) + person.interval
        else -> null
    }
}

@Serializable
data class Book(
    @EncodeDefault val version: Int = 8,
    val people: Map<String, Person> = emptyMap(),
    val events: Map<String, Encounter> = emptyMap(),
    val bonds: Map<String, Bond> = emptyMap()
) {
    fun checkData(): Book {
        require(version in 1..8)
        val refs = mutableMapOf<String,MediaRef>()
        fun checkRef(ref: MediaRef) {
            ref.check()
            val old = refs.putIfAbsent(ref.id,ref)
            require(old == null || old == ref)
        }
        people.forEach { (id, p) ->
            p.avatar?.let { require(it.photo && !p.deleted); checkRef(it) }
            p.family.forEach { require(it.role.isNotBlank() && it.name.isNotBlank() && validBirthday(it.birthday,false)) }
            require(p.interests.none(String::isBlank))
            p.history.forEach { it.check() }
            p.anniversaries.forEach { require(it.label.isNotBlank() && it.day in -365000..365000) }
            require(id == p.id && p.interval in 0..3650 && p.changed in 0 until Long.MAX_VALUE)
            if (p.mergedInto != null) require(p.deleted && p.mergedInto in people && p.mergedInto < id)
            require(validBirthday(p.birthday, p.lunar))
            require(p.created in -365000..365000 && (p.firstDue ?: 0) in -365000..365000 && (p.met ?: 0) in -365000..365000)
        }
        events.forEach { (id, e) ->
            e.validatePlan()
            require(e.files.size <= FILE_COUNT && (!e.deleted || e.files.isEmpty()))
            e.files.forEach(::checkRef)
            require(e.id == id && e.day in -365000..365000 && e.changed in 0 until Long.MAX_VALUE)
            require(e.participants.all { it in people } && e.participants.distinct().size == e.participants.size)
            require((e.cents ?: 0) in 0..99999999999L && (e.cents == null || e.category == Category.GIFT))
            require(e.category != Category.GIFT || e.others.isEmpty())
        }
        bonds.forEach { (k, b) ->
            require(b.key == k && b.from != b.to && b.from in people && b.to in people && b.changed in 0 until Long.MAX_VALUE)
        }
        return if (version < 8) copy(version = 8) else this
    }

    fun profiles(ordered: List<Encounter> = timeline()): List<Profile> {
        val latest = mutableMapOf<String,Encounter>()
        ordered.forEach { e ->
            if (e.category != Category.TALK) return@forEach
            e.participants.forEach { latest.putIfAbsent(it, e) }
        }
        return people.values.filter { it.active }.map { Profile(it, latest[it.id]) }
            .sortedWith(compareByDescending<Profile> { it.person.favorite }.thenBy { it.person.name })
    }

    fun timeline() = events.values.filterNot { it.deleted || it.trashed }.mapNotNull { it.withoutDeleted(people, true) }
        .sortedWith(compareByDescending<Encounter> { it.day }.thenByDescending { it.changed }.thenBy { it.id })

    fun links(id: String) = bonds.values.filter {
        !it.deleted && (it.from == id || it.to == id) && people[it.other(id)]?.active == true && people[id]?.active == true
    }.sortedBy { people[it.other(id)]?.name }

    fun save(person: Person): Book {
        val prev = people[person.id]
        require(prev == null || (prev.revision == person.revision && !prev.deleted))
        val revised = person.copy(changed = nextStamp(prev?.changed ?: 0), revision = uid())
        return copy(people = people + (person.id to revised))
    }

    fun remove(person: Person): Book {
        val tombstone = Person(id = person.id, revision = person.revision, deleted = true)
        return save(tombstone).prune()
    }

    internal fun prune(): Book {
        // Merge targets always have smaller IDs, so even concurrent merges cannot form a cycle.
        fun target(id: String): String {
            var next = id
            while (true) next = people[next]?.mergedInto?.takeIf { it < next } ?: return next
        }
        val redirected = events.values.mapNotNull { e ->
            val ids = e.participants.map(::target).distinct()
            val replies = e.replies.entries.groupBy { target(it.key) }.mapValues { (_,rows) ->
                rows.maxBy { it.value.ordinal }.value
            }
            val live = e.copy(personId = ids.first(), others = ids.drop(1), replies = replies)
                .withoutDeleted(people) ?: return@mapNotNull null
            if (!e.singlePerson && live.singlePerson) live.copy(revision = GROUP_REVISION + live.revision) else live
        }
        val edges = mutableMapOf<String,Bond>()
        val order = compareBy(Bond::changed,Bond::deleted,Bond::revision)
        for (b in bonds.values) {
            val edge = b.copy(from = target(b.from), to = target(b.to))
            if (edge.from == edge.to || people[edge.from]?.deleted != false || people[edge.to]?.deleted != false) continue
            val prev = edges[edge.key]
            if (prev == null || order.compare(edge,prev) > 0) edges[edge.key] = edge
        }
        return copy(events = redirected.associateBy { it.id }, bonds = edges)
    }

    fun record(e: Encounter, today: LocalDate = LocalDate.now()) = saveEvent(e,today,generated = false)

    // Generated records reuse the deterministic ID, but must never copy the
    // rolled-back guest list, attachments or revision into a new occurrence.
    internal fun canGenerate(id: String) = events[id]?.rolledBack ?: true

    internal fun generate(row: Encounter, today: LocalDate) = saveEvent(row,today,generated = true)

    private fun saveEvent(e: Encounter, today: LocalDate, generated: Boolean): Book {
        require(e.participants.all { people[it]?.deleted == false })
        val existing = events[e.id]
        if (generated) require(canGenerate(e.id))
        val prev = existing.takeUnless { generated }
        require(prev == null || (!prev.deleted && prev.revision == e.revision))
        // Editing a visible group event must not silently detach participants in the bin.
        val selected = e.participants.toSet()
        val hidden = prev?.participants.orEmpty().filterTo(linkedSetOf()) { people[it]?.trashed == true && it !in selected }
        val newFeedback = e.feedback && (prev == null || !prev.feedback)
        val previousClock = if (newFeedback) events.values.asSequence()
            .filter { it.feedback && it.personId == e.personId && it.day == e.day }
            .maxOfOrNull { it.occurred } ?: 0L else 0L
        val stamp = nextStamp(maxOf(existing?.changed ?: 0L,previousClock))
        val row = e.copy(others = e.others + hidden,
            replies = e.replies + prev?.replies.orEmpty().filterKeys { it in hidden }, changed = stamp)
        val updated = row.copy(revision = row.nextRevision(undo = false,
            clock = if (newFeedback) stamp else prev?.occurred ?: stamp,
            group = !row.singlePerson || prev?.singlePerson == false))
        val value = when {
            e.deleted -> updated.copy(note = "", replies = emptyMap(), location = "", cents = null, trashed = false, files = emptyList(),
                cadence = Cadence.NONE, anchorDay = null, snooze = null, lead = 0, repayBy = null, settled = null)
            e.done -> updated.copy(snooze = null)
            else -> updated
        }
        value.validatePlan()
        val saved = copy(events = events + (e.id to value))
        if (prev?.pending == true && value.done && !value.trashed && value.cadence != Cadence.NONE) {
            val next = value.following(today)
            // Two offline completions of the same occurrence address the same successor.
            if (canGenerate(next.id)) return saved.generate(next,today)
        }
        return saved
    }

    fun connect(b: Bond): Book {
        require(b.from != b.to && people[b.from]?.deleted == false && people[b.to]?.deleted == false)
        val prev = bonds[b.key]
        require(prev == null || prev.deleted || prev.revision == b.revision)
        val edge = b.copy(changed = nextStamp(prev?.changed ?: 0), revision = uid(),
            note = if (b.deleted) "" else b.note)
        return copy(bonds = bonds + (b.key to edge))
    }

    fun merge(other: Book): Book = Book(
        people = mergeMap(people, other.people, compareBy(Person::deleted, Person::changed, Person::revision)),
        events = mergeMap(events, other.events, compareBy(Encounter::deleted, Encounter::changed, Encounter::revision)),
        bonds = mergeMap(bonds, other.bonds, compareBy(Bond::changed, Bond::deleted, Bond::revision))
    ).prune()
}

private fun <T : Any> mergeMap(a: Map<String,T>, b: Map<String,T>, order: Comparator<T>) =
    a.toMutableMap().apply {
        for ((key, incoming) in b) {
            val current = get(key)
            if (current == null || order.compare(incoming, current) > 0) put(key, incoming)
        }
    }

fun money(cents: Long) = "¥" + java.math.BigDecimal.valueOf(cents, 2).toPlainString()
fun parseCents(text: String): Long? {
    if (!text.matches(Regex("[0-9]{1,9}(\\.[0-9]{1,2})?"))) return null
    return text.toBigDecimal().movePointRight(2).longValueExact()
}
