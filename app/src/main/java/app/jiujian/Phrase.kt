package app.jiujian

import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek

data class Phrase(val category: Category,val kind: String,val date: LocalDate,val amount: String,
                  val candidates: List<Person>,val warning: String)

private val absoluteDate = Regex("""(?<!\d)(?:(\d{4}[-年/]|(?:今年|明年|后年|去年)\s*))?(\d{1,2})[-月/](\d{1,2})[日号]?(?!\d)""")
private val weekDay = Regex("""(上上|上|下下|下|本|这)?(?:周|星期|礼拜)([一二三四五六日天])""")
private val relativeDate = Regex("""大后天|前天|昨天|今天|明天|后天|(?<!\d)(\d{1,3})天后""")
private val price = Regex("""(?:[¥￥]\s*(-?\d[\d,.，]*)|(?<![\d.-])(-?\d[\d,.，]*)\s*(?:元|块))""")
private val grouped = Regex("""\d{1,3}(?:[,，]\d{3})+(?:\.\d{1,2})?""")

fun parsePhrase(text: String,people: Collection<Person>,today: LocalDate): Phrase {
    val explicit = absoluteDate.find(text)
    val relative = relativeDate.find(text)
    val weekday = weekDay.find(text)
    var warning = ""
    val date = runCatching {
        when {
            explicit != null -> {
                val (y,m,d) = explicit.destructured
                val year = when (y.trim()) {
                    "去年" -> today.year-1
                    "明年" -> today.year+1
                    "后年" -> today.year+2
                    "今年","" -> today.year
                    else -> y.dropLast(1).toInt()
                }
                LocalDate.of(year,m.toInt(),d.toInt())
            }
            relative != null -> today.plusDays(when (relative.value) {
                "前天" -> -2L
                "昨天" -> -1L
                "今天" -> 0L
                "明天" -> 1L
                "后天" -> 2L
                "大后天" -> 3L
                else -> relative.groupValues[1].toLong()
            })
            weekday != null -> {
                val (week,day) = weekday.destructured
                val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val result = monday.plusDays("一二三四五六日天".indexOf(day).coerceAtMost(6).toLong())
                when (week) {
                    "上上" -> result.minusWeeks(2)
                    "上" -> result.minusWeeks(1)
                    "下下" -> result.plusWeeks(2)
                    "下" -> result.plusWeeks(1)
                    "" -> if (result < today && "上周" !in text) result.plusWeeks(1) else result
                    else -> result
                }
            }
            else -> today
        }
    }.mapCatching { it.also { day -> require(day.toEpochDay() in -365000L..365000L) } }
        .getOrElse { warning = "日期无效，暂用今天，请在编辑页修改"; today }
    fun mentions(vararg words: String) = words.any { text.contains(it) }
    val task = date > today || mentions("提醒","待办","记得","答应","计划","别忘","需要跟进")
    val gift = mentions("送给","送了","送出","收到","借入","借出","礼金","红包","礼物")
    val type = when {
        task -> Category.TASK to when {
            mentions("约","聚餐","见面","吃饭") -> "约见"
            mentions("等对方") -> "等对方的"
            else -> "我答应的"
        }
        gift -> Category.GIFT to listOf("借出","借入","收到").firstOrNull { it in text }.orEmpty().ifBlank { "送出" }
        mentions("毕业","结婚","升职","搬家","创业","退休","生子") ->
            Category.LIFE to Category.LIFE.choices.first { it in text }
        mentions("随记","灵感","喜欢","忌口","下次聊") -> Category.NOTE to when {
            mentions("灵感") -> "灵感"
            mentions("喜欢","忌口") -> "喜好"
            else -> "下次聊"
        }
        else -> Category.TALK to when {
            mentions("电话","通话") -> "通话"
            mentions("午饭","晚饭","吃饭","聚餐") -> "聚餐"
            mentions("微信","消息") -> "消息"
            mentions("邮件") -> "邮件"
            else -> "见面"
        }
    }
    val raw = price.find(text)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }.orEmpty()
        .trimEnd(',', '，', '.')
    val money = if (grouped.matches(raw)) raw.filterNot { it == ',' || it == '，' } else raw
    if (type.first == Category.GIFT && money.isNotEmpty() && parseCents(money) == null)
        warning = listOf(warning,"金额格式有误，请在编辑页核对").filter(String::isNotEmpty).joinToString("。")
    val matches = people.filter { it.active && it.name.isNotBlank() && text.contains(it.name,true) }
        .sortedByDescending { it.name.length }
    return Phrase(type.first,type.second,date,if (type.first == Category.GIFT && parseCents(money) != null) money else "",matches,warning)
}
