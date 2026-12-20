package app.jiujian

import java.time.LocalDate

// Small, predictable local grammar. Preserve ordinary pinyin and field queries.
internal class PeopleQuery(
    val terms: List<SearchTerm>, val description: String = "",
    private val quietBefore: Long? = null,private val recentOnly: Boolean = false,
    val evidence: Map<String,Encounter>? = null
) {
    fun accepts(entry: DirectoryEntry): Boolean {
        val p = entry.profile
        if (quietBefore != null && (p.latest?.day ?: p.person.created) > quietBefore) return false
        if (recentOnly && p.latest == null) return false
        if (evidence != null && p.person.id !in evidence) return false
        return entry.matches(terms)
    }

    fun hint(profile: Profile): String? {
        val e = if (recentOnly) profile.latest else evidence?.get(profile.person.id)
        return e?.let { "${LocalDate.ofEpochDay(it.day)} · ${it.kind}  ${it.note}" }
    }
}

internal fun peopleQuery(raw: String,today: LocalDate,cities: List<String>,timeline: List<Encounter>): PeopleQuery {
    val text = raw.trim().removeSuffix("？").removeSuffix("?")
    fun plain(value: String,label: String) = PeopleQuery(searchTerms(value),label)
    fun withRecords(label: String,where: (Encounter) -> Boolean): PeopleQuery {
        val matches = mutableMapOf<String,Encounter>()
        for (e in timeline) if (!e.deleted && !e.trashed && where(e)) {
            for (id in e.participants) matches.putIfAbsent(id,e)
        }
        return PeopleQuery(emptyList(),label,evidence = matches)
    }
    val day = today.toEpochDay()
    if (text.startsWith("足迹:") || text.startsWith("足迹：")) {
        val key = text.drop(3).trim()
        if (key.isNotEmpty()) return withRecords("匹配足迹内容、地点、类型或文件名") { e ->
            e.note.contains(key,true) || e.location.contains(key,true) || e.kind.contains(key,true) ||
                e.files.any { it.name.contains(key,true) }
        }
    }
    if (text in listOf("去年一起吃过饭的人","去年一起吃饭的人","去年聚餐的人")) {
        val start = today.withDayOfYear(1)
        return withRecords("去年 · 聚餐或提及吃饭的互动") {
            it.category == Category.TALK && it.day in start.minusYears(1).toEpochDay() until start.toEpochDay() &&
                (it.kind == "聚餐" || listOf("吃饭","晚饭","午饭","聚餐").any(it.note::contains))
        }
    }
    if (text in listOf("最近有哪些朋友换工作了","最近换工作的人","最近换工作")) {
        return withRecords("近 90 天 · 工作大事或提及换工作的记录") {
            it.day in (day-89)..day && ((it.category == Category.LIFE && it.kind == "工作") ||
                (it.category in listOf(Category.LIFE,Category.NOTE,Category.TALK) && "换工作" in it.note))
        }
    }
    if (text.startsWith("上次和") && text.endsWith("聊了什么") && text.length > 7)
        return PeopleQuery(searchTerms("姓名:"+text.drop(3).dropLast(4)),"最近一条互动",recentOnly = true)
    for ((prefix,months) in listOf("半年" to 6L,"一年" to 12L,"三个月" to 3L,"一个月" to 1L)) {
        if (text.startsWith(prefix+"没联系")) {
            val keywords = text.substringAfter("没联系").removePrefix("的").let { if (it in listOf("人","朋友")) "" else it }
            return PeopleQuery(searchTerms(keywords),"${prefix}没联系 · 无互动时从建档日算",today.minusMonths(months).toEpochDay())
        }
    }
    if (text.startsWith("认识做") && text.endsWith("的人吗") && text.length > 6)
        return plain(text.drop(3).dropLast(3),"匹配档案、兴趣和可提供的资源")
    if (text.endsWith("的朋友") || text.endsWith("的人")) {
        val place = cities.filter { text.startsWith(it+"做") }.maxByOrNull { it.length }
        if (place != null) {
            val term = text.drop(place.length+1).removeSuffix("的朋友").removeSuffix("的人")
            if (term.isNotBlank()) return plain("城市:$place $term","常住城市和档案关键词")
        }
    }
    return plain(raw,"")
}
