package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*

@Composable
fun Categories(book: Book,segment: String,change: (String) -> Unit,keys: List<String>,add: (String,String) -> Unit) {
    val active = remember(book) { book.people.values.filter { it.active } }
    val groups = remember(active) { active.map { it.segment }.filter(String::isNotBlank).distinct().sorted() }
    val fields = remember(active,segment) { active.filter { it.segment == segment }.flatMap { it.extra.keys }.filter { chatField(it) == null }.distinct().sorted() }
    var open by rememberSaveable { mutableStateOf(false) }
    var key by rememberSaveable { mutableStateOf("") }
    var value by rememberSaveable { mutableStateOf("") }
    Field("分类，如亲友、同事、客户",segment,change = change)
    if (groups.isNotEmpty()) Chips(groups,segment,change)
    Section("自定义字段","＋ 添加字段") { open = true }
    val choices = fields - keys.toSet()
    if (choices.isNotEmpty()) {
        Text("复用同分类中的字段名",fontSize = 13.sp,color = Muted)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(choices) { item -> AssistChip({ key = item; open = true },{ Text(item) }) }
        }
    }
    if (open) {
        fun close() { open = false; key = ""; value = "" }
        val taken = key.trim() in keys
        AlertDialog(onDismissRequest = ::close,title = { Text("添加自定义字段") },text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("字段名",key) { key = it }
                Field("内容",value) { value = it }
                if (taken) Text("字段已存在，请直接修改原内容",color = Rust)
            }
        },confirmButton = {
            TextButton({ add(key.trim(),value.trim()); close() },enabled = !taken && key.isNotBlank() && value.isNotBlank()
                && key.none { it in "：:\n" } && '\n' !in value) { Text("加入档案") }
        },dismissButton = { TextButton(::close) { Text("取消") } })
    }
}

@Composable
fun ExchangeScreen(book: Book,show: (Person) -> Unit,opportunities: () -> Unit,desk: StrategyDesk,today: java.time.LocalDate) {
    var query by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf("供需匹配") }
    val eligible = remember(book,desk.stopped,today) { StrategyIndex(book,desk,today.toEpochDay()).people.values }
    val results = if (mode == "供需匹配") remember(eligible,query) { findMatches(eligible,query) } else emptyList()
    val offers = mode == "可提供"
    val rows = if (mode == "供需匹配") emptyList() else {
        val candidates = remember(book,offers) { book.people.values.filter { (if (offers) it.offers else it.needs).isNotEmpty() } }
        matchingContacts(candidates,query)
    }
    Column(Modifier.padding(horizontal = gutter)) {
        Field("资源、需求或姓名",query) { query = it }
        Chips(listOf("供需匹配","可提供","有需求"),mode) { mode = it }
    }
    key(mode,query) {
        LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (mode == "供需匹配") {
                item {
                    Section("可牵线 · ${results.size} 组","牵线机会",opportunities)
                    Text("编辑档案中的「可提供」和「正在寻找」，相同关键词自动匹配。最多显示 500 组。请先征得双方同意。",color = Muted,fontSize = 14.sp)
                }
                items(results) { m ->
                    Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(m.topics.joinToString(" · "),fontWeight = Bold,color = Pine,fontSize = 19.sp)
                        ResourcePerson(m.provider,"可提供",show)
                        HorizontalDivider()
                        ResourcePerson(m.seeker,"正在寻找",show)
                    }
                }
            } else {
                if (rows.isEmpty()) item { Text("没有匹配的联系人",color = Muted) }
                items(rows,key = { it.id }) { p ->
                    Column(Modifier.fillMaxWidth().background(White,CardShape).padding(14.dp)) {
                        ResourcePerson(p,(if (offers) p.offers else p.needs).joinToString("、"),show)
                    }
                }
            }
        }
    }
}

@Composable
private fun ResourcePerson(person: Person,subtitle: String,show: (Person) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { show(person) }.padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
        Avatar(person)
        Column(Modifier.weight(1f)) {
            Text(person.name,fontWeight = Bold)
            Text(subtitle,color = Muted,fontSize = 14.sp)
        }
        if (person.segment.isNotEmpty()) Badge(person.segment)
    }
}

@Composable
fun GiftIdeas(person: Person,events: List<Encounter>,draft: (String) -> Unit) {
    val rows = remember(person,events) { presents(person,events) }
    Column(Modifier.fillMaxWidth().background(Mint,CardShape).padding(16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Section("送礼参考")
        if (person.wishes.isNotEmpty()) Text("心愿  " + person.wishes.joinToString("、"))
        if (person.avoid.isNotEmpty()) Text("避开  " + person.avoid.joinToString("、"),color = Rust)
        if (person.likes.isNotBlank()) Text("喜好与忌口  " + person.likes)
        Text(if (rows.isEmpty()) "在档案中添加心愿或兴趣。已送过或含避开关键词的礼物会被过滤。"
            else "按心愿、兴趣和送出记录筛选，请自行核对忌口。",fontSize = 13.sp,color = Muted)
        for (row in rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.name,fontWeight = Bold)
                    Text(row.reason,color = Pine,fontSize = 13.sp)
                }
                TextButton({ draft(row.name) }) { Text("记入礼簿") }
            }
        }
    }
}
