package app.jiujian

import android.content.Intent
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.time.*

@Composable
fun ToolsRow(book: Book, open: (Page) -> Unit) {
    val count = book.people.values.count { it.trashed } + book.events.values.count { it.trashed }
    Column(Modifier.fillMaxWidth().background(White,CardShape).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("人脉管理",modifier = Modifier.padding(start = 10.dp).weight(1f),fontWeight = Bold)
            TextButton({ open(Page.Storage) }) { Text("数据管理") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ open(Page.Transfer) }) { Text("导入导出") }
            TextButton({ open(Page.Duplicates) }) { Text("重复联系人") }
            TextButton({ open(Page.Bin) }) { Text(if (count > 0) "回收站 $count" else "回收站") }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ open(Page.Templates) }) { Text("记录模板") }
            TextButton({ open(Page.Recovery) }) { Text("恢复中心") }
            TextButton({ open(Page.Assistant) }) { Text("AI 助手") }
        }
        FilledTonalButton({ open(Page.Strategy) },Modifier.fillMaxWidth()) { Text("AI 谋士") }
        FilledTonalButton({ open(Page.Practice) },Modifier.fillMaxWidth()) { Text("对话演练") }
    }
}

@Composable
fun Recycle(book: Book, model: Journal, back: () -> Unit) {
    val people = book.people.values.filter { it.trashed && !it.deleted }.sortedByDescending { it.changed }
    val entries = book.events.values.filter { it.trashed && !it.deleted }.sortedByDescending { it.changed }
    var purge by remember(book) { mutableStateOf<((Book) -> Book)?>(null) }
    Header("回收站",back)
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("移入回收站的内容随加密同步保留，直到你永久删除。恢复联系人会带回原来的关系和足迹。单独删除的足迹需单独恢复。", color = Muted)
        }
        if (people.isEmpty() && entries.isEmpty()) item { Section("回收站为空") }
        if (people.isNotEmpty()) item { Section("联系人 · ${people.size}") }
        items(people,key = { "p" + it.id }) { p ->
            BinCard(p.name, p.changed, { model.edit({ it.save(p.copy(trashed = false)) }) {} },
                { purge = { it.remove(p) } })
        }
        if (entries.isNotEmpty()) item { Section("足迹 · ${entries.size}") }
        items(entries,key = { "e" + it.id }) { e ->
            val names = e.participants.mapNotNull { book.people[it]?.name }.joinToString("、")
            BinCard("$names · ${e.kind}\n${e.note}", e.changed, {
                model.edit({ it.record(e.copy(trashed = false)) }) {}
            }, { purge = { it.record(e.copy(deleted = true)) } })
        }
    }
    purge?.let { action ->
        Confirm("永久删除？","该操作会同步到其他设备，无法撤销，并清空本机恢复历史。永久删除联系人也会移除其个人足迹和关系。",
            { purge = null }) { model.edit(action) {} }
    }
}

@Composable
private fun BinCard(label: String, stamp: Long, restore: () -> Unit, purge: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp)) {
        Text(label, fontWeight = Bold, maxLines = 4)
        Text("移入于 " + Instant.ofEpochMilli(stamp).atZone(ZoneId.systemDefault()).toLocalDate(),color = Muted,fontSize = 13.sp)
        Row {
            TextButton(restore) { Text("恢复") }
            TextButton(purge) { Text("永久删除",color = Rust) }
        }
    }
}

@Composable
fun ResolveDuplicates(book: Book, model: Journal, back: () -> Unit) {
    val pairs = remember(book) { book.duplicates() }
    var choice by remember(book) { mutableStateOf<Pair<Person,Person>?>(null) }
    Header("重复联系人",back)
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("仅提示电话、微信、QQ 或姓名相同的档案。同名可能是不同的人，请核对后再合并。",color = Muted) }
        if (pairs.isEmpty()) item { Section("未发现疑似重复") }
        items(pairs) { pair ->
            Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Badge(pair.reason + "相同", pair.reason == "姓名")
                for ((a,b) in listOf(pair.left to pair.right,pair.right to pair.left)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.name,fontWeight = Bold)
                            Text(listOf(a.phone,a.accountText(Messenger.WECHAT),a.accountText(Messenger.QQ),a.city,a.company,a.notes).filter(String::isNotBlank)
                                .joinToString(" · "),color = Muted,fontSize = 13.sp,maxLines = 4)
                        }
                        TextButton({ choice = a to b }) { Text("以此为主") }
                    }
                }
            }
        }
    }
    choice?.let { (a,b) ->
        Confirm("合并到「${a.name}」？","优先保留所选资料与联系计划。补齐空白字段，冲突的联系方式写入备注。足迹和关系将转移，同一对关系保留较新的一条。合并无法撤销，并清空本机恢复历史。",
            { choice = null }) { model.edit({ it.combine(a,b) }) {} }
    }
}

@Composable
fun Transfer(book: Book, model: Journal, back: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<List<Person>?>(null) }
    var include by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf<ContactFormat?>(null) }
    var format by rememberSaveable { mutableStateOf(ContactFormat.CSV) }
    val active = book.people.values.filter { it.active }
    val busy = running || model.writing || model.syncing

    fun read(block: () -> List<Person>) {
        running = true
        scope.launch {
            try {
                preview = withContext(Dispatchers.IO) { block() }
                include = false
                message = ""
            } catch (_: Exception) { message = "读取失败，请检查格式、姓名和文件大小，尚未导入。" }
            finally { running = false }
        }
    }
    val pick = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) result.data?.data?.let { uri ->
            read {
                require(uri.scheme == "content" && uri.authority == android.provider.ContactsContract.AUTHORITY)
                val fields = arrayOf(Phone.DISPLAY_NAME,Phone.NUMBER)
                requireNotNull(resolver.query(uri,fields,null,null,null)).use {
                    require(it.moveToFirst())
                    val phone = it.getString(1).orEmpty()
                    val name = it.getString(0).orEmpty().ifBlank { phone }
                    require(name.isNotBlank())
                    listOf(Person(name = name,phone = phone))
                }
            }
        }
    }
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) read {
            require(uri.scheme == "content")
            requireNotNull(resolver.openInputStream(uri)).use { input ->
                val output = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    require(output.size() + n <= 4 * 1024 * 1024)
                    output.write(chunk,0,n)
                }
                readContacts(output.toByteArray().decodeToString(throwOnInvalidSequence = true))
            }
        }
    }
    val create = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        val uri = result.data?.data?.takeIf { result.resultCode == android.app.Activity.RESULT_OK && it.scheme == "content" }
        if (uri != null) {
            running = true
            scope.launch {
                message = try {
                    withContext(Dispatchers.IO) {
                        val bytes = writeContacts(active,format).toByteArray()
                        require(bytes.size <= 4 * 1024 * 1024)
                        requireNotNull(resolver.openOutputStream(uri,"wt")).use { it.write(bytes) }
                    }
                    "已导出 ${active.size} 位联系人"
                } catch (_: Exception) { "导出失败，请检查保存位置和数据大小" }
                running = false
            }
        }
    }
    Header("导入导出",back)
    Form {
        if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotBlank()) Text(message,color = Pine)
        val rows = preview
        if (rows == null) {
            Section("添加到久见")
            Primary("从手机通讯录选择号码",!busy) {
                try { pick.launch(Intent(Intent.ACTION_PICK).setType(Phone.CONTENT_TYPE)) }
                catch (_: Exception) { message = "当前设备没有可用的通讯录，请尝试文件导入" }
            }
            OutlinedButton({ open.launch(arrayOf("*/*")) },Modifier.fillMaxWidth(),enabled = !busy) { Text("选择 CSV、JSON 或 vCard") }
            Text("支持 UTF-8 文件，最多 4 MiB、5000 人。CSV 首行需有姓名或 name 列。vCard 取首个电话。JSON 请使用久见导出的联系人格式。", color = Muted)
            Section("导出 ${active.size} 位联系人")
            Text("导出为明文，包含私人资料。CSV 和 vCard 包含电话、微信、QQ 等常用字段，JSON 包含分类、资源、需求、礼物偏好、家人、兴趣、履历和纪念日，不含头像。均不含回收站、关系与足迹。完整迁移请使用加密备份。",color = Rust)
            ContactFormat.entries.forEach { f ->
                OutlinedButton({ exporting = f },Modifier.fillMaxWidth(),enabled = !busy && active.size in 1..5000) {
                    Text("导出 " + if (f == ContactFormat.VCARD) "vCard" else f.name)
                }
            }
        } else {
            val plan = remember(rows,book) { book.planImport(rows) }
            Section("确认导入 · ${rows.size} 人")
            Text("新增 ${plan.fresh.size} 人，疑似重复 ${plan.conflicts.size} 人。已有档案保持不变。")
            if (plan.conflicts.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(include, { include = it })
                    Text("也将疑似重复项另存为新联系人")
                }
            }
            val accepted = if (include) rows else plan.fresh
            val projected by produceState<Long?>(null,book,accepted) {
                value = null
                value = withContext(Dispatchers.Default) { CloudFile.size(book.addAll(accepted)) }
            }
            if (accepted.isNotEmpty()) {
                val estimate = projected
                if (estimate == null) Text("正在核对导入后的容量…",color = Muted)
                else BookCapacity(estimate,importing = true)
            }
            Primary("导入 ${accepted.size} 人", !busy && accepted.isNotEmpty() &&
                (projected ?: Long.MAX_VALUE) <= BACKUP_LIMIT) {
                model.edit({ require(it === book); it.addAll(accepted) }) {
                    message = "已导入 ${accepted.size} 位联系人"
                    preview = null
                }
            }
            TextButton({ preview = null }) { Text("取消导入") }
            val conflicts = plan.conflicts.mapTo(mutableSetOf()) { it.id }
            rows.take(30).forEach { p -> Text((if (p.id in conflicts) "疑似重复 · " else "") +
                (listOf(p.name,p.phone) + p.accounts().map { "${it.app.label} ${it.id}" }).filter(String::isNotBlank).joinToString(" · ")) }
            if (rows.size > 30) Text("预览仅展示前 30 人",color = Muted)
        }
    }
    exporting?.let { f ->
        Confirm("导出明文档案？","文件包含联系人信息和备注。请只保存到你信任的位置。",
            { exporting = null }) {
            format = f
            create.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(f.mime).putExtra(Intent.EXTRA_TITLE,"久见联系人-${LocalDate.now()}.${f.suffix}"))
        }
    }
}
