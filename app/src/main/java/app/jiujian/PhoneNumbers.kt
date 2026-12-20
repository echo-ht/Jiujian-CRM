package app.jiujian

import java.time.LocalDate
import java.util.Locale

private val phoneSplit = Regex("""[,，、;；/\n]+""")
private val phoneField = Regex("""(?:(?:备用|工作|家庭|办公|公司|私人|联系|紧急|其他)?(?:电话|手机|座机|热线)(?:号码|号)?|(?:work|home|office|other|cell|backup)?(?:phone|mobile|tel|telephone)(?:number)?)[0-9一二三四]*""")
private val phoneForm = Regex("""\+?(?:[0-9]{1,4}[ -]*)?(?:\([0-9]{2,5}\)[ -]*)?[0-9]+(?:[ -]+[0-9]+)*""")
private val ipPrefixes = listOf("17951","12593","17911","17909","17901")
private val chinaMobile = Regex("1[3-9][0-9]{9}")

// Only formatting may be removed. Never turn arbitrary text, an extension or a service code into a call.
internal fun dialDigits(raw: String): String? {
    if (raw.length !in 1..48) return null
    val value = raw.trim().replace('＋','+').replace('（','(').replace('）',')').replace('－','-')
        .replace('\u00a0',' ').map { if (it in '０'..'９') '0' + (it - '０') else it }.joinToString("")
    val body = if (value.startsWith("tel:",true)) value.drop(4).trim() else value
    if (body.any { it !in "0123456789- ()+" } || !phoneForm.matches(body)) return null
    val groups = body.split(' ','-').filter { it.count(Char::isDigit) >= 7 }
    if (groups.size > 1 || (groups.isNotEmpty() && body.lastIndexOf(groups.last()) + groups.last().length < body.length)) return null
    val number = body.filter { it == '+' || it in '0'..'9' }
    val digits = number.removePrefix("+")
    val max = if (number.startsWith("00")) 17 else if (ipPrefixes.any(number::startsWith)) 16 else 15
    if (digits.length !in 3..max) return null
    if (number.startsWith("+0") || (number.startsWith("+") && digits.length < 7)) return null
    return number
}

internal fun normalizePhone(raw: String): String {
    val number = dialDigits(raw) ?: return ""
    val international = number.startsWith("+") || number.startsWith("00")
    var digits = if (number.startsWith("+")) number.drop(1) else number.removePrefix("00")
    if (!international) {
        val ip = ipPrefixes.firstOrNull { digits.startsWith(it) && digits.length >= it.length + 7 }
        if (ip != null) digits = digits.drop(ip.length)
    }
    if (digits.startsWith("86") && digits.length >= 12) {
        val rest = digits.drop(2)
        when {
            chinaMobile.matches(rest) || rest.startsWith("0") -> return rest
            rest.startsWith("400") || rest.startsWith("800") -> return rest
            (rest.length == 10 && rest.startsWith("10")) ||
                (rest.length in 10..11 && rest[0] in '2'..'9') -> return "0$rest"
        }
    }
    if (international) return "+$digits"
    return if (digits.startsWith("0") && chinaMobile.matches(digits.drop(1))) digits.drop(1) else digits
}

internal fun personPhones(p: Person): List<String> {
    val phones = linkedMapOf<String,String>()
    fun collect(value: String) {
        for (part in value.split(phoneSplit)) {
            val phone = dialDigits(part) ?: continue
            phones.putIfAbsent(phone,part.trim())
        }
    }
    collect(p.phone)
    for ((field,value) in p.extra) {
        val key = field.lowercase(Locale.ROOT).filterNot { it in " _-" }
        if (phoneField.matches(key)) collect(value)
    }
    return phones.values.toList()
}

internal data class CallerCard(val ids: List<String>, val name: String = "", val details: List<String> = emptyList()) {
    val shared get() = ids.size > 1
}

internal data class CallerDisplay(val title: String, val details: List<String> = emptyList())

internal data class CallerVisibility(val name: Boolean, val lockName: Boolean, val brief: Boolean) {
    fun display(card: CallerCard,screenLocked: Boolean): CallerDisplay {
        val showName = if (screenLocked) lockName else name
        val title = when {
            !showName -> "久见联系人来电"
            card.shared -> "${card.ids.size} 位联系人共用此号码"
            else -> card.name
        }
        return CallerDisplay(title,if (brief && !screenLocked && !card.shared) card.details else emptyList())
    }
}

internal fun followupTitle(card: CallerCard,showName: Boolean,screenLocked: Boolean) = when {
    !showName || screenLocked -> "通话已结束"
    card.shared -> "共用号码 · 请选择通话对象"
    else -> "刚与 ${card.name} 通话"
}

private fun String.brief() = trim().take(90).replace(Regex("\\s+")," ")

internal fun matchCaller(book: Book, incoming: String, today: LocalDate = LocalDate.now(),
                         includeBrief: Boolean = false): CallerCard? {
    val target = normalizePhone(incoming)
    if (target.length < 5) return null
    // A local landline suffix alone cannot identify its area code.
    val matches = book.people.values.filter { p ->
        p.active && personPhones(p).any { normalizePhone(it) == target }
    }
    if (matches.isEmpty()) return null
    val ids = matches.map { it.id }
    val person = matches.singleOrNull() ?: return CallerCard(ids)
    val card = CallerCard(ids,person.name.brief())
    if (!includeBrief) return card
    var last: Encounter? = null
    var task: Encounter? = null
    for (event in book.events.values) {
        if (event.deleted || event.trashed || (person.id != event.personId && person.id !in event.others)) continue
        if (event.category == Category.TALK && (last == null || event.day > last.day ||
                (event.day == last.day && event.changed > last.changed))) last = event
        if (event.pending && (task == null || event.day < task.day)) task = event
    }
    val details = buildList {
        val summary = (listOf(person.segment,person.company,person.city) + person.tags.take(2))
            .filter(String::isNotBlank).distinct().joinToString(" · ").brief()
        if (summary.isNotEmpty()) add(summary)
        last?.let { add("上次${it.kind}（${dateLabel(it.day,today)}） ${it.note.brief()}") }
        if (person.topics.isNotBlank()) add("下次聊  ${person.topics.brief()}")
        task?.let { add("待办（${dateLabel(it.day,today)}） ${it.note.brief().ifBlank { it.kind }}") }
    }
    return card.copy(details = details)
}
