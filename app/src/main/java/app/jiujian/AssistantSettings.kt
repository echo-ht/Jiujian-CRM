package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
fun AssistantSettings(model: Journal,base: AssistantConfig,back: () -> Unit,
                      testConnection: suspend (AssistantConfig) -> Unit = { assistantClient.test(it) },
                      loadModels: suspend (AssistantConfig) -> List<String> = { assistantClient.models(it) }) {
    var draft by remember(base) { mutableStateOf(base) }
    var forget by remember { mutableStateOf(false) }
    var advanced by remember(base) { mutableStateOf(base.selectedProtocol() == AssistantProtocol.EXACT) }
    var cleared by remember(base) { mutableStateOf(false) }
    val busy = model.syncing || model.writing
    val enabled = draft.enabled
    val routes = draft.routes()
    val api = draft.selectedProtocol()
    fun address(value: String) {
        val updated = draft.withEndpoint(value)
        if (draft.token.isNotEmpty() && updated.token.isEmpty()) cleared = true
        draft = updated
    }
    Header("AI 助手",back)
    Form {
        AssistantBanner(draft) { draft = draft.copy(enabled = it) }
        if (enabled) {
            AssistantCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("服务连接",Modifier.weight(1f),fontWeight = Bold,fontSize = 17.sp)
                    TextButton({
                        address(OPENAI_BASE)
                        if (draft.selectedProtocol() == AssistantProtocol.EXACT) draft = draft.withProtocol(AssistantProtocol.CHAT)
                    },enabled = draft.endpoint != OPENAI_BASE || api == AssistantProtocol.EXACT) { Text("填入 OpenAI 地址") }
                }
                if (api != AssistantProtocol.EXACT) ProtocolChoice(api) { draft = draft.withProtocol(it) }
                OutlinedTextField(draft.endpoint,::address,Modifier.fillMaxWidth(),singleLine = true,
                    label = { Text(if (api == AssistantProtocol.EXACT) "完整请求地址" else "基础地址") },
                    placeholder = { Text(OPENAI_BASE,fontSize = 14.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    isError = draft.endpoint.isNotEmpty() && routes == null,shape = RoundedCornerShape(16.dp))
                when {
                    draft.endpoint.isBlank() -> Text("通常填到 /v1 即可，也支持完整接口地址。",color = Muted,fontSize = 13.sp)
                    routes == null -> Text("请填写 HTTPS 地址，不含账号、查询参数或片段。",color = Rust,fontSize = 13.sp)
                    else -> RouteDetails(routes)
                }
                Field("API 密钥",draft.token,KeyboardType.Password,secret = true) {
                    draft = draft.withToken(it)
                    cleared = false
                }
                when {
                    cleared -> Text("服务地址已更改，请重新填写密钥。",color = Rust,fontSize = 13.sp)
                    !draft.headersValid() -> Text("请检查密钥、组织与项目 ID，不能含空格或换行。",color = Rust,fontSize = 13.sp)
                    draft.token.isBlank() -> Text("填写密钥本身，无需 Bearer 前缀。免密服务可留空。",color = Muted,fontSize = 13.sp)
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().clickable { advanced = !advanced }.heightIn(min = 40.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Tune,null,Modifier.size(18.dp),tint = Muted)
                    Text("高级设置",Modifier.weight(1f).padding(start = 8.dp),fontSize = 14.sp)
                    Icon(if (advanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,null,tint = Muted)
                }
                if (advanced) {
                    Option("流式接收","通过 SSE 接收，等整段回复完成后显示。",draft.stream) { draft = draft.copy(stream = it) }
                    Option("自定义完整地址","直接向该地址发送 Chat Completions 请求，不拼接路径。",api == AssistantProtocol.EXACT) {
                        draft = draft.withProtocol(if (it) AssistantProtocol.EXACT else AssistantProtocol.CHAT)
                    }
                    Field("组织 ID（选填）",draft.organization) {
                        draft = draft.copy(organization = it.trim(),availableModels = emptyList())
                    }
                    Field("项目 ID（选填）",draft.project) {
                        draft = draft.copy(project = it.trim(),availableModels = emptyList())
                    }
                }
            }
            AssistantCard {
                key(draft.endpoint,draft.token,draft.project,draft.organization,api) {
                    ModelField(draft,loadModels) { draft = it }
                }
                HorizontalDivider()
                key(draft) { CheckService(draft,testConnection) }
            }
        } else AssistantCard {
            Feature(Icons.Outlined.Forum,"对话演练","模拟聚会、求助或谈判，复盘关键表达。")
            HorizontalDivider()
            Feature(Icons.Outlined.Hub,"关系分析","从选定的互动中梳理关系和下一步。")
            HorizontalDivider()
            Feature(Icons.Outlined.EditNote,"互动整理","提取摘要、地点和待跟进的事。")
            Feature(Icons.Outlined.Forum,"聊天截图录入","从已核对的文字提取近况、供需和承诺。")
            Feature(Icons.Outlined.Hub,"动态人物档案","对照选中的单人记录，给出带原文依据的推测。")
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Lock,null,Modifier.size(16.dp),tint = Muted)
            Text("配置只在本机加密保存。人脉资料经你确认后才发送，服务商可能收费或留存内容。",fontSize = 13.sp,color = Muted)
        }
        Primary("保存设置",!busy && (!enabled || draft.valid())) { model.saveAssistant(draft,back) }
        if (base != AssistantConfig()) TextButton({ forget = true },Modifier.fillMaxWidth(),enabled = !busy) {
            Text("清除 AI 配置",color = Rust)
        }
    }
    if (forget) Confirm("清除 AI 配置？","将关闭助手并移除本机的接口、模型和密钥。",{ forget = false }) {
        model.saveAssistant(AssistantConfig(),back)
    }
}

@Composable
private fun AssistantBanner(config: AssistantConfig,change: (Boolean) -> Unit) {
    val ink = MaterialTheme.colorScheme.onPrimary
    val subtitle = when {
        !config.enabled -> if (config.endpoint.isBlank()) "接入 OpenAI 或兼容服务" else "已停用 · 保留本机配置"
        !config.valid() -> "设置服务和默认模型"
        else -> config.model
    }
    Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Pine,Pine.copy(alpha = .87f))),CardShape)
        .padding(16.dp),horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.AutoAwesome,null,Modifier.background(ink.copy(alpha = .15f),CircleShape).padding(10.dp),tint = ink)
        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("启用 AI 助手",fontWeight = Bold,color = ink,fontSize = 17.sp)
            Text(subtitle,color = ink.copy(alpha = .9f),fontSize = 13.sp,maxLines = 2,overflow = TextOverflow.Ellipsis)
        }
        Switch(config.enabled,change,colors = SwitchDefaults.colors(checkedTrackColor = ink,checkedThumbColor = Pine))
    }
}

@Composable
private fun AssistantCard(body: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(White,CardShape).padding(horizontal = 16.dp,vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),content = body)
}

@Composable
private fun Feature(icon: ImageVector,title: String,hint: String) {
    Row(Modifier.padding(vertical = 6.dp),verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon,null,Modifier.background(Mint,RoundedCornerShape(12.dp)).padding(9.dp),tint = Pine)
        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title,fontWeight = Bold)
            Text(hint,fontSize = 13.sp,color = Muted)
        }
    }
}

@Composable
private fun ProtocolChoice(api: AssistantProtocol,choose: (AssistantProtocol) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Mint,RoundedCornerShape(15.dp)).padding(4.dp)) {
        for (choice in listOf(AssistantProtocol.CHAT,AssistantProtocol.RESPONSES)) {
            val current = choice == api
            Box(Modifier.weight(if (choice == AssistantProtocol.CHAT) 1.35f else 1f).clip(RoundedCornerShape(12.dp))
                .then(if (current) Modifier.background(White) else Modifier)
                .selectable(current,role = Role.RadioButton) { choose(choice) }
                .heightIn(min = 42.dp).padding(4.dp),contentAlignment = Alignment.Center) {
                Text(choice.label,color = if (current) Pine else Muted,fontSize = 14.sp,fontWeight = if (current) Bold else null)
            }
        }
    }
}

@Composable
private fun RouteDetails(routes: AssistantRoutes) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Mint.copy(alpha = .55f))
        .clickable { open = !open }.padding(horizontal = 10.dp)) {
        Row(Modifier.heightIn(min = 48.dp),verticalAlignment = Alignment.CenterVertically) {
            Text("POST",fontWeight = Bold,fontSize = 11.sp,color = Pine)
            Text(if (open) routes.request.toString() else routes.request.encodedPath,Modifier.weight(1f).padding(horizontal = 6.dp),
                fontSize = 12.sp,color = Muted,maxLines = if (open) Int.MAX_VALUE else 1,overflow = TextOverflow.Ellipsis)
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                if (open) "收起请求地址" else "查看请求地址",Modifier.size(20.dp),tint = Muted)
        }
        if (open && routes.models != null) Text("GET  ${routes.models}",Modifier.padding(bottom = 10.dp),fontSize = 12.sp,color = Muted)
    }
}

@Composable
private fun Option(title: String,hint: String,value: Boolean,change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title,fontWeight = Bold,fontSize = 14.sp)
            Text(hint,color = Muted,fontSize = 13.sp)
        }
        Switch(value,change)
    }
}

@Composable
private fun CheckService(config: AssistantConfig,test: suspend (AssistantConfig) -> Unit) {
    var testing by remember { mutableStateOf(false) }
    var success by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            if (success) Text("模型连接正常",color = Pine,fontWeight = Bold)
            Text("仅发测试语，可能收费。",fontSize = 13.sp,color = Muted)
        }
        OutlinedButton({ testing = true; error = ""; success = false },enabled = config.valid() && !testing) {
            Text(if (success) "重新测试" else "测试连接")
        }
    }
    if (error.isNotBlank()) Text(error,color = Rust,fontSize = 14.sp)
    if (testing) {
        LaunchedEffect(Unit) {
            try {
                test(config)
                ensureActive()
                success = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = (e as? AssistantError)?.message ?: "连接失败，请核对服务设置"
            } finally { testing = false }
        }
        AlertDialog(onDismissRequest = { testing = false },title = { Text("正在测试连接") },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
            confirmButton = { TextButton({ testing = false }) { Text("取消") } })
    }
}
