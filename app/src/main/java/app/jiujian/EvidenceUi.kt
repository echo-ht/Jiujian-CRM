package app.jiujian

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.*

@Composable
internal fun EvidenceScreen(index: StrategyIndex,goal: StrategyGoal,peopleSearch: Boolean,
                            config: AssistantConfig,back: () -> Unit,
                            embed: suspend (AssistantConfig,String,String,List<String>) -> List<Double> = assistantClient::embed,
                            choose: (Evidence) -> Unit) {
    var query by remember { mutableStateOf(goal.title) }
    var term by remember { mutableStateOf(goal.title) }
    var hits by remember { mutableStateOf<List<EvidenceHit>?>(null) }
    var docs by remember { mutableStateOf(emptyList<Evidence>()) }
    var picking by remember { mutableStateOf(false) }
    var batch by remember { mutableStateOf<List<EvidenceHit>?>(null) }
    var rankedTerm by remember { mutableStateOf("") }
    var reranked by remember { mutableStateOf<List<EvidenceHit>?>(null) }
    LaunchedEffect(index,goal,term) {
        hits = null
        reranked = null
        val corpus = withContext(Dispatchers.Default) { index.evidence(goal,peopleSearch) }
        docs = corpus
        hits = withContext(Dispatchers.Default) { rankEvidence(term,corpus,peopleSearch) }
    }
    val local = hits
    val request = batch
    if (request != null) {
        BackHandler { batch = null }
        EmbeddingReview(config,term,request,{ batch = null },embed) {
            rankedTerm = it.first
            reranked = it.second
            batch = null
            picking = false
        }
        return
    }
    if (picking) {
        BackHandler { picking = false }
        EvidencePicker(index,docs,{ picking = false }) { batch = it }
        return
    }
    val enabled = config.enabled && config.valid() && config.embeddingUrl() != null
    val list = reranked ?: local
    Header(if (peopleSearch) "深搜人脉" else "检索记忆",back)
    Form {
        Panel("本机检索",true) {
            Hint(if (peopleSearch) "从供需、档案和历次单人记录中找线索。排除当前协助人、拒绝及停止联系的人。"
                else "仅检索本目标真实反馈和当前协助人的资料。加入草稿后仍可删改。")
            Field("想找什么",query,lines = 2) { query = it.take(240) }
            Primary("搜索本机",query.isNotBlank()) { reranked = null; term = query.trim() }
        }
        if (enabled && docs.isNotEmpty() && local != null) {
            TextButton({ picking = true }) { Text("自选资料做向量检索") }
        }
        when {
            list == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            list.isEmpty() -> Hint("没有匹配「$term」的资料。试试行业、需求或互动中的原词。")
            else -> {
                Text((if (reranked != null) "向量检索" else "本机匹配")+" · ${list.size} 条 · ${if (reranked != null) rankedTerm else term}")
                Hint("相关性不代表同意、承诺或事实仍有效。请核对日期和上下文。")
                if (reranked != null) TextButton({ reranked = null }) { Text("恢复本机排序") }
                else if (enabled)
                    OutlinedButton({ batch = list }) { Text("预览外部向量重排") }
                list.forEach { hit ->
                    val e = hit.evidence
                    Panel(listOfNotNull(index.people[e.owner]?.name,e.label).joinToString(" · ")) {
                        Hint(hit.reason)
                        Text(e.text)
                        TextButton({ choose(e) }) { Text(if (peopleSearch) "预览选择此人" else "加入分析草稿") }
                    }
                }
            }
        }
    }
}

@Composable
private fun EvidencePicker(index: StrategyIndex,docs: List<Evidence>,back: () -> Unit,
                           preview: (List<EvidenceHit>) -> Unit) {
    var selected by remember { mutableStateOf(emptySet<Evidence>()) }
    var filter by remember { mutableStateOf("") }
    val rows = remember(filter,docs) {
        if (filter.isBlank()) docs else docs.filter { e ->
            index.people[e.owner]?.name.orEmpty().contains(filter,true) || e.text.contains(filter,true)
        }
    }
    Header("选择检索范围",back)
    Column(Modifier.fillMaxSize().padding(horizontal = gutter),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint("可选与关键词不同的原文，最多 12 条。姓名仅用于本机筛选，发送前可逐条编辑。")
        Field("按姓名或原文筛选",filter) { filter = it.take(80) }
        LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows) { e ->
                val checked = e in selected
                Row(Modifier.fillMaxWidth().background(if (checked) Mint else White,CardShape)
                    .toggleable(checked,enabled = checked || selected.size < 12) {
                        selected = if (it) selected+e else selected-e
                    }.padding(12.dp)) {
                    Checkbox(checked,null)
                    Column(Modifier.padding(start = 10.dp)) {
                        Hint(listOfNotNull(index.people[e.owner]?.name,e.label).joinToString(" · "))
                        Text(e.text.take(120))
                    }
                }
            }
        }
        Primary("预览所选片段 · ${selected.size}",selected.isNotEmpty()) {
            preview(selected.map { EvidenceHit(it,0.0,"手动选择的来源") })
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun EmbeddingReview(config: AssistantConfig,term: String,hits: List<EvidenceHit>,
                            back: () -> Unit,embed: suspend (AssistantConfig,String,String,List<String>) -> List<Double>,
                            done: (Pair<String,List<EvidenceHit>>) -> Unit) {
    var model by remember { mutableStateOf("text-embedding-3-small") }
    var query by remember { mutableStateOf(term) }
    var clips by remember { mutableStateOf(hits.map { it.evidence.text.take(360) }) }
    var problem by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Header("核对向量请求",back)
    Form {
        Panel("仅限本次",true) {
            Text(config.embeddingUrl().toString())
            Hint("使用 AI 助手的密钥。仅发送下面的问题和非空片段，可能收费或留存内容。请删除身份信息，清空某段即可排除。向量仅用于本次排序。")
        }
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(back) { Text("取消重排") }
            return@Form
        }
        Field("嵌入模型",model) { model = it.take(160) }
        Field("查询",query) { query = it.take(240) }
        clips.forEachIndexed { i,text ->
            Field("片段 ${i+1} · 最多 360 字",text,lines = 2) { value ->
                clips = clips.toMutableList().apply { set(i,value.take(360)) }
            }
        }
        val selection = clips.indices.filter { clips[it].isNotBlank() }
        Hint("排序后在本机显示原记录。加入分析草稿前请再次核对。")
        if (problem.isNotEmpty()) Text(problem,color = Rust)
        Primary("确认发送并重排",model.isNotBlank() && query.isNotBlank() && selection.isNotEmpty()) {
            busy = true
            problem = ""
            scope.launch {
                try {
                    val scores = embed(config,model.trim(),query,selection.map { clips[it] })
                    ensureActive()
                    done(query to selection.mapIndexed { i,pos -> hits[pos].copy(score = scores[i]) }.sortedByDescending { it.score })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    problem = (e as? AssistantError)?.message ?: "重排失败，仍可使用本机检索。"
                    busy = false
                }
            }
        }
    }
}
