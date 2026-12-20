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
fun Explore(model: Journal, data: DeviceData, profiles: List<Profile>, timeline: List<Encounter>,
            today: LocalDate, back: () -> Unit, show: (Person) -> Unit, opportunities: () -> Unit) {
    val rows = remember(profiles,timeline,today) { rhythms(profiles,timeline,today) }
    var tab by rememberSaveable { mutableStateOf("联系节奏") }
    Header("人脉分析",back)
    Box(Modifier.padding(horizontal = gutter)) {
        Chips(listOf("联系节奏","智能分组","城市地图","关系图谱","人脉资源"),tab) { tab = it }
    }
    when (tab) {
        "人脉资源" -> ExchangeScreen(data.book,show,opportunities,data.strategy,today)
        "关系图谱" -> GraphScreen(data.book,show)
        "城市地图" -> CityMap(profiles,today,show)
        "智能分组" -> Groups(model,data.groups,rows,today,show)
        else -> RhythmList(rows,show)
    }
}

@Composable
private fun RhythmList(rows: List<Rhythm>, show: (Person) -> Unit) {
    var active by rememberSaveable { mutableStateOf<Pace?>(null) }
    val byPace = remember(rows) { rows.groupingBy { it.pace }.eachCount() }
    val sorted = remember(rows,active) {
        rows.filter { active == null || it.pace == active }
            .sortedWith(compareBy<Rhythm> { it.pace }.thenBy { it.dueIn }.thenByDescending { it.gap })
    }
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Section("联系节奏 · ${rows.size} 人", if (active == null) "" else "看全部") { active = null }
                Pace.entries.chunked(3).forEach { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (pace in group) {
                            val picked = active == pace
                            val warm = pace == Pace.LATE || pace == Pace.QUIET
                            Column(Modifier.weight(1f).clip(CardShape)
                                .background(if (picked) Pine else if (warm) Peach else Mint)
                                .clickable { active = if (picked) null else pace }.padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                val color = if (picked) MaterialTheme.colorScheme.onPrimary else if (warm) Rust else Pine
                                Text((byPace[pace] ?: 0).toString(),fontSize = 24.sp,fontWeight = Bold,color = color)
                                Text(pace.label,fontSize = 12.sp,color = color)
                            }
                        }
                    }
                }
                Text("优先按下次联系日期分类。没设计划时，满 90 天没有互动算久未联系。点上方数字筛选。",color = Muted,fontSize = 13.sp)
            }
        }
        item { Section("${active?.label ?: "全部联系人"} · ${sorted.size} 人") }
        if (sorted.isEmpty()) item { Text("暂无符合条件的联系人",color = Muted) }
        items(sorted,key = { it.person.id }) { r ->
            Row(Modifier.fillMaxWidth().clip(CardShape).background(White).clickable { show(r.person) }.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
                Avatar(r.person)
                Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.person.name,Modifier.weight(1f),fontWeight = Bold)
                        Badge(r.pace.label,r.pace == Pace.LATE || r.pace == Pace.QUIET)
                    }
                    Text(r.reason + if (r.tasks > 0) " · ${r.tasks} 项待办" else "",color = Pine,fontSize = 14.sp)
                    Text("近 30 天互动 ${r.recent} 次 · 前 30 天 ${r.previous} 次",color = Muted,fontSize = 13.sp)
                }
            }
        }
    }
}

private fun ruleHint(rule: GroupRule) = when (rule) {
    GroupRule.ANY -> "所有可见联系人"
    GroupRule.DUE -> "联系计划今天到期或已逾期"
    GroupRule.TASK -> "参与了尚未完成的待办"
    GroupRule.QUIET -> "上次互动距今至少 90 天"
    GroupRule.NEW -> "最近 30 天建立档案"
    GroupRule.FIRST -> "还没有记录过互动"
    GroupRule.MOMENT -> "今天至未来七天内有生日或纪念日"
    GroupRule.ACTIVE -> "最近 30 天至少互动 3 次"
}

@Composable
private fun Groups(model: Journal, custom: List<SmartGroup>, rows: List<Rhythm>, today: LocalDate, show: (Person) -> Unit) {
    val defaults = remember { GroupRule.entries.drop(1).map { SmartGroup(it.name,it.label,it) } }
    val all = custom + defaults
    var selected by rememberSaveable { mutableStateOf(GroupRule.DUE.name) }
    val group = all.firstOrNull { it.id == selected } ?: defaults.first()
    val matches = remember(rows,group) { rows.filter { group.matches(it) } }
    var edit by rememberSaveable { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    val busy = model.writing || model.syncing
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Section("自动更新的分组","＋ 新建分组") { edit = "new" }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(all,key = { it.id }) { g ->
                    val count = remember(rows,g) { rows.count { g.matches(it) } }
                    FilterChip(group.id == g.id, { selected = g.id }, { Text("${g.name}  $count") })
                }
            }
            Text(ruleHint(group.rule),color = Muted,fontSize = 14.sp)
        }
        item {
            Column(Modifier.fillMaxWidth().background(Mint,CardShape).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${group.name} · ${matches.size} 人",Modifier.weight(1f),fontWeight = Bold)
                    if (group in custom) {
                        IconButton({ edit = group.id },enabled = !busy) { Icon(Icons.Outlined.Edit,"编辑分组") }
                        IconButton({ deleting = true },enabled = !busy) { Icon(Icons.Outlined.DeleteOutline,"删除分组") }
                    }
                }
                if (group in custom) Text(group.summary,color = Pine,fontSize = 13.sp)
            }
        }
        if (matches.isEmpty()) item { Text("暂无符合条件的联系人",color = Muted) }
        items(matches,key = { it.person.id }) { PersonRow(it.profile,today,show) }
    }
    if (edit.isNotEmpty()) {
        val base = remember(edit) { custom.find { it.id == edit } ?: SmartGroup(name = "",rule = group.rule) }
        GroupDialog(base,rows,busy,{ edit = "" }) { next ->
            model.saveGroups(listOf(next) + custom.filterNot { it.id == next.id }) {
                selected = next.id
                edit = ""
            }
        }
    }
    if (deleting) Confirm("删除分组？","联系人和足迹会保留。",{ deleting = false }) {
        model.saveGroups(custom - group) { selected = defaults.first().id }
    }
}

@Composable
private fun GroupDialog(base: SmartGroup, rows: List<Rhythm>, busy: Boolean, close: () -> Unit, save: (SmartGroup) -> Unit) {
    var name by rememberSaveable { mutableStateOf(base.name) }
    var rule by rememberSaveable { mutableStateOf(base.rule) }
    var tag by rememberSaveable { mutableStateOf(base.tag) }
    var city by rememberSaveable { mutableStateOf(base.city) }
    var favorite by rememberSaveable { mutableStateOf(base.favorite) }
    val draft = base.copy(name = name.trim(),rule = rule,tag = tag,city = city,favorite = favorite)
    val tags = remember(rows) { rows.flatMap { it.person.tags }.distinct().sorted() }
    val cities = remember(rows) { rows.map { it.person.city }.filter { it.isNotBlank() }.distinct().sorted() }
    AlertDialog(onDismissRequest = close,title = { Text("智能分组") },text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Field("分组名称",name) { name = it.take(32) }
            Chips(GroupRule.entries.map { it.label },rule.label) { label -> rule = GroupRule.entries.first { it.label == label } }
            Text(ruleHint(rule),fontSize = 13.sp,color = Muted)
            GroupOptions("城市",cities,city) { city = it }
            GroupOptions("标签",tags,tag) { tag = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(favorite,{ favorite = it })
                Text("仅星标联系人")
            }
            Text("同时符合条件的有 ${rows.count { draft.matches(it) }} 人。规则仅在本机加密保存。",color = Pine)
        }
    },confirmButton = { TextButton({ save(draft) },enabled = !busy && name.isNotBlank()) { Text("保存分组") } },
        dismissButton = { TextButton(close) { Text("取消") } })
}

@Composable
private fun GroupOptions(label: String, options: List<String>, value: String, change: (String) -> Unit) {
    if (options.isEmpty() && value.isEmpty()) return
    Text(label,fontWeight = Bold)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp),modifier = Modifier.fillMaxWidth()) {
        item { FilterChip(value.isEmpty(),{ change("") },{ Text("不限") }) }
        items(if (value.isEmpty() || value in options) options else listOf(value) + options) {
            FilterChip(it == value,{ change(it) },{ Text(it) })
        }
    }
}
