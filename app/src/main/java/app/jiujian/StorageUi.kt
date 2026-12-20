package app.jiujian

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.io.File

private data class Footprint(val vault: Long, val attachments: MediaStore.Usage,val free: Long)

@Composable
fun StorageScreen(model: Journal,data: DeviceData,back: () -> Unit) {
    val context = LocalContext.current
    val size by produceState<Footprint?>(null,data,model.storageRevision) {
        value = withContext(Dispatchers.IO) {
            val root = context.noBackupFilesDir
            Footprint(File(root,"private.bin").length(),model.media.usage(data.book,data.retained()),root.usableSpace)
        }
    }
    fun bytes(value: Long) = Formatter.formatFileSize(context,value)
    val busy = model.writing || model.syncing
    var folder by rememberSaveable { mutableStateOf<Uri?>(null) }
    var confirm by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(OpenDocumentTree()) { folder = it }
    Header("数据管理",back)
    Form {
        size?.let { usage ->
            val media = usage.attachments
            Column(Modifier.fillMaxWidth().background(Mint,CardShape).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("本机资料与附件",color = Pine)
                Text(bytes(usage.vault + media.bytes),fontWeight = Bold,fontSize = 30.sp,color = Pine)
                Text("加密资料 ${bytes(usage.vault)} · 附件 ${media.count} 个，${bytes(media.bytes)}")
                Text("本机可用 ${bytes(usage.free)}",fontSize = 13.sp,color = Muted)
                if (media.unused > 0) OutlinedButton({ confirm = "清理" },enabled = !busy) {
                    Text("清理未引用附件 · ${bytes(media.unused)}")
                } else Text("没有可清理的附件",fontSize = 13.sp,color = Muted)
            }
        }
        IntegrityTools(model,data,busy,size?.let { it.vault + it.attachments.bytes })
        val plan = data.automatic
        Section("自动加密备份")
        if (plan != null) {
            Text("上次成功  ${stamp(plan.last)}",color = Pine)
            Text("目录  " + Uri.parse(plan.tree).lastPathSegment.orEmpty(),maxLines = 2,fontSize = 13.sp)
            if (plan.pending) Text("有改动等待下次备份",color = Rust)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                FilledTonalButton({ model.configureBackup(plan) },enabled = !busy) { Text("立即备份") }
                TextButton({ picker.launch(null) },enabled = !busy) { Text("更改设置") }
                TextButton({ confirm = "关闭" },enabled = !busy) { Text("关闭备份",color = Rust) }
            }
        } else OutlinedButton({ picker.launch(null) },enabled = !busy) { Text("选择目录并开启") }
        Text("开启时立即备份。此后有改动时，每天首次保存或下次打开应用时备份。每份都包含全部附件，不会自动删除旧文件。请使用单独的目录并定期检查空间。",fontSize = 13.sp,color = Muted)
        BackupControls(model,showCapacity = true)
        Section("同步与备份日志",if (data.logs.isEmpty()) "" else "清空") { confirm = "清空" }
        if (data.logs.isEmpty()) Text("暂无操作记录",color = Muted)
        else Text("仅在本机保留最近 30 条",color = Muted,fontSize = 13.sp)
        for (item in data.logs) {
            Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.action,Modifier.weight(1f),fontWeight = Bold)
                    Badge(if (item.ok) "成功" else "失败",!item.ok)
                }
                Text(item.detail,fontSize = 14.sp)
                Text(stamp(item.time),color = Muted,fontSize = 12.sp)
            }
        }
    }
    folder?.let { uri ->
        var pass by remember { mutableStateOf("") }
        var repeatPass by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { folder = null },title = { Text("开启自动备份") },text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("备份口令将加密保存在本机。请另行保管，忘记后无法恢复备份。")
                Field("备份口令，至少 10 个字符",pass,KeyboardType.Password,secret = true) { pass = it }
                Field("再次输入口令",repeatPass,KeyboardType.Password,secret = true) { repeatPass = it }
                if (repeatPass.isNotEmpty() && pass != repeatPass) Text("两次口令不一致",color = Rust)
            }
        }, confirmButton = {
            TextButton({
                model.configureBackup(BackupPlan(uri.toString(),pass))
                folder = null
            },enabled = !busy && pass.isNotBlank() && pass.length >= 10 && pass == repeatPass) { Text("开启并备份") }
        }, dismissButton = { TextButton({ folder = null }) { Text("取消") } })
    }
    when (confirm) {
        "清理" -> Confirm("清理本机附件？","仅移除本机无引用的附件，保留回收站中的内容。不会改动云端和已导出的备份。",{ confirm = "" },model::cleanUnused)
        "关闭" -> Confirm("关闭自动备份？","清除本机保存的目录授权和备份口令。已导出的文件会保留。",{ confirm = "" }) { model.configureBackup(null) }
        "清空" -> Confirm("清空操作日志？","只删除本机日志，不影响人脉和备份。",{ confirm = "" },model::clearLogs)
    }
}
