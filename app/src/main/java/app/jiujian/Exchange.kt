package app.jiujian

data class Match(val provider: Person,val seeker: Person,val topics: List<String>)

private fun String.normalTopic() = lowercase().filterNot(Char::isWhitespace)

fun findMatches(people: Collection<Person>,query: String = ""): List<Match> {
    val visible = people.filter { it.active }
    val terms = searchTerms(query)
    val matching = if (terms.isEmpty()) emptySet() else visible.asSequence()
        .filter { DirectoryEntry(Profile(it,null)).matches(terms) }.map { it.id }.toSet()
    val providers = mutableMapOf<String,MutableMap<String,Person>>()
    val matchingProviders = mutableMapOf<String,MutableMap<String,Person>>()
    for (p in visible) for (offer in p.offers) {
        val key = offer.normalTopic()
        if (key.isEmpty()) continue
        providers.getOrPut(key) { linkedMapOf() }[p.id] = p
        if (p.id in matching) matchingProviders.getOrPut(key) { linkedMapOf() }[p.id] = p
    }
    val matches = mutableListOf<Match>()
    for (seeker in visible) {
        if (seeker.needs.isEmpty()) continue
        val needs = linkedMapOf<String,String>()
        for (need in seeker.needs) needs.putIfAbsent(need.normalTopic(),need)
        val seen = mutableSetOf<String>()
        for ((key,need) in needs) {
            val all = terms.isEmpty() || seeker.id in matching || need.contains(query,true)
            val candidates = if (all) providers[key] else matchingProviders[key]
            for (provider in candidates.orEmpty().values) {
                if (provider.id == seeker.id || !seen.add(provider.id)) continue
                // Keep every shared topic even when only one matched the query.
                val topics = needs.filterKeys { provider.id in providers[it].orEmpty() }.values.toList()
                matches.add(Match(provider,seeker,topics))
                if (matches.size == 500) return matches
            }
        }
    }
    return matches
}

data class Present(val name: String,val reason: String)
private val ideas = mapOf("摄影" to "摄影集","阅读" to "书店礼卡","跑步" to "运动毛巾","咖啡" to "手冲咖啡豆",
    "旅行" to "旅行收纳包","音乐" to "音乐会门票","徒步" to "徒步水壶","绘画" to "速写本","茶" to "茶具",
    "园艺" to "花盆","电影" to "电影票","烘焙" to "烘焙模具")

fun presents(person: Person,events: List<Encounter>): List<Present> {
    val sent = events.filter { it.category == Category.GIFT && it.kind == "送出" &&
        person.id in it.participants && !it.trashed && !it.deleted }
    val wishes = person.wishes.map { Present(it,"心愿清单") }
    val byInterest = person.interests.flatMap { interest -> ideas.filterKeys { interest.contains(it) }
        .values.map { Present(it,"兴趣 · $interest") } }
    return (wishes + byInterest).distinctBy { it.name.normalTopic() }.filter { suggestion ->
        val name = suggestion.name.normalTopic()
        name.isNotEmpty() && person.avoid.none { it.isNotBlank() && name.contains(it.normalTopic()) } &&
            sent.none { it.note.normalTopic().contains(name) }
    }
}
