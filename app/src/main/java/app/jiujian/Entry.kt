package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.math.BigDecimal

@Composable
internal fun matchingContacts(people: Collection<Person>,query: String): List<Person> {
    val index = remember(people) {
        people.filter { it.active }.sortedBy { it.name }.map { DirectoryEntry(Profile(it,null)) }
    }
    return remember(index,query) {
        val terms = searchTerms(query)
        index.filter { it.matches(terms) }.map { it.profile.person }
    }
}

@Composable
fun PersonPicker(people: Collection<Person>, close: () -> Unit, priority: List<String> = emptyList(), choose: (Person) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, confirmButton = { TextButton(close) { Text("取消") } },
        title = { Text("选择联系人") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("姓名、拼音、城市或标签", query) { query = it }
                val matches = matchingContacts(people,query)
                val list = remember(matches,priority,query) {
                    if (query.isNotBlank() || priority.isEmpty()) matches
                    else matches.sortedBy { priority.indexOf(it.id).takeIf { n -> n >= 0 } ?: Int.MAX_VALUE }
                }
                if (priority.isNotEmpty() && query.isBlank()) Text("最近互动与星标优先",color = Pine,fontSize = 13.sp)
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    if (list.isEmpty()) item { Text("没有可选的联系人", color = Muted) }
                    items(list, key = { it.id }) { p ->
                        Row(Modifier.fillMaxWidth().clickable { choose(p) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Avatar(p)
                            Column {
                                Text(p.name, fontWeight = Bold)
                                val desc = listOf(p.city,p.company,p.phone.takeLast(4)).filter(String::isNotBlank)
                                if (desc.isNotEmpty()) Text(desc.joinToString(" · "), color = Muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        })
}

@Composable
fun EntryEditor(p: Person, book: Book, original: Encounter?, initial: Category, today: LocalDate,
                busy: Boolean, back: () -> Unit, seed: String, plannedDay: Long?, plannedKind: String, plannedAmount: String, templates: List<RecordTemplate>, assistant: AssistantConfig, save: (Encounter) -> Unit) {
    val openedRevision = rememberSaveable { original?.revision.orEmpty() }
    val stale = openedRevision != original?.revision.orEmpty()
    val draft = rememberDraft(original?.files.orEmpty())
    var category by rememberSaveable { mutableStateOf(original?.category ?: initial) }
    var day by rememberSaveable { mutableLongStateOf(original?.day ?: plannedDay ?: today.toEpochDay()) }
    var kind by rememberSaveable { mutableStateOf(original?.kind ?: plannedKind.takeIf { it in category.choices } ?: category.choices.first()) }
    var note by rememberSaveable { mutableStateOf(original?.note ?: seed) }
    var location by rememberSaveable { mutableStateOf(original?.location.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(original?.cents?.let { BigDecimal.valueOf(it,2).toPlainString() } ?: plannedAmount) }
    var pinned by rememberSaveable { mutableStateOf(original?.pinned ?: false) }
    var others by rememberSaveable { mutableStateOf<List<String>>(ArrayList(original?.participants.orEmpty() - p.id)) }
    var picking by remember { mutableStateOf(false) }
    var cadence by rememberSaveable { mutableStateOf(original?.cadence ?: Cadence.NONE) }
    var lead by rememberSaveable { mutableIntStateOf(original?.lead ?: 0) }
    var repayBy by rememberSaveable { mutableStateOf(original?.repayBy) }
    val gift = category == Category.GIFT
    val task = category == Category.TASK
    val loan = gift && kind in listOf("借出","借入")
    val datesOk = !loan || ((repayBy ?: day) >= day && (original?.settled ?: day) >= day)
    val cents = if (gift) parseCents(amount) else null
    val validAmount = !gift || amount.isEmpty() || cents != null
    val validDay = task || day <= today.toEpochDay()
    val valid = !stale && datesOk && !draft.loading && validDay && validAmount && (category == Category.TALK || note.isNotBlank()) && (!gift || others.isEmpty())
    val submit = {
        val base = original ?: Encounter(personId = p.id, day = day, kind = kind, note = "")
        val participants = listOf(p.id) + others
        val first = base.personId.takeIf { it in participants } ?: p.id
        save(base.copy(personId = first, others = participants - first, day = day, kind = kind, note = note.trim(),
            cadence = if (task) cadence else Cadence.NONE, lead = if (task) lead else 0,
            anchorDay = base.anchorDay.takeIf { task && day == base.day && cadence == base.cadence },
            snooze = base.snooze.takeIf { task && day == base.day && lead == base.lead },
            repayBy = repayBy.takeIf { loan }, settled = base.settled.takeIf { loan && kind == base.kind },
            location = location.trim(), cents = cents, category = category, pinned = pinned, files = draft.files))
    }
    Header(if (original == null) "新增记录" else "编辑记录", back) {
        TextButton(submit, enabled = !busy && valid) { Text("保存") }
    }
    Form {
        if (stale) Text("记录已变更，请先复制需要保留的内容，返回后重新编辑。",color = Rust)
        if (original == null) Chips(Category.entries.map { it.label }, category.label) { label ->
            val target = Category.entries.first { it.label == label }
            if (target != category) { category = target; kind = target.choices.first() }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("与 ${p.name}", Modifier.weight(1f), fontWeight = Bold, fontSize = 21.sp)
            if (!gift && book.people.values.any { it.active && it.id != p.id && it.id !in others })
                TextButton({ picking = true }) { Text("＋ 参与人") }
        }
        if (others.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                others.forEach { id ->
                    InputChip(true, { others = ArrayList(others - id) }, { Text(book.people[id]?.name ?: "已移除") },
                        trailingIcon = { Icon(Icons.Outlined.Close,"移除参与人",Modifier.size(16.dp)) })
                }
            }
            Text(if (gift) "礼簿按人记账，请先移除其他参与人" else "这条记录在所有参与人的时间线中共享，修改会同步生效。",
                color = if (gift) Rust else Muted, fontSize = 13.sp)
        }
        if (original == null) TemplatePicker(templates,category) { template ->
            kind = template.kind
            note = appendText(note,template.render(p,LocalDate.ofEpochDay(day)))
        }
        Chips(category.choices, kind) { kind = it }
        PickDate(if (task) "截止日期" else "发生日期", day, today, pastOnly = !task, clearable = false) { it?.let { day = it } }
        if (!validDay) Text("未来安排请使用待办", color = Rust)
        if (task && original?.done != true) {
            Section("重复与提醒")
            Chips(Cadence.entries.map { it.label },cadence.label) { label -> cadence = Cadence.entries.first { it.label == label } }
            val options = listOf(0,1,3,7).associateWith { if (it == 0) "当天" else "提前 $it 天" }
            Chips(options.values.toList(),options.getValue(lead)) { label -> lead = options.entries.first { it.value == label }.key }
            Text("在「我的」开启每日提醒后生效。完成重复待办会生成下一个未来日期的待办，跳过已错过的周期。",color = Muted,fontSize = 13.sp)
        }
        if (gift) {
            if (loan) {
                PickDate("约定归还",repayBy,today,clearable = true) { repayBy = it }
                if (!datesOk) Text("借还日期不能早于发生日期",color = Rust)
            }
            Field("金额（元，可选）", amount, KeyboardType.Decimal) { amount = it }
            if (!validAmount) Text("最多九位整数、两位小数，请勿输入负数", color = Rust)
        }
        Field(when (category) {
            Category.TALK -> "聊了什么？"
            Category.TASK -> "要记得做什么 *"
            Category.GIFT -> "礼物、场合或人情 *"
            else -> "值得记下的事 *"
        }, note, lines = 3) { note = it }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Dictation { text -> note = appendText(note,text) }
            AssistantAction(assistant,AssistantMode.EXTRACT,note) { result ->
                note = appendText(note,result.asNote())
                if (location.isBlank()) location = result.place
                else if (result.place.isNotBlank() && result.place != location) note = appendText(note,"地点  " + result.place)
            }
        }
        Field("地点（可选）", location) { location = it }
        MediaPicker(draft)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(pinned, { pinned = it })
            Text("  在联系前速览中置顶")
        }
        Primary("保存${category.label}", !busy && valid, submit)
    }
    if (picking) PersonPicker(book.people.values.filter { it.id !in others && it.id != p.id }, { picking = false }) {
        others = ArrayList(others + it.id)
        picking = false
    }
}

@Composable
fun EntryCard(e: Encounter, book: Book, today: LocalDate, open: () -> Unit, update: (Encounter) -> Unit,
              remove: (() -> Unit)? = null, owner: String? = null) {
    val names = e.participants.filter { it != owner }.mapNotNull { book.people[it]?.name }.joinToString("、")
    val overdue = e.pending && e.day < today.toEpochDay()
    val task = e.category == Category.TASK
    Column(Modifier.fillMaxWidth().background(White,CardShape).clickable(onClick = open).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Badge(when { e.done -> "已完成"; overdue -> "逾期"; e.remindOn(today.toEpochDay()) && e.day > today.toEpochDay() -> "即将到期"; else -> e.category.label }, overdue || e.category == Category.GIFT)
            Text((if (task) "截止 " else "") + dateLabel(e.day,today), Modifier.weight(1f), color = Muted, fontSize = 13.sp)
            if (e.pinned) Icon(Icons.Outlined.PushPin, "已置顶", Modifier.size(17.dp), tint = Rust)
            if (remove != null) IconButton(remove) { Icon(Icons.Outlined.DeleteOutline, "删除记录", tint = Muted) }
        }
        Text(listOf(e.kind, names, e.cents?.let(::money).orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
            color = Ink, fontWeight = Bold)
        if (e.note.isNotEmpty()) Text(e.note, lineHeight = 23.sp)
        if (e.files.isNotEmpty()) MediaStrip(e.files)
        if (e.location.isNotBlank()) Text(e.location, color = Muted, fontSize = 13.sp)
        if (e.gathering) Text("邀请 ${e.participants.size} 人 · 确认 ${e.participants.count { e.reply(it) == Reply.YES }} 人",color = Pine)
        if (task) {
            val child = when {
                e.gathering -> book.events[e.meetingId()]
                e.cadence != Cadence.NONE -> book.events[e.successorId()]
                else -> null
            }
            if (child != null && !child.rolledBack && (child.trashed || child.deleted)) {
                val label = if (e.gathering) "见面记录" else "下一期"
                Text(if (child.deleted) "$label 已永久删除，不会自动重建。"
                    else "$label 已移入回收站，请在回收站恢复。",color = Rust)
            }
            PlanActions(e,today,update)
        }
        if (e.loan) LoanActions(e,today,update)
    }
}
