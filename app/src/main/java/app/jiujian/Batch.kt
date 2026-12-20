package app.jiujian

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal enum class BatchAction(val label: String) {
    STAR("加星标"), UNSTAR("取消星标"), TAG("加标签"), REMOVE("移除标签"), SEGMENT("设分类"), INTERVAL("联系周期");

    fun valid(value: String) = when (this) {
        TAG, REMOVE -> value.isNotBlank() && value.none { it in ",，、" }
        SEGMENT -> value.isNotBlank()
        INTERVAL -> value.toIntOrNull() in 1..3650
        else -> true
    }
    fun apply(p: Person,value: String) = when (this) {
        STAR, UNSTAR -> p.copy(favorite = this == STAR)
        TAG -> p.copy(tags = (p.tags + value).distinct())
        REMOVE -> p.copy(tags = p.tags.filterNot { it == value })
        SEGMENT -> p.copy(segment = value)
        INTERVAL -> p.copy(interval = value.toInt())
    }
}

internal fun Book.batch(selected: List<Person>, action: BatchAction, value: String): Book {
    require(selected.isNotEmpty() && action.valid(value))
    val result = people.toMutableMap()
    for (p in selected) {
        require(p.active && result[p.id]?.revision == p.revision)
        val revised = action.apply(p,value)
        if (revised != p) result[p.id] = revised.copy(changed = nextStamp(p.changed),revision = uid())
    }
    return copy(people = result)
}

@Composable
internal fun BatchScreen(model: Journal, rows: List<Profile>, back: () -> Unit) {
    var selected by remember(rows) { mutableStateOf(emptySet<String>()) }
    var action by remember { mutableStateOf(BatchAction.STAR) }
    var input by remember(action) { mutableStateOf("") }
    val value = input.trim()
    val changes = remember(rows,selected,action,value) {
        if (!action.valid(value)) emptyList() else rows.map { it.person }.filter {
            it.id in selected && action.apply(it,value) != it
        }
    }
    var confirm by remember { mutableStateOf(false) }
    val busy = model.writing || model.syncing
    Header("批量编辑",back) {
        TextButton({ selected = if (selected.size == rows.size) emptySet() else rows.map { it.person.id }.toSet() }) {
            Text(if (selected.size == rows.size) "取消全选" else "全选结果")
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = gutter),verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Chips(BatchAction.entries.map { it.label },action.label) { text -> action = BatchAction.entries.first { it.label == text } }
        when (action) {
            BatchAction.STAR, BatchAction.UNSTAR -> Unit
            BatchAction.INTERVAL -> Field("每隔几天联系（1–3650）",input,KeyboardType.Number) { input = it }
            else -> Field(if (action == BatchAction.SEGMENT) "新分类" else "单个标签",input) { input = it }
        }
        Text("已选 ${selected.size} / ${rows.size} 人",fontWeight = Bold)
        LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows,key = { it.person.id }) { row ->
                val p = row.person
                val checked = p.id in selected
                Row(Modifier.fillMaxWidth().clip(CardShape).background(if (checked) Mint else White)
                    .toggleable(checked,role = Role.Checkbox) { selected = if (it) selected + p.id else selected - p.id }
                    .padding(14.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Avatar(p)
                    Column(Modifier.weight(1f)) {
                        Text(p.name,fontWeight = Bold,maxLines = 1,overflow = TextOverflow.Ellipsis)
                        Text((listOf(p.segment,p.company,p.city) + p.tags).filter { it.isNotBlank() }.joinToString(" · ")
                            .ifBlank { if (p.favorite) "已星标" else "未分类" },color = Muted,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    }
                    Checkbox(checked,null)
                }
            }
        }
        Primary("应用到 ${changes.size} 人",changes.isNotEmpty() && !busy) { confirm = true }
        Spacer(Modifier.height(6.dp))
    }
    if (confirm) {
        val detail = when (action) {
            BatchAction.INTERVAL -> "每 $value 天联系，保留单独设置的下次联系日期"
            BatchAction.SEGMENT -> "替换原分类为「$value」"
            else -> action.label + if (value.isBlank()) "" else "「$value」"
        }
        Confirm("确认修改 ${changes.size} 人？","$detail。已跳过无需修改的人。",{ confirm = false }) {
            model.editBatch(changes,action,value,back)
        }
    }
}
