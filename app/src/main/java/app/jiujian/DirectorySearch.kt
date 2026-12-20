package app.jiujian

import java.time.LocalDate
import java.time.MonthDay
import kotlinx.serialization.Serializable

@Serializable
data class Relative(val role: String,val name: String,val birthday: String = "",val note: String = "") {
    fun nextBirthday(from: LocalDate): LocalDate? {
        if (birthday.isBlank()) return null
        val md = MonthDay.parse("--$birthday")
        return md.atYear(from.year).takeUnless { it < from } ?: md.atYear(from.year+1)
    }
}

fun splitInterests(raw: String) = raw.split(',', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

// The bundled ICU-derived index is shared across devices, including Android 8 and 9.
private val syllables by lazy {
    val table = arrayOfNulls<String>(0xa000)
    Person::class.java.getResourceAsStream("/jiujian-pinyin.txt")?.bufferedReader()?.useLines { lines ->
        lines.forEach { line ->
            val pinyin = line.substringBefore(' ')
            for (ch in line.substringAfter(' ')) table[ch.code] = pinyin
        }
    }
    table
}

private val surnames = mapOf('单' to "shan",'曾' to "zeng",'仇' to "qiu",'区' to "ou",
    '解' to "xie",'查' to "zha",'乐' to "yue",'朴' to "piao",'尉' to "wei",'缪' to "miao",'翟' to "zhai")
private val querySpace = Regex("\\s+")

internal fun romanized(name: String, surname: Boolean = true): Pair<String,String> {
    val full = StringBuilder()
    val initials = StringBuilder()
    var latin = false
    name.trim().forEachIndexed { i,ch ->
        val py = if (i == 0 && surname && ch in surnames) surnames[ch] else syllables.getOrNull(ch.code)
        if (py != null) {
            full.append(py)
            initials.append(py.first())
        } else if (ch.isLetterOrDigit()) {
            full.append(ch.lowercaseChar())
            if (!latin) initials.append(ch.lowercaseChar())
        }
        latin = py == null && ch.isLetterOrDigit()
    }
    return full.toString() to initials.toString()
}

internal fun String.matchesName(term: String): Boolean {
    if (contains(term,true)) return true
    if (term.isEmpty() || term.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in "üÜ" && !it.isDigit() }) return false
    val key = term.lowercase().replace('ü','v')
    fun hit(pair: Pair<String,String>) = pair.first.contains(key) || pair.second.contains(key)
    return hit(romanized(this)) || (firstOrNull()?.let { it in surnames } == true && hit(romanized(this,false)))
}

internal class DirectoryEntry(val profile: Profile) {
    private val p = profile.person
    val spelling = romanized(p.name)
    private val alternate = if (p.name.firstOrNull() in surnames) romanized(p.name,false) else null
    private val other by lazy(LazyThreadSafetyMode.NONE) {
        buildList {
            addAll(listOf(p.company,p.phone,p.wechat,p.notes,p.city,p.context,p.likes,p.topics,p.segment))
            addAll(p.tags); addAll(p.interests); addAll(p.offers); addAll(p.needs); addAll(p.wishes); addAll(p.avoid)
            addAll(p.accounts().map { it.id })
            addAll(p.extra.keys); addAll(p.extra.values)
            p.history.forEach { add(it.organization); add(it.role) }
            p.anniversaries.forEach { add(it.label) }
            p.family.forEach { add(it.role); add(it.name); add(it.note) }
        }.filter(String::isNotEmpty).joinToString("\n")
    }
    private fun nameMatches(term: String): Boolean {
        if (p.name.contains(term,true)) return true
        val key = term.lowercase().replace('ü','v')
        fun Pair<String,String>.hit() = first.contains(key) || second.contains(key)
        return spelling.hit() || alternate?.hit() == true
    }

    fun matches(terms: List<SearchTerm>) = with(p) {
        terms.all { (field,term,token) ->
            when (field) {
                "姓名" -> nameMatches(term)
                "微信","微信号","QQ","qq","QQ号","qq号" -> accounts().any { it.app == chatField(field) && it.id.contains(term,true) }
                "分类" -> segment.contains(term,true)
                "资源" -> offers.any { it.contains(term,true) }
                "需求" -> needs.any { it.contains(term,true) }
                "城市" -> city.contains(term,true)
                "公司" -> company.contains(term,true) || history.any { !it.education && it.organization.contains(term,true) }
                "标签" -> tags.any { it.contains(term,true) }
                "兴趣" -> interests.any { it.contains(term,true) }
                "家人" -> family.any { it.role.contains(term,true) || it.name.matchesName(term) }
                else -> nameMatches(token) || other.contains(token,true)
            }
        }
    }
}

internal data class SearchTerm(val field: String,val term: String,val token: String)
internal fun searchTerms(query: String) = if (query.isBlank()) emptyList() else query.trim().split(querySpace).map {
    val normalized = it.replace('：',':')
    SearchTerm(normalized.substringBefore(':',""),normalized.substringAfter(':'),it)
}

fun Person.find(query: String) = query.isBlank() || DirectoryEntry(Profile(this,null)).matches(searchTerms(query))

internal enum class DirectoryOrder(val label: String) {
    STAR("星标优先"), NAME("姓名拼音"), RECENT("最近互动"), OLD("最久未联系"), DUE("下次联系"), NEW("最近添加");

    fun sort(entries: List<DirectoryEntry>): List<DirectoryEntry> {
        val name = compareBy<DirectoryEntry> { it.spelling.first }.thenBy { it.profile.person.name }.thenBy { it.profile.person.id }
        val order = when (this) {
            NAME -> name
            STAR -> compareByDescending<DirectoryEntry> { it.profile.person.favorite }
            RECENT -> compareByDescending<DirectoryEntry> { it.profile.latest?.day }
            OLD -> compareBy<DirectoryEntry> { it.profile.latest?.day ?: it.profile.person.created }
            DUE -> compareBy<DirectoryEntry> { it.profile.due ?: Long.MAX_VALUE }
            NEW -> compareByDescending<DirectoryEntry> { it.profile.person.created }
        }
        return entries.sortedWith(order.then(name))
    }
}
