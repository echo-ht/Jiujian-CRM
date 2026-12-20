package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import java.time.LocalDate

@Composable
fun ProfileDatesEditor(history: List<Experience>, dates: List<Anniversary>, today: LocalDate,
                       changeHistory: (List<Experience>) -> Unit, changeDates: (List<Anniversary>) -> Unit) {
    var edit by rememberSaveable { mutableIntStateOf(-1) }
    var anniversary by rememberSaveable { mutableStateOf(false) }
    Section("工作与教育","＋ 添加经历") { anniversary = false; edit = history.size }
    history.forEachIndexed { i, h ->
        HistoryRow(h,Modifier.clickable { anniversary = false; edit = i })
    }
    Section("纪念日","＋ 添加日期") { anniversary = true; edit = dates.size }
    dates.forEachIndexed { i, a ->
        Row(Modifier.fillMaxWidth().background(White,CardShape).clickable { anniversary = true; edit = i }.padding(14.dp)) {
            Text(a.label,Modifier.weight(1f))
            Text(LocalDate.ofEpochDay(a.day).toString(),color = Muted)
        }
    }
    if (edit < 0) return
    val original = history.getOrNull(edit)?.takeUnless { anniversary }
    val prior = dates.getOrNull(edit)?.takeIf { anniversary }
    var name by rememberSaveable { mutableStateOf(original?.organization ?: prior?.label.orEmpty()) }
    var role by rememberSaveable { mutableStateOf(original?.role.orEmpty()) }
    var school by rememberSaveable { mutableStateOf(original?.education ?: false) }
    var start by rememberSaveable { mutableLongStateOf(original?.start ?: prior?.day ?: today.toEpochDay()) }
    var end by rememberSaveable { mutableStateOf(original?.end) }
    val valid = end == null || end!! >= start
    AlertDialog(onDismissRequest = { edit = -1 },
        title = { Text(if (anniversary) "每年纪念日" else "个人经历") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!anniversary) Chips(listOf("工作","教育"),if (school) "教育" else "工作") { school = it == "教育" }
                Field(if (anniversary) "纪念日名称" else if (school) "学校" else "单位",name) { name = it }
                if (!anniversary) Field(if (school) "专业或学位" else "职位",role) { role = it }
                PickDate(if (anniversary) "日期" else "开始",start,today,pastOnly = !anniversary,clearable = false) { start = it!! }
                if (!anniversary) {
                    PickDate("结束",end,today,pastOnly = true,clearable = true) { end = it }
                    Text(if (valid) "不填结束日期表示至今" else "结束日期不能早于开始日期",color = if (valid) Muted else Rust)
                } else Text("按公历每年提醒。2 月 29 日在平年按 2 月 28 日计算。",color = Muted)
                if (original != null || prior != null) TextButton({
                    if (anniversary) changeDates(dates.filterIndexed { i, _ -> i != edit })
                    else changeHistory(history.filterIndexed { i, _ -> i != edit })
                    edit = -1
                }) { Text("移除此项",color = Rust) }
            }
        },
        confirmButton = {
            TextButton({
                if (anniversary) {
                    val a = Anniversary(name.trim(),start)
                    changeDates(dates.toMutableList().apply { if (edit == size) add(a) else this[edit] = a })
                } else {
                    val h = Experience(name.trim(),role.trim(),start,end,school)
                    changeHistory(history.toMutableList().apply { if (edit == size) add(h) else this[edit] = h })
                }
                edit = -1
            },enabled = valid && name.isNotBlank()) { Text("确定") }
        },dismissButton = { TextButton({ edit = -1 }) { Text("取消") } })
}

@Composable
private fun HistoryRow(h: Experience,modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(8.dp),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(if (h.education) Icons.Outlined.School else Icons.Outlined.WorkOutline,null,tint = Pine)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(h.organization,fontWeight = Bold)
            if (h.role.isNotBlank()) Text(h.role,fontSize = 14.sp)
            Text("${LocalDate.ofEpochDay(h.start)}  —  ${h.end?.let(LocalDate::ofEpochDay) ?: "至今"}", color = Muted,fontSize = 13.sp)
        }
    }
}

@Composable
fun ProfileDates(p: Person, today: LocalDate) {
    Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp)) {
        if (p.history.isNotEmpty()) Section("工作与教育")
        p.history.sortedByDescending { it.start }.forEach { HistoryRow(it) }
        if (p.anniversaries.isNotEmpty()) Section("纪念日")
        p.anniversaries.sortedBy { it.next(today) }.forEach { a ->
            val date = a.next(today)
            Row(Modifier.padding(vertical = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                Text(a.title(date),Modifier.weight(1f))
                Badge(dateLabel(date.toEpochDay(),today),date == today)
            }
        }
    }
}

@Composable
fun OccasionRow(item: Occasion,today: LocalDate,show: (Person) -> Unit) {
    Row(Modifier.fillMaxWidth().background(White,CardShape).clickable { show(item.person) }.padding(15.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
        Avatar(item.person)
        Column(Modifier.weight(1f)) {
            Text(item.person.name,fontWeight = Bold)
            Text(item.title,fontSize = 14.sp,color = Muted)
        }
        Badge(dateLabel(item.date.toEpochDay(),today),true)
    }
}
