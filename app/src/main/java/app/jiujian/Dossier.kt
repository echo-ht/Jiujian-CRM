package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
enum class FactState(val label: String) { REVIEW("待核实"), INFERRED("AI 推测"), CONFIRMED("已确认"), EXPIRED("已过期") }

@Serializable
data class FactSource(val event: String,val stamp: String,val quote: String)

@Serializable
data class ProfileFact(val owner: String,val text: String,val refs: List<FactSource>,
                       val state: FactState,val reviewed: Long,val id: String = uid()) {
    internal fun valid(book: Book) = book.people[owner]?.active == true && retained(book) != null

    // A trashed contact is hidden, but its source records can still be intact.
    internal fun retained(book: Book): ProfileFact? {
        if (book.people[owner]?.deleted != false || refs.isEmpty()) return null
        val checked = refs.map { source ->
            val event = book.events[source.event] ?: return null
            if (!event.forDossier(owner) || source.quote !in event.note) return null
            val stamp = event.factStamp()
            when (source.stamp) {
                stamp -> source
                event.legacyFactStamp() -> source.copy(stamp = stamp)
                else -> return null
            }
        }
        return if (refs == checked) this else copy(refs = checked)
    }

    internal fun current(day: Long) = state == FactState.CONFIRMED && day - reviewed in 0..179
}

// Migrate 2.1.0 only after verifying its original revision and all source fields.
private fun Encounter.factStamp() = codec.encodeToString(JsonArray.serializer(),
    buildJsonArray { add(day); add(category.name); add(kind); add(note) }).toByteArray().sha()
private fun Encounter.legacyFactStamp() = listOf(revision,day,category,kind,note).joinToString("\u0000").toByteArray().sha()

private fun Encounter.forDossier(owner: String) = personId == owner && singlePerson && !deleted && !trashed &&
    category in listOf(Category.TALK,Category.LIFE,Category.NOTE) && note.isNotBlank() &&
    !aiDraft && !note.startsWith(FEEDBACK)

internal fun Book.dossierRows(owner: String,day: Long): List<Encounter> {
    if (people[owner]?.active != true) return emptyList()
    return events.values.filter { it.day <= day && it.forDossier(owner) }
        .sortedWith(compareByDescending<Encounter> { it.day }.thenByDescending { it.changed }.thenBy { it.id })
}

private val changes = listOf(
    "工作变化" to Regex("换工作|入职|离职|辞职|升职|转岗|创业|跳槽|开店|分公司|退休|晋升"),
    "兴趣变化" to Regex("喜欢|不再|爱好|兴趣|迷上|开始学|改玩|爱上"),
    "需求变化" to Regex("正在找|寻找|需要|求推荐|不缺|招人|招聘|还缺"),
    "生活近况" to Regex("搬家|搬到|结婚|毕业|最近|近况|准备|计划|定居")
)

internal fun Encounter.changeLabel() = changes.firstOrNull { it.second.containsMatchIn(note) }?.first
    ?: if (category == Category.LIFE) kind else "近期记录"

internal fun Encounter.localFact(): ProfileFact {
    val sentences = note.split('。','\n','！','；').map(String::trim).filter(String::isNotEmpty)
    val raw = sentences.firstOrNull { s -> changes.any { it.second.containsMatchIn(s) } } ?: sentences.firstOrNull() ?: note
    val quote = raw.take(120)
    return ProfileFact(personId,quote,listOf(FactSource(id,factStamp(),quote)),FactState.REVIEW,day)
}

internal fun dossierInput(rows: List<Encounter>): String {
    require(rows.size in 1..10 && rows.map { it.personId }.distinct().size == 1)
    return rows.mapIndexed { i,e ->
        require(e.forDossier(e.personId))
        "记录 ${i+1} · ${LocalDate.ofEpochDay(e.day)} · ${e.category.label}\n${e.note.excerpt(500)}"
    }.joinToString("\n\n")
}

internal fun parseDossier(json: JsonObject,rows: List<Encounter>,day: Long): List<ProfileFact> {
    dossierInput(rows)
    val items = json.getValue("items").jsonArray
    require(items.size <= 6)
    return items.map { item ->
        val raw = item.jsonObject
        val text = raw.getValue("text").jsonPrimitive.also { require(it.isString) }.content.trim()
        require(text.length in 2..180)
        val refs = raw.getValue("refs").jsonArray.also { require(it.size in 1..6) }.map {
            val row = rows[it.jsonObject.getValue("index").jsonPrimitive.int-1]
            val quote = it.jsonObject.getValue("quote").jsonPrimitive.also { v -> require(v.isString) }.content.trim()
            require(quote.length in 2..120 && quote in row.note.safePrefix(500))
            FactSource(row.id,row.factStamp(),quote)
        }
        require(refs.distinctBy { it.event }.size == refs.size)
        ProfileFact(rows.first().personId,text,refs,FactState.INFERRED,day)
    }
}

internal fun Wisdom.keepFact(book: Book,fact: ProfileFact): Wisdom {
    require(fact.valid(book) && fact.text.isNotBlank() && fact.text.length <= 240)
    return copy(facts = listOf(fact) + facts.filterNot { it.id == fact.id ||
        (it.owner == fact.owner && it.refs == fact.refs && it.text == fact.text) })
}

internal fun DeviceData.pruneFacts(): DeviceData {
    val memory = strategy.wisdom
    val kept = memory.facts.mapNotNull { it.retained(book) }
    return if (kept == memory.facts) this else copy(strategy = strategy.copy(wisdom = memory.copy(facts = kept)))
}
