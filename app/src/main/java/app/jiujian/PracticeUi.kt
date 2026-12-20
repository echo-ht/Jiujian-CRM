package app.jiujian

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

private data class RetryDraft(val index: Int,val text: String)
private data class PracticeReport(val debrief: Debrief,val analyzed: Int)

@Composable
internal fun PracticeScreen(config: AssistantConfig, profile: PracticeSeed?,
                           back: () -> Unit, settings: () -> Unit,initial: PracticePlan? = null,
                           ask: suspend (AssistantConfig,PracticeRequest) -> PracticeAnswer = { service,request ->
                               assistantClient.practice(service,request)
                           }) {
    // All rehearsal data is local to this screen. Never save a simulated message
    // as a real encounter, nor put sensitive drafts into the saved state bundle.
    fun setup(scene: Scene) = PracticePlan(scene,actors = listOf(profile?.actor ?: Actor()))
    var plan by remember { mutableStateOf(initial ?: setup(scenes.first())) }
    val setups = remember { mutableMapOf<Scene,PracticePlan>() }
    var running by remember { mutableStateOf(false) }
    var guided by remember { mutableStateOf(true) }
    var history by remember { mutableStateOf(emptyList<Round>()) }
    var draft by remember { mutableStateOf("") }
    var retry by remember { mutableStateOf<RetryDraft?>(null) }
    var beforeRetry by remember { mutableStateOf<Round?>(null) }
    var preview by remember { mutableStateOf<PracticeRequest?>(null) }
    var selection by remember { mutableStateOf<Set<Int>?>(null) }
    var includePrivate by remember { mutableStateOf(true) }
    var report by remember { mutableStateOf<PracticeReport?>(null) }
    var showReport by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    var selected by remember(config) { mutableStateOf(config.model) }
    var confirmExit by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    val chosen = selection
    val request = preview
    val summary = report.takeIf { showReport }
    val cut = retry?.index ?: history.size
    val currentDraft = retry?.text ?: draft
    fun rephrase(index: Int,text: String) {
        retry = RetryDraft(index,text)
        showReport = false
        problem = ""
    }
    fun prepare(review: Boolean) {
        problem = ""
        preview = try {
            if (review) plan.request(history) else plan.request(history.take(cut),currentDraft.trim())
        } catch (_: IllegalArgumentException) {
            if (review) {
                selection = setOf(history.lastIndex)
                includePrivate = true
            } else problem = "本轮内容过长，请缩短输入、重练或先复盘。"
            null
        }
    }
    fun closePreview() {
        job?.cancel()
        job = null
        busy = false
        preview = null
        problem = ""
    }
    fun exit() {
        when {
            request != null -> closePreview()
            chosen != null -> { selection = null; includePrivate = true; problem = "" }
            summary != null -> showReport = false
            retry != null -> { retry = null; problem = "" }
            running && history.isNotEmpty() -> confirmExit = true
            running -> running = false
            else -> back()
        }
    }
    BackHandler { exit() }
    Header(when {
        request != null -> "发送前核对"
        chosen != null -> "选择复盘轮次"
        summary != null -> "演练复盘"
        running -> plan.label.take(18)
        else -> "对话演练"
    },::exit) {
        if (request == null && summary == null && running && history.isEmpty())
            TextButton({ running = false }) { Text("调整设定") }
        if (request == null && chosen == null && summary == null && running && history.isNotEmpty() && retry == null)
            TextButton({ if (report != null) showReport = true else prepare(true) }) {
                Text(if (report != null) "查看复盘" else "结束并复盘")
            }
        if (summary != null) TextButton(back) { Text("完成") }
    }
    if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false },
        title = { Text("结束练习并清空对话？") },
        text = { Text("模拟内容不会保存。想先看看建议，可以回到对话点「结束并复盘」。") },
        dismissButton = { TextButton({ confirmExit = false }) { Text("继续练习") } },
        confirmButton = { TextButton(back) { Text("清空并退出") } })
    when {
        request != null -> Form {
            RequestModel(config,selected,busy) { selected = it; problem = "" }
            Text(config.destination(),color = Muted,fontSize = 13.sp)
            Text("以下文字和练习指令将发至该服务，可能收费或留存。不会附带先前点评或被替换的对话。",color = Rust,fontSize = 14.sp)
            if (request.originalLength > request.text.length) ExcerptNotice(request.originalLength,request.text.length)
            if (request.review && includePrivate && plan.actors.any { it.shareNotes && it.notes.isNotBlank() })
                Text("本轮包含你勾选的私人备注。",color = Rust,fontWeight = Bold)
            SelectionContainer {
                Text(request.text,Modifier.fillMaxWidth().heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState()).background(White,CardShape).padding(16.dp))
            }
            if (request.review && draft.isNotBlank()) Text("复盘只包含已完成的对话，未发送的草稿不会加入。",color = Pine)
            if (retry != null) Text("新回复成功后，将从第 ${cut+1} 轮开始替换原对话。",color = Rust)
            if (problem.isNotEmpty()) Text(problem,color = Rust)
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("退出会停止等待，已发出的内容无法撤回。",color = Muted)
                TextButton(::closePreview) { Text("停止等待") }
            } else {
                Primary(if (request.review) "确认发送并复盘" else "确认发送并模拟") {
                    if (busy) return@Primary
                    busy = true
                    problem = ""
                    job = scope.launch {
                        try {
                            val answer = ask(config.copy(model = selected),request)
                            ensureActive()
                            when (answer) {
                                is Reaction -> {
                                    report = null
                                    showReport = false
                                    beforeRetry = history.getOrNull(cut)
                                    history = history.take(cut) + Round(request.lines.last(),answer)
                                    if (retry == null) draft = ""
                                    retry = null
                                }
                                is Debrief -> {
                                    selection = null
                                    includePrivate = true
                                    report = PracticeReport(answer,request.lines.count { it.isNotBlank() })
                                    showReport = true
                                }
                            }
                            preview = null
                            busy = false
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            problem = (e as? AssistantError)?.message ?: "演练失败，请检查配置后重试。"
                            busy = false
                        }
                    }
                }
                Row {
                    TextButton(::closePreview) { Text("返回调整") }
                    if (history.isEmpty()) TextButton({ closePreview(); running = false }) { Text("修改场景和人物") }
                }
            }
        }
        chosen != null -> ReviewSelection(plan,history,chosen,includePrivate,
            { selection = it },{ includePrivate = it },{ preview = it },::exit)
        summary != null -> ReviewPanels(summary.debrief,summary.analyzed,history.size,::rephrase) {
            history = emptyList()
            beforeRetry = null
            draft = ""
            report = null
            showReport = false
            plan = setup(scenes.first())
            setups.clear()
            running = false
        }
        !running -> Form {
            if (profile?.stop == true) Text("对方曾明确不希望联系。请尊重这个界限。未带入档案，仅练习虚构场景。",color = Rust)
            else if (profile != null) Text("${profile.name} · 档案信息仅作练习参考",color = Pine,fontWeight = Bold)
            Text("练习场景",fontWeight = Bold)
            SceneChoices(plan.scene) { scene ->
                draft = ""
                setups[plan.scene] = plan
                plan = setups[scene] ?: setup(scene)
            }
            Panel("练习提示",true) { Text(plan.scene.tip) }
            if (!config.enabled || !config.valid()) {
                Text("可先看开场示例。配置 AI 助手后可模拟对话并复盘。",color = Muted)
                Text(plan.scene.opener)
                Primary("配置 AI 助手",click = settings)
                return@Form
            }
            Text("对方的回应风格",fontWeight = Bold)
            Chips(reactions,plan.style) { plan = plan.copy(style = it) }
            if (plan.scene == customScene)
                Field("场景名称（选填）",plan.title) { plan = plan.copy(title = it.take(32)) }
            if (initial != null && plan.scene == customScene)
                Hint("从谋士带入的行动仅用于复盘。请在下方补充对方已知的背景，或在开场时说清来意。")
            Field("对方是谁、当时的情况（选填）",plan.situation,lines = 2) { plan = plan.copy(situation = it) }
            if (profile != null && profile.stats.isNotBlank() && !plan.situation.contains(profile.stats))
                TextButton({ plan = plan.copy(situation = plan.situation + "\n" + profile.stats) }) { Text("填入匿名互动统计") }
            key(plan.scene) {
                val filled = profile != null && profile.actor != Actor() && !profile.stop
                if (filled) {
                    Text("已从档案预填角色 1。长内容会截短，自动遮盖可能有遗漏。请核对后再使用。",color = Rust,fontSize = 13.sp)
                    TextButton({ plan = plan.copy(actors = listOf(Actor()) + plan.actors.drop(1)) },
                        enabled = plan.actors.first() != Actor()) { Text("清空角色 1 的设定") }
                }
                Actors(plan.actors,filled) { plan = plan.copy(actors = it) }
            }
            Field("我想练什么（选填）",plan.goal,lines = 2) { plan = plan.copy(goal = it) }
            Field("底线与备选（可选）",plan.limits) { plan = plan.copy(limits = it) }
            Text("场景和人物设定  ${plan.length} / 1400 字",color = if (plan.valid) Muted else Rust,fontSize = 13.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("每轮展开心理分析",Modifier.weight(1f))
                Switch(guided,{ guided = it })
            }
            Text("目标、底线和勾选的私人备注仅在确认复盘时发送。请勿填写真实身份、商业秘密或敏感底价。",color = Rust,fontSize = 13.sp)
            Text("文字演练，最多 ${MAX_ROUNDS} 轮。发送前可核对，不联系真人，不记入档案。离开或重新加载页面后清空。",color = Muted,fontSize = 13.sp)
            Primary("进入练习",plan.valid) { running = true }
        }
        else -> PracticeChat(plan,history,cut,retry != null,beforeRetry,guided,currentDraft,problem,
            { text ->
                val branch = retry
                if (branch == null) draft = text else retry = branch.copy(text = text)
                problem = ""
            },{ prepare(false) },::rephrase,::exit)
    }
}

@Composable
private fun ReviewSelection(plan: PracticePlan,history: List<Round>,chosen: Set<Int>,includePrivate: Boolean,
                            choose: (Set<Int>) -> Unit,share: (Boolean) -> Unit,
                            preview: (PracticeRequest) -> Unit,back: () -> Unit) {
    val request = remember(plan,history,chosen,includePrivate) {
        val setup = if (includePrivate) plan else plan.copy(goal = "",limits = "",
            actors = plan.actors.map { it.copy(shareNotes = false) })
        try { setup.request(history,selectedRounds = chosen) } catch (_: IllegalArgumentException) { null }
    }
    Form {
        Text("完整复盘超过 6000 字。请勾选要复盘的轮次，原对话和未发送草稿会保留。",color = Rust)
        CheckChoice("附上目标、底线和已勾选的私人备注",includePrivate,change = share)
        Text("已选 ${chosen.size} / ${history.size} 轮")
        if (request != null) {
            Primary("预览所选轮次（${request.text.length} 字）") { preview(request) }
        } else Hint(if (chosen.isEmpty()) "请至少选择一轮。" else "内容仍过长，请减少轮次或取消附上私人资料。")
        TextButton(back) { Text("返回对话") }
        history.indices.reversed().forEach { i ->
            val round = history[i]
            CheckChoice("第 ${i+1} 轮 · 我  ${round.mine}\n模拟对方  ${round.response.reply}",i in chosen) {
                choose(if (it) chosen + i else chosen - i)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SceneChoices(selected: Scene, change: (Scene) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (scene in scenes) FilterChip(selected == scene,{ if (selected != scene) change(scene) },{ Text(scene.name) })
    }
}

@Composable
private fun PracticeChat(plan: PracticePlan, history: List<Round>, cut: Int, revising: Boolean,
                         old: Round?, guided: Boolean, draft: String, problem: String,
                         write: (String) -> Unit, send: () -> Unit,
                         retry: (Int,String) -> Unit, cancel: () -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(history,cut,revising) { list.scrollToItem(cut) }
    Column(Modifier.fillMaxSize().padding(horizontal = gutter)) {
        Text("${plan.style}  ·  $cut / ${MAX_ROUNDS} 轮  ·  AI 模拟，反应仅供练习",color = Muted,fontSize = 13.sp)
        LazyColumn(Modifier.weight(1f),state = list,contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Panel("情境") {
                    Text(plan.situation.ifBlank { plan.label })
                    if (plan.goal.isNotBlank()) Text(plan.goal,color = Pine)
                    if (plan.actors.size > 1 || plan.actors.first().fields.isNotEmpty())
                        Text(plan.actors.mapIndexed { i,a -> a.alias.ifBlank { "角色 ${i+1}" } }.joinToString(" · "),color = Muted)
                    if (cut == 0 && !revising) {
                        Text("示范开场",fontWeight = Bold)
                        Text(plan.scene.opener)
                        TextButton({ write(plan.scene.opener) },enabled = draft.isBlank()) { Text("用示例起步") }
                    }
                }
            }
            items(cut) { i ->
                val round = history[i]
                val answer = round.response
                val latest = i == cut-1 && !revising
                var expanded by remember(round,latest) { mutableStateOf(guided && latest) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("第 ${i+1} 轮 · 我",Modifier.align(Alignment.End),color = Muted,fontSize = 13.sp)
                    Text(round.mine,Modifier.align(Alignment.End).background(Mint,CardShape).padding(14.dp))
                    Panel("模拟对方") { Text(answer.reply) }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ expanded = !expanded }) { Text(if (expanded) "收起分析" else "心理与话术分析") }
                        if (!revising && (latest || problem.isNotBlank()))
                            TextButton({ retry(i,round.mine) },enabled = draft.isBlank()) { Text("重说这句") }
                    }
                    if (expanded) Panel("“${answer.quote}”",true) {
                        Insight("可能的心理影响",answer.psychology)
                        Insight("另一种解释",answer.other)
                        Insight("容易踩的坑",answer.risk)
                        Insight("换个说法",answer.alternative)
                        Text(answer.reason)
                        if (latest) OutlinedButton({ retry(i,answer.alternative) },enabled = draft.isBlank()) { Text("用这个说法重练") }
                    }
                    if (latest && old != null) Panel("重练前对照") {
                        Insight("原话",old.mine)
                        Insight("当时的模拟回应",old.response.reply)
                        Insight("原话可能产生的影响",old.response.psychology)
                    }
                }
            }
        }
        if (problem.isNotEmpty()) Text(problem,color = Rust)
        if (revising) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("重练第 ${cut+1} 轮",Modifier.weight(1f),color = Pine)
            TextButton(cancel) { Text("取消重练") }
        }
        if (cut < MAX_ROUNDS) {
            OutlinedTextField(draft,write,Modifier.fillMaxWidth(),maxLines = 4,
                label = { Text(if (cut == 0) "我的开场" else "我会怎么说") })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${draft.length} / ${MAX_LINE} 字",Modifier.weight(1f),fontSize = 13.sp,
                    color = if (draft.length > MAX_LINE) Rust else Muted)
                Button(send,enabled = draft.isNotBlank() && draft.length <= MAX_LINE) { Text("预览这一轮") }
            }
        } else Text("本次练习已满 ${MAX_ROUNDS} 轮。可从右上角复盘。",Modifier.padding(vertical = 14.dp),color = Pine)
    }
}

@Composable
private fun Insight(title: String,body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title,fontSize = 14.sp,fontWeight = Bold,color = Pine)
        Text(body,lineHeight = 23.sp)
    }
}

@Composable
private fun ReviewPanels(report: Debrief,analyzed: Int,count: Int,retry: (Int,String) -> Unit,again: () -> Unit) {
    Form {
        Text("本次分析 $analyzed / $count 轮 · 仅分析这次模拟，不能据此判断真人的态度。",color = Muted,fontSize = 13.sp)
        Panel("沟通复盘",true) {
            Insight("目标与转折",report.progress)
            Insight("值得保留",report.strength)
        }
        Panel("心理与关系变化") {
            Insight("可能的感受",report.psychology)
            Insight("其他解释和核实方法",report.other)
            Insight("要避开的坑",report.pitfall)
        }
        Panel("回到第 ${report.turn} 轮",true) {
            Text("“${report.quote}”")
            Insight("建议改成",report.alternative)
            Text(report.reason)
            OutlinedButton({ retry(report.turn-1,report.alternative) }) { Text("从这一轮重练") }
        }
        Panel("下次怎么谈") {
            SelectionContainer { Text(report.next) }
            Insight("下一项练习",report.exercise)
        }
        Text("完成或换场景会清空此次练习。",color = Muted)
        Primary("清空并重新练习",click = again)
    }
}

@Composable
private fun Actors(actors: List<Actor>,filled: Boolean, update: (List<Actor>) -> Unit) {
    var open by remember { mutableStateOf(filled) }
    val configured = actors.count { it.fields.isNotEmpty() }
    OutlinedButton({ open = !open },Modifier.fillMaxWidth()) {
        Text(when {
            open -> "收起人物设定"
            configured > 0 -> "人物设定 · 已填写 $configured 人"
            else -> "补充人物设定（选填）"
        })
    }
    if (!open) return
    Text("可以只填一项。用代称代替真实姓名，最多设置 $MAX_ACTORS 位模拟角色。",color = Muted,fontSize = 13.sp)
    actors.forEachIndexed { i,a ->
        fun edit(next: Actor) = update(actors.toMutableList().apply { set(i,next) })
        Panel("角色 ${i+1}") {
            Field("角色称呼，如采购经理",a.alias) { edit(a.copy(alias = it)) }
            Field("初始关系，如曾合作但不熟",a.relationship) { edit(a.copy(relationship = it)) }
            Field("性格与沟通习惯",a.traits,lines = 2) { edit(a.copy(traits = it)) }
            Field("资源与决定权",a.resources,lines = 2) { edit(a.copy(resources = it)) }
            Field("其他背景、顾虑或禁忌",a.extra,lines = 2) { edit(a.copy(extra = it)) }
            if (a.notes.isNotBlank() || a.shareNotes) {
                Field("私人备注（本机预填，可删改）",a.notes,lines = 2) { edit(a.copy(notes = it)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(a.shareNotes,{ edit(a.copy(shareNotes = it)) })
                    Text("将这段备注作为我的观察发给 AI",fontSize = 14.sp)
                }
            }
            if (actors.size > 1 && (!filled || i > 0)) TextButton({ update(actors.filterIndexed { index,_ -> index != i }) }) {
                Text("移除此角色",color = Rust)
            }
        }
    }
    if (actors.size < MAX_ACTORS) TextButton({ update(actors + Actor()) }) { Text("＋ 添加角色") }
}
