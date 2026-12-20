package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun MonthView(book: Book, timeline: List<Encounter>, today: LocalDate, open: (Encounter) -> Unit,
              update: (Encounter) -> Unit, show: (Person) -> Unit) {
    var day by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val date = LocalDate.ofEpochDay(day)
    val month = YearMonth.from(date)
    val start = month.atDay(1)
    val last = month.atEndOfMonth()
    val people = remember(book) { book.profiles(timeline) }
    val occasions = remember(book,month) {
        book.anniversaries(start,last) + people.mapNotNull {
            val next = it.person.nextBirthday(start)
            if (next == null || next > last) null else Occasion(it.person,next,if (it.person.lunar) "农历生日" else "生日")
        }
    }
    val due = remember(people,month) { people.filter { it.due in start.toEpochDay()..last.toEpochDay() } }
    val history = remember(timeline) { timeline.groupBy { it.day } }
    val planned = remember(occasions,due) { occasions.map { it.date.toEpochDay() }.toSet() + due.mapNotNull { it.due } }
    val selected = history[day].orEmpty()
    val highlights = occasions.filter { it.date == date }
    val contacts = due.filter { it.due == day }
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(White,CardShape).padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ day = date.minusMonths(1).toEpochDay() }) { Icon(Icons.Outlined.ChevronLeft,"上个月") }
                    Text("${date.year} 年 ${date.monthValue} 月",Modifier.weight(1f),fontSize = 18.sp,fontWeight = Bold)
                    TextButton({ day = today.toEpochDay() }) { Text("今天") }
                    IconButton({ day = date.plusMonths(1).toEpochDay() }) { Icon(Icons.Outlined.ChevronRight,"下个月") }
                }
                Row {
                    for (label in "一二三四五六日") Box(Modifier.weight(1f).height(30.dp),contentAlignment = Alignment.Center) {
                        Text(label.toString(),color = Muted,fontSize = 13.sp)
                    }
                }
                val offset = start.dayOfWeek.value - 1
                repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
                    Row {
                        for (column in 0..6) {
                            val number = week * 7 + column - offset + 1
                            if (number !in 1..month.lengthOfMonth()) {
                                Spacer(Modifier.weight(1f))
                                continue
                            }
                            val d = month.atDay(number)
                            val id = d.toEpochDay()
                            val entries = history[id].orEmpty()
                            val marks = id in planned || entries.any { it.pending }
                            val records = entries.any { !it.pending }
                            val bg = if (id == day) Pine else if (d == today) Mint else White
                            Column(Modifier.weight(1f).heightIn(min = 44.dp).background(bg,CircleShape)
                                .semantics { contentDescription = "$d" + (if (marks) " 有安排" else "") + if (records) " 有记录" else "" }
                                .clickable { day = id }.padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
                                Text(number.toString(),color = if (id == day) White else Ink)
                                Row(Modifier.height(6.dp),horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    if (marks) Box(Modifier.size(5.dp).background(if (id == day) White else Rust,CircleShape))
                                    if (records) Box(Modifier.size(5.dp).background(if (id == day) White else Pine,CircleShape))
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp),horizontalArrangement = Arrangement.SpaceEvenly) {
                    Text("●  安排与纪念日",color = Rust,fontSize = 12.sp)
                    Text("●  过往记录",color = Pine,fontSize = 12.sp)
                }
            }
        }
        item { Section("${date.monthValue} 月 ${date.dayOfMonth} 日  ·  ${selected.size + highlights.size + contacts.size} 项") }
        if (selected.isEmpty() && highlights.isEmpty() && contacts.isEmpty()) item { Text("这天没有记录或安排",color = Muted) }
        items(highlights) { OccasionRow(it,today,show) }
        items(contacts) { PersonRow(it,today,show) }
        items(selected.sortedByDescending { it.pending },key = { it.id }) { e -> EntryCard(e,book,today,{ open(e) },update) }
    }
}
