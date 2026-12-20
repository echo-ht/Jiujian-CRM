package app.jiujian

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate
import kotlinx.coroutines.*

@Composable
private fun SourceLink(c: PublicChannel) {
    val context = LocalContext.current
    var show by remember(c) { mutableStateOf(false) }
    var failed by remember(c) { mutableStateOf(false) }
    TextButton({ show = true }) { Text("查看原文 · "+Uri.parse(c.url).host) }
    if (failed) Text("无法打开链接，请检查浏览器。",color = Rust)
    if (show) Confirm("在外部打开来源？",c.url+"\n请核对域名，警惕非官方页面。",{ show = false }) {
        show = false
        failed = !c.valid() || runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(c.url)).addCategory(Intent.CATEGORY_BROWSABLE))
        }.isFailure
    }
}

// Scoped to the open goal. Saving or cancelling a bookmark must not require another paid search.
internal class ResearchSession(initialModel: String) {
    var visible by mutableStateOf(false)
    var query by mutableStateOf("")
    var results by mutableStateOf(emptyList<ChannelHit>())
    var model by mutableStateOf(initialModel)
}

@Composable
internal fun ChannelScreen(g: StrategyGoal,day: Long,config: AssistantConfig,back: () -> Unit,
                           settings: () -> Unit,update: (List<PublicChannel>,String) -> Unit,
                           session: ResearchSession = remember(g.id,day,config) { ResearchSession(config.model) },
                           search: suspend (AssistantConfig,String,Long) -> List<ChannelHit> = { c,q,d -> assistantClient.research(c,q,d) }) {
    var query by session::query
    var results by session::results
    var problem by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val service = remember(config) { config.copy(protocol = AssistantProtocol.RESPONSES,stream = false) }
    var model by session::model
    Header("公开渠道调研",back)
    Form {
        Panel("找公开入口",true) {
            Hint("例如「杭州 2026 创业大赛 官方报名」。只填写公开关键词，避免输入姓名、电话或内部条件。")
            if (!pending) {
                Field("公开查询词",query,lines = 2) { query = it.take(240); results = emptyList(); problem = "" }
                if (!config.enabled || !config.valid() || config.selectedProtocol() == AssistantProtocol.EXACT) {
                    Hint("请配置支持 Responses 网页搜索的 AI 服务。也可以自行在浏览器查找官网或行业协会。")
                    OutlinedButton(settings) { Text("配置 AI 助手") }
                } else {
                    RequestModel(service,model,false) { model = it; results = emptyList() }
                    Hint(service.destination())
                    Hint("仅向上述服务提交查询词和搜索指令。服务可能将查询转给搜索引擎、留存内容或收费。本次使用 Responses，不改变日常设置。")
                    Primary("确认联网查询",query.isNotBlank()) {
                        pending = true
                        problem = ""
                        results = emptyList()
                        scope.launch {
                            try {
                                val reply = search(service.copy(model = model),query.trim(),day)
                                ensureActive()
                                results = reply
                                if (reply.isEmpty()) problem = "已完成查询，暂未找到可核实的入口。"
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                problem = (e as? AssistantError)?.message ?: "未能完成查询，请稍后重试"
                            } finally { pending = false }
                        }
                    }
                }
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Hint("正在查询 · $query")
                TextButton(back) { Text("取消查询") }
            }
            if (problem.isNotEmpty()) Text(problem,color = Rust)
        }
        if (results.isNotEmpty()) Hint("${LocalDate.ofEpochDay(day)} 查询 · AI 摘要待核实，请打开来源核对期限与申请条件。")
        results.forEach { hit ->
            val c = hit.link
            Panel(c.title) {
                if (hit.summary.isNotBlank()) Text(hit.summary)
                SourceLink(c)
                if (g.channels.none { it.url == c.url }) {
                    OutlinedButton({ update(g.channels+c,"收藏待核实渠道") }) { Text("收藏到此目标") }
                } else Hint("已收藏")
            }
        }
        if (g.channels.isNotEmpty()) Text("已收藏 · ${g.channels.size}")
        g.channels.forEach { c ->
            Panel(c.title) {
                Hint(c.label())
                SourceLink(c)
                val checked = c.verified != null
                OutlinedButton({
                    update(g.channels.map { if (it == c) c.copy(verified = if (checked) null else day) else it },
                        if (checked) "渠道转为待核实" else "本人已核实渠道")
                }) { Text(if (checked) "改为待核实" else "我已核实原文") }
                TextButton({ update(g.channels-c,"移除渠道") }) { Text("移除收藏",color = Rust) }
            }
        }
    }
}
