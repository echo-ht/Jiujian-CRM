package app.jiujian

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*

// Accept text only. Never dereference a shared URI, HTML or provider stream.
internal fun sharedText(intent: Intent): String? = runCatching {
    if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain") return@runCatching null
    intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
}.getOrNull()

@Composable
fun SharedNote(text: String, hasPeople: Boolean, cancel: () -> Unit, add: () -> Unit, next: () -> Unit) {
    AlertDialog(onDismissRequest = cancel,title = { Text("保存分享内容") },text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text.take(600) + if (text.length > 600) "…" else "",maxLines = 8)
            Text(if (hasPeople) "先选择联系人，再检查内容和类型。点保存后才会写入足迹。"
                else "先新建一位联系人，再保存这条随记。",color = Muted,fontSize = 14.sp)
        }
    },confirmButton = {
        TextButton(if (hasPeople) next else add) { Text(if (hasPeople) "选择联系人" else "新建联系人") }
    },dismissButton = { TextButton(cancel) { Text("放弃") } })
}

@Composable
fun Dictation(append: (String) -> Unit) {
    var error by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            if (!text.isNullOrEmpty()) append(text) else error = "没有识别到内容，请重试"
        }
    }
    TextButton({ consent = true }) { Icon(Icons.Outlined.Mic,null); Text("语音输入") }
    if (error.isNotBlank()) Text(error,color = Rust,fontSize = 13.sp)
    if (consent) AlertDialog(onDismissRequest = { consent = false },title = { Text("使用系统语音识别？") },
        text = { Text("久见只接收识别文字，优先请求离线识别。系统语音服务可能联网处理声音。识别后可以修改文字再保存。") },
        confirmButton = { TextButton({
            consent = false
            error = ""
            runCatching {
                launcher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1))
            }.onFailure { error = "系统语音服务不可用，请用键盘输入" }
        }) { Text("开始说话") } },dismissButton = { TextButton({ consent = false }) { Text("取消") } })
}
