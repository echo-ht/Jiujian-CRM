package app.jiujian

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.LocalDate
import kotlinx.coroutines.*

@Composable
internal fun Panel(title: String,highlight: Boolean = false,body: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(if (highlight) Mint else White,CardShape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(title,fontWeight = Bold,color = Pine,fontSize = 17.sp)
        body()
    }
}

@Composable
internal fun Coach(person: Person,book: Book,today: LocalDate,config: AssistantConfig,back: () -> Unit,
                   settings: () -> Unit,draft: (Category,String,Long?) -> Unit,
                   ask: suspend (AssistantConfig,String) -> Advice = { service,text ->
                       requireNotNull(assistantClient.ask(service,AssistantMode.COACH,text).advice)
                   }) {
    val facts = remember(book,person,today) { contactBrief(person,book.events.values.filter {
        !it.deleted && !it.trashed && person.id in it.participants
    }.sortedWith(compareByDescending<Encounter> { it.day }.thenByDescending { it.changed }),today) }
    // Transient state only, never persisted in the saved instance bundle.
    var intention by remember { mutableStateOf(Intention()) }
    var clips by remember { mutableStateOf(emptySet<String>()) }
    var tails by remember { mutableStateOf(emptySet<String>()) }
    var preview by remember { mutableStateOf<String?>(null) }
    var advice by remember { mutableStateOf<Advice?>(null) }
    var problem by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf(false) }
    var selected by remember(config) { mutableStateOf(config.model) }
    val scope = rememberCoroutineScope()
    val result = advice
    val input = preview
    val stop = intention.response == STOP || facts.contactPaused
    val exit = {
        if (result != null) advice = null
        else if (input != null && !pending) { preview = null; problem = "" }
        else back()
    }
    BackHandler { exit() }
    Header(when {
        result != null -> "沟通建议"
        input != null -> "发送前核对"
        else -> "关系分析"
    },exit)
    key(result != null,input != null) {
        Form {
            if (result != null) {
                AdvicePanels(person.name,intention.goal,result,today,draft)
                OutlinedButton({ advice = null },Modifier.fillMaxWidth()) { Text("返回调整资料") }
            } else if (input != null) {
                RequestModel(config,selected,pending) { selected = it; problem = "" }
                Text(config.destination(),color = Muted,fontSize = 13.sp)
                Text("仅下方文字和固定分析指令会发给该服务。服务可能收费并留存内容。请删除姓名、联系方式、单位和敏感细节。",color = Rust)
                if (pending) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("正在分析，退出页面会取消等待。已发出的请求无法撤回。")
                    TextButton(back) { Text("取消并退出") }
                } else {
                    Field("核对本次资料",input,lines = 6,maxLines = 10) { preview = it }
                    val context = remember(input) { input.contextWindow() }
                    ContextPreview(context)
                    if (problem.isNotBlank()) Text(problem,color = Rust)
                    val quotable = context.text.lineSequence().any { it.evidenceBody().canQuote() }
                    if (!quotable) Hint("请至少保留两个字的原文作为依据。")
                    Primary("确认发送并分析",context.valid && quotable) {
                        pending = true
                        problem = ""
                        scope.launch {
                            try {
                                val answer = ask(config.copy(model = selected),context.text)
                                ensureActive()
                                advice = answer
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                problem = (e as? AssistantError)?.message ?: "暂时无法分析，请核对接口与资料后重试"
                            } finally { pending = false }
                        }
                    }
                    TextButton({ preview = null; problem = "" }) { Text("返回选择资料") }
                }
            } else {
                Panel("${person.name}  ·  ${facts.trend}",true) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                        for ((title,value) in listOf("近 90 天" to facts.recent,"此前 90 天" to facts.previous,"单独互动" to facts.solo)) {
                            Column {
                                Text("$value 次",fontSize = 21.sp,fontWeight = Bold,color = Pine)
                                Text(title,color = Muted,fontSize = 13.sp)
                            }
                        }
                    }
                    Text("近 90 天我帮忙 ${facts.helped} 次，受帮助 ${facts.receivedHelp} 次。频次和往来不能证明亲疏或态度。",fontSize = 14.sp)
                }
                Panel("联系前先看") {
                    val latest = facts.last
                    if (latest == null) Text("尚无互动记录",color = Muted)
                    else Text("${LocalDate.ofEpochDay(latest.day)}  ·  ${latest.kind}  ${latest.note}",maxLines = 4,overflow = TextOverflow.Ellipsis)
                    facts.lastFeedback?.let { Text("上次反馈  $it",color = Pine) }
                    facts.pending.take(3).forEach { Text("${dateLabel(it.day,today)}  ·  ${it.kind}  ${it.note}",color = Rust,maxLines = 3,overflow = TextOverflow.Ellipsis) }
                    if (person.topics.isNotBlank()) Text("下次聊  ${person.topics}")
                    if (person.likes.isNotBlank()) Text("喜好  ${person.likes}")
                    if (person.avoid.isNotEmpty()) Text("避开  ${person.avoid.joinToString("、")}")
                    if (person.needs.isNotEmpty()) Text("对方需要  ${person.needs.joinToString("、")}")
                    if (person.offers.isNotEmpty()) Text("对方可提供  ${person.offers.joinToString("、")}")
                    facts.due?.let { Text("已有计划  ${LocalDate.ofEpochDay(it)}",color = Pine) }
                }
                Section("这次想做什么")
                Chips(goals,intention.goal) { intention = intention.copy(goal = it) }
                Text("最近一次由谁发起",fontWeight = Bold)
                Chips(initiatives,intention.initiative) { intention = intention.copy(initiative = it) }
                Text("对方的实际回应",fontWeight = Bold)
                Chips(responses,intention.response) { intention = intention.copy(response = it) }
                if (intention.initiative != initiatives.first() || intention.response != responses.first())
                    TextButton({ draft(Category.NOTE,intention.feedback(),null) }) { Text("单独记下这次反馈") }
                if (stop) {
                    Panel("先暂停联系",true) {
                        if (facts.contactPaused) {
                            Text("普通反馈不会解除暂停。只有对方明确同意后，才可单独记录恢复联系。")
                            TextButton({ draft(Category.NOTE,Intention(response = RESUME_CONTACT).feedback(),null) }) {
                                Text("记录已明确同意恢复联系")
                            }
                        } else Text("请单独记下这次反馈，以便之后继续暂停联系。")
                        Text("已有待办和提醒请自行核对。")
                    }
                } else {
                    Field("具体目标、观察到的言行或分歧",intention.situation,lines = 2) { intention = intention.copy(situation = it) }
                    Field("我能给对方带来什么",intention.offer) { intention = intention.copy(offer = it) }
                    Field("我的备选、时间压力和底线",intention.alternative) { intention = intention.copy(alternative = it) }
                    Text("本机建议",fontWeight = Bold)
                    Text(when {
                        intention.response == "礼貌婉拒" -> "感谢对方明确回复，先不重复请求，另找备选方案。"
                        intention.response == "尚未回复" -> "暂缓追问。若有明确期限，按原约定确认一次，同时准备替代方案。"
                        facts.promises.isNotEmpty() -> "先核对已有承诺是否兑现，再提出新请求。"
                        facts.recent == 0 -> "先问近况，给对方留出选择时间，避免一开口就提要求。"
                        else -> "先确认对方是否方便，说明具体诉求、预计耗时和你能提供的帮助。"
                    },color = Pine)
                    if (config.enabled) {
                        if (facts.promises.isNotEmpty()) {
                            Section("核对我的承诺")
                            Hint("按日期列出前三项，仅勾选后才加入正文。")
                            facts.promises.take(3).forEach { e ->
                                CheckChoice(e.promiseText(),e.id in clips) {
                                    clips = if (it) clips + e.id else clips - e.id
                                }
                            }
                        }
                        Section("选用单独互动或随记")
                        Text("默认只带统计、目标和上面填写的内容。最近 6 条可选，每条最多 500 字。长记录可选开头或末尾，请核对后续更正和隐私。",color = Muted,fontSize = 14.sp)
                        facts.clips.forEach { e ->
                            Row(Modifier.fillMaxWidth().background(White,CardShape).clickable {
                                clips = if (e.id in clips) clips - e.id else clips + e.id
                            }.padding(12.dp),verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(e.id in clips,null)
                                Text("${LocalDate.ofEpochDay(e.day)}  ${e.note}",Modifier.padding(start = 10.dp),maxLines = 3,overflow = TextOverflow.Ellipsis)
                            }
                            if (e.note.length > 500 && e.id in clips) {
                                val tail = e.id in tails
                                TextButton({ tails = if (tail) tails - e.id else tails + e.id }) {
                                    Text(if (tail) "已选末尾 500 字 · 改用开头" else "已选开头 500 字 · 改用末尾")
                                }
                            }
                        }
                        Primary("预览 AI 分析资料") { preview = intention.preview(facts,today,clips,tails) }
                    } else {
                        Text("以上内容仅在本机展示。配置 AI 后可分析亲疏、态度、双方条件和下一次联系方案。",color = Muted)
                        OutlinedButton(settings,Modifier.fillMaxWidth()) { Text("配置 AI 助手") }
                    }
                    Text("退出后不保留本页输入。分析不会自动联系他人或写入档案。",color = Muted,fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun AdvicePanels(name: String,goal: String,a: Advice,today: LocalDate,draft: (Category,String,Long?) -> Unit) {
    var script by remember { mutableStateOf(a.casual) }
    Panel("$name  ·  $goal",true) {
        Text("AI 推测，不能代替对方表态。请先核对依据。",color = Rust)
        Text("依据原文  「${a.quote}」")
    }
    val day = today.plusDays(a.days.coerceAtLeast(0).toLong())
    Panel(if (a.days < 0) "暂缓联系" else "建议时间  $day",true) {
        Text(a.action)
        Text("${if (a.days < 0) "再判断的时机" else "没有回应时"}  ${a.fallback}",color = Muted)
    }
    if (a.days >= 0) {
        var style by remember { mutableStateOf("自然") }
        Chips(listOf("自然","直接"),style) {
            if (it != style) { style = it; script = if (it == "自然") a.casual else a.direct }
        }
        Field("开场白，可修改或长按复制",script,lines = 3) { script = it }
        Primary("拟一条跟进待办",script.isNotBlank()) {
            draft(Category.TASK,"$goal · ${a.action}\n$script",day.toEpochDay())
        }
    }
    Panel("亲疏与态度") {
        Text(a.closeness)
        Text(a.attitude)
        Text("还需确认  ${a.question}",color = Pine)
    }
    Panel("我在这件事上的处境") {
        Text("有利条件  ${a.strength}")
        Text("限制与风险  ${a.constraint}")
        Text("双方收益与边界  ${a.exchange}",color = Pine)
    }
    Text("草稿需在编辑页确认保存。保存后的记录会按你的设置参与同步和备份。",color = Muted,fontSize = 13.sp)
    OutlinedButton({ draft(Category.NOTE,a.note(today,goal),null) },Modifier.fillMaxWidth()) { Text("将分析整理为随记") }
}
