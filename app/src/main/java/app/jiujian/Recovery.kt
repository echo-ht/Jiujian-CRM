package app.jiujian

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

// A revision is the inverse of one transaction. No credentials or device settings.
@Serializable
data class Revision(val previous: Book,val addedPeople: List<String>,val addedEvents: List<String>,
                    val addedBonds: List<String>,val title: String,val time: Long = System.currentTimeMillis(),
                    val id: String = uid(),val bytes: Int = 0) {
    fun rewind(current: Book) = Book(
        people = current.people - addedPeople.toSet() + previous.people,
        events = current.events - addedEvents.toSet() + previous.events,
        bonds = current.bonds - addedBonds.toSet() + previous.bonds
    )
    val counts get() = "联系人 ${previous.people.size + addedPeople.size} · 足迹 ${previous.events.size + addedEvents.size} · 关系 ${previous.bonds.size + addedBonds.size}"
}

fun DeviceData.retained() = versions.flatMap { it.previous.media() }.distinctBy { it.id }

fun DeviceData.historyFor(next: Book,title: String): List<Revision> {
    if (next == book) return versions
    // A purge or merge must never leave a local undo path to private deleted data.
    if (next.people.any { (id,p) -> p.deleted && book.people[id]?.deleted != true } ||
        next.events.any { (id,e) -> e.deleted && book.events[id]?.deleted != true }) return emptyList()
    fun <T> prior(old: Map<String,T>,new: Map<String,T>) = old.filter { (k,v) -> new[k] != v }
    val undo = Book(people = prior(book.people,next.people),events = prior(book.events,next.events),
        bonds = prior(book.bonds,next.bonds))
    val frame = Revision(undo,(next.people.keys - book.people.keys).toList(),(next.events.keys - book.events.keys).toList(),
        (next.bonds.keys - book.bonds.keys).toList(),title)
    var budget = 6*1024*1024
    val weight = codec.encodeToString(frame).toByteArray().size
    return (listOf(frame.copy(bytes = weight)) + versions.take(19)).takeWhile { budget -= it.bytes; budget >= 0 }
}

fun DeviceData.version(id: String): Book {
    var result = book
    for (frame in versions) {
        result = frame.rewind(result)
        if (frame.id == id) return result.checkData()
    }
    error("历史版本已失效")
}

// Reapply old content as a new edit, never resetting clocks or reviving tombstones.
// Contacts and entries created after the selected point remain recoverable in the bin.
fun Book.restore(old: Book): Book {
    val now = System.currentTimeMillis()
    fun stamp(t: Long) = maxOf(t+1,now)
    val restoredPeople = people.mapValues { (id,p) ->
        val prior = old.people[id] ?: p.copy(trashed = true)
        if (p.deleted || p == prior) p else prior.copy(changed = stamp(p.changed),revision = uid())
    }
    val restoredEvents = events.mapValues { (id,e) ->
        val prior = old.events[id]
        when {
            e.deleted || e == prior -> e
            prior != null -> prior.copy(changed = stamp(e.changed),revision = prior.nextRevision())
            e.trashed -> e // Never reclassify a user's deletion as an undo.
            else -> e.copy(trashed = true,changed = stamp(e.changed),revision = e.nextRevision(undo = true))
        }
    }
    val restoredBonds = bonds.mapValues { (id,b) ->
        val prior = old.bonds[id] ?: b.copy(deleted = true,note = "")
        if (b == prior) b else prior.copy(changed = stamp(b.changed),revision = uid())
    }
    return Book(people = restoredPeople,events = restoredEvents,bonds = restoredBonds).checkData()
}
