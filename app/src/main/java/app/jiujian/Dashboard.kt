package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun Dashboard(book: Book,today: LocalDate,back: () -> Unit,show: (Person) -> Unit) {
    var mode by rememberSaveable { mutableStateOf("月度回顾") }
    var delta by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf("需留意") }
    val month = YearMonth.from(today).minusMonths(delta.toLong())
    val timeline = remember(book) { book.timeline() }
    val report = remember(timeline,month) { monthlyStats(timeline,month) }
    val people = remember(book,today) {
        rhythms(book.profiles(timeline),timeline,today).sortedWith(compareBy<Rhythm> { it.signal() }
            .thenBy { it.dueIn }.thenByDescending { it.gap })
    }
    val count = people.count { it.signal().warning }
    Header("人脉看板",back)
    Column(Modifier.padding(horizontal = gutter)) {
        Chips(listOf("月度回顾","关系健康"),mode) { mode = it }
    }
    if (mode == "关系健康") {
        val selected = people.filter { r -> when (filter) {
            "需留意" -> r.signal().warning
            "全部" -> true
            else -> r.signal().title == filter
        } }
        Column(Modifier.padding(horizontal = gutter)) {
            Text("当前有 $count 人值得留意",fontSize = 21.sp,fontWeight = Bold)
            Text("按联系计划和已记互动判断。设置了联系计划时，按你的计划提醒。",color = Muted,fontSize = 14.sp)
            Chips(listOf("需留意","全部") + Signal.entries.map { it.title },filter) { filter = it }
        }
        key(filter) {
            LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (selected.isEmpty()) item { Text("当前分类没有联系人",color = Muted) }
                items(selected,key = { it.person.id }) { row ->
                    Column(Modifier.fillMaxWidth().clip(CardShape).background(White).clickable { show(row.person) }
                        .padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Avatar(row.person)
                            Text(row.person.name,Modifier.weight(1f),fontWeight = Bold)
                            Badge(row.signal().title,row.signal().warning)
                        }
                        Text(row.explain(),color = if (row.signal().warning) Rust else Pine)
                        Text("近 30 天 ${row.recent} 次  ·  此前 30 天 ${row.previous} 次  ·  待办 ${row.tasks} 项",fontSize = 13.sp,color = Muted)
                    }
                }
            }
        }
        return
    }
    key(month) {
        LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ delta++ }) { Icon(Icons.Outlined.ChevronLeft,"上个月") }
                    Text("${month.year} 年 ${month.monthValue} 月",Modifier.weight(1f),fontWeight = Bold,fontSize = 20.sp)
                    TextButton({ delta = 0 },enabled = delta > 0) { Text("本月") }
                    IconButton({ delta-- },enabled = delta > 0) { Icon(Icons.Outlined.ChevronRight,"下个月") }
                }
                Box(Modifier.fillMaxWidth().clip(CardShape)) {
                    Flight(Modifier.matchParentSize().background(Color(0xff124e47)))
                    Column(Modifier.padding(20.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("联系了 ${report.contacts.size} 位朋友",color = Color.White)
                        Text("${report.total} 次互动",color = Color.White,fontWeight = Bold,fontSize = 32.sp)
                        Text("活跃 ${report.activeDays} 天  ·  多人互动 ${report.groups} 次  ·  上月共 ${report.previous} 次",color = Color.White,fontSize = 14.sp)
                    }
                }
            }
            item {
                Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Section("每天的互动")
                    val peak = maxOf(report.daily.maxOrNull() ?: 0,1)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(3.dp),verticalAlignment = Alignment.Bottom) {
                        report.daily.forEachIndexed { i,n ->
                            Box(Modifier.weight(1f).height((4+68f*n/peak).dp)
                                .background(if (n == 0) Mint else Pine,RoundedCornerShape(4.dp))
                                .semantics { contentDescription = "${i+1} 日互动 $n 次" })
                        }
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                        for (d in listOf(1,8,15,22,report.daily.size)) Text("$d 日",fontSize = 12.sp,color = Muted)
                    }
                    HorizontalDivider()
                    Text("首次互动 ${report.first} 人  ·  当月待办完成 ${report.completed} / ${report.tasks} 项")
                    if (report.kinds.isNotEmpty()) Text(report.kinds.take(4).joinToString("  ·  ") { "${it.first} ${it.second} 次" },color = Pine)
                }
            }
            item {
                Row(Modifier.fillMaxWidth().background(Mint,CardShape).clickable { mode = "关系健康" }.padding(16.dp)) {
                    Text("当前有 $count 人值得留意",Modifier.weight(1f),color = Pine,fontWeight = Bold)
                    Icon(Icons.Outlined.ChevronRight,null,tint = Pine)
                }
                Section("这个月联系过的人")
                if (report.contacts.isEmpty()) Text("这个月还没有互动记录",color = Muted)
            }
            items(report.contacts,key = { it.first }) { (id,n) ->
                val person = book.people.getValue(id)
                Row(Modifier.fillMaxWidth().background(White,CardShape).clickable { show(person) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Avatar(person)
                    Text(person.name,Modifier.weight(1f),fontWeight = Bold)
                    Badge("$n 次")
                }
            }
        }
    }
}
