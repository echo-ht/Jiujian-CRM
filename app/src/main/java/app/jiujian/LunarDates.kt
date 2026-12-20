package app.jiujian

import android.icu.util.Calendar
import android.icu.util.ChineseCalendar
import android.icu.util.TimeZone
import java.time.LocalDate

object LunarDates {
    private data class Month(val first: LocalDate,val length: Int)
    private val regular by lazy {
        val result = List(12) { mutableListOf<Month>() }
        for ((newYear,lengths) in lunarYears) {
            var first = LocalDate.parse(newYear)
            var index = 0
            for (length in lengths) {
                if (length > 0) result[index++].add(Month(first,length))
                first = first.plusDays(kotlin.math.abs(length).toLong())
            }
        }
        result
    }

    private var base: LocalDate? = null
    private val days = mutableMapOf<Int, LocalDate>()

    // Evaluate once per civil day, at noon in China. Skip leap months and observe
    // the 30th on the 29th when that month has only 29 days.
    @Synchronized
    fun next(value: String, today: LocalDate): LocalDate? {
        // Older Android ICU data can put the 2027 new moon a day late. Use the
        // same verified month boundaries on every device throughout this range.
        if (today.year in 2021..2050) {
            val month = value.substringBefore('-').toInt()
            val day = value.substringAfter('-').toInt()
            return regular[month-1].firstNotNullOfOrNull {
                val date = it.first.plusDays(minOf(it.length,day)-1L)
                date.takeIf { candidate -> candidate >= today }
            }
        }
        if (base != today) {
            days.clear()
            val cal = ChineseCalendar(TimeZone.getTimeZone("Asia/Shanghai"))
            for (i in 0L..385L) {
                val date = today.plusDays(i)
                cal.timeInMillis = date.toEpochDay() * 86400000L + 14400000L
                if (cal.get(Calendar.IS_LEAP_MONTH) != 0) continue
                val m = cal.get(Calendar.MONTH) + 1
                val d = cal.get(Calendar.DAY_OF_MONTH)
                days.putIfAbsent(m * 100 + d, date)
                if (d == 29 && cal.getActualMaximum(Calendar.DAY_OF_MONTH) == 29)
                    days.putIfAbsent(m * 100 + 30, date)
            }
            base = today
        }
        return days[value.replace("-", "").toInt()]
    }
}
