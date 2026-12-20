package app.jiujian

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// A successful startActivity only means Android handed off the URI, not that the
// client recognized the route. Never send an account through a browser or chooser.
internal fun requestChat(context: Context, account: ChatAccount): Boolean {
    if (!account.canRequestChat) return false
    val schemes = when (account.app) {
        Messenger.QQ -> listOf("mqq","mqqwpa")
        Messenger.WECHAT -> listOf("weixin")
    }
    return schemes.any { scheme ->
        val uri = Uri.Builder().scheme(scheme).apply {
            when (account.app) {
                Messenger.QQ -> authority("im").appendPath("chat")
                    .appendQueryParameter("chat_type","wpa").appendQueryParameter("uin",account.id)
                    .appendQueryParameter("version","1").appendQueryParameter("src_type","web")
                Messenger.WECHAT -> authority("dl").appendPath("chat").appendQueryParameter("username",account.id)
            }
        }.build()
        launchChatApp(context,Intent(Intent.ACTION_VIEW,uri).setPackage(account.app.packageName))
    }
}

private fun launchChatApp(context: Context, intent: Intent) = try {
    context.startActivity(intent)
    true
} catch (_: RuntimeException) { false }

internal fun copyAccount(context: Context, account: ChatAccount, open: Boolean): String {
    val label = account.app.label
    val copied = try {
        val clip = ClipData.newPlainText("${label}号",account.id)
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE",true) }
        requireNotNull(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
        true
    } catch (_: RuntimeException) { false }
    if (!copied) return "复制失败，请检查剪贴板权限"
    if (!open) return "已复制${label}号"
    val launcher = try {
        context.packageManager.getLaunchIntentForPackage(account.app.packageName)
    } catch (_: RuntimeException) { null }
    return if (launcher != null && launchChatApp(context,launcher)) "已复制${label}号，请粘贴到搜索框"
        else "已复制${label}号，未找到可打开的$label"
}

@Composable
internal fun ChatLinks(accounts: List<ChatAccount>, busy: Boolean) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("chat-links",Context.MODE_PRIVATE) }
    var wechatDirect by remember(prefs) { mutableStateOf(prefs.getBoolean("wechatDirect",false)) }
    var selected by remember(accounts) { mutableStateOf<ChatAccount?>(null) }
    var failed by remember(accounts) { mutableStateOf(false) }
    fun copy(account: ChatAccount,open: Boolean) {
        selected = null
        Toast.makeText(context,copyAccount(context,account,open),Toast.LENGTH_LONG).show()
    }
    fun request(account: ChatAccount) {
        failed = !requestChat(context,account)
        selected = if (failed) account else null
    }
    Column(Modifier.fillMaxWidth().clip(CardShape).background(White)) {
        accounts.forEachIndexed { index,account ->
            val direct = account.canRequestChat && (account.app == Messenger.QQ || wechatDirect)
            val action = when {
                direct -> "尝试直达"
                account.canRequestChat -> "复制并打开"
                else -> "仅复制"
            }
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Mint)
            Row(Modifier.fillMaxWidth().padding(end = 4.dp),verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable(enabled = !busy, role = Role.Button, onClickLabel = action) {
                    if (direct) request(account) else copy(account,account.canRequestChat)
                }.heightIn(min = 56.dp).padding(start = 16.dp,top = 8.dp,bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
                    Text(account.app.label,color = Pine,fontWeight = FontWeight.Bold,fontSize = 14.sp)
                    Text(account.id,Modifier.weight(1f),maxLines = 2,overflow = TextOverflow.Ellipsis)
                    Text(action,color = Pine,fontSize = 13.sp)
                }
                IconButton({ failed = false; selected = account },enabled = !busy) {
                    Icon(Icons.Outlined.MoreHoriz,"${account.app.label}联系选项",tint = Muted)
                }
            }
        }
    }
    selected?.let { account ->
        val label = account.app.label
        AlertDialog(onDismissRequest = { selected = null },title = { Text("${label}号") },text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(account.id,fontWeight = FontWeight.Bold)
                if (failed) Text("无法打开会话链接。请检查是否已安装$label，或复制账号后手动搜索。",color = Rust)
                if (account.canRequestChat) {
                    if (account.app == Messenger.WECHAT) {
                        Text("微信直达为实验功能。部分版本只会打开首页或聊天设置，遇到这种情况请用「复制并打开微信」。",color = Muted)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("本机点微信号时尝试直达",Modifier.weight(1f))
                            Switch(wechatDirect,{ value ->
                                wechatDirect = value
                                prefs.edit().putBoolean("wechatDirect",value).apply()
                            })
                        }
                    } else Text("QQ 可能限制临时会话。如果没有进入对方聊天，请复制号码后搜索。",color = Muted)
                    OutlinedButton({ request(account) },Modifier.fillMaxWidth(),enabled = !busy) { Text("尝试直达会话") }
                    OutlinedButton({ copy(account,true) },Modifier.fillMaxWidth(),enabled = !busy) { Text("复制并打开$label") }
                } else Text("请在编辑资料里核对账号，多个账号用逗号分隔。",color = Muted)
                OutlinedButton({ copy(account,false) },Modifier.fillMaxWidth()) { Text("仅复制${label}号") }
            }
        },confirmButton = { TextButton({ selected = null }) { Text("关闭") } })
    }
}
