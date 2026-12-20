package app.jiujian

import android.content.ContentResolver
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.*

@Suppress("DEPRECATION")
internal fun sharedScreenshot(intent: Intent): Uri? = runCatching {
    if (intent.action != Intent.ACTION_SEND || intent.type?.startsWith("image/") != true) return@runCatching null
    val clip = intent.clipData
    val source = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        ?: clip?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
    source?.takeIf { it.scheme == "content" && !it.authority.isNullOrBlank() }
}.getOrNull()

internal fun readScreenshot(resolver: ContentResolver,uri: Uri): String {
    require(uri.scheme == "content")
    val bytes = requireNotNull(resolver.openInputStream(uri)).use { it.limited(24*1024*1024) }
    val photo = compactPhoto(bytes,false,2600)
    val bitmap = requireNotNull(BitmapFactory.decodeByteArray(photo,0,photo.size))
    return try { recognizeCard(bitmap).trim() } finally { bitmap.recycle() }
}

// ViewModel only. The image, OCR and unconfirmed edits stay out of the vault and Bundle.
internal class ChatSession(val shared: Uri?,today: LocalDate) {
    var day by mutableLongStateOf(today.toEpochDay())
    var read by mutableStateOf<Uri?>(null)
    var text by mutableStateOf("")
    var review by mutableStateOf<ChatReview?>(null)
    var contact by mutableStateOf<Person?>(null)
    var creating by mutableStateOf(false)
    var newName by mutableStateOf("")
    var checked by mutableStateOf(setOf<ChatPart>())
    var actionDay by mutableLongStateOf(today.toEpochDay())
    var ai by mutableStateOf(false)
    fun prepare(result: ChatReview,assisted: Boolean) {
        review = result
        ai = assisted
        checked = emptySet()
        contact = null
        creating = false
        newName = result.name
    }
}

@Composable
internal fun CheckChoice(label: String,on: Boolean,enabled: Boolean = true,change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).toggleable(on,enabled,Role.Checkbox,change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on,null)
        Spacer(Modifier.width(10.dp))
        Text(label)
    }
}

@Composable
internal fun ChatIntakeScreen(model: Journal,data: DeviceData,today: LocalDate,s: ChatSession,
                              back: () -> Unit,settings: () -> Unit,saved: (Person) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var request by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf("") }
    var discard by remember { mutableStateOf(false) }
    val review = s.review
    val busy = model.writing || model.syncing
    fun close() {
        when {
            model.writing -> return
            request != null -> { request?.cancel(); request = null }
            s.read != null -> s.read = null
            review != null -> discard = true
            s.text.isNotBlank() -> discard = true
            else -> back()
        }
    }
    BackHandler { close() }
    Header(if (review == null) "聊天截图录入" else "核对聊天记录",::close)
    if (discard && review != null) {
        Confirm("返回修改聊天文字？","会放弃本次整理、修改和勾选，保留原始聊天文字。",{ discard = false }) {
            s.review = null
            s.contact = null
            s.checked = emptySet()
            s.newName = ""
            s.creating = false
            s.actionDay = today.toEpochDay()
            error = ""
        }
    } else if (discard) Confirm("放弃这份草稿？","未保存的聊天文字会清除。",{ discard = false },back)
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri -> if (uri != null) s.read = uri }
    val uri = s.read
    LaunchedEffect(uri) {
        if (uri == null) return@LaunchedEffect
        error = ""
        try {
            val text = withContext(Dispatchers.IO) { readScreenshot(context.contentResolver,uri) }
            if (text.isBlank()) error = "未识别到文字，请换图或手动输入。"
            else if (text.length > CHAT_EDIT_LIMIT) error = "文字过长，请裁剪截图后重新选择。"
            else s.text = text
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "无法识别这张图，请重新选择 24 MiB 以内的截图或手动输入。" }
        if (s.read == uri) s.read = null
    }
    when {
        uri != null || request != null -> Form {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(if (uri != null) "正在本机识别…" else "正在整理已核对的文字…")
            OutlinedButton(::close) { Text("取消") }
        }
        review != null -> ChatChecklist(data.book,s,review,today,busy) { tx ->
            model.edit({ tx.apply(it) }) { saved(tx.contact) }
        }
        else -> Form {
            Panel("先在手机上识别",true) {
                Text("请选择单人聊天截图。原图不保存、不发给 AI。ML Kit 可能发送使用与性能指标。")
                Hint("识别可能混淆双方。请删去无关信息，标明「我」和对方，检查日期。重新识别会替换下方文字。")
                if (s.shared != null) Primary("识别分享的截图") { s.read = s.shared }
                OutlinedButton({ picker.launch(arrayOf("image/*")) },Modifier.fillMaxWidth()) { Text("从相册选择截图") }
            }
            PickDate("聊天日期",s.day,today,pastOnly = true) { if (it != null) s.day = it }
            Field("核对或粘贴聊天文字",s.text,lines = 5,maxLines = 10) { s.text = it }
            val tooLong = s.text.length > CHAT_EDIT_LIMIT
            if (tooLong) Text("已保留全部 ${s.text.length} 字。请分段或删减到 $CHAT_EDIT_LIMIT 字以内再整理。",color = Rust)
            if (error.isNotBlank()) Text(error,color = Rust)
            Primary("本机整理",!tooLong && s.text.isNotBlank()) {
                s.prepare(localChat(s.text,LocalDate.ofEpochDay(s.day)),false)
            }
            Hint("本机按关键词提取，较长对话仅摘取前几句。可以逐项修改后再保存。")
            val config = data.assistant
            if (tooLong) return@Form
            if (config.enabled && config.valid()) {
                var selected by remember(config) { mutableStateOf(config.model) }
                RequestModel(config,selected,false) { selected = it }
                val context = remember(s.text) { s.text.contextWindow(CHAT_LIMIT) }
                ContextPreview(context)
                Text("仅向 ${config.destination()} 发送核对后的文字、聊天日期和整理指令。服务可能留存或收费。",color = Rust)
                OutlinedButton({
                    error = ""
                    request = scope.launch {
                        try {
                            val result = assistantClient.chatReview(config.copy(model = selected),context.text,LocalDate.ofEpochDay(s.day))
                            ensureActive()
                            s.prepare(result,true)
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { error = (e as? AssistantError)?.message ?: "未能整理，请重试或使用本机整理。" }
                        finally { if (request === coroutineContext[Job]) request = null }
                    }
                },Modifier.fillMaxWidth(),enabled = context.valid) { Text("确认发送给 AI 整理") }
            } else TextButton(settings) { Text("配置 AI 助手") }
        }
    }
}

@Composable
private fun ChatChecklist(book: Book,s: ChatSession,r: ChatReview,today: LocalDate,busy: Boolean,save: (ChatImport) -> Unit) {
    var picker by remember { mutableStateOf(false) }
    var original by remember { mutableStateOf(false) }
    val chosen = s.contact
    val stale = chosen != null && book.people[chosen.id] != chosen
    val selected = r.chosen(s.checked)
    val candidates = remember(book,r.name,s.text) { book.people.values.filter {
        it.active && it.name.isNotBlank() && (it.name == r.name || s.text.contains(it.name,true))
    }.take(4) }
    if (picker) PersonPicker(book.people.values,{ picker = false }) {
        s.contact = it; s.creating = false; picker = false
    }
    Form {
        Panel(if (s.ai) "AI 草稿 · 请逐项确认" else "本机草稿 · 请逐项确认",true) {
            Hint("只写入勾选项。摘要与近况合为一条互动并更新联系周期，资源与话题追加到档案。已保存的内容会随人脉同步。")
            TextButton({ original = !original }) { Text(if (original) "收起聊天文字" else "核对原文") }
            if (original) Text(s.text)
        }
        Section("归入联系人")
        if (chosen != null) Text("已选 · ${chosen.name}  ${chosen.company}  ${chosen.phone.takeLast(4)}")
        if (stale) Text("档案有变化，请重新选择。",color = Rust)
        if (!s.creating && chosen == null) {
            for (p in candidates) OutlinedButton({ s.contact = p }) {
                Text("选择 ${p.name}  ${p.company}  ${p.phone.takeLast(4)}".trim())
            }
        }
        Row {
            TextButton({ picker = true },enabled = book.people.values.any { it.active }) { Text("选择已有联系人") }
            TextButton({ s.contact = null; s.creating = true }) { Text("新建联系人") }
        }
        if (s.creating) {
            Field("新联系人姓名",s.newName) { s.newName = it.safePrefix(60) }
            if (book.people.values.any { it.active && it.name == s.newName.trim() }) Text("已有同名联系人，请留意重复。",color = Rust)
        }
        for (part in ChatPart.entries) {
            val active = part in s.checked
            val value = r.fields[part].orEmpty()
            Panel(part.label) {
                CheckChoice("保存${part.label}",active,!busy) { s.checked = if (it) s.checked+part else s.checked-part }
                Field("修改${part.label}",value,lines = if (part == ChatPart.SUMMARY) 3 else 1) {
                    if (!busy) s.review = r.copy(fields = r.fields + (part to it.safePrefix(1200)))
                }
                if (active && value.isBlank()) Hint("请补全或取消勾选。")
                if (part == ChatPart.PROMISE && active) {
                    PickDate("承诺截止日",r.due,today) { s.review = r.copy(due = it) }
                    if (r.due == null) Hint("请明确截止日，避免误记。")
                }
                if (part == ChatPart.ACTION && active) {
                    PickDate("待办日期",s.actionDay,today,clearable = false) { if (it != null) s.actionDay = it }
                    Hint("记为普通待办，不计入承诺。")
                }
            }
        }
        val allowed = !busy && !stale && (chosen != null || s.creating && s.newName.isNotBlank()) &&
            selected.isNotEmpty() && selected.size == s.checked.size && (ChatPart.PROMISE !in selected || r.due != null)
        Hint("聊天日期 ${LocalDate.ofEpochDay(s.day)} · 已选 ${selected.size} 项。相同日期、类型和正文的单人记录会跳过。")
        Primary("确认并保存所选内容",allowed) {
            save(ChatImport(chosen ?: Person(name = s.newName.trim()),s.creating,s.day,selected,r.due,s.actionDay))
        }
    }
}

internal class ImageInbox : androidx.lifecycle.ViewModel() {
    var pending by mutableStateOf<Uri?>(null)
    var session by mutableStateOf<ChatSession?>(null)
}
