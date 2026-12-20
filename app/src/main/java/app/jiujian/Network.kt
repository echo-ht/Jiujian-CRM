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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.LocalDate

@Composable
fun Connections(p: Person, book: Book, links: List<Bond>, show: (Person) -> Unit, save: (Bond) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Bond?>(null) }
    var deleting by remember { mutableStateOf<Bond?>(null) }
    val contacts = remember(p.id,links) { links.map { it.other(p.id) }.toSet() }
    val mutual = remember(book,contacts) { book.mutualContacts(contacts) }
    val available = book.people.values.filter { it.active && it.id != p.id && it.id !in contacts }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Section("关系网 · ${links.size}", "＋ 添加关系") { picking = true }
        val graph = remember(book) { Relations(book) }
        val view = remember(graph,p.id) { graph.view(focusId = p.id) }
        GraphPanel(graph,view,p.id,"",emptyList()) { id -> if (id != p.id) show(graph.people.getValue(id)) }
        if (links.isEmpty()) {
            Text("把介绍人、亲友和同事关联起来。请先在人脉中建好双方的档案。", color = Muted)
        } else {
            Text("点其他人查看对方的关系网。橙线连接互相认识的人，双指可缩放。", color = Muted, fontSize = 13.sp)
        }
        links.forEach { b ->
            val other = book.people.getValue(b.other(p.id))
            val common = mutual[other.id].orEmpty()
            Row(Modifier.fillMaxWidth().background(White,CardShape).clickable { show(other) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Avatar(other)
                Column(Modifier.weight(1f)) {
                    Text(other.name + " · " + b.label(p.id), fontWeight = Bold)
                    if (b.note.isNotBlank()) Text(b.note, fontSize = 14.sp, color = Muted)
                    if (common.isNotEmpty()) Text("共同认识  " + common.joinToString("、") { book.people.getValue(it).name },
                        color = Pine, fontSize = 13.sp)
                }
                IconButton({ editing = b }) { Icon(Icons.Outlined.Edit,"编辑关系") }
            }
        }
    }
    if (picking) PersonPicker(available, { picking = false }) {
        picking = false
        editing = Bond(p.id, it.id, "朋友")
    }
    editing?.let { b ->
        val other = book.people.getValue(b.other(p.id))
        val presets = mapOf("朋友" to "朋友","介绍人" to "被介绍人","同事" to "同事","同学" to "同学",
            "伴侣" to "伴侣","父母" to "子女","亲戚" to "亲戚","合伙人" to "合伙人")
        var role by rememberSaveable { mutableStateOf(b.label(p.id)) }
        var reverse by rememberSaveable { mutableStateOf(b.label(other.id)) }
        var note by rememberSaveable { mutableStateOf(b.note) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("两人的关系") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chips(presets.keys.toList(),role) { role = it; reverse = presets.getValue(it) }
                Field("${other.name} 是 ${p.name} 的…",role) { role = it }
                Field("${p.name} 是 ${other.name} 的…",reverse) { reverse = it }
                Field("关系备注",note) { note = it }
                if (b.revision.isNotBlank()) TextButton({ deleting = b; editing = null }) { Text("解除关系", color = Rust) }
            }
        }, confirmButton = {
            TextButton({
                save(b.copy(from = p.id, to = other.id, role = role.trim(), reverse = reverse.trim(), note = note.trim()))
                editing = null
            }, enabled = role.isNotBlank() && reverse.isNotBlank()) { Text("保存关系") }
        }, dismissButton = { TextButton({ editing = null }) { Text("取消") } })
    }
    deleting?.let { b -> Confirm("解除关系？", "两人的档案和互动都会保留。", { deleting = null }) { save(b.copy(deleted = true)) } }
}

@Composable
fun Details(p: Person, book: Book, timeline: List<Encounter>, today: LocalDate, busy: Boolean,
            assistant: AssistantConfig, section: String, select: (String) -> Unit, back: () -> Unit, edit: () -> Unit,
            create: (Category) -> Unit, modify: (Encounter) -> Unit, update: (Encounter) -> Unit,
            star: () -> Unit, remove: () -> Unit, show: (Person) -> Unit, draft: (String) -> Unit, gift: (String) -> Unit, connect: (Bond) -> Unit, coach: () -> Unit, practice: () -> Unit, dial: () -> Unit, strategy: () -> Unit, dossier: () -> Unit) {
    var deleting by remember { mutableStateOf(false) }
    var event by remember { mutableStateOf<Encounter?>(null) }
    val events = remember(timeline,p.id) { timeline.filter { p.id == it.personId || p.id in it.others } }
    val talks = events.filter { it.category == Category.TALK }
    val latest = talks.firstOrNull()
    val pending = events.filter { it.pending }.sortedBy { it.day }
    val links = remember(book,p.id) { book.links(p.id) }
    val gifts = events.filter { it.category == Category.GIFT }
    val accounts = remember(p.wechat,p.extra) { p.accounts() }
    val hasPhone = remember(p.phone,p.extra) { personPhones(p).isNotEmpty() }
    Header("联系人", back) {
        IconButton(star, enabled = !busy) {
            Icon(if (p.favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder, "切换星标", tint = Pine)
        }
        IconButton(edit, enabled = !busy) { Icon(Icons.Outlined.Edit,"编辑资料") }
        IconButton({ deleting = true }, enabled = !busy) { Icon(Icons.Outlined.DeleteOutline,"删除联系人", tint = Muted) }
    }
    Column(Modifier.padding(horizontal = gutter)) {
        Row(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Avatar(p,true)
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(p.name, fontSize = 22.sp, fontWeight = Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val subtitle = (listOf(p.segment,p.city,p.company) + p.tags.take(2)).filter(String::isNotBlank)
                if (subtitle.isNotEmpty()) Text(subtitle.joinToString(" · "), color = Muted, fontSize = 13.sp, maxLines = 1)
                val days = latest?.let { today.toEpochDay() - it.day }
                Text(listOfNotNull(p.met?.let { "相识 ${today.toEpochDay() - it} 天" },
                    when (days) { null -> "尚无互动"; 0L -> "今天联系过"; else -> "$days 天未联系" }).joinToString(" · "),
                    color = Pine, fontSize = 13.sp)
            }
            if (hasPhone) FilledTonalIconButton(dial, enabled = !busy) {
                Icon(Icons.Outlined.Call, "拨打电话", tint = Pine)
            }
        }
        Chips(listOf("速览","时间线","待办","礼簿","关系网","人生大事"),section,select)
    }
    key(p.id, section) {
        LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (section == "关系网") {
                item { Connections(p,book,links,show,connect) }
            } else if (section == "速览") {
                if (accounts.isNotEmpty()) item { ChatLinks(accounts,busy) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button({ create(Category.TALK) }, Modifier.weight(1f),enabled = !busy) { Text("记录互动") }
                        FilledTonalButton({ create(Category.TASK) }, Modifier.weight(1f),enabled = !busy) { Text("添加待办") }
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().background(Mint,CardShape).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("联系前速览",Modifier.weight(1f),fontWeight = Bold,fontSize = 18.sp,color = Pine)
                            TextButton(dossier,enabled = !busy) { Text("动态人物档案") }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(coach,Modifier.weight(1f),enabled = !busy) { Text("关系分析") }
                            Button(practice,Modifier.weight(1f),enabled = !busy) { Text("对话演练") }
                        }
                        OutlinedButton(strategy,Modifier.fillMaxWidth(),enabled = !busy) { Text("加入谋士目标") }
                        Profile(p,latest).due?.let { Text("下次联系  " + dateLabel(it,today)) }
                        latest?.let { Text("上次${it.kind}  " + it.note.ifBlank { dateLabel(it.day,today) }) }
                        if (p.topics.isNotEmpty()) Text("下次聊  " + p.topics)
                        if (p.interests.isNotEmpty()) Text("兴趣  " + p.interests.joinToString("、"))
                        if (p.likes.isNotEmpty()) Text("喜好  " + p.likes)
                        events.filter { it.pinned && !it.done && it != latest && !it.pending }.forEach {
                            Text("置顶 · ${it.kind}  ${it.note}")
                        }
                        if (assistant.enabled && !busy) {
                            val facts = remember(book,p,today) { contactBrief(p,book.events.values.toList(),today) }
                            if (facts.contactPaused) Text("对方已明确不希望联系，已暂停拟稿。",color = Rust)
                            else AssistantAction(assistant,AssistantMode.SUGGEST,facts.opener(p),facts.promises.firstOrNull()) {
                                draft(OPENER_DRAFT + it.text)
                            }
                        }
                        if (pending.isNotEmpty()) Text("待办 ${pending.size} 件  ·  ${pending.first().note}", Modifier.clickable { select("待办") }, color = Rust)
                        if (latest == null && p.topics.isEmpty() && p.likes.isEmpty() && p.interests.isEmpty() && pending.isEmpty())
                            Text("记下近况和想聊的话题，下一次见面前再翻一翻。", color = Muted)
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Section("个人资料","编辑",edit)
                        if (p.segment.isNotBlank()) Badge(p.segment)
                        if (p.offers.isNotEmpty()) Text("可提供  " + p.offers.joinToString("、"))
                        if (p.needs.isNotEmpty()) Text("正在寻找  " + p.needs.joinToString("、"))
                        if (p.phone.isNotEmpty() && personPhones(p.copy(extra = emptyMap())).isNotEmpty()) TextButton(dial) {
                            Icon(Icons.Outlined.Phone, null)
                            Text("   ${p.phone}")
                        } else if (p.phone.isNotBlank()) Text("电话    ${p.phone}（请核对号码）")
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (p.city.isNotBlank()) Text("常住城市    ${p.city}")
                                if (p.company.isNotBlank()) Text("公司 / 职业    ${p.company}")
                                if (p.tags.isNotEmpty()) Text("标签    " + p.tags.joinToString("、"))
                                if (p.birthday.isNotBlank()) Text((if (p.lunar) "农历生日    " else "生日    ") + p.birthday)
                                if (p.met != null) Text("相识    " + LocalDate.ofEpochDay(p.met))
                                if (p.context.isNotBlank()) Text(p.context)
                                p.extra.forEach { (k,v) -> if (chatField(k) == null) Text("$k    $v") }
                                if (p.notes.isNotEmpty()) Text(p.notes, color = Muted)
                                if (p.interval > 0) Text("每 ${p.interval} 天联系一次", fontSize = 13.sp, color = Muted)
                            }
                        }
                        PinShortcut(p)
                    }
                }
                if (p.family.isNotEmpty()) item { FamilyCard(p,edit) }
                if (p.history.isNotEmpty() || p.anniversaries.isNotEmpty()) item { ProfileDates(p,today) }
                item { Section("互动记录  ${talks.size}","全部足迹") { select("时间线") } }
                items(talks.take(3), key = { it.id }) { e -> EntryCard(e, book,today,{ modify(e) },update, { event = e },p.id) }
            } else {
                val type = when (section) { "待办" -> Category.TASK; "礼簿" -> Category.GIFT; "人生大事" -> Category.LIFE; else -> Category.TALK }
                val records = when (section) {
                    "待办" -> pending + events.filter { it.category == Category.TASK && it.done }
                    "礼簿" -> gifts
                    "人生大事" -> events.filter { it.category == Category.LIFE }
                    else -> pending + events.filterNot { it.pending }
                }
                item { Section("$section · ${records.size}", "＋ 新增") { create(type) } }
                if (section == "礼簿") {
                    item { GiftTotals(gifts,today) }
                    if (p.wishes.isNotEmpty() || p.interests.isNotEmpty() || p.avoid.isNotEmpty() || p.likes.isNotEmpty())
                        item { GiftIdeas(p,gifts,gift) }
                }
                if (records.isEmpty()) item { Text("还没有记录，点右上方的新增开始。", color = Muted) }
                items(records,key = { it.id }) { e -> EntryCard(e,book,today,{ modify(e) },update,{ event = e },p.id) }
            }
        }
    }
    if (deleting) Confirm("删除${p.name}？","移入回收站，个人记录和关系可一并恢复。多人记录仍对其他参与人可见。",
        { deleting = false },remove)
    event?.let { e -> Confirm("删除这条记录？","移入回收站，所有参与人的时间线都会隐藏这条记录。", { event = null }) { update(e.copy(trashed = true)) } }
}
