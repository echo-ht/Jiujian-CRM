package app.jiujian

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun BookCapacity(bytes: Long, importing: Boolean = false) {
    val prefix = if (importing) "导入后预计" else "当前"
    fun mib(size: Long) = String.format(java.util.Locale.ROOT,"%.2f",size / 1048576.0)
    Text(prefix + "主文件 " + mib(bytes) + " MiB · 附件另计",fontSize = 14.sp)
    when {
        bytes > BACKUP_LIMIT -> Text(BACKUP_TOO_LARGE,color = Rust)
        else -> {
            Text("完整备份还可用 " + mib(BACKUP_LIMIT - bytes) + " MiB（上限 32 MiB）",fontSize = 13.sp,color = Muted)
            if (bytes > BOOK_LIMIT) Text("主文件已超出 16 MiB 云同步上限。可导出完整备份，请使用 2.2.2 或以上版本恢复。",color = Rust)
            else Text("云同步还可用 " + mib(BOOK_LIMIT - bytes) + " MiB（上限 16 MiB）",
                color = if (bytes >= BOOK_LIMIT * 9 / 10) Rust else Muted,fontSize = 13.sp)
        }
    }
}

@Composable
fun BackupControls(model: Journal, showCapacity: Boolean = false) {
    val book = model.data?.book ?: return
    val size by produceState<Long?>(null,book) {
        value = withContext(Dispatchers.Default) { CloudFile.size(book) }
    }
    val canExport = size?.let { it <= BACKUP_LIMIT } == true
    if (showCapacity || (size ?: 0L) > BOOK_LIMIT) size?.let { BookCapacity(it) }
    var operation by rememberSaveable { mutableStateOf("") }
    var file by rememberSaveable { mutableStateOf<Uri?>(null) }
    val create = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) {
        if (it != null) { operation = "导出"; file = it }
    }
    val open = rememberLauncherForActivityResult(OpenDocument()) {
        if (it != null) { operation = "合并"; file = it }
    }
    val busy = model.writing || model.syncing
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton({ create.launch("久见-${LocalDate.now()}.enc") },Modifier.weight(1f), enabled = !busy && canExport) { Text("导出加密备份") }
        OutlinedButton({ open.launch(arrayOf("*/*")) },Modifier.weight(1f), enabled = !busy) { Text("合并备份") }
    }
    file?.let { uri ->
        val exporting = operation == "导出"
        var password by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { file = null }, title = { Text(operation + "加密备份") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (exporting) "包含头像与附件，不含同步凭据。请单独保管口令，丢失后无法找回。"
                    else "将与本机资料双向合并，包含删除标记。无法用此操作撤销已删除的记录，请先另存一份当前备份。")
                Field("备份口令，至少 10 个字符",password,KeyboardType.Password,secret = true) { password = it }
                if (exporting) Field("再次输入口令",confirm,KeyboardType.Password,secret = true) { confirm = it }
            }
        }, confirmButton = {
            TextButton({
                model.backup(uri,password,exporting)
                file = null
            }, enabled = !busy && password.isNotBlank() && password.length >= 10 && (!exporting || confirm == password)) {
                Text(operation)
            }
        }, dismissButton = { TextButton({ file = null }) { Text("取消") } })
    }
}
