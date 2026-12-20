package app.jiujian

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
internal fun CounselScreen(mode: Counsel,config: AssistantConfig,initial: String,goal: StrategyGoal?,
                           index: StrategyIndex,back: () -> Unit,settings: () -> Unit,
                           rehearse: (String) -> Unit,adopt: (List<StrategyOption>,Boolean) -> Unit,
                           session: CounselSession = remember { CounselSession() },
                           ask: suspend (AssistantConfig,StrategyQuery) -> CounselReply = { c,q -> assistantClient.counsel(c,q) }) {
    var busy by remember { mutableStateOf(false) }
    var selected by remember(config) { mutableStateOf(config.model) }
    var error by remember(session.turns.size) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var searching by remember { mutableStateOf(false) }
    val result = session.reply
    val turns = session.turns
    val current = turns.lastOrNull()
    val next = current != null
    val analysis = if (next) Counsel.NEXT else mode
    val opponent = mode == Counsel.CHALLENGE
    fun close() {
        when {
            busy -> { job?.cancel(); busy = false }
            next -> session.rewind()
            result != null -> session.reply = null
            else -> back()
        }
    }
    BackHandler { close() }
    if (searching && goal != null && !opponent) {
        BackHandler { searching = false }
        EvidenceScreen(index,goal,false,config,{ searching = false }) { evidence ->
            session.draft = (session.draft ?: initial)+"\n"+evidence.label+" · "+evidence.text
            searching = false
        }
        return
    }
    Header(if (next) "多轮推演 · 第 ${turns.size} 轮" else mode.label,::close)
    if (result != null) {
        Form {
            if (next) Panel("模拟路径 · 未发生") {
                var expanded by remember(turns) { mutableStateOf(false) }
                if (expanded) Text(forecastText(turns))
                else Hint("第 ${turns.size} 轮 · ${turns.last().actor} · ${turns.last().action}")
                TextButton({ expanded = !expanded }) { Text(if (expanded) "收起模拟路径" else "查看完整模拟路径") }
                TextButton({ session.rewind() }) { Text("回到上一轮换个选择") }
            }
            Panel("判断与未知",true) {
                Text(result.summary)
                Hint("本次原文 · ${result.quote}")
                Hint("AI 推测，需自行核实。尚未更新计划。")
            }
            result.lenses?.let { l ->
                Panel("四个角度") {
                    Text("心理假设 · "+l.psychology)
                    Text("谈判交换 · "+l.bargain)
                    Text("各方选择 · "+l.game)
                    Text("关系影响 · "+l.relationship)
                }
            }
            result.actions.forEachIndexed { i,o ->
                val label = when (analysis) {
                    Counsel.OPTIONS -> listOf("低成本验证","有条件互惠","独立备选")[i]
                    Counsel.NEXT -> "假设反应 ${i+1}"
                    else -> "${i+1}"
                }
                Panel("$label · ${o.title}") {
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(o.move.action,fontWeight = Bold)
                            Text("核实条件 · ${o.move.test}")
                            Text((if (opponent) "对方收益与替代选择" else "短期收益")+" · "+o.upside)
                            Text((if (opponent) "拒绝理由" else "投入与长期影响")+" · "+o.cost)
                            Text((if (opponent) "脆弱前提" else "最坏结果与可逆性")+" · "+o.risk,color = Rust)
                            Text((if (opponent) "其他解释与反证" else "转向信号")+" · "+o.signal)
                            Text("退路 · ${o.exit}")
                        }
                    }
                    if (mode == Counsel.COMPARE || mode == Counsel.OPTIONS) {
                        if (turns.size < MAX_FORECAST)
                            FilledTonalButton({ session.fork(i) },Modifier.fillMaxWidth()) {
                                Text(if (next) "沿这条继续推演" else "推演对方反应")
                            }
                        else Hint("已推演 $MAX_FORECAST 轮。可以回到上一轮换个选择。")
                        TextButton({ rehearse(o.move.action) }) { Text("演练这个选择") }
                    }
                    if (opponent) TextButton({ adopt(listOf(o),true) }) { Text("带入局势推演") }
                    if (mode == Counsel.COMPARE || mode == Counsel.OPTIONS || opponent)
                        OutlinedButton({ adopt(listOf(o),false) },Modifier.fillMaxWidth()) {
                            Text(if (opponent) "拟为核实行动" else "采用这个选择")
                        }
                }
            }
            if (mode == Counsel.PLAN)
                Primary("预览周期调整") { adopt(result.actions,false) }
            TextButton({ session.reply = null }) { Text(if (next) "修改本轮材料" else "修改材料") }
        }
        return
    }
    if (busy) {
        Form {
            Panel("正在分析",true) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("将校验引用和回复格式。取消不会更改原计划。")
                OutlinedButton(::close) { Text("取消分析") }
            }
        }
        return
    }
    val text = session.draft ?: initial
    val query = remember(analysis,text,session.role,session.a,session.b,turns) {
        StrategyQuery(analysis,if (opponent) "指定视角 · ${session.role}\n$text" else text,
            if (analysis == Counsel.COMPARE) listOf(session.a.trim(),session.b.trim()) else emptyList(),turns)
    }
    Form {
        Panel("发送前核对",true) {
            Text(when (analysis) {
                Counsel.OPTIONS -> "对照低成本验证、有条件互惠与独立备选，结合心理、谈判、博弈和关系影响选择下一步。"
                Counsel.NEXT -> "推演两种可能反应和我方应对。模拟不会写入真实反馈。只保留可供角色知道的信息，每轮单独确认发送。"
                Counsel.CHALLENGE -> "挑出方案最脆弱的前提。请补充对方已知的提案，隐去内部条件与底价。"
                Counsel.COMPARE -> "自定义两种选择，用同一份材料比较短期收益、长期影响和最坏局面。"
                Counsel.PLAN -> "拆成四个阶段，保留已经完成的阶段。需要独立渠道时，请说明要寻找的入口。"
                Counsel.BRIEF -> "核对优先事项与冲突。只解读前六项，不会改动目标。"
            })
            if (!config.enabled || !config.valid()) {
                Text("尚未配置可用的文字对话模型。")
                Primary("配置 AI 助手",click = settings)
            }
        }
        if (opponent) Chips(listOf("对方","引荐人","竞争者"),session.role) { session.selectRole(it) }
        if (current != null) {
            Panel("本轮模拟") {
                val visible = query.visibleTurns
                if (visible.size > 1 && !query.context.compressed) {
                    var expanded by remember(visible.size) { mutableStateOf(false) }
                    TextButton({ expanded = !expanded }) { Text(if (expanded) "收起前文" else "查看将发送的前文") }
                    if (expanded) Hint(forecastText(visible.dropLast(1)))
                    Text("假设上轮反应 · "+current.previous)
                } else if (turns.size == 1) Hint("方案名不随本轮发送 · "+current.previous)
                else if (visible.size == 1) Hint("已切换角色。请重新填写此人知道的情况和可公开的行动。")
                Chips(listOf("对方","引荐人","决策人","竞争者"),current.actor) { session.edit(current.copy(actor = it)) }
                Field("本轮角色",current.actor) { session.edit(current.copy(actor = it.take(32))) }
                Field("我方拟行动",current.action,lines = 3) { session.edit(current.copy(action = it.take(240))) }
                Hint("切换角色会清空拟行动和材料。只发送当前角色的连续推演和核对后的内容。")
            }
        }
        if (analysis == Counsel.COMPARE) {
            Field("选择 A",session.a) { session.a = it.take(32) }
            Field("选择 B",session.b) { session.b = it.take(32) }
            if (query.options.distinct().size < 2) Text("请填写两个不同的选择",color = Rust)
        }
        if (goal != null && !opponent && !next) {
            MemoryChoices(index.desk.wisdom,goal) { session.draft = text+"\n"+it }
            OutlinedButton({ searching = true },Modifier.fillMaxWidth()) { Text("检索记忆") }
            val sources = goal.channels.filter { it.verified != null }
            if (sources.isNotEmpty()) Panel("本人核实过的渠道") {
                sources.forEach { c ->
                    TextButton({ session.draft = text+"\n公开渠道 · "+c.label()+" · "+c.title+" "+c.url }) {
                        Text("加入来源 · "+c.title)
                    }
                }
            }
        }
        val p = goal?.let { index.people[it.contact] }
        if (p != null && !opponent && !next) {
            val actor = remember(p,index) {
                val today = java.time.LocalDate.ofEpochDay(index.day)
                practiceSeed(p,contactBrief(p,emptyList(),today),today).actor
            }
            val clips = index.clips(p.id)
            if (actor.resources.isNotBlank() || actor.notes.isNotBlank() || clips.isNotEmpty()) Panel("可选依据 · 仅在本机查看") {
                fun add(value: String) { session.draft = text+"\n"+value }
                if (actor.resources.isNotBlank()) TextButton({ add(actor.resources) }) { Text("加入供需摘要") }
                if (actor.notes.isNotBlank()) TextButton({ add("私人观察，未经核实 · "+actor.notes) }) {
                    Text("加入私人备注，请核对脱敏",color = Rust)
                }
                clips.forEach { clip ->
                    val date = java.time.LocalDate.ofEpochDay(clip.day)
                    val long = clip.note.length > 280
                    TextButton({ add("$date · ${clip.note.excerpt(280)}") }) {
                        Text((if (long) "加入开头 280 字 · " else "加入原文 · ") + clip.note.safePrefix(38))
                    }
                    if (long) TextButton({ add("$date ·\n${clip.note.excerpt(280,tail = true)}") }) {
                        Text("加入末尾 280 字 · " + clip.note.safeSuffix(38))
                    }
                }
                Hint("互动原文可能含身份信息。请在下方删改。")
            }
        }
        Field(if (opponent || next) "对方知道的情况" else "本次分析材料",text,lines = 5,maxLines = 10) { session.draft = it }
        if (text.isNotEmpty() && !query.hasEvidence) Text("请在同一行填写至少两个字的原文，不能只填栏目或角色名。",color = Rust)
        ContextPreview(query.context)
        if (config.enabled && config.valid()) {
            RequestModel(config,selected,false) { selected = it }
            Text("${config.destination()}\n将发送核对后的内容和分析指令，服务可能收费或留存内容。",fontSize = 13.sp,color = Rust)
            if (error.isNotBlank()) Text(error,color = Rust)
            Primary("确认发送并分析",query.valid) {
                busy = true
                error = ""
                job = scope.launch {
                    try {
                        val reply = ask(config.copy(model = selected),query)
                        ensureActive()
                        session.reply = reply
                        busy = false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = (e as? AssistantError)?.message ?: "未能完成分析，请核对资料与模型。"
                        busy = false
                    }
                }
            }
        }
    }
}
