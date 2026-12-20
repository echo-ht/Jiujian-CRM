package app.jiujian

import android.net.Uri
import java.time.LocalDate
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

private const val CAPTURE = "app.jiujian.QUICK_RECORD"
private const val PROFILE = "app.jiujian.OPEN_CONTACT"
private const val RECORD_CALL = "app.jiujian.RECORD_CALL"
private const val CONTACT = "contactId"

internal fun shortcutTarget(intent: Intent): String? = when (intent.action) {
    CAPTURE -> ""
    PROFILE -> runCatching { intent.getStringExtra(CONTACT)?.takeIf { it.isNotBlank() } }.getOrNull()
    RECORD_CALL -> runCatching { intent.getStringExtra(CONTACT)?.takeIf { it.startsWith("call:") } }.getOrNull()
    else -> null
}

internal fun shortcutIntent(context: Context,id: String?) = Intent(context,MainActivity::class.java).apply {
    action = if (id == null) CAPTURE else PROFILE
    if (id != null) putExtra(CONTACT,id)
    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}

internal data class CallLink(val ids: List<String>,val day: Long?)

internal fun parseCallLink(value: String): CallLink? {
    if (!value.startsWith("call:")) return null
    val parts = value.removePrefix("call:").split('|')
    if (parts.size < 2) return null
    val day = parts.first().toLongOrNull()?.takeIf {
        it in 0..LocalDate.now().toEpochDay()
    }
    return CallLink(parts.drop(1).map { Uri.decode(it) }.distinct(),day)
}

// Only opaque contact IDs go into the system intent. Never put a phone number or a note there.
internal fun callIntent(context: Context,ids: List<String>,record: Boolean) = Intent(context,MainActivity::class.java).apply {
    action = RECORD_CALL
    val day = if (record) LocalDate.now().toEpochDay().toString() else ""
    val encoded = ids.joinToString("|") { Uri.encode(it) }
    if (encoded.length <= 32000) putExtra(CONTACT,"call:$day|$encoded")
    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}

private fun shortcut(context: Context,p: Person?,useName: Boolean = false): ShortcutInfo {
    val key = if (p == null) "record" else "person-" + p.id
    val label = if (p == null) "快速记录" else if (useName) p.name else "久见联系人"
    return ShortcutInfo.Builder(context,key).setShortLabel(label)
        .setIcon(Icon.createWithResource(context,R.drawable.mark))
        .setIntent(shortcutIntent(context,p?.id)).build()
}

internal fun installQuickAction(context: Context) {
    runCatching {
        val manager = context.getSystemService(ShortcutManager::class.java)
        if (manager.dynamicShortcuts.none { it.id == "record" }) manager.addDynamicShortcuts(listOf(shortcut(context,null)))
    }
}

@Composable
fun PinShortcut(p: Person? = null) {
    val context = LocalContext.current
    val manager = context.getSystemService(ShortcutManager::class.java)
    var confirm by remember { mutableStateOf(false) }
    fun pin(named: Boolean) {
        confirm = false
        val notice = runCatching {
            val item = shortcut(context,p,named)
            if (manager.pinnedShortcuts.any { it.id == item.id }) {
                check(manager.updateShortcuts(listOf(item)))
                "已更新桌面快捷方式"
            } else {
                check(manager.requestPinShortcut(item,null))
                null
            }
        }.getOrElse { "桌面暂不支持添加或更新快捷方式" }
        if (notice != null) Toast.makeText(context,notice,Toast.LENGTH_SHORT).show()
    }
    TextButton({ if (p == null) pin(false) else confirm = true }) {
        Text(if (p == null) "添加快速记录快捷方式" else "添加联系人到桌面")
    }
    if (confirm && p != null) AlertDialog(onDismissRequest = { confirm = false },title = { Text("桌面快捷方式") },
        text = { Column {
            Text("桌面标签对其他人可见。开启应用锁后，打开档案仍需解锁。删除档案后请手动移除图标。")
            TextButton({ pin(true) }) { Text("使用姓名 · " + p.name) }
        } },confirmButton = { TextButton({ pin(false) }) { Text("隐藏姓名添加") } },
        dismissButton = { TextButton({ confirm = false }) { Text("取消") } })
}
