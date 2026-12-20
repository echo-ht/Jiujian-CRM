package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

internal val assistantClient by lazy { AssistantClient() }

@Composable
internal fun ModelField(config: AssistantConfig,load: suspend (AssistantConfig) -> List<String>,
                       change: (AssistantConfig) -> Unit) {
    var loading by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val cached = config.availableModels
    val url = config.modelsUrl()
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Text("默认模型",Modifier.weight(1f),fontWeight = Bold,fontSize = 17.sp)
        if (cached.isNotEmpty()) TextButton({ choosing = true }) { Text("切换模型（${cached.size}）") }
    }
    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            Field("模型名称",config.model) { change(config.copy(model = it.trim())) }
        }
        FilledTonalButton({ loading = true; error = "" },enabled = url != null && !loading) {
            Text(if (cached.isEmpty()) "拉取模型" else "刷新列表")
        }
    }
    when {
        config.model.length > 160 || config.model.any(Char::isISOControl) -> Text("请输入不超过 160 字的模型名称",color = Rust)
        config.selectedProtocol() == AssistantProtocol.EXACT -> Text("自定义完整地址请手填模型名称。",color = Muted,fontSize = 13.sp)
        cached.isEmpty() -> Text("可手填或从服务拉取，保存后可离线切换。",color = Muted,fontSize = 13.sp)
        config.model.isNotBlank() && config.model !in cached -> Text("列表中未找到此模型，建议先测试连接。",color = Muted,fontSize = 13.sp)
    }
    if (error.isNotBlank()) Text(error,color = Rust,fontSize = 14.sp)
    if (loading) {
        LaunchedEffect(Unit) {
            try {
                val models = load(config)
                ensureActive()
                change(config.copy(availableModels = models))
                choosing = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = (e as? AssistantError)?.message ?: "拉取失败，请检查接口或手动输入模型名称"
            } finally { loading = false }
        }
        AlertDialog(onDismissRequest = { loading = false },title = { Text("正在拉取模型") },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
            confirmButton = { TextButton({ loading = false }) { Text("取消") } })
    }
    if (choosing) ModelPicker(cached,config.model,{ choosing = false }) {
        change(config.copy(model = it))
        error = ""
        choosing = false
    }
}

@Composable
private fun ModelPicker(models: List<String>,selected: String,dismiss: () -> Unit,choose: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(models,query) { models.filter { it.contains(query.trim(),ignoreCase = true) } }
    AlertDialog(onDismissRequest = dismiss,title = { Text("选择模型") },text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("搜索模型",query) { query = it }
            Text("匹配 ${filtered.size} / ${models.size}  ·  请选择支持文字对话的模型",color = Muted,fontSize = 13.sp)
            if (filtered.isEmpty()) Text("没有匹配的模型")
            key(query) {
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(filtered,key = { it }) { name ->
                        Row(Modifier.fillMaxWidth().clickable { choose(name) }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(name == selected,null)
                            Text(name,Modifier.padding(start = 10.dp,top = 8.dp,bottom = 8.dp))
                        }
                    }
                }
            }
        }
    },confirmButton = { TextButton(dismiss) { Text("取消") } })
}

@Composable
internal fun RequestModel(config: AssistantConfig,selected: String,pending: Boolean,choose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(Mint,CardShape).padding(horizontal = 14.dp,vertical = 10.dp)) {
        Text(config.selectedProtocol().label,color = Pine,fontSize = 12.sp)
        Text("本次模型  $selected",fontWeight = Bold)
        if (config.availableModels.isNotEmpty() && !pending)
            TextButton({ open = true }) { Text("仅本次切换模型") }
    }
    if (open) ModelPicker((listOf(config.model) + config.availableModels).distinct(),selected,{ open = false }) {
        choose(it)
        open = false
    }
}

@Composable
internal fun ExcerptNotice(before: Int,after: Int) {
    Text("本机已将 $before 字摘录为 $after 字，省略处标有 $EXCERPT。仅发送下方材料，请核对说话人、承诺和后续变化。",color = Rust,fontSize = 14.sp)
}

@Composable
internal fun ContextPreview(context: ContextWindow) {
    if (context.compressed) {
        ExcerptNotice(context.originalLength,context.text.length)
        SelectionContainer {
            Text(context.text,Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()))
        }
    }
    val tooLong = context.text.length > context.limit
    Text("${context.text.length} / ${context.limit} 字" + if (tooLong) " · 无法完整保留关键内容，请分段或删减后发送。" else "",
        color = if (tooLong) Rust else Muted,fontSize = 13.sp)
}

@Composable
fun AssistantAction(config: AssistantConfig,mode: AssistantMode,initial: String,promise: Encounter? = null,accept: (AssistantResult) -> Unit) {
    if (!config.enabled) return
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text("AI · " + mode.title) }
    if (!open) return
    var selected by remember(config) { mutableStateOf(config.model) }
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf(initial) }
    var reply by remember { mutableStateOf<AssistantResult?>(null) }
    var pending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val context = remember(input) { input.contextWindow() }
    val result = reply
    val extract = mode == AssistantMode.EXTRACT
    AlertDialog(onDismissRequest = { open = false },title = { Text(mode.title) },text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (result == null) {
                Text("发送至 ${config.destination()}",color = Pine,fontSize = 13.sp)
                RequestModel(config,selected,pending) { selected = it; error = "" }
                Text("核对后的内容会随任务指令发送，可能包含他人的隐私。请先删去敏感内容。",color = Rust,fontSize = 14.sp)
                if (pending) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    if (promise != null) {
                        Text("先核对承诺是否已兑现。未手动加入时不发送承诺内容。",color = Pine)
                        val detail = promise.promiseText()
                        Text(detail,maxLines = 4)
                        TextButton({ input = listOf(input,detail).filter(String::isNotBlank).joinToString("\n") },
                            enabled = detail !in input) { Text("加入这条承诺") }
                    }
                    Field("本次发送内容",input,lines = 4,maxLines = 10) { input = it }
                    ContextPreview(context)
                }
                if (error.isNotEmpty()) Text(error,color = Rust)
            } else {
                Text("请核对后再使用。模型可能出错。",color = Rust,fontSize = 13.sp)
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (result.text.isNotEmpty()) Text(result.text)
                        if (result.place.isNotEmpty()) Text("地点  " + result.place)
                        if (result.next.isNotEmpty()) Text("待跟进  " + result.next)
                    }
                }
                Text(if (extract) "整理结果会追加到草稿，保留原文。跟进事项仅作为文字。" else "可长按复制，也可存入随记草稿，不会自动发消息。",
                    fontSize = 13.sp,color = Muted)
            }
        }
    },confirmButton = {
        if (result != null) TextButton({ open = false; accept(result) }) { Text(if (extract) "追加到草稿" else "写入随记") }
        else TextButton({
            pending = true
            error = ""
            scope.launch {
                try { reply = assistantClient.ask(config.copy(model = selected),mode,context.text) }
                catch (e: CancellationException) { throw e }
                catch (e: AssistantError) { error = e.message.orEmpty() }
                catch (_: Exception) { error = "请求失败，请核对设置" }
                finally { pending = false }
            }
        },enabled = !pending && context.valid) { Text("确认发送") }
    },dismissButton = { TextButton({ open = false }) { Text(if (pending) "停止等待" else "取消") } })
}
