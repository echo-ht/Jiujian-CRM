package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.font.FontWeight.Companion.Medium
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

val gutter = 20.dp
val listPadding = PaddingValues(start = gutter, end = gutter, top = 8.dp, bottom = 90.dp)

fun dateLabel(day: Long, today: LocalDate): String = when (day - today.toEpochDay()) {
    0L -> "今天"
    -1L -> "昨天"
    1L -> "明天"
    else -> LocalDate.ofEpochDay(day).let {
        if (it.year == today.year) "${it.monthValue}月${it.dayOfMonth}日" else it.toString()
    }
}

@Composable
fun Title(text: String, caption: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(text, fontSize = 29.sp, fontWeight = Bold, letterSpacing = 1.sp)
            Text(caption, fontSize = 13.sp, color = Muted)
        }
        action()
    }
}

@Composable
fun Section(text: String, action: String = "", click: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontSize = 18.sp, fontWeight = Bold)
        if (action.isNotEmpty()) TextButton(onClick = click) { Text(action) }
    }
}

@Composable
fun Badge(label: String, warm: Boolean = false) {
    Text(label, Modifier.clip(RoundedCornerShape(10.dp)).background(if (warm) Peach else Mint)
        .padding(horizontal = 10.dp, vertical = 5.dp), color = if (warm) Rust else Pine,
        fontSize = 12.sp, fontWeight = Medium, maxLines = 1)
}

@Composable
fun Avatar(person: Person, large: Boolean = false) {
    person.avatar?.let {
        Picture(it,Modifier.size(if (large) 72.dp else 46.dp).clip(CircleShape),interactive = large)
        return
    }
    val (bg, fg) = listOf(Mint to Pine, Peach to Rust, Color(0xffeae6fb) to Color(0xff624E95),
        Color(0xffdfeef7) to Color(0xff285C87), Color(0xffF7EBCB) to Color(0xff88611E))[Math.floorMod(person.id.hashCode(),5)]
    Box(Modifier.size(if (large) 72.dp else 46.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) {
        Text(String(person.name.codePoints().limit(1).toArray(), 0, if (person.name.isEmpty()) 0 else 1),
            color = fg, fontWeight = Bold, fontSize = if (large) 30.sp else 19.sp)
    }
}

@Composable
fun Empty(icon: ImageVector, title: String, hint: String, action: String = "", click: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().background(White, CardShape).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, Modifier.background(Mint, CircleShape).padding(13.dp).size(26.dp), tint = Pine)
        Text(title, fontWeight = Bold, fontSize = 17.sp)
        Text(hint, color = Muted, fontSize = 14.sp, lineHeight = 22.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action.isNotEmpty()) FilledTonalButton(onClick = click) { Text(action) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PersonRow(profile: Profile, today: LocalDate, show: (Person) -> Unit, birthday: Boolean = false,
              excerpt: String? = null,quickAction: ((Category?) -> Unit)? = null, call: (() -> Unit)? = null) {
    val p = profile.person
    val hasPhone = remember(p.phone,p.extra) { personPhones(p).isNotEmpty() }
    val due = if (birthday) p.nextBirthday(today)?.toEpochDay() else profile.due
    val diff = due?.minus(today.toEpochDay())
    var menu by remember(p.id) { mutableStateOf(false) }
    val currentQuick by rememberUpdatedState(quickAction)
    val action = if (quickAction == null) Modifier.clickable { show(p) }
    else Modifier.pointerInput(p.id) {
        var distance = 0f
        detectHorizontalDragGestures(onDragStart = { distance = 0f },onDragEnd = {
            if (distance < -72.dp.toPx()) currentQuick?.invoke(Category.TALK)
        }) { _,dx -> distance += dx }
    }.combinedClickable(onClick = { show(p) },onLongClickLabel = "快捷操作",onLongClick = { menu = true })
    if (menu && quickAction != null) AlertDialog(onDismissRequest = { menu = false },
        title = { Text(p.name,maxLines = 2,overflow = TextOverflow.Ellipsis) },text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (call != null && hasPhone) {
                    TextButton({ menu = false; call() },Modifier.fillMaxWidth()) { Text("拨打电话") }
                }
                for ((label,type) in listOf("记录互动" to Category.TALK,"添加待办" to Category.TASK,
                    "记礼簿" to Category.GIFT,"写随记" to Category.NOTE,"关系分析" to null)) {
                    TextButton({ menu = false; quickAction(type) },Modifier.fillMaxWidth()) { Text(label) }
                }
            }
        },confirmButton = { TextButton({ menu = false }) { Text("取消") } })
    Row(Modifier.fillMaxWidth().clip(CardShape).background(White).then(action).padding(15.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Avatar(p)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, Modifier.weight(1f, fill = false), fontSize = 17.sp, fontWeight = Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                if (p.favorite) Icon(Icons.Outlined.Star, "星标", Modifier.padding(start = 4.dp).size(16.dp), tint = Rust)
            }
            val last = profile.latest?.let { dateLabel(it.day,today) + " · " + it.kind }
            val hint = (listOf(p.segment) + p.tags.take(2) + p.company).filter { it.isNotBlank() }.joinToString(" · ")
            Text(if (birthday) (if (p.lunar) "农历生日 · " else "生日 · ") + p.birthday else excerpt ?: last ?: hint.ifBlank { "尚无互动" },
                color = Muted, fontSize = 13.sp, maxLines = if (excerpt == null) 1 else 3, overflow = TextOverflow.Ellipsis)
        }
        if (call != null && hasPhone) {
            IconButton(call, Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Call, "拨打电话", Modifier.size(20.dp), tint = Pine)
            }
        }
        if (diff != null) Badge(when {
            diff < 0 -> "逾期 ${-diff} 天"
            diff == 0L -> if (birthday) "今天生日" else "今天联系"
            else -> dateLabel(due, today)
        }, diff < 0 || birthday)
        else if (call == null || !hasPhone) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Muted)
    }
}

@Composable
private fun RowScope.HomeLink(title: String,icon: ImageVector,open: () -> Unit) {
    Column(Modifier.weight(1f).clip(CardShape).clickable(onClick = open).padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon,null,tint = Pine)
        Text(title,fontWeight = Medium,fontSize = 14.sp)
    }
}

@Composable
fun Today(profiles: List<Profile>, timeline: List<Encounter>, book: Book, today: LocalDate,desk: StrategyDesk,strategy: (String) -> Unit,
          show: (Person) -> Unit, add: () -> Unit, sync: () -> Unit, feed: () -> Unit,
          update: (Encounter) -> Unit, open: (Encounter) -> Unit, plans: () -> Unit, dashboard: () -> Unit, weekly: () -> Unit, guide: () -> Unit, opportunities: () -> Unit, suggest: () -> Unit) {
    val day = today.toEpochDay()
    Title("久见", today.format(DateTimeFormatter.ofPattern("M月d日  EEEE", Locale.CHINA))) {
        TextButton({ strategy("") }) { Text("谋士") }
        if (profiles.isNotEmpty()) TextButton(suggest) { Text("联系建议") }
        IconButton(add, Modifier.background(White, CircleShape)) { Icon(Icons.Outlined.PersonAddAlt, "添加联系人", tint = Pine) }
    }
    if (profiles.isEmpty()) {
        Form {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))) {
                Flight(Modifier.matchParentSize())
                Column(Modifier.padding(22.dp).heightIn(min = 130.dp),verticalArrangement = Arrangement.Center) {
                    Text("好久不见，",color = Color.White,fontSize = 25.sp,fontWeight = Bold)
                    Text("最近好吗？",color = Color.White,fontSize = 25.sp,fontWeight = Bold)
                }
            }
            StrategyDigest(desk,book,today,strategy)
            Section("从一个想念的人开始")
            Text("记下上次聊了什么，约好下次联系的日子。资料默认只保存在这台设备上。",color = Muted,lineHeight = 24.sp)
            Primary("添加第一位联系人",click = add)
            OutlinedButton(guide,Modifier.fillMaxWidth().heightIn(min = 52.dp),shape = RoundedCornerShape(17.dp)) {
                Icon(Icons.Outlined.PlayCircleOutline,null)
                Text("  体验示例人脉")
            }
            Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
                TextButton(sync) { Icon(Icons.Outlined.CloudDownload,null); Text("  从云端同步已有资料") }
            }
        }
        return
    }
    val pending = timeline.filter { it.pending && (it.snooze ?: day) <= day }.sortedBy { it.day }
    val loans = timeline.filter { it.loanDue(day) }.sortedBy { it.repayBy }
    val talks = timeline.filter { it.category == Category.TALK }
    val memory = timeline.firstOrNull {
        !it.pending && it.day < day - 360 && java.time.MonthDay.from(LocalDate.ofEpochDay(it.day)) == java.time.MonthDay.from(today)
    }
    val lost = profiles.filter { it.due == null && it.latest != null && day - it.latest.day >= 90 }.minByOrNull { it.latest!!.day }
    val planned = profiles.filter { it.due != null }.sortedBy { it.due }
    val due = planned.filter { it.due!! <= day }
    val soon = planned.filter { it.due!! in day+1..day+7 }
    val occasions = book.anniversaries(today,today.plusDays(7))
    val birthdays = profiles.filter { it.person.nextBirthday(today)?.toEpochDay() in day..day+7 }
        .sortedBy { it.person.nextBirthday(today) }
    val reached = remember(talks,day) {
        talks.asSequence().filter { it.day in day-today.dayOfWeek.value+1..day }.flatMap { it.participants }.distinct().count()
    }
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).clickable { weekly() }) {
                Flight(Modifier.matchParentSize())
                Column(Modifier.padding(20.dp).heightIn(min = 102.dp),verticalArrangement = Arrangement.SpaceBetween) {
                    Text("今日待联系",fontSize = 14.sp,color = Color(0xffd6eee2))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(due.size.toString(),color = Color.White,fontWeight = Bold,fontSize = 42.sp)
                        Text("  人",color = Color.White,fontSize = 16.sp)
                    }
                    Text("本周已联系  $reached 人",color = Color.White,fontSize = 14.sp)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().background(White,CardShape).padding(vertical = 4.dp)) {
                HomeLink("每周简报",Icons.Outlined.BarChart,weekly)
                HomeLink("聚会与问候",Icons.Outlined.Celebration,plans)
                HomeLink("人脉看板",Icons.Outlined.Dashboard,dashboard)
            }
        }
        if (desk.digest && desk.goals.isNotEmpty()) item { StrategyDigest(desk,book,today,strategy) }
        if (profiles.any { it.person.needs.isNotEmpty() } && profiles.any { it.person.offers.isNotEmpty() })
            item { IntroductionHint(book,desk,today,opportunities) }
        if (pending.isNotEmpty()) {
            item { Section("待办 · ${pending.size}", "全部足迹", feed) }
            items(pending.take(3),key = { it.id }) { e -> EntryCard(e,book,today,{ open(e) },update) }
        }
        if (due.isNotEmpty()) {
            item { Section("该联系了") }
            items(due, key = { "due" + it.person.id }) { PersonRow(it, today, show) }
        }
        if (loans.isNotEmpty()) {
            item { Section("借还到期 · ${loans.size}") }
            items(loans,key = { "loan" + it.id }) { e -> EntryCard(e,book,today,{ open(e) },update) }
        }
        if (birthdays.isNotEmpty()) {
            item { Section("近期生日") }
            items(birthdays) { PersonRow(it, today, show, true) }
        }
        if (occasions.isNotEmpty()) {
            item { Section("近期纪念日") }
            items(occasions) { item -> OccasionRow(item,today,show) }
        }
        if (soon.isNotEmpty()) {
            item { Section("未来七天") }
            items(soon) { PersonRow(it, today, show) }
        }
        if (due.isEmpty() && soon.isEmpty() && birthdays.isEmpty() && occasions.isEmpty() && pending.isEmpty() && loans.isEmpty() && lost == null) {
            item { Empty(Icons.Outlined.Coffee, "近期没有待办", "在联系人资料中设置下次联系日期或周期。") }
        }
        if (lost != null) {
            item { Section("好久不见 · ${day - lost.latest!!.day} 天") }
            item { PersonRow(lost,today,show) }
        }
        if (memory != null) {
            item { Section("那年今日") }
            item { EntryCard(memory,book,today,{ open(memory) },update) }
        }
        val recent = talks.filterNot { it.id == memory?.id }.take(3)
        if (recent.isNotEmpty()) {
            item { Section("最近互动", "全部足迹", feed) }
            items(recent) { e -> EntryCard(e,book,today,{ open(e) },update) }
        }
    }
}

@Composable
fun People(profiles: List<Profile>, today: LocalDate, query: String, search: (String) -> Unit,
           tag: String, filter: (String) -> Unit, favorite: Boolean, toggle: () -> Unit,
           show: (Person) -> Unit, add: () -> Unit, batch: (List<Profile>) -> Unit, timeline: List<Encounter>,quick: (Person,Category?) -> Unit, call: (Person) -> Unit, explore: () -> Unit) {
    val tags = remember(profiles) { profiles.flatMap { it.person.tags }.distinct().sorted() }
    var order by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(DirectoryOrder.STAR) }
    var sorting by remember { mutableStateOf(false) }
    val index = remember(profiles) { profiles.map(::DirectoryEntry) }
    val sorted = remember(index,order) { order.sort(index) }
    val active = tag.takeIf { it in tags } ?: ""
    var city by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val cities = remember(profiles) { profiles.map { it.person.city }.filter(String::isNotBlank).distinct().sorted() }
    var filters by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var condition by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("全部状态") }
    var interest by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val interests = remember(profiles) { profiles.flatMap { it.person.interests }.distinct().sorted() }
    var segment by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val segments = remember(profiles) { profiles.map { it.person.segment }.filter(String::isNotEmpty).distinct().sorted() }
    val group = segment.takeIf { it in segments }.orEmpty()
    val chosen = interest.takeIf { it in interests }.orEmpty()
    val location = city.takeIf { it in cities }.orEmpty()
    val request = remember(query,today,cities,timeline) { peopleQuery(query,today,cities,timeline) }
    val results = remember(sorted,today,request,location,active,favorite,condition,chosen,group) {
        sorted.filter { entry ->
            val profile = entry.profile
            val p = profile.person
            (location.isEmpty() || location == p.city) && (active.isEmpty() || active in p.tags) &&
                (group.isEmpty() || group == p.segment) && (!favorite || p.favorite) && (chosen.isEmpty() || chosen in p.interests) &&
                when (condition) {
                    "待联系" -> (profile.due ?: Long.MAX_VALUE) <= today.toEpochDay()
                    "无互动" -> profile.latest == null
                    "有家人" -> p.family.isNotEmpty()
                    "久未联系" -> profile.latest != null && today.toEpochDay() - profile.latest.day >= 90
                    else -> true
                } && request.accepts(entry)
        }.map { it.profile }
    }
    if (filters) AlertDialog(onDismissRequest = { filters = false },title = { Text("组合筛选") },text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (segments.isNotEmpty()) {
                Text("人脉分类",fontWeight = Bold)
                Chips(listOf("全部分类") + segments,group.ifBlank { "全部分类" }) { segment = if (it == "全部分类") "" else it }
            }
            Text("联系人状态",fontWeight = Bold)
            Chips(listOf("全部状态","待联系","无互动","久未联系","有家人"),condition) { condition = it }
            if (interests.isNotEmpty()) {
                Text("兴趣爱好",fontWeight = Bold)
                Chips(listOf("全部兴趣") + interests,chosen.ifBlank { "全部兴趣" }) { interest = if (it == "全部兴趣") "" else it }
            }
            Text("可组合城市、标签、星标。人脉列表左滑记互动，长按可选待办、礼簿、随记和关系分析。",color = Muted,fontSize = 14.sp)
            Text("本机搜索示例",fontWeight = Bold)
            for (example in listOf("半年没联系的朋友","去年一起吃过饭的人","最近换工作的人","足迹:摄影","上次和顾言聊了什么","上海做设计的朋友")) {
                TextButton({ search(example); filters = false }) { Text(example) }
            }
        }
    },confirmButton = { TextButton({ filters = false }) { Text("查看 ${results.size} 人") } },
        dismissButton = { TextButton({
            condition = "全部状态"; interest = ""; segment = ""; city = ""; search(""); filter(""); if (favorite) toggle()
        }) { Text("重置全部") } })
    Title("人脉", "已显示 ${results.size} / ${profiles.size} 位联系人") {
        TextButton({ batch(results) },enabled = results.isNotEmpty()) { Text("批量") }
        FilledTonalButton(explore,contentPadding = PaddingValues(horizontal = 12.dp)) { Text("人脉分析") }
    }
    if (cities.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = gutter),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { FilterChip(location.isEmpty(), { city = "" }, { Text("全部城市") }) }
        items(cities) { c -> FilterChip(location == c, { city = if (location == c) "" else c }, { Text(c) }) }
    }
    OutlinedTextField(query, search, Modifier.fillMaxWidth().padding(horizontal = gutter), singleLine = true,
        leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text("姓名、拼音、首字母或关键词") },
        trailingIcon = { if (query.isNotEmpty()) IconButton({ search("") }) { Icon(Icons.Outlined.Close, "清除搜索") } },
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = White, unfocusedBorderColor = Color.Transparent),
        shape = RoundedCornerShape(18.dp))
    LazyRow(contentPadding = PaddingValues(horizontal = gutter,vertical = 5.dp),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FilterChip(group.isNotEmpty() || condition != "全部状态" || chosen.isNotEmpty(),{ filters = true },{ Text("筛选") },
                leadingIcon = { Icon(Icons.Outlined.Tune,null,Modifier.size(17.dp)) })
        }
        item {
            Box {
                FilterChip(order != DirectoryOrder.STAR,{ sorting = true },{ Text(order.label) },
                    leadingIcon = { Icon(Icons.Outlined.Sort,"排序",Modifier.size(17.dp)) })
                DropdownMenu(sorting,{ sorting = false }) {
                    DirectoryOrder.entries.forEach { option ->
                        DropdownMenuItem(text = { Text(option.label) },onClick = { order = option; sorting = false })
                    }
                }
            }
        }
        item {
            FilterChip(group.isEmpty() && !favorite && active.isEmpty() && location.isEmpty() && condition == "全部状态" && chosen.isEmpty(), {
                filter(""); if (favorite) toggle(); condition = "全部状态"; interest = ""; segment = ""; city = ""
            }, { Text("全部") })
        }
        item { FilterChip(favorite, toggle, { Text("星标") }, leadingIcon = { Icon(Icons.Outlined.Star, null, Modifier.size(17.dp)) }) }
        items(tags) { t -> FilterChip(active == t, { filter(if (active == t) "" else t) }, { Text(t) }) }
    }
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (profiles.isEmpty()) item { Empty(Icons.Outlined.PeopleAlt, "人脉册还是空的", "手动添加，资料仅保存在本机，直到你开启同步。", "新增联系人", add) }
        else if (results.isEmpty()) item { Empty(Icons.Outlined.Search, "没有找到联系人", "试试其他关键词或标签。") }
        if (request.description.isNotBlank()) item { Text(request.description,color = Muted,fontSize = 13.sp) }
        items(results, key = { it.person.id }) { row ->
            PersonRow(row,today,show,excerpt = request.hint(row), quickAction = { quick(row.person,it) }, call = { call(row.person) })
        }
    }
}

@Composable
fun ActivityFeed(timeline: List<Encounter>, book: Book, today: LocalDate, open: (Encounter) -> Unit,
                 update: (Encounter) -> Unit, show: (Person) -> Unit, people: () -> Unit) {
    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("全部") }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var year by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(today.year) }
    var month by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    var ledgerYear by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("全部年份") }
    var ledgerType by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("全部往来") }
    val filtered = timeline.filter { (mode == "年度" || it.matches(query,book.people)) &&
        when (mode) {
            "全部","日历" -> true
            "礼簿" -> it.category == Category.GIFT &&
                (ledgerYear == "全部年份" || LocalDate.ofEpochDay(it.day).year.toString() == ledgerYear) &&
                when (ledgerType) {
                    "未结清" -> it.loan && it.settled == null
                    "已归还" -> it.loan && it.settled != null
                    "礼金" -> it.kind == "送出" || it.kind == "收到"
                    else -> true
                }
            "有附件" -> it.files.isNotEmpty()
            "年度" -> LocalDate.ofEpochDay(it.day).let { d -> d.year == year && (month == 0 || d.monthValue == month) }
            "置顶" -> it.pinned
            else -> it.category.label == mode
        }
    }
    val arranged = filtered.filter { it.pending }.sortedBy { it.day } + filtered.filterNot { it.pending }
    val common = listOf("全部","日历","年度","待办","礼簿")
    val extra = listOf("有附件","互动","大事记","随记","置顶")
    var more by remember { mutableStateOf(false) }
    val caption = when (mode) {
        "年度" -> "年度人脉报告"
        "日历" -> "按日期查看记录、生日和联系计划"
        else -> "$mode · 共 ${filtered.size} 条记录"
    }
    Title("足迹",caption) {
        if (mode != "全部" || query.isNotBlank() || ledgerType != "全部往来" || ledgerYear != "全部年份")
            TextButton({
                mode = "全部"; query = ""; ledgerType = "全部往来"; ledgerYear = "全部年份"
                month = 0; year = today.year
            }) { Text("清除筛选") }
        Box {
            TextButton({ more = true }) { Text("更多筛选") }
            DropdownMenu(expanded = more,onDismissRequest = { more = false }) {
                extra.forEach { label ->
                    DropdownMenuItem(text = { Text(label) },onClick = { mode = label; more = false })
                }
            }
        }
    }
    Column(Modifier.padding(horizontal = gutter)) {
        if (mode != "日历" && mode != "年度") Field("搜索人物、地点、内容或文件名", query) { query = it }
        Chips(common,mode) { mode = it }
        if (mode == "年度") {
            val years = (timeline.map { LocalDate.ofEpochDay(it.day).year } + today.year).distinct().sortedDescending()
            Chips(years.map(Int::toString),year.toString()) { year = it.toInt(); month = 0 }
        }
    }
    if (mode == "日历") {
        MonthView(book,timeline,today,open,update,show)
        return
    }
    key(mode, query, year) {
        LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (mode == "礼簿") item {
                val years = timeline.filter { it.category == Category.GIFT }.map { LocalDate.ofEpochDay(it.day).year.toString() }
                Column {
                    Chips(listOf("全部往来","未结清","已归还","礼金"),ledgerType) { ledgerType = it }
                    Chips(listOf("全部年份") + years.distinct().sortedDescending(),ledgerYear) { ledgerYear = it }
                    GiftTotals(filtered,today)
                }
            }
            if (mode == "年度") item {
                val report = remember(timeline,year) { annualReport(timeline,year) }
                Review(year,report,book,month,{ month = it },show)
            }
            if (timeline.isEmpty()) item { Empty(Icons.Outlined.History, "留下一次相遇", "在「新建」中选择一种记录。", "查看人脉", people) }
            else if (filtered.isEmpty()) item { Text("这里还没有记录", color = Muted) }
            val groups = arranged.groupBy { if (it.pending) "待办计划" else LocalDate.ofEpochDay(it.day).run { "${this.year} 年 ${monthValue} 月" } }
            groups.forEach { (title, group) ->
                item { Section(title) }
                items(group, key = { it.id }) { e -> EntryCard(e,book,today,{ open(e) },update) }
            }
        }
    }
}
