package app.jiujian

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

internal fun dialContact(context: Context,raw: String) {
    val digits = dialDigits(raw)
    if (digits == null) {
        Toast.makeText(context,"请先核对电话号码",Toast.LENGTH_SHORT).show()
        return
    }
    val uri = Uri.fromParts("tel",digits,null)
    if (CallerPrefs.directCall(context) && context.granted(Manifest.permission.CALL_PHONE) &&
        digits.count(Char::isDigit) >= 7) {
        if (runCatching { context.startActivity(Intent(Intent.ACTION_CALL,uri)) }.isSuccess) return
    }
    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,uri)) }.onFailure {
        Toast.makeText(context,"设备无法拨号",Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun rememberDialer(): (Person) -> Unit {
    val context = LocalContext.current
    var choices by remember { mutableStateOf<Pair<String,List<String>>?>(null) }
    choices?.let { (name, numbers) ->
        AlertDialog(
            onDismissRequest = { choices = null },
            title = { Text("拨打 $name") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    numbers.forEach { num ->
                        TextButton(
                            onClick = { choices = null; dialContact(context,num) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Call, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(num, Modifier.weight(1f))
                        }
                    }
                }
            },
            confirmButton = { TextButton({ choices = null }) { Text("取消") } }
        )
    }
    return { person ->
        val numbers = personPhones(person)
        when {
            numbers.isEmpty() -> Toast.makeText(context, "该联系人尚未填写电话号码", Toast.LENGTH_SHORT).show()
            numbers.size == 1 -> dialContact(context,numbers.first())
            else -> choices = person.name to numbers
        }
    }
}

private data class CallAccess(
    val role: Boolean, val state: Boolean, val broadcast: Boolean, val overlay: Boolean,
    val notify: Boolean, val follow: Boolean, val direct: Boolean
) {
    val ready get() = (role || broadcast) && (overlay || notify)
}

private fun access(c: Context) = CallAccess(
    CallerPrefs.hasScreeningRole(c),CallerPrefs.hasState(c),CallerPrefs.hasPhonePermissions(c),
    CallerPrefs.hasOverlayPermission(c),CallerPrefs.notifications(c,CHANNEL_CALLER),
    CallerPrefs.notifications(c,CHANNEL_FOLLOWUP),c.granted(Manifest.permission.CALL_PHONE)
)

@Composable
private fun rememberAccess(): MutableState<CallAccess> {
    val c = LocalContext.current
    val current = remember(c) { mutableStateOf(access(c)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle,c) {
        val observer = LifecycleEventObserver { _,event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = access(c)
                if (now != current.value) CallerRuntime.reset(c)
                current.value = now
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return current
}

@Composable
fun CallerIdSettingsEntry(open: () -> Unit) {
    val c = LocalContext.current
    val grants by rememberAccess()
    val on = CallerPrefs.enabled(c)
    val status = when {
        !on -> "来电识别未开启"
        !grants.ready -> "还需授权"
        !grants.state -> "仅短时提示"
        else -> "来电识别已就绪"
    }
    val dialing = if (grants.direct && CallerPrefs.directCall(c)) "已开直拨" else "拨号盘确认"
    Row(Modifier.fillMaxWidth().clip(CardShape).background(White).clickable(onClick = open).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Outlined.Call,null,tint = Pine)
        Column(Modifier.weight(1f)) {
            Text("来电显示与一键拨号",fontWeight = Bold)
            Text("$status · $dialing",color = if (on && !grants.ready) Rust else Muted,fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,null,tint = Muted)
    }
}

@Composable
private fun CallOption(title: String,hint: String,on: Boolean,enabled: Boolean = true,change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title,fontWeight = Bold)
            Text(hint,color = Muted,fontSize = 13.sp,lineHeight = 19.sp)
        }
        Switch(on,change,Modifier.semantics { contentDescription = title },enabled = enabled)
    }
}

@Composable
private fun CallPanel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),content = content)
}

@Composable
fun CallerIdScreen(back: () -> Unit) {
    val c = LocalContext.current
    var grants by rememberAccess()
    var enabled by remember { mutableStateOf(CallerPrefs.enabled(c)) }
    var direct by remember { mutableStateOf(CallerPrefs.directCall(c)) }
    var visibility by remember { mutableStateOf(CallerPrefs.visibility(c)) }
    var followupName by remember { mutableStateOf(CallerPrefs.followupName(c)) }
    var prompt by remember { mutableStateOf(CallerPrefs.postCallPrompt(c)) }
    var more by remember { mutableStateOf(Build.VERSION.SDK_INT < 29 || grants.broadcast) }
    fun message(text: String) = Toast.makeText(c,text,Toast.LENGTH_LONG).show()
    fun open(intent: Intent) {
        runCatching { c.startActivity(intent) }.onFailure { message("请到系统设置中手动调整") }
    }
    fun appSettings() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",c.packageName,null)))
    val role = rememberLauncherForActivityResult(StartActivityForResult()) { grants = access(c) }
    val state = rememberLauncherForActivityResult(RequestPermission()) {
        grants = access(c)
        if (!it) message("未授权电话状态，只能短时提示来电")
    }
    val notify = rememberLauncherForActivityResult(RequestPermission()) {
        grants = access(c)
        if (!it) message("可在系统设置中允许久见发送通知")
    }
    val legacy = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        grants = access(c)
        if (!grants.broadcast) message("当前未获广播识别权限，部分系统不允许授权通话记录")
    }
    val call = rememberLauncherForActivityResult(RequestPermission()) {
        grants = access(c)
        direct = it && grants.direct
        CallerPrefs.setDirectCall(c,direct)
        if (!direct) message("已保留系统拨号盘确认")
    }
    Header("来电显示与拨号",back)
    Form {
        Column(Modifier.fillMaxWidth().background(if (enabled && !grants.ready) Peach else Mint,CardShape).padding(16.dp)) {
            CallOption("开启来电显示",when {
                !enabled -> "号码只需存入久见。来电在本机匹配，不写入系统通讯录。"
                !grants.role && !grants.broadcast -> "还需选择一种来电识别方式。"
                !grants.overlay && !grants.notify -> "还需开启悬浮窗或来电通知。"
                !grants.state -> "仅短时提示，最多 8 秒。授权电话状态才能随挂断收起。"
                grants.overlay -> "已就绪 · 来电显示浮窗，挂断后收起。"
                else -> "已就绪 · 通过通知提示，横幅显示由系统控制。"
            },enabled) {
                enabled = it
                CallerPrefs.setEnabled(c,it)
            }
        }
        CallPanel {
            CallOption("一键直拨",if (direct && grants.direct) "点电话按钮直接呼出。短号仍需确认。"
                else "默认打开系统拨号盘。开启后，点电话按钮将直接呼出。",direct && grants.direct) {
                if (it && !grants.direct) call.launch(Manifest.permission.CALL_PHONE)
                else { direct = it; CallerPrefs.setDirectCall(c,it) }
            }
            Text("可用逗号分隔多个号码，拨打前先选号码。分机和说明请写在备注里。",fontSize = 13.sp,color = Muted)
        }
        if (grants.role && !enabled) {
            Text("久见仍是系统来电识别应用。要恢复原来的识别服务，请在系统中切换。",color = Rust)
            OutlinedButton({ open(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }) { Text("管理默认应用") }
        }
        if (enabled) {
            Section("识别来电")
            CallPanel {
                if (Build.VERSION.SDK_INT >= 29) {
                    Text(if (grants.role) "系统来电识别已授权" else "系统来电识别 · 推荐",fontWeight = Bold)
                    Text("适合只存在久见的号码。久见放行全部来电，不需要读取通话记录。会替代当前的来电识别应用。",fontSize = 14.sp,color = Muted)
                    if (grants.role) OutlinedButton({ open(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }) { Text("管理默认应用") }
                    else FilledTonalButton({
                        runCatching {
                            val rm = c.getSystemService(RoleManager::class.java)
                            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING))
                                role.launch(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                            else { more = true; message("系统不支持该角色，可尝试兼容方式") }
                        }.onFailure { more = true; message("无法打开角色设置") }
                    }) { Text("设为系统来电识别应用") }
                    TextButton({ more = !more }) { Text(if (more) "收起兼容方式" else "其他方式 · 保留原识别应用") }
                }
                if (more) {
                    Text(if (grants.broadcast) "广播识别已授权" else "广播识别",fontWeight = Bold)
                    Text("兼容方式需要电话状态和通话记录权限才能取得来电号码。部分设备无法授权，久见不会查询通话记录。",fontSize = 14.sp,color = Muted)
                    if (!grants.broadcast) OutlinedButton({
                        legacy.launch(arrayOf(Manifest.permission.READ_PHONE_STATE,Manifest.permission.READ_CALL_LOG))
                    }) { Text("授权广播识别") }
                }
                HorizontalDivider()
                Text(if (grants.state) "已授权电话状态" else "按挂断时间收起卡片",fontWeight = Bold)
                Text("电话状态用于判断接听和挂断，也用于提醒补记。可单独授权。",fontSize = 13.sp,color = Muted)
                if (!grants.state) FilledTonalButton({ state.launch(Manifest.permission.READ_PHONE_STATE) }) {
                    Text("仅授权电话状态")
                }
            }
            Section("来电提示")
            CallPanel {
                Text(if (grants.overlay) "悬浮窗已授权" else "悬浮窗或通知",fontWeight = Bold)
                Text("卡片可上下拖动，轻点打开档案。同号多人需先选人。系统可能限制后台弹窗。",fontSize = 13.sp,color = Muted)
                if (grants.overlay) OutlinedButton({ CallerOverlay.preview(c) }) { Text("预览来电浮窗") }
                else FilledTonalButton({
                    open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.fromParts("package",c.packageName,null)))
                }) { Text("允许显示悬浮窗") }
                Text(if (grants.notify) "来电通知可用" else "来电通知不可用",fontWeight = Bold)
                Text("未授权浮窗时使用通知。通知不含互动内容，姓名显示按下方设置。",fontSize = 13.sp,color = Muted)
                if (Build.VERSION.SDK_INT >= 33 && !c.granted(Manifest.permission.POST_NOTIFICATIONS))
                    FilledTonalButton({ notify.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("允许通知") }
                OutlinedButton({ open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName)) }) {
                    Text("管理通知渠道")
                }
                CallOption("挂断后提醒记录互动",when {
                    !grants.state -> "需要先授权电话状态。"
                    !grants.follow -> "请允许「通话后记录」通知。"
                    else -> "只对已接听的匹配来电提醒，保存后才会写入。"
                },prompt && grants.state && grants.follow,grants.state && grants.follow) {
                    prompt = it; CallerPrefs.setPostCallPrompt(c,it)
                }
            }
            OutlinedButton(::appSettings,Modifier.fillMaxWidth()) { Text("应用权限与后台设置") }
        }
        Section("来电隐私")
        CallPanel {
            CallOption("解锁时来电显示姓名","手机解锁时，来电浮窗或通知显示联系人姓名。",visibility.name) {
                CallerPrefs.setName(c,it)
                visibility = CallerPrefs.visibility(c)
            }
            CallOption("锁屏显示姓名","默认匿名。开启后旁人也可能看到姓名。",visibility.lockName) {
                CallerPrefs.setLockName(c,it)
                visibility = CallerPrefs.visibility(c)
            }
            CallOption("浮窗显示联系速览","仅在手机解锁时显示。即使隐藏姓名，速览内容也可能透露身份。",visibility.brief) {
                CallerPrefs.setShowBrief(c,it)
                visibility = CallerPrefs.visibility(c)
            }
            CallOption("通话后提醒显示姓名","仅在手机解锁时显示。此项不会开启挂断提醒。",followupName) {
                followupName = it
                CallerPrefs.setFollowupName(c,it)
            }
        }
    }
}
