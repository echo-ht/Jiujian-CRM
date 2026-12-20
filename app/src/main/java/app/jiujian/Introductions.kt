package app.jiujian

import kotlinx.serialization.encodeToString

// Index only explicit needs and offers. A related field is a lead to verify, never consent.
private val fields = mapOf(
    "空间设计与装修" to listOf("装修","装潢","室内设计","商业空间设计","工装设计","空间改造"),
    "法律服务" to listOf("法律","法务","律师","合同审核"),
    "摄影摄像" to listOf("摄影","摄像","拍摄","跟拍","宣传片"),
    "软件开发" to listOf("软件开发","小程序开发","应用开发","网站开发","程序员","app开发"),
    "活动场地" to listOf("活动场地","会议室","会务场地","场地租赁","场地出租","会场"),
    "招聘" to listOf("招聘","猎头","人才推荐","人才寻访"),
    "品牌设计" to listOf("品牌设计","logo设计","视觉设计","平面设计"),
    "财税服务" to listOf("税务","财务","会计","记账","财税"),
    "物流配送" to listOf("物流","运输","配送","货运"),
    "教育培训" to listOf("培训","讲师","授课","课程辅导")
)

private val inactive = Regex("不再|不需要|无需|不提供|暂不|已解决|已落实|已搞定|已找好|找到了|^找到|^到.+了$|已经找到|已找到")
internal fun inactiveResource(text: String) = inactive.containsMatchIn(text)

private fun String.matchKeys(): List<String> {
    val term = lowercase().filterNot(Char::isWhitespace)
    if (term.isEmpty() || term.length > 120 || inactiveResource(term)) return emptyList()
    val core = term.removePrefix("寻找").removePrefix("需要").removeSuffix("团队").removeSuffix("服务")
    return buildList {
        add("=$term")
        if (core.length >= 2) add("~$core")
        for ((label,words) in fields) if (words.any { it in term }) add("#$label")
    }
}

internal data class Introduction(val seeker: Person,val provider: Person,val need: String,val offer: String,val key: String) {
    val reason get() = when (key.first()) {
        '=' -> "供需关键词相同"
        '~' -> "共同关键词「${key.drop(1)}」"
        else -> "可能相关 · ${key.drop(1)}"
    }
    val token by lazy { codec.encodeToString(listOf(seeker.id,provider.id,need,offer)).toByteArray().sha() }

    // Only a fixed public category can appear in the initial draft. Free-form resource
    // descriptions may themselves include names, budgets and contact details.
    fun message(toSeeker: Boolean): String {
        val domain = need.matchKeys().firstOrNull { it.startsWith("#") && it in offer.matchKeys() }?.drop(1)
        val topic = domain?.let { "关于$it，" }.orEmpty()
        return if (toSeeker) "${topic}之前提到的需求还在吗？我认识一位可能帮得上忙的朋友。你愿意让我先匿名问问吗？"
        else "${topic}有位朋友可能需要你擅长的服务。你最近方便了解一下吗？双方同意后我再做介绍。"
    }
}

internal fun introductions(book: Book,desk: StrategyDesk,day: Long): List<Introduction> {
    // Ties between two directions must not depend on starring or editing a contact.
    val people = StrategyIndex(book,desk,day).people.values.sortedBy { it.id }
    val offers = mutableMapOf<String,MutableList<Pair<Person,String>>>()
    for (p in people) for (value in p.offers) for (key in value.matchKeys()) {
        offers.getOrPut(key) { mutableListOf() }.add(p to value)
    }
    val hidden = desk.wisdom.dismissedMatches
    // Older versions could show the opposite direction first. Index only the
    // first offer per key, matching the original tie-break within a contact.
    val reverseOffers = mutableMapOf<String,MutableMap<String,String>>()
    if (hidden.isNotEmpty()) for ((key,rows) in offers) for ((p,offer) in rows) {
        reverseOffers.getOrPut(p.id) { mutableMapOf() }.putIfAbsent(key,offer)
    }
    fun previousDirection(match: Introduction): Introduction? {
        val byKey = reverseOffers[match.seeker.id] ?: return null
        if (match.token in hidden) return null
        for (need in match.provider.needs) for (key in need.matchKeys()) {
            if (key.first() != match.key.first()) continue
            val offer = byKey[key] ?: continue
            return Introduction(match.provider,match.seeker,need,offer,key).takeIf { it.token in hidden }
        }
        return null
    }
    val results = mutableListOf<Introduction>()
    val seen = mutableSetOf<Set<String>>()
    // Prefer a literal match when a pair has more than one possible connection.
    val needs = people.flatMap { p -> p.needs.map { Triple(p,it,it.matchKeys()) } }
    for (prefix in "=~#") for ((p,need,keys) in needs) for (key in keys) {
        if (key.first() != prefix) continue
        for ((other,offer) in offers[key].orEmpty()) {
            if (other.id == p.id || !seen.add(setOf(p.id,other.id))) continue
            val match = Introduction(p,other,need,offer,key)
            results.add(previousDirection(match) ?: match)
            if (results.size >= 500) return results
        }
    }
    return results
}
