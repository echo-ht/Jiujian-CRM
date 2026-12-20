package app.jiujian

import java.util.Locale

private fun Person.keys(): List<String> = buildList {
    val digits = phone.filter(Char::isDigit)
    val number = if (digits.startsWith("86") && digits.length == 13) digits.drop(2) else digits
    if (number.length >= 7) add("电话|$number")
    for (account in accounts()) {
        if (account.canRequestChat || account.app == Messenger.WECHAT)
            add(account.app.label + "|" + account.id.lowercase(Locale.ROOT))
    }
    if (name.isNotBlank()) add("姓名|" + name.trim().lowercase(Locale.ROOT))
}

data class Duplicate(val left: Person, val right: Person, val reason: String)

fun Book.duplicates(): List<Duplicate> {
    val first = mutableMapOf<String, Person>()
    val pairs = mutableMapOf<Pair<String,String>, Duplicate>()
    for (p in people.values.filter { it.active }.sortedBy { it.id }) {
        for (key in p.keys()) {
            val a = first.putIfAbsent(key, p) ?: continue
            pairs.putIfAbsent(a.id to p.id, Duplicate(a,p,key.substringBefore('|')))
        }
    }
    return pairs.values.sortedBy { it.reason == "姓名" }
}

fun Book.combine(preferred: Person, other: Person): Book {
    require(preferred.active && other.active && preferred.id != other.id)
    require(people[preferred.id] == preferred && people[other.id] == other)
    val keep = minOf(preferred.id,other.id)
    val drop = maxOf(preferred.id,other.id)
    val base = people.getValue(keep)
    val details = mutableListOf<String>()
    fun pick(label: String, a: String, b: String): String {
        if (a.isNotBlank() && b.isNotBlank() && a != b) details.add("$label：$b")
        return a.ifBlank { b }
    }
    val fields = preferred.extra.toMutableMap()
    other.extra.forEach { (k,v) -> fields[k] = pick(k, fields[k].orEmpty(), v) }
    val birthday = pick("生日",preferred.birthday,other.birthday)
    if (preferred.birthday.isNotBlank() && other.birthday.isNotBlank() && preferred.lunar != other.lunar)
        details.add((if (other.lunar) "农历" else "公历") + other.birthday)
    // Treat first date and interval as one plan. An already-consumed
    // one-time date must not suppress the other record's active plan.
    val latest = timeline().firstOrNull { it.category == Category.TALK &&
        (preferred.id in it.participants || other.id in it.participants) }
    val plan = when {
        Profile(preferred,latest).due != null -> preferred
        Profile(other,latest).due != null -> other
        else -> preferred
    }
    val merged = preferred.copy(
        segment = pick("分类",preferred.segment,other.segment),
        offers = (preferred.offers + other.offers).distinct(),needs = (preferred.needs + other.needs).distinct(),
        wishes = (preferred.wishes + other.wishes).distinct(),avoid = (preferred.avoid + other.avoid).distinct(),
        id = keep, revision = base.revision, avatar = preferred.avatar ?: other.avatar,
        interests = (preferred.interests + other.interests).distinct(),
        family = (preferred.family + other.family).distinct(),
        history = (preferred.history + other.history).distinct(),
        anniversaries = (preferred.anniversaries + other.anniversaries).distinct(),
        name = pick("别名",preferred.name,other.name), company = pick("公司",preferred.company,other.company),
        phone = pick("电话",preferred.phone,other.phone), wechat = pick("微信",preferred.wechat,other.wechat),
        city = pick("城市",preferred.city,other.city), context = pick("相识",preferred.context,other.context),
        likes = pick("喜好",preferred.likes,other.likes), topics = pick("话题",preferred.topics,other.topics),
        birthday = birthday, lunar = if (preferred.birthday.isBlank()) other.lunar else preferred.lunar,
        met = listOfNotNull(preferred.met,other.met).minOrNull(), created = minOf(preferred.created,other.created),
        extra = fields, tags = (preferred.tags + other.tags).distinct(), favorite = preferred.favorite || other.favorite,
        interval = plan.interval, firstDue = plan.firstDue,
        notes = (listOf(preferred.notes,other.notes) + details).filter(String::isNotBlank).distinct().joinToString("\n")
    )
    return save(merged).save(Person(id = drop, deleted = true, revision = people.getValue(drop).revision,
        mergedInto = keep)).prune()
}

data class ImportPlan(val fresh: List<Person>, val conflicts: List<Person>)

fun Book.planImport(rows: List<Person>): ImportPlan {
    val used = people.values.filterNot { it.deleted }.flatMap { it.keys() }.toMutableSet()
    val fresh = mutableListOf<Person>()
    val conflicts = mutableListOf<Person>()
    for (row in rows) {
        val keys = row.keys()
        if (keys.any { it in used }) conflicts.add(row)
        else { fresh.add(row); used.addAll(keys) }
    }
    return ImportPlan(fresh,conflicts)
}

fun Book.addAll(rows: List<Person>): Book {
    require(rows.map { it.id }.toSet().size == rows.size)
    require(rows.all { it.active && it.id !in people && it.name.isNotBlank() && it.mergedInto == null })
    val stamp = System.currentTimeMillis()
    return copy(people = people + rows.associate { it.id to it.copy(changed = stamp, revision = uid()) })
}
