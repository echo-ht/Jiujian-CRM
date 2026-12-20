package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*

@Composable
fun Review(year: Int, report: AnnualReport, book: Book, month: Int, pick: (Int) -> Unit, show: (Person) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().clip(CardShape)) {
            Flight(Modifier.matchParentSize().then(Modifier.background(Color(0xff124e47))))
            Column(Modifier.padding(18.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$year · 年度人脉报告",fontSize = 18.sp,color = Color.White,fontWeight = Bold)
                Text("${report.total} 次互动",fontSize = 30.sp,color = Color.White,fontWeight = Bold)
                Text("${report.reach.size} 位朋友 · ${report.days} 个有联系的日子",color = Color.White)
            }
        }
        Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Section("每月互动",if (month != 0) "全年" else "") { pick(0) }
            val max = maxOf(1,report.months.maxOrNull() ?: 0)
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.Bottom) {
                report.months.forEachIndexed { index,n ->
                    val m = index+1
                    val selected = month == m
                    Column(Modifier.weight(1f).semantics { contentDescription = "${m}月互动 $n 次" }
                        .clickable { pick(if (selected) 0 else m) },horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.width(12.dp).height((4 + 76f*n/max).dp).background(when {
                            selected -> Rust
                            n == 0 || month > 0 -> Mint
                            else -> Pine
                        },RoundedCornerShape(6.dp)))
                        Text(m.toString(),fontSize = 11.sp,color = if (selected) Rust else Muted)
                    }
                }
            }
            Text(if (month == 0) "点月份查看当月记录" else "${month} 月 · ${report.months[month-1]} 次互动，已筛选下方记录",
                color = Pine,fontSize = 13.sp)
        }
        Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("这一年的相遇",fontWeight = Bold,fontSize = 18.sp)
            Text("首次记录互动 ${report.newPeople} 人 · 多人互动 ${report.groupTalks} 次")
            if (report.taskCount > 0) Text("到期待办已完成 ${report.completed} / ${report.taskCount} 项")
            if (report.kinds.isNotEmpty()) Text(report.kinds.take(3).joinToString(" · ") { "${it.first} ${it.second} 次" },color = Pine)
            if (report.places.isNotEmpty()) Text("常去地点  " + report.places.take(3).joinToString("、") { it.first },color = Muted)
            if (report.reach.isNotEmpty()) {
                HorizontalDivider()
                Text("互动最多的朋友",fontWeight = Bold)
                for ((id,n) in report.reach.take(5)) {
                    val p = book.people.getValue(id)
                    Row(Modifier.fillMaxWidth().clickable { show(p) },verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(p)
                        Text(p.name,Modifier.weight(1f))
                        Badge("$n 次")
                    }
                }
            }
        }
        Section(if (month == 0) "全年记录" else "${month} 月的记录")
    }
}
