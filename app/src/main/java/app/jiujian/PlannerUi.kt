package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import java.time.LocalDate

@Composable
fun Suggestions(book: Book, today: LocalDate, back: () -> Unit, show: (Person) -> Unit) {
    val list = remember(book,today) { suggestions(book,today) }
    Header("联系建议",back)
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("优先看今天的重要日子、待办和联系计划，再看看最近联系变少的朋友。建议在本机生成，点卡片查看档案。",fontSize = 14.sp,color = Muted)
        }
        if (list.isEmpty()) item { Empty(Icons.Outlined.Coffee,"暂时没有建议","可以给重要的朋友加星标，或记录一次互动。") }
        items(list,key = { it.person.id }) { row ->
            val p = row.person
            Column(Modifier.fillMaxWidth().clip(CardShape).background(White).clickable { show(p) }.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Avatar(p)
                    Text(p.name,Modifier.weight(1f),fontWeight = Bold,fontSize = 18.sp)
                    if (p.favorite) Icon(Icons.Outlined.Star,"星标",tint = Rust)
                }
                Text(row.reasons.joinToString(" · "),color = if (row.priority >= 85) Rust else Pine,fontWeight = Bold)
                row.last?.let { last ->
                    Text("上次${last.kind}  ${dateLabel(last.day,today)}  ${last.note}",maxLines = 3,color = Muted,fontSize = 14.sp)
                }
                val topic = p.topics.ifBlank { p.interests.joinToString("、").ifBlank { p.likes } }
                if (row.paused) Text("对方已明确不希望联系，仅列出待办和借还事项。",color = Rust)
                else if (topic.isNotBlank()) Text("可以聊聊  $topic",Modifier.fillMaxWidth().background(Mint,CardShape).padding(12.dp),color = Pine)
            }
        }
    }
}

@Composable
fun PlanActions(e: Encounter,today: LocalDate,update: (Encounter) -> Unit) {
    var later by remember { mutableStateOf(false) }
    val asleep = e.snooze != null && e.snooze > today.toEpochDay()
    val details = listOfNotNull(e.cadence.label.takeIf { e.cadence != Cadence.NONE },
        if (e.lead > 0) "提前 ${e.lead} 天" else null,if (asleep) "${dateLabel(e.snooze!!,today)}再提醒" else null)
    if (details.isNotEmpty()) Text(details.joinToString(" · "),fontSize = 13.sp,color = Muted)
    if (e.done && e.cadence != Cadence.NONE) {
        Text("本期已完成，下期单独管理",fontSize = 13.sp,color = Pine)
        return
    }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledTonalButton({ update(e.copy(done = !e.done,snooze = null)) }) { Text(if (e.done) "重新打开" else "完成") }
        if (!e.done) {
            if (asleep) TextButton({ update(e.copy(snooze = null)) }) { Text("取消稍后提醒") }
            else TextButton({ later = true }) { Text("稍后提醒") }
            TextButton({ update(e.copy(day = maxOf(e.day,today.toEpochDay())+1,snooze = null,anchorDay = null)) }) {
                Text(if (e.day > today.toEpochDay()) "延后一天" else "推到明天")
            }
        }
    }
    if (later) AlertDialog(onDismissRequest = { later = false },title = { Text("稍后提醒") },text = {
        Column {
            Text("暂时从「今日」和提醒中隐藏，原截止日不变。")
            for (n in listOf(1,3,7)) TextButton({
                later = false
                update(e.copy(snooze = today.toEpochDay()+n))
            }) { Text(if (n == 1) "明天再提醒" else "$n 天后再提醒") }
        }
    },confirmButton = { TextButton({ later = false }) { Text("取消") } })
}

@Composable
fun LoanActions(e: Encounter,today: LocalDate,update: (Encounter) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val settled = e.settled
    val label = when {
        settled != null -> "已归还 · ${dateLabel(settled,today)}"
        e.repayBy != null -> "未归还 · 约定 ${dateLabel(e.repayBy,today)}"
        else -> "未归还"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),color = if (e.loanDue(today.toEpochDay())) Rust else Pine,fontSize = 14.sp)
        TextButton({ confirm = true }) { Text(if (settled == null) "标记归还" else "撤销归还") }
    }
    if (confirm) Confirm(if (settled == null) "已全部归还？" else "撤销归还？",
        if (settled == null) "将今天记作归还日，并从未结清统计中移除。" else "将重新计入未结清统计。",{ confirm = false }) {
        update(e.copy(settled = if (settled == null) today.toEpochDay() else null))
    }
}

@Composable
fun GiftTotals(gifts: List<Encounter>,today: LocalDate) {
    val totals = remember(gifts,today) { ledger(gifts,today.toEpochDay()) }
    Column(Modifier.fillMaxWidth().background(Mint,CardShape).padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val stats = listOf("送出" to totals.sent,"收到" to totals.received,"待收回" to totals.outgoing,"待归还" to totals.incoming)
        for (pair in stats.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((label,amount) in pair) Column(Modifier.weight(1f)) {
                Text(label,color = Pine,fontSize = 13.sp)
                Text(money(amount),fontWeight = Bold,fontSize = 17.sp)
            }
        }
        Text("礼金净收 ${money(totals.received-totals.sent)}",color = Pine,fontSize = 14.sp)
        Text("未结清 ${totals.openLoans} 笔 · 到期 ${totals.due} 笔 · 已归还 ${totals.completed} 笔",fontSize = 13.sp)
        Text("金额仅汇总已填金额的记录。借还单独统计。",fontSize = 12.sp,color = Muted)
    }
}
