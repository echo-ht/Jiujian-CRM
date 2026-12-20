package app.jiujian

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import java.time.LocalDate
import kotlinx.coroutines.*

@Composable
internal fun IntegrityTools(model: Journal,data: DeviceData,busy: Boolean,size: Long?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var operation by remember { mutableStateOf<Job?>(null) }
    val enabled = !busy && operation?.isActive != true
    var report by remember(data) { mutableStateOf("") }
    var file by remember { mutableStateOf<Uri?>(null) }
    var cloud by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { file = it }
    val today = LocalDate.now()
    val growth by produceState<String?>(null,size,today) {
        if (size == null) return@produceState
        value = withContext(Dispatchers.IO) {
            // One size sample per day, no filenames, counts or identifiers.
            val stats = context.getSharedPreferences("usage-samples",0)
            val day = today.toEpochDay()
            val days = stats.all.keys.mapNotNull { it.toLongOrNull() }
            val earliest = days.filter { it in (day-30) until day }.minOrNull()
            val edit = stats.edit().putLong(day.toString(),size)
            days.filter { it < day-30 || it > day }.forEach { edit.remove(it.toString()) }
            edit.apply()
            if (earliest == null) "下次跨日查看时显示容量变化"
            else {
                val diff = size - stats.getLong(earliest.toString(),size)
                "较 ${LocalDate.ofEpochDay(earliest)}  " + when {
                    diff == 0L -> "容量未变"
                    else -> (if (diff > 0) "增加 " else "减少 ") + Formatter.formatFileSize(context,kotlin.math.abs(diff))
                }
            }
        }
    }
    fun inspect(title: String,failure: String,block: () -> String) {
        if (!enabled) return
        report = ""
        operation = scope.launch {
            try {
                val text = runInterruptible(Dispatchers.IO) { block() }
                report = "$title\n$text"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report = (e as? SyncError)?.message ?: failure
            } finally { operation = null }
        }
    }
    growth?.let { Text(it,color = Muted,fontSize = 13.sp) }
    Section("数据安全检查")
    Column(Modifier.fillMaxWidth().background(White,CardShape).padding(14.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(data.backupStatus(today),color = Pine,fontWeight = Bold)
        Text("检查仅读取资料，不会合并、上传或清理。备份记录以当前自动备份配置和最近 30 条日志为准。",fontSize = 13.sp,color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({
                inspect("本机完整性","本机资料或恢复点无法读取，请先保留原文件并检查备份。") {
                    val saved = Vault(context).read()
                    check(saved.book == data.book)
                    checkLocal(saved,model.media)
                }
            },Modifier.weight(1f),enabled = enabled) { Text("检查本机") }
            OutlinedButton({ picker.launch(arrayOf("*/*")) },Modifier.weight(1f),enabled = enabled) { Text("验证备份") }
        }
        if (data.synced != 0L)
            TextButton({ cloud = true },enabled = enabled) { Text("预览同步差异与检查云端附件") }
        if (operation != null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton({ operation?.cancel() }) { Text("停止检查") }
        }
        if (report.isNotBlank()) Text(report)
    }
    file?.let { uri ->
        var pass by remember(uri) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { file = null },title = { Text("验证加密备份") },text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("逐项解密并检查备份中的资料与附件，不保存口令。")
                Field("备份口令",pass,KeyboardType.Password,secret = true) { pass = it }
            }
        },confirmButton = { TextButton({
            val password = pass
            file = null
            inspect("备份校验通过","无法验证，请检查口令、读取权限和备份是否完整。") {
                require(uri.scheme == "content")
                val book = requireNotNull(context.contentResolver.openInputStream(uri)).use { PortableBackup.verify(it,password) }
                "在用联系人 ${book.people.values.count { it.active }} 人，足迹 ${book.timeline().size} 条，附件 ${book.media().size} 个。未写入本机资料。"
            }
        },enabled = enabled && pass.isNotBlank()) { Text("开始验证") } },
            dismissButton = { TextButton({ file = null }) { Text("取消") } })
    }
    if (cloud) {
        var full by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { cloud = false },title = { Text("读取上次同步的位置") },text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(runCatching { data.config.target().host }.getOrDefault("请检查已保存的连接"),color = Pine)
                Text("默认仅下载加密主文件。检查附件会额外下载云端引用的所有附件并逐一解密，可能耗时并产生流量费用。")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(full,{ full = it })
                    Text("同时检查全部云端附件")
                }
            }
        },confirmButton = { TextButton({
            val checkMedia = full
            cloud = false
            inspect("同步差异预览","未能完成检查，请核对网络和服务器设置。") {
                SyncEngine().inspect(data,checkMedia)
            }
        },enabled = enabled) { Text("开始检查") } },dismissButton = { TextButton({ cloud = false }) { Text("取消") } })
    }
}
