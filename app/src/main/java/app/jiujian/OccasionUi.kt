package app.jiujian

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import java.time.LocalDate
import kotlinx.serialization.encodeToString

@Composable
fun Plans(book: Book,today: LocalDate,back: () -> Unit,open: (Encounter) -> Unit,
          update: (Encounter) -> Unit,create: (Boolean) -> Unit) {
    var tab by rememberSaveable { mutableStateOf("聚会安排") }
    var history by rememberSaveable { mutableStateOf(false) }
    val gathering = tab == "聚会安排"
    val rows = remember(book,gathering,history) {
        book.timeline().filter { it.category == Category.TASK && it.kind == (if (gathering) PARTY else GREETING) &&
            it.done == history }.sortedBy { if (history) -it.day else it.day }
    }
    Header("聚会与问候",back)
    Column(Modifier.padding(horizontal = gutter)) {
        Chips(listOf("聚会安排","问候计划"),tab) { tab = it; history = false }
        Primary(if (gathering) "筹备聚会" else "安排问候") { create(gathering) }
    }
    key(tab,history) {
        LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Section((if (history) "已完成" else "待办") + " · ${rows.size}",if (history) "返回待办" else "查看已完成") { history = !history }
                Text(if (gathering) "点卡片管理邀请，聚会后可按实际到场人员记一次互动。直接点完成只结束待办。"
                    else "点卡片查看联系人。问候只会生成待办，消息由你自己发送。",fontSize = 14.sp,color = Muted)
            }
            items(rows,key = { it.id }) { e -> EntryCard(e,book,today,{ open(e) },update) }
        }
    }
}

@Composable
private fun LeadTime(value: Int,change: (Int) -> Unit) {
    val options = mapOf(0 to "当天",1 to "提前 1 天",3 to "提前 3 天",7 to "提前 7 天")
    Section("提醒时间")
    Chips(options.values.toList(),options.getValue(value)) { text -> change(options.entries.first { it.value == text }.key) }
    Text("请在「我的」启用每日汇总提醒。",fontSize = 13.sp,color = Muted)
}

@Composable
private fun GuestPicker(book: Book,chosen: List<String>,close: () -> Unit,apply: (List<String>) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var ids by rememberSaveable { mutableStateOf<List<String>>(ArrayList(chosen)) }
    val selected = remember(ids) { ids.toSet() }
    val people = matchingContacts(book.people.values,query)
    AlertDialog(onDismissRequest = close,title = { Text("选择名单") },text = {
        Column {
            Field("姓名、拼音或标签",query) { query = it }
            Row {
                TextButton({ ids = ArrayList((ids + people.map { it.id }).distinct()) }) { Text("全选结果") }
                TextButton({ ids = arrayListOf() }) { Text("清空") }
            }
            LazyColumn(Modifier.heightIn(max = 350.dp)) {
                items(people,key = { it.id }) { p ->
                    val checked = p.id in selected
                    Row(Modifier.fillMaxWidth().clickable { ids = ArrayList(if (checked) ids - p.id else ids + p.id) }
                        .padding(vertical = 10.dp),verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked,null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(p.name,fontWeight = Bold)
                            val hint = listOf(p.city,p.company,p.phone.takeLast(4)).filter(String::isNotBlank)
                            if (hint.isNotEmpty()) Text(hint.joinToString(" · "),fontSize = 13.sp,color = Muted)
                        }
                    }
                }
            }
        }
    },confirmButton = { TextButton({ apply(ids); close() }) { Text("确定 · ${ids.size} 人") } },
        dismissButton = { TextButton(close) { Text("取消") } })
}

@Composable
fun GatheringEditor(model: Journal,book: Book,base: Encounter?,today: LocalDate,back: () -> Unit) {
    val busy = model.syncing || model.writing
    var day by rememberSaveable { mutableLongStateOf(base?.day ?: today.toEpochDay()) }
    var note by rememberSaveable { mutableStateOf(base?.note.orEmpty()) }
    var location by rememberSaveable { mutableStateOf(base?.location.orEmpty()) }
    var lead by rememberSaveable { mutableIntStateOf(base?.lead ?: 0) }
    var ids by rememberSaveable { mutableStateOf<List<String>>(ArrayList(base?.participants.orEmpty())) }
    var data by rememberSaveable { mutableStateOf(codec.encodeToString(base?.replies.orEmpty())) }
    val replies = remember(data) { codec.decodeFromString<Map<String,Reply>>(data) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var finish by rememberSaveable { mutableStateOf(false) }
    var attended by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var detail by rememberSaveable { mutableStateOf("") }
    val openedRevision = rememberSaveable { base?.revision.orEmpty() }
    val stale = openedRevision != base?.revision.orEmpty()
    val valid = !busy && !stale && ids.isNotEmpty() && note.isNotBlank() && ids.all { book.people[it]?.active == true }
    val selected = remember(ids) { ids.toSet() }
    fun draft() = (base ?: Encounter(personId = ids.first(),category = Category.TASK,kind = PARTY,day = day,note = note))
        .copy(note = note.trim(),personId = ids.first(),others = ids.drop(1),location = location.trim(),day = day,lead = lead,
            snooze = base?.snooze.takeIf { day == base?.day && lead == base?.lead },replies = replies.filterKeys { it in selected })
    if (picking) GuestPicker(book,ids,{ picking = false }) { selection ->
        ids = ArrayList(selection)
        val selected = selection.toSet()
        data = codec.encodeToString(replies.filterKeys { it in selected })
    }
    if (finish && !stale) {
        BackHandler { finish = false }
        Header("确认实际到场", { finish = false })
        LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("只给勾选的人记一次见面，并完成聚会待办。",color = Muted)
                Field("聚会回顾，可选",detail,lines = 2) { detail = it }
            }
            items(ids) { id ->
                Row(Modifier.fillMaxWidth().background(White,CardShape).clickable {
                    attended = ArrayList(if (id in attended) attended - id else attended + id)
                }.padding(16.dp),verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(id in attended,null)
                    Text("  " + book.people[id]?.name,Modifier.weight(1f))
                    Badge((replies[id] ?: Reply.PLANNED).label)
                }
            }
            item { Primary("记录见面 · ${attended.size} 人",valid && attended.isNotEmpty()) {
                model.edit({ it.finishMeeting(draft(),attended,detail,today) },back)
            } }
        }
        return
    }
    Header(if (base == null) "筹备聚会" else "聚会详情",back) {
        TextButton({ model.edit({ it.record(draft()) },back) },enabled = valid) { Text("保存聚会") }
    }
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (stale) Text("聚会已变更，请返回后重新打开。",color = Rust)
                Field("聚会主题 *",note) { note = it }
                Field("地点",location) { location = it }
                PickDate("聚会日期",day,today,clearable = false) { day = it!! }
                Section("邀请名单 · ${ids.size} 人","选择名单") { picking = true }
                Text("已确认 ${ids.count { replies[it] == Reply.YES }} 人 · 仅记录回复，不会发送邀请",color = Pine,fontSize = 14.sp)
            }
        }
        items(ids,key = { it }) { id ->
            Column(Modifier.fillMaxWidth().background(White,CardShape).padding(12.dp)) {
                Text(book.people[id]?.name.orEmpty(),fontWeight = Bold)
                Chips(Reply.entries.map { it.label },(replies[id] ?: Reply.PLANNED).label) { label ->
                    data = codec.encodeToString(replies + (id to Reply.entries.first { it.label == label }))
                }
            }
        }
        item {
            LeadTime(lead) { lead = it }
            if (base != null && base.pending && day <= today.toEpochDay() && book.canGenerate(base.meetingId())) {
                Primary("聚会结束，核对到场",valid) {
                    attended = ArrayList(ids.filter { replies[it] == Reply.YES })
                    finish = true
                }
            }
        }
    }
}

@Composable
fun Greetings(model: Journal,book: Book,today: LocalDate,back: () -> Unit) {
    var choice by rememberSaveable { mutableStateOf(Festival.SPRING) }
    var day by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var lead by rememberSaveable { mutableIntStateOf(0) }
    var ids by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val label = if (choice == Festival.CUSTOM) title.trim() else choice.title
    val date = LocalDate.ofEpochDay(day)
    val rows = remember(book,today,choice,date,ids,label,body,lead) {
        ids.mapNotNull { id ->
            val person = book.people[id]?.takeIf { it.active } ?: return@mapNotNull null
            val due = choice.next(today,person,date) ?: return@mapNotNull null
            greetingTask(person,due,label,body,lead)
        }.sortedBy { it.day }
    }
    val fresh = rows.filter { it.id !in book.events }
    if (picking) GuestPicker(book,ids,{ picking = false }) { ids = ArrayList(it) }
    Header("安排问候",back)
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Chips(Festival.entries.map { it.title },choice.title) { text -> choice = Festival.entries.first { it.title == text } }
                if (choice == Festival.CUSTOM) {
                    Field("节日名称",title) { title = it.take(60) }
                    PickDate("问候日期",day,today,clearable = false) { day = it!! }
                    if (date < today) Text("请选择今天或未来的日期",color = Rust)
                } else if (choice == Festival.BIRTHDAY) Text("按每个人的下一次生日安排，跳过未填生日的人。",color = Pine)
                else Text("下一次${choice.title}  " + choice.next(today,Person(),date),color = Pine)
                Field("问候草稿，可用 {姓名}",body,lines = 2) { body = it.take(500) }
                if (body.length == 500) Text("问候草稿最多 500 字",color = Muted)
                LeadTime(lead) { lead = it }
                Section("预览 · ${ids.size} 人","选择名单") { picking = true }
                Text("为每人生成一次待办，不自动发送。缺少日期 ${ids.size-rows.size} 人，已有计划（含已删除）${rows.size-fresh.size} 人。",fontSize = 13.sp,color = Muted)
                Primary("创建 ${fresh.size} 项问候",!model.syncing && !model.writing && fresh.isNotEmpty() &&
                    label.isNotEmpty() && (choice != Festival.CUSTOM || date >= today)) {
                    model.edit({ it.addGreetings(fresh) },back)
                }
            }
        }
        items(fresh,key = { it.id }) { e ->
            Column(Modifier.fillMaxWidth().background(White,CardShape).padding(14.dp)) {
                Text(book.people.getValue(e.personId).name + " · " + LocalDate.ofEpochDay(e.day),fontWeight = Bold)
                Text(e.note,color = Muted)
            }
        }
    }
}
