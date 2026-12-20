package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ConflictReview(rows: List<Difference>,close: () -> Unit,apply: (Map<String,Decision>) -> Unit) {
    if (rows.isEmpty()) return
    val choices = remember(rows) { mutableStateMapOf<String,Decision>() }
    AlertDialog(onDismissRequest = close,title = { Text("同步前核对 · ${choices.size} / ${rows.size}") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text("两端都有改动，或没有共同的同步版本。下方只显示差异，每项保留所选的一整条记录。取消不会上传。",color = Muted) }
                items(rows,key = { it.key }) { row ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(row.title,fontWeight = Bold)
                        for (local in listOf(true,false)) {
                            val selected = choices[row.key]?.useLocal == local
                            Row(Modifier.fillMaxWidth().background(if (selected) Mint else White,CardShape)
                                .clickable { choices[row.key] = Decision(row,local) }.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                RadioButton(selected,null)
                                Column {
                                    Text(if (local) "保留本机" else "保留云端",color = Pine,fontWeight = Bold)
                                    Text(if (local) row.local else row.remote,fontSize = 14.sp)
                                }
                            }
                        }
                    }
                }
            }
        },confirmButton = {
            TextButton({ apply(choices.toMap()) },enabled = choices.size == rows.size) { Text("确认并重新同步") }
        },dismissButton = { TextButton(close) { Text("取消") } })
}

@Composable
fun RecoveryCenter(model: Journal,data: DeviceData,back: () -> Unit) {
    val busy = model.writing || model.syncing
    var clear by remember { mutableStateOf(false) }
    var restore by remember(data) { mutableStateOf<Revision?>(null) }
    Header("恢复中心",back) {
        TextButton({ clear = true },enabled = !busy && data.versions.isNotEmpty()) { Text("清空历史") }
    }
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(Mint,CardShape).padding(18.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("本机历史 · ${data.versions.size} 个恢复点",fontWeight = Bold,fontSize = 19.sp,color = Pine)
                Text("保留最近 20 次变更前的资料，历史文本合计最多 6 MiB。仅存本机。永久删除或合并联系人会清空历史。",fontSize = 14.sp)
                Text("换机或卸载前请另行导出加密备份。",fontSize = 14.sp,color = Pine)
            }
        }
        if (data.versions.isEmpty()) item { Text("下次修改资料后，这里会显示恢复点。",color = Muted) }
        itemsIndexed(data.versions,key = { _,v -> v.id }) { i,v ->
            Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${v.title}前 · ${stamp(v.time)}",fontWeight = Bold)
                Text("该次变更涉及  " + v.counts,color = Muted,fontSize = 14.sp)
                val names = (v.previous.people.values.map { it.name } + v.addedPeople.mapNotNull { data.book.people[it]?.name } +
                    v.previous.events.values.map { it.note.ifBlank { it.kind } } +
                    v.addedEvents.mapNotNull { data.book.events[it]?.note }).filter { it.isNotBlank() }
                if (names.isNotEmpty()) Text(names.take(3).joinToString("、"),maxLines = 2)
                TextButton({ restore = v },enabled = !busy) { Text("预览恢复 · 回退 ${i+1} 次变更") }
            }
        }
    }
    if (clear) Confirm("清空本机恢复历史？","清空后无法回退，当前资料和外部备份不变。",{ clear = false },model::clearHistory)
    restore?.let { v ->
        val message by produceState<String?>(null,v) {
            value = withContext(Dispatchers.Default) {
                runCatching {
                    val old = data.version(v.id)
                    fun stats(book: Book) = "${book.people.values.count { it.active }} 位联系人 · ${book.timeline().size} 条足迹"
                    val reopened = old.events.values.filter { it.pending && data.book.events[it.id]?.done == true }
                    val details = listOfNotNull(
                        reopened.count { it.cadence != Cadence.NONE }.takeIf { it > 0 }?.let {
                            "重新打开 $it 项重复待办。回退撤销的下一期将在完成时重新生成。"
                        },
                        reopened.count { it.gathering }.takeIf { it > 0 }?.let {
                            "重新打开 $it 场聚会。回退撤销见面后可重新核对到场。"
                        }
                    ).joinToString("\n")
                    "当前  ${stats(data.book)}\n恢复后  ${stats(old)}\n$details\n将恢复到这次变更之前。此后新增的人和足迹移入回收站，后加的关系解除。暂停自动同步，设备设置不变。核对后手动同步会把恢复结果合入云端。"
                }.getOrDefault("")
            }
        }
        val preview = message
        when {
            preview == null -> AlertDialog(onDismissRequest = { restore = null },title = { Text("正在预览恢复点") },
                text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
                confirmButton = { TextButton({ restore = null }) { Text("取消") } })
            preview.isEmpty() -> AlertDialog(onDismissRequest = { restore = null },title = { Text("无法读取恢复点") },
                confirmButton = { TextButton({ restore = null }) { Text("关闭") } })
            else -> Confirm("恢复到 ${stamp(v.time)}？",preview,{ restore = null }) { model.restore(v.id) }
        }
    }
}
