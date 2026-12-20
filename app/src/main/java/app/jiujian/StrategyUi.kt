package app.jiujian

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.LocalDate

@Composable
internal fun Hint(text: String) {
    Text(text,color = Muted,fontSize = 13.sp,lineHeight = 20.sp)
}

@Composable
internal fun StrategyDigest(desk: StrategyDesk,book: Book,today: LocalDate,open: (String) -> Unit) {
    if (!desk.digest || desk.goals.none { it.active }) return
    val rows = remember(book,desk,today) { desk.brief(StrategyIndex(book,desk,today.toEpochDay())) }
    if (rows.isEmpty()) return
    Panel("每日军师简报") {
        rows.take(3).forEach { row ->
            Column(Modifier.fillMaxWidth().clickable { open(row.goal.id) }.padding(vertical = 5.dp)) {
                Text(row.goal.title,fontWeight = Bold)
                Text(row.action,maxLines = 2,overflow = TextOverflow.Ellipsis)
                Hint(row.reason+" · "+row.test)
                if (row.conflicts.isNotEmpty())
                    Text("同一联系人还有 ${row.conflicts.size} 个目标，先处理此项",color = Rust,fontSize = 13.sp)
            }
        }
        TextButton({ open("") }) { Text("查看全部目标") }
    }
}

@Composable
private fun StrategyHero(title: String,sub: String,caption: String,stage: Int? = null) {
    val ink = MaterialTheme.colorScheme.onPrimary
    Column(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Pine,Pine.copy(alpha = .86f))),CardShape)
        .padding(20.dp),verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Explore,null,Modifier.size(20.dp),tint = ink)
            Text(sub,color = ink.copy(alpha = .91f),fontSize = 13.sp)
        }
        Text(title,fontWeight = Bold,fontSize = 22.sp,color = ink,lineHeight = 30.sp)
        if (stage != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(4) { i -> Box(Modifier.weight(1f).height(4.dp).background(ink.copy(alpha = if (stage >= i) .96f else .24f),CardShape)) }
        }
        Text(caption,color = ink.copy(alpha = .93f),fontSize = 14.sp,lineHeight = 21.sp)
    }
}

@Composable
internal fun StrategyScreen(model: Journal,data: DeviceData,today: LocalDate,initial: String,from: Person?,
                            back: () -> Unit) {
    val desk = data.strategy
    val day = today.toEpochDay()
    val busy = model.writing || model.syncing
    val index = remember(data.book,desk,day) { StrategyIndex(data.book,desk,day) }
    var id by rememberSaveable { mutableStateOf(initial) }
    var creating by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var practice by remember { mutableStateOf<PracticePlan?>(null) }
    var wisdom by remember { mutableStateOf(false) }
    var memory by remember { mutableStateOf(false) }
    var reminders by remember { mutableStateOf(false) }
    var digestAI by remember { mutableStateOf(false) }
    var joining by remember(data) { mutableStateOf<StrategyGoal?>(null) }
    var unblock by remember(data) { mutableStateOf<String?>(null) }
    val g = desk.goals.firstOrNull { it.id == id }
    val session = remember(data.book,desk,day,id) { CounselSession() }
    val research = remember(id,day,data.assistant) { ResearchSession(data.assistant.model) }
    val person = from?.takeIf { it.id in index.people }
    val rows = remember(index) { desk.brief(index) }
    fun close() {
        if (busy) return
        when {
            wisdom -> wisdom = false
            memory -> memory = false
            settings -> settings = false
            practice != null -> practice = null
            digestAI -> digestAI = false
            creating -> creating = false
            g != null -> id = ""
            else -> back()
        }
    }
    BackHandler { close() }
    when {
        wisdom -> WisdomScreen(desk,busy,::close) { next ->
            model.saveDesk(data,desk.copy(wisdom = next)) { wisdom = false }
        }
        memory -> MemorySyncScreen(data,busy,::close) { preview,choices,done ->
            model.memorySync(data,preview,choices,done)
        }
        settings -> AssistantSettings(model,data.assistant,::close)
        practice != null -> PracticeScreen(data.assistant,null,::close,{ settings = true },initial = practice)
        digestAI -> key(data,day) {
            val text = rows.take(6).joinToString("\n") {
                "${it.goal.title} · ${it.reason} · ${it.forAnalysis} · 同人冲突 ${it.conflicts.size} 项"
            }
            CounselScreen(Counsel.BRIEF,data.assistant,text,null,index,::close,{ settings = true },{},{ _,_ -> })
        }
        creating -> GoalForm(null,today,person,busy,::close) { goal ->
            model.saveDesk(data,desk.put(goal,0)) { creating = false; id = goal.id }
        }
        g != null -> key(g,data.book,day) {
            GoalBoard(g,index,desk,session,data.assistant,today,busy,::close,{ settings = true },
                { practice = it },{ next,stop ->
                    val updated = desk.put(next,g.revision)
                    model.saveDesk(data,if (stop) updated.stop(g.contact) else updated)
                },{
                    model.saveDesk(data,desk.remove(g)) { id = "" }
                },research,{ next,done -> model.saveDesk(data,next,done) },{ next,origin ->
                    val updated = desk.put(next,g.revision)
                    model.saveDesk(data,if (next.contact == g.contact) updated.reviewed(index,next,origin) else updated)
                },lessonDraft = model.lessonDraft,feedbackDraft = model.feedbackDraft)
        }
        else -> {
            Header("AI 谋士",::close) {
                TextButton({ memory = true },enabled = !busy) { Text("记忆同步") }
                TextButton({ reminders = !reminders }) { Text(if (reminders) "收起设置" else "简报设置") }
            }
            LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    StrategyHero(if (desk.goals.isEmpty()) "想办成什么事？" else "${desk.goals.count { it.active }} 个目标正在推进",
                        "目标 · 路径 · 行动","先定成事标准，再找合适的人和渠道。每次有新进展，都能调整下一步。")
                }
                if (from != null) item {
                    if (person != null) Hint("从 ${person.name} 的档案进入。可新建目标或将此人加入已有目标。")
                    else Text("联系人已停用或明确不希望联系。可独立推进。",color = Rust)
                }
                item { Primary("新建目标",!busy) { creating = true } }
                item {
                    OutlinedButton({ wisdom = true },Modifier.fillMaxWidth(),enabled = !busy) {
                        Text("我的长期记忆")
                    }
                }
                if (reminders) item {
                    Panel("每日军师简报") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("在今日和每日提醒中显示",Modifier.weight(1f))
                            Switch(desk.digest,{ model.saveDesk(data,desk.copy(digest = it)) },enabled = !busy)
                        }
                        Hint("下方时间与久见每日提醒共用。通知不含目标详情，关闭简报不影响其他提醒。")
                        ReminderSettings()
                        for (pid in desk.stopped) {
                            val p = data.book.people[pid]?.takeIf { it.active } ?: continue
                            TextButton({ unblock = pid }) { Text("恢复谋士联系建议 · ${p.name}") }
                        }
                    }
                }
                if (desk.digest && rows.isNotEmpty()) item {
                    Panel("每日军师简报") {
                        rows.forEach { row ->
                            Column(Modifier.fillMaxWidth().clickable { id = row.goal.id }.padding(vertical = 6.dp)) {
                                Text(row.goal.title,fontWeight = Bold)
                                Text(row.reason,color = Pine,fontSize = 14.sp)
                                Text(row.action)
                                Hint("完成条件 · ${row.test}")
                                if (row.conflicts.isNotEmpty())
                                    Text("先处理此项，暂缓向同一人提出「${row.conflicts.joinToString("、")}」的请求。",color = Rust)
                            }
                            HorizontalDivider()
                        }
                        TextButton({ digestAI = true }) { Text("AI 解读简报") }
                    }
                }
                item { Text("全部目标",fontSize = 18.sp,fontWeight = Bold) }
                if (desk.goals.isEmpty()) item {
                    Panel("试试从一件小事开始") {
                        Text("例如，30 天内找到第一位付费客户。可以自己找渠道，也可以请熟人引荐。")
                        Hint("反方谋士帮你找漏洞，局势推演帮你比较选择。未配置 AI 也能管理目标和反馈。")
                    }
                }
                items(desk.goals,key = { it.id }) { goal ->
                    Column(Modifier.fillMaxWidth().background(White,CardShape).clickable { id = goal.id }.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(goal.title,Modifier.weight(1f),fontWeight = Bold,fontSize = 17.sp)
                            Badge(goal.status.label,!goal.active)
                        }
                        Hint("${stageNames[goal.stage]} · ${LocalDate.ofEpochDay(goal.finish)} 截止")
                        if (goal.active && index.blocked(goal)) Text("路径需调整，请改走独立渠道",color = Rust)
                        if (goal.active && person != null && person.id != goal.contact && person.id !in goal.refused)
                            TextButton({ joining = goal },enabled = !busy) { Text("加入此目标 · ${person.name}") }
                    }
                }
                item { Hint("目标与反馈默认仅在本机加密保存。换机前请单独同步记忆，底线字段不上传。") }
            }
        }
    }
    joining?.let { old ->
        if (person != null) Confirm("改由${person.name}协助？","将从第一阶段重新规划，保留历史。解除原待办关联，不修改人脉记录。",{ joining = null }) {
            val next = old.revised(old.switchTo(person.id,day),day,"从档案调整路径")
            model.saveDesk(data,desk.put(next,old.revision)) { id = old.id }
        }
    }
    unblock?.let { pid ->
        Confirm("已重新获得联系许可？","仅在对方明确同意后恢复。恢复状态会随下次记忆同步传播。档案里的停止联系反馈及目标内的拒绝仍会生效。",{ unblock = null }) {
            model.saveDesk(data,desk.resume(pid))
        }
    }
}

@Composable
private fun GoalForm(old: StrategyGoal?,today: LocalDate,person: Person?,busy: Boolean,back: () -> Unit,save: (StrategyGoal) -> Unit) {
    val day = today.toEpochDay()
    var title by remember { mutableStateOf(old?.title.orEmpty()) }
    var success by remember { mutableStateOf(old?.success.orEmpty()) }
    var finish by remember { mutableLongStateOf(old?.finish ?: day+29) }
    var resources by remember { mutableStateOf(old?.resources.orEmpty()) }
    var limits by remember { mutableStateOf(old?.limits.orEmpty()) }
    Header(if (old == null) "新建目标" else "调整目标",back)
    Form {
        Field("想办成什么事",title) { title = it.take(80) }
        Field("怎样算办成（选填）",success,lines = 2) { success = it.take(240) }
        if (old == null) Chips(listOf("7 天","30 天","90 天"),"${finish-day+1} 天") { finish = day+it.substringBefore(" ").toLong()-1 }
        PickDate("截止日期",finish,today,clearable = false) { finish = it ?: finish }
        if (finish < day) Text("截止日期不能早于今天",color = Rust)
        Field("可用资源与行业关键词（选填）",resources,lines = 2) { resources = it.take(600) }
        Field("我的底线与预算（仅本机）",limits,lines = 2) { limits = it.take(600) }
        Hint("${person?.let { "当前人选 · "+it.name } ?: "独立推进，可稍后选人"}。底线不会自动传给模型。目标可单独手动同步，底线字段仅保存在本机。")
        if (old != null) Hint("保留现有行动和历史，调整后请核实阶段任务。")
        Primary(if (old == null) "创建并查看计划" else "保存目标",!busy && title.isNotBlank() && finish >= day) {
            val criterion = success.trim().ifEmpty { title.trim() }
            val goal = StrategyGoal(title.trim(),criterion,day,finish,resources.trim(),limits.trim(),person?.id.orEmpty())
            if (old == null) save(goal) else {
                val steps = old.steps.toMutableList()
                if (steps.first() == baseSteps(old.title,old.success,old.contact.isNotEmpty()).first())
                    steps[0] = baseSteps(goal.title,criterion,old.contact.isNotEmpty()).first()
                if (steps.last().test == old.success) steps[3] = steps.last().copy(test = criterion)
                save(old.revised(old.copy(title = goal.title,success = criterion,finish = finish,steps = steps,
                    due = minOf(finish,old.due),resources = goal.resources,limits = goal.limits),day,"调整目标与条件"))
            }
        }
    }
}


@Composable
internal fun GoalBoard(g: StrategyGoal,index: StrategyIndex,desk: StrategyDesk,session: CounselSession,config: AssistantConfig,
                      today: LocalDate,busy: Boolean,back: () -> Unit,settings: () -> Unit,
                      practice: (PracticePlan) -> Unit,save: (StrategyGoal,Boolean) -> Unit,delete: () -> Unit,
                      research: ResearchSession = remember(g.id,today,config) { ResearchSession(config.model) },
                      updateDesk: (StrategyDesk,() -> Unit) -> Unit = { _,_ -> },
                      saveShift: (StrategyGoal,ShiftSource) -> Unit = { next,_ -> save(next,false) },
                      feedbackDraft: MutableState<FeedbackDraft?> = remember { mutableStateOf<FeedbackDraft?>(null) },
                      lessonDraft: MutableState<LessonDraft?> = remember { mutableStateOf<LessonDraft?>(null) },
                      ask: suspend (AssistantConfig,StrategyQuery) -> CounselReply = { c,q -> assistantClient.counsel(c,q) }) {
    val day = index.day
    val person = index.people[g.contact]
    val blocked = index.blocked(g)
    val linked = index.linked(g)
    val canAct = g.active && !blocked && day <= g.finish
    val editing = lessonDraft.value?.takeIf { it.matches(g) }
    var tab by remember { mutableStateOf(if (editing != null) "记忆" else if (research.visible) "路径" else "行动") }
    var sheet by remember { mutableStateOf("") }
    val changes = remember(index,g) { Situation(index,g).shifts }
    var picker by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<StrategyGoal?>(null) }
    var pendingShift by remember { mutableStateOf<ShiftSource?>(null) }
    val feedback = feedbackDraft.value?.takeIf { it.matches(g) && !blocked }
    var remove by remember { mutableStateOf(false) }
    var move by remember { mutableStateOf(g.current) }
    var moveDay by remember { mutableLongStateOf(g.due) }
    val feedbackPreview = feedback?.previewDay == day
    val stop = feedbackPreview && feedback?.result == Outcome.STOP
    fun close() {
        when {
            feedbackPreview -> feedback?.previewDay = null
            feedback != null -> feedbackDraft.value = null
            pending != null -> { pending = null; pendingShift = null }
            editing != null -> lessonDraft.value = null
            research.visible -> research.visible = false
            sheet.isNotEmpty() -> sheet = ""
            session.mode != null -> session.open(null)
            else -> back()
        }
    }
    fun propose(next: StrategyGoal,why: String) { pending = g.revised(next,day,why) }
    fun route(id: String) {
        propose(g.switchTo(id,day),if (id.isEmpty()) "转为独立推进" else "调整协助人")
    }
    fun rehearse(topic: String) {
        practice(PracticePlan(customScene,situation = "围绕以下事项练习沟通，尚未确认对方意愿。",
            title = "目标沟通演练",goal = topic.take(220)))
    }
    BackHandler { if (!busy) close() }
    val preview = if (feedbackPreview && feedback != null) {
        feedback.result?.let { g.result(it,day,feedback.note.trim()) }
    } else pending
    val counsel = session.mode
    when {
        preview != null -> {
            Header("核对计划变化",::close)
            Form {
                val log = preview.history.last()
                Panel(log.kind,true) {
                    if (log.detail.isNotBlank()) Text(log.detail)
                    if (g.status != preview.status) Text("${g.status.label} → ${preview.status.label}")
                    if (preview.contact != g.contact) {
                        val from = person?.name ?: if (g.contact.isEmpty()) "独立推进" else "原协助人"
                        Text("$from → ${index.people[preview.contact]?.name ?: "独立推进"}",fontWeight = Bold)
                    }
                    if (preview.channels != g.channels) {
                        val change = (preview.channels-g.channels.toSet()).firstOrNull() ?: (g.channels-preview.channels.toSet()).first()
                        Text(change.title)
                        Hint(change.url)
                    }
                    if (preview.active) {
                        Text("阶段 ${preview.stage+1} · ${stageNames[preview.stage]} · ${LocalDate.ofEpochDay(preview.due)}")
                        if (g.task != preview.task) index.linked(preview)?.let { Text("关联待办 · ${it.note.ifBlank { it.kind }}") }
                        if (log.kind == Outcome.WAIT.label) Text("暂不追问，检查日先评估其他渠道。")
                        if (log.kind == Outcome.CHANGE.label) Text("条件已变，请核对后调整下一步。")
                        if (stop) Text("此人在全部谋士目标中暂停联系建议。",color = Rust)
                    }
                }
                if (preview.active) {
                    if (g.contact != preview.contact || preview.steps != g.steps) Hint("保留真实反馈。请核对以下新计划。")
                    preview.steps.forEachIndexed { i,m ->
                        if (i >= preview.stage && (i == preview.stage || g.steps[i] != m || preview.contact != g.contact)) {
                            Panel("${i+1} · ${stageNames[i]}") {
                                if (g.steps[i] != m) Hint("原行动 · ${g.steps[i].action}")
                                Text(m.action)
                                Hint("完成条件 · ${m.test}")
                            }
                        }
                    }
                }
                if (g.task.isNotBlank() && g.task != preview.task)
                    Text("将解除待办关联。原待办和系统提醒仍保留，请到待办页单独处理。",color = Rust)
                Hint("只更新本机目标，不联系真人，也不写入互动记录。")
                Primary("确认采纳",!busy) {
                    val origin = pendingShift
                    if (origin != null) saveShift(preview,origin) else save(preview,stop)
                }
            }
        }
        editing != null -> LessonEditor(g,editing,desk.wisdom,busy,{ if (!busy) close() }) {
            // Stay in the editor until the vault confirms the write. A failed
            // attempt leaves the draft intact and the user can retry in place.
            updateDesk(desk.copy(wisdom = it)) { if (lessonDraft.value === editing) lessonDraft.value = null }
        }
        research.visible -> ChannelScreen(g,day,config,::close,settings,{ channels,why ->
            propose(g.copy(channels = channels),why)
        },research)
        sheet == "检索" -> EvidenceScreen(index,g,true,config,::close) { route(it.owner) }
        sheet == "编辑" -> GoalForm(g,today,person,busy,::close) { save(it,false) }
        feedback != null -> GoalFeedback(g,today,feedback,::close)
        sheet == "行动" -> EditMove(g,move,moveDay,today,::close) { m,due ->
            move = m
            moveDay = due
            pendingShift = session.origin
            propose(g.replaceStep(m,due),"调整当前行动")
        }
        sheet == "关联" -> {
            Header("关联已有待办",::close)
            Form {
                Hint("仅列出该联系人的单人、未完成且未被其他目标占用的待办。保留原提醒时间。")
                val tasks = index.book.events.values.filter { it.pending && it.personId == g.contact && it.singlePerson &&
                    desk.goals.none { goal -> goal.task == it.id } }.sortedBy { it.day }
                if (tasks.isEmpty()) Text("暂无可关联的待办，可以继续使用独立行动。")
                tasks.forEach { task ->
                    OutlinedButton({ propose(g.copy(due = task.day,task = task.id),"关联已有待办") },Modifier.fillMaxWidth()) {
                        Text("${LocalDate.ofEpochDay(task.day)}  ${task.kind}  ${task.note.take(80)}")
                    }
                }
            }
        }
        counsel != null -> key(counsel) {
            val context = (if (counsel == Counsel.CHALLENGE) "" else g.contextFor(counsel,day)) + if (session.question.isBlank()) "" else "\n待核实的假设（并非事实） ${session.question}"
            CounselScreen(counsel,config,context,g,index,::close,settings,::rehearse,{ choices,compare ->
                when {
                    compare -> session.open(Counsel.COMPARE,choices.single().risk)
                    counsel == Counsel.PLAN -> {
                        val steps = g.steps.take(g.stage)+choices.drop(g.stage).map { it.move }
                        propose(g.copy(steps = steps,task = "",due = day),"采纳周期计划")
                    }
                    else -> { move = choices.single().move; moveDay = day; sheet = "行动" }
                }
            },session,ask)
        }
        else -> {
            Header("目标详情",::close) {
                if (g.active || g.status == GoalStatus.PAUSED)
                    TextButton({ sheet = "编辑" }) { Text("调整目标") }
            }
            key(tab) {
                Form {
                    StrategyHero(g.title,"${g.status.label}   ·   ${LocalDate.ofEpochDay(g.finish)} 截止",
                        "阶段 ${g.stage+1} / 4   ·   ${stageNames[g.stage]}",g.stage)
                    Chips(listOf("行动","路径","周期","记忆"),tab) { tab = it }
                    if (g.active && blocked) {
                        Panel("原联系人不可用") {
                            Text("已暂停这条路径的行动建议。可改走独立渠道，或到「路径」中重新选人。")
                            Primary("转为独立推进") { route("") }
                        }
                    }
                    if (g.active && day > g.finish) Text("目标已到期，请复盘或调整截止日期。",color = Rust)
                    when (tab) {
                        "行动" -> {
                            if (!g.active) Panel(g.status.label,true) {
                                Text(g.history.lastOrNull()?.detail.orEmpty().ifBlank { "可在记忆中查看推进记录。" })
                                if (g.status == GoalStatus.PAUSED) Primary("恢复推进") {
                                    propose(g.copy(status = GoalStatus.ACTIVE),"恢复推进")
                                }
                            }
                            if (canAct) {
                                ShiftPanel(changes,busy,{ updateDesk(desk.reviewed(index,g)) {} },{ shift ->
                                    val base = if (shift.independent) g.switchTo("",day) else g
                                    pendingShift = shift.origin
                                    propose(base.replaceStep(shift.move,day),"响应局势变化 · "+shift.title)
                                },{ shift ->
                                    session.open(Counsel.OPTIONS,source = shift.origin)
                                    session.draft = g.contextFor(Counsel.OPTIONS,day)+"\n待核对的变化 · "+shift.source+
                                        "\n本机建议（未采纳） · "+shift.move.action
                                })
                                val due = linked?.let { maxOf(it.day,it.snooze ?: it.day) } ?: g.due
                                Panel("${dateLabel(due,today)} · ${person?.name ?: "独立推进"}") {
                                    if (g.task.isNotBlank() && linked == null) Text("关联待办已移除，请重新核对行动。",color = Rust)
                                    if (linked?.done == true) Text("待办已完成，仍需核实阶段结果。",color = Pine)
                                    if (g.history.lastOrNull()?.kind == Outcome.WAIT.label)
                                        Text("尚无回复，先核实备选渠道，避免重复请求。",color = Rust)
                                    Text(linked?.note?.ifBlank { linked.kind } ?: g.current.action,fontSize = 17.sp)
                                    Hint("完成条件 · ${g.current.test}")
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton({ sheet = "行动"; move = g.current; moveDay = g.due },Modifier.weight(1f)) { Text("调整行动") }
                                        FilledTonalButton({ rehearse(g.current.action) },Modifier.weight(1f)) { Text("先演练") }
                                    }
                                    if (person != null) TextButton({ sheet = "关联" }) { Text("关联已有待办") }
                                }
                            }
                            if (g.active && !blocked) Primary("记录实际结果",!busy) { feedbackDraft.value = FeedbackDraft(g) }
                            if (canAct) {
                                Panel("谋士建议",true) {
                                    Text("先找出可能失败的原因，再比较下一步的收益和退路。")
                                    Primary("三策会诊") { session.open(Counsel.OPTIONS) }
                                    OutlinedButton({ session.open(Counsel.PLAN) },Modifier.fillMaxWidth()) { Text("制定周期计划") }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton({ session.open(Counsel.CHALLENGE) },Modifier.weight(1f)) { Text("反方谋士") }
                                        OutlinedButton({ session.open(Counsel.COMPARE) },Modifier.weight(1f)) { Text("局势推演") }
                                    }
                                }
                            }
                            Panel("成事标准") {
                                Text(g.success)
                                if (g.limits.isNotBlank()) Hint("我的底线 · ${g.limits}")
                                if (g.resources.isNotBlank()) Hint("可用资源 · ${g.resources}")
                            }
                            if (g.active) TextButton({ propose(g.copy(status = GoalStatus.PAUSED),"暂停目标") }) { Text("暂停目标") }
                        }
                        "路径" -> {
                            Panel("独立推进",g.contact.isEmpty()) {
                                Text("从官网、公开活动或行业组织找入口，先核实受理条件。减少对熟人的依赖，预留筛选时间。")
                                OutlinedButton({ research.visible = true }) { Text("公开渠道调研") }
                                if (g.channels.isNotEmpty()) Hint("已收藏 ${g.channels.size} 个入口 · ${g.channels.count { it.verified != null }} 个已核实")
                                if (g.active && g.contact.isNotEmpty() && !blocked) OutlinedButton({ route("") }) { Text("转为独立推进") }
                            }
                            if (person != null) Panel("当前协助人 · ${person.name}",true) {
                                Text("先核实意愿与权限，谈清双方收益和投入。拒绝后换路。")
                                if (person.offers.isNotEmpty()) Hint("资源 · ${person.offers.joinToString("、")}")
                                if (person.needs.isNotEmpty()) Hint("需求 · ${person.needs.joinToString("、")}")
                                index.clips(person.id).take(2).forEach { Hint("${LocalDate.ofEpochDay(it.day)} · ${it.note.take(100)}") }
                            }
                            if (g.active) {
                                Section("本机匹配","手动选人") { picker = true }
                                Hint("综合目标、资源、近期记录和已登记的关系。匹配不代表对方同意帮忙。换路会从第一阶段重新规划。")
                                OutlinedButton({ sheet = "检索" },Modifier.fillMaxWidth()) { Text("深搜人脉") }
                                val leads = remember(index,g) { index.matches(g) }
                                if (leads.isEmpty()) Text("尚无匹配，试试在可用资源中补充行业关键词。",color = Muted)
                                leads.forEach { lead ->
                                    Panel(lead.person.name) {
                                        Text(lead.reason)
                                        TextButton({ route(lead.person.id) }) { Text("选择此人") }
                                    }
                                }
                            }
                        }
                        "周期" -> {
                            Hint("检查日仅提醒核实结果。记录实际进展后才推进阶段。")
                            g.steps.forEachIndexed { i,m ->
                                Panel("${i+1} · ${stageNames[i]}",i == g.stage) {
                                    Hint("${LocalDate.ofEpochDay(g.checkpoint(i))} 检查"+if (i < g.stage || g.status == GoalStatus.WON) " · 已通过" else "")
                                    Text(m.action)
                                    Hint("完成条件 · ${m.test}")
                                }
                            }
                            if (canAct) Primary("制定周期计划") { session.open(Counsel.PLAN) }
                        }
                        "记忆" -> {
                            Hint("本机加密保存。演练和未采纳的推测不写入真实反馈。")
                            if (g.history.isEmpty()) Text("还没有反馈或计划变动。")
                            g.history.indices.reversed().forEach { i ->
                                val row = g.history[i]
                                Panel("${LocalDate.ofEpochDay(row.day)} · ${row.kind}") {
                                    if (row.detail.isNotBlank()) Text(row.detail)
                                    if (row.prior.isNotBlank()) Hint("原计划 · ${row.prior}")
                                    if (row.real()) {
                                        val saved = desk.wisdom.lessons.any { it.goal == g.id && it.row == i }
                                        TextButton({ lessonDraft.value = LessonDraft(g,i,desk.wisdom) },enabled = !busy) {
                                            Text(if (saved) "编辑已确认经验" else "提炼经验")
                                        }
                                    }
                                }
                            }
                            TextButton({ remove = true }) { Text("删除目标与记忆",color = Rust) }
                        }
                    }
                }
            }
        }
    }
    if (picker) PersonPicker(index.people.values.filter { it.id !in g.refused && it.id != g.contact },{ picker = false }) {
        picker = false
        route(it.id)
    }
    if (remove) Confirm("永久删除这个目标？","清除该目标的计划、底线、反馈和源自此目标的经验，下次手动同步记忆时删除也会传播。人脉档案、已关联的普通待办及全局停止联系设置保留。",{ remove = false },delete)
}

// Keep private feedback only in the ViewModel, scoped to this revision.
internal class FeedbackDraft(goal: StrategyGoal) {
    private val id = goal.id
    private val revision = goal.revision
    var note by mutableStateOf("")
    var result by mutableStateOf<Outcome?>(null)
    var previewDay by mutableStateOf<Long?>(null)
    fun matches(goal: StrategyGoal) = goal.id == id && goal.revision == revision && goal.active
}

@Composable
private fun GoalFeedback(g: StrategyGoal,today: LocalDate,draft: FeedbackDraft,back: () -> Unit) {
    var note by draft::note
    var result by draft::result
    Header("记录实际结果",back)
    Form {
        Panel("核对现实进展",true) {
            Text(g.current.test)
            if (g.stage == 3) Text("最终标准 · ${g.success}")
            Hint("$today · 只有实际达到以上条件才进入下一阶段或标记达成。")
        }
        Outcome.entries.filter { it != Outcome.STOP || g.contact.isNotBlank() }.forEach { item ->
            Row(Modifier.fillMaxWidth().background(if (item == result) Mint else White,CardShape)
                .clickable { result = item }.padding(horizontal = 12.dp),verticalAlignment = Alignment.CenterVertically) {
                RadioButton(item == result,{ result = item })
                Text(item.label)
            }
        }
        Field("实际情况与经验（选填）",note,lines = 2) { note = it.take(500) }
        Primary("预览调整",result != null) { draft.previewDay = today.toEpochDay() }
    }
}

@Composable
private fun EditMove(g: StrategyGoal,m: Milestone,initialDay: Long,today: LocalDate,back: () -> Unit,done: (Milestone,Long) -> Unit) {
    var action by remember { mutableStateOf(m.action) }
    var test by remember { mutableStateOf(m.test) }
    var due by remember { mutableLongStateOf(initialDay.coerceIn(today.toEpochDay(),g.finish)) }
    Header("调整行动",back)
    Form {
        Field("下一步",action,lines = 3) { action = it.take(400) }
        Field("完成条件",test,lines = 2) { test = it.take(300) }
        PickDate("检查日",due,today,clearable = false) { due = it ?: due }
        if (due !in today.toEpochDay()..g.finish) Text("请选择今天至目标截止日之间的日期",color = Rust)
        Primary("预览调整",action.isNotBlank() && test.isNotBlank() && due in today.toEpochDay()..g.finish) {
            done(Milestone(action.trim(),test.trim()),due)
        }
    }
}
