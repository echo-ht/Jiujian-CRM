package app.jiujian

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.*

internal fun recognizeCard(bitmap: Bitmap): String {
    val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    return try {
        Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap,0))).text
    } finally { recognizer.close() }
}

@Composable
fun CardScan(apply: (CardFields) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var raw by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            loading = true
            error = ""
            try {
                raw = withContext(Dispatchers.IO) {
                    val bytes = requireNotNull(resolver.openInputStream(uri)).use { it.limited(24*1024*1024) }
                    val jpeg = compactPhoto(bytes,false)
                    val bitmap = requireNotNull(BitmapFactory.decodeByteArray(jpeg,0,jpeg.size))
                    try { recognizeCard(bitmap).trim() } finally { bitmap.recycle() }
                }
                if (raw.isEmpty()) error = "没有识别到文字，请换一张更清楚的照片。"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "无法识别，请选择 24 MiB 以内的清晰名片照片或手动填写。" }
            finally { loading = false }
        }
    }
    OutlinedButton({ confirm = true },enabled = !loading) { Text(if (loading) "正在识别名片…" else "从名片照片识别") }
    if (error.isNotBlank()) Text(error,color = Rust)
    if (confirm) Confirm("选择一张名片照片","在设备上使用 Google ML Kit 识别，原图不写入档案。SDK 可能联网发送使用与性能指标。请核对后再保存。",
        { confirm = false }) { confirm = false; picker.launch(arrayOf("image/*")) }
    if (raw.isEmpty()) return
    val fields = remember(raw) { readCard(raw) }
    AlertDialog(onDismissRequest = { raw = "" },title = { Text("核对名片") },text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("只填入空白项，可继续编辑。识别可能出错，尤其是姓名和号码。",color = Rust,fontSize = 14.sp)
            for ((label,value) in listOf("姓名" to fields.name,"公司" to fields.company,"电话" to fields.phone,
                "微信" to fields.wechat,"QQ" to fields.qq,"邮箱" to fields.email)) Text(label + "   " + value.ifBlank { "未识别" })
            HorizontalDivider()
            Text("原文可长按复制",color = Muted)
            SelectionContainer { Text(raw) }
        }
    },confirmButton = { TextButton({ apply(fields); raw = "" }) { Text("填入草稿") } },
        dismissButton = { TextButton({ raw = "" }) { Text("取消") } })
}
