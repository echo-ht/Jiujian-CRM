package app.jiujian

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import java.time.*
import java.time.format.DateTimeFormatter

@Composable
internal fun MemorySyncScreen(data: DeviceData,busy: Boolean,back: () -> Unit,
                              sync: (MemoryPreview?,Map<String,Boolean>,(MemoryPreview?) -> Unit) -> Unit) {
    var review by remember(data) { mutableStateOf<MemoryPreview?>(null) }
    var choices by remember(review) { mutableStateOf(emptyMap<String,Boolean>()) }
    Header("同步谋士记忆",back)
    val preview = review
    Form {
        if (data.synced == 0L) {
            Panel("先连接云端",true) {
                Text("请到「我的」配置 WebDAV 或 S3 并完成人脉同步，再回到这里。")
                Hint("普通同步和备份不会上传目标。")
            }
            return@Form
        }
        Panel(if (data.config.s3) "S3 · 独立加密文件" else "WebDAV · 独立加密文件",true) {
            Text(data.config.target().let { it.newBuilder().setPathSegment(it.pathSize-1,MEMORY_FILE).build().toString() })
            Hint("仅手动同步。包括全部目标、资源、行动、反馈、渠道、关联 ID 和删除标记。底线字段、个人偏好、提炼的经验、已读状态和 AI 配置仅留本机。")
            Hint("先在两端同步人脉。沿用同步口令，请核对云端位置。")
            val base = data.memoryBase
            if (base == null || base.location != data.config.memoryLocation()) Text("本机没有此位置的记忆同步记录",color = Rust)
            else Hint("上次同步 · "+Instant.ofEpochMilli(base.synced).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
        }
        if (preview == null) {
            Primary("读取云端并预览",!busy) { sync(null,emptyMap()) { review = it } }
            return@Form
        }
        val changes = preview.rows.filter { it.change != MemoryChange.SAME }
        Text("共 ${preview.rows.size} 个目标 · ${changes.size} 项变化")
        if (preview.remote == null) Hint("确认后将在此位置新建记忆文件。")
        fun names(ids: Set<String>) = ids.joinToString("、") { data.book.people[it]?.name ?: "未同步联系人" }
        val added = preview.stopped-data.strategy.stopped
        val released = data.strategy.stopped-preview.stopped
        if (added.isNotEmpty()) Text("本机新增停止联系 · "+names(added),color = Rust)
        if (released.isNotEmpty()) Text("另一端已确认恢复建议 · "+names(released),color = Rust)
        Hint("合并后停止联系共 ${preview.stopped.size} 人。拒绝记录保留。发生冲突时请选择要保留的完整版本。")
        changes.forEach { row ->
            Panel(row.change.label+" · "+(row.local ?: row.cloud)!!.title) {
                if (row.change == MemoryChange.REMOVE) {
                    Text("删除优先，将清除这个目标在两端的内容及本机底线。",color = Rust)
                } else {
                    listOf(true to row.local,false to row.cloud).forEach side@{ (local,g) ->
                        if (g == null) return@side
                        val label = if (local) "本机" else "云端"
                        Text("$label · ${g.title} · ${g.status.label} · 第 ${g.stage+1} 阶段")
                        Hint("${g.success} · ${LocalDate.ofEpochDay(g.finish)} 截止")
                        Text(g.current.action)
                        g.history.lastOrNull()?.let { Hint(it.kind+" "+it.detail) }
                        if (row.change == MemoryChange.CONFLICT) {
                            var more by remember(row,local) { mutableStateOf(false) }
                            TextButton({ more = !more }) { Text(if (more) "收起" else "查看${label}完整计划") }
                            if (more) {
                                Hint("资源 · ${g.resources}")
                                Hint("协助人 · "+if (g.contact.isEmpty()) "无" else data.book.people[g.contact]?.name ?: "档案不可用")
                                g.channels.forEach { Hint(it.title+" · "+it.label()+" · "+it.url) }
                                g.steps.forEach { Hint(it.action+" · "+it.test) }
                                g.history.forEach { Hint("${LocalDate.ofEpochDay(it.day)} · ${it.kind} ${it.detail} ${it.prior}") }
                            }
                            OutlinedButton({ choices = choices + (row.id to local) },Modifier.fillMaxWidth()) {
                                Text((if (choices[row.id] == local) "已选 · " else "")+"保留$label")
                            }
                        }
                    }
                }
            }
        }
        Primary("确认合并并同步",!busy && changes.all { it.change != MemoryChange.CONFLICT || it.id in choices }) {
            sync(preview,choices) { review = null }
        }
        TextButton({ review = null },enabled = !busy) { Text("放弃本次预览") }
    }
}
