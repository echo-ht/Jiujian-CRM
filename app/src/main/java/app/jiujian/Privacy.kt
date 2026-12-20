package app.jiujian

import android.app.KeyguardManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.*
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat

class Privacy(private val activity: MainActivity) {
    private val prefs = activity.privacyPrefs()
    var theme by mutableStateOf(prefs.getString("theme","跟随系统").orEmpty())
        private set
    var enabled by mutableStateOf(prefs.getBoolean("lock",false))
        private set
    var shield by mutableStateOf(prefs.getBoolean("shield",false))
        private set
    var locked by mutableStateOf(enabled)
        private set
    private var changing = false
    private val auth = if (android.os.Build.VERSION.SDK_INT >= 30) BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        else BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    private val prompt = BiometricPrompt(activity,ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (changing) {
                    enabled = !enabled
                    prefs.edit().putBoolean("lock",enabled).apply()
                    changing = false
                }
                locked = false
            }
            override fun onAuthenticationError(code: Int, message: CharSequence) {
                changing = false
                Toast.makeText(activity,message,Toast.LENGTH_SHORT).show()
            }
        })

    init { protect() }

    fun authenticate(toggle: Boolean = false) {
        if (activity.getSystemService(KeyguardManager::class.java)?.isDeviceSecure != true ||
            BiometricManager.from(activity).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(activity,"请先在系统设置中启用安全锁屏",Toast.LENGTH_LONG).show()
            return
        }
        changing = toggle
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle(if (!toggle) "解锁久见" else if (enabled) "关闭应用锁" else "开启应用锁")
            .setAllowedAuthenticators(auth).build())
    }

    fun onBackground() { if (enabled) locked = true }

    private fun protect() {
        if (shield) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun changeShield(value: Boolean) {
        shield = value
        prefs.edit().putBoolean("shield",value).apply()
        protect()
    }

    fun chooseTheme(value: String) {
        theme = value
        prefs.edit().putString("theme",value).apply()
    }
}

@Composable
private fun PrivacySwitch(title: String,on: Boolean,change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on,role = Role.Switch,onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),fontSize = 15.sp)
        Switch(on,null)
    }
}

@Composable
fun PrivacySettings() {
    val activity = LocalActivity.current as MainActivity
    val state = activity.privacy
    var summary by remember { mutableStateOf(activity.summaryCounts()) }
    var widget by remember { mutableStateOf(activity.widgetCounts()) }
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Section("外观与隐私")
        Chips(listOf("跟随系统","浅色","深色"),state.theme,state::chooseTheme)
        PrivacySwitch("应用锁",state.enabled) { state.authenticate(true) }
        Text("打开或切回久见时验证身份。开启应用锁不会自动隐藏预览、提醒数量或来电信息。",fontSize = 13.sp,color = Muted)
        PrivacySwitch("隐藏最近任务预览并限制截屏",state.shield,state::changeShield)
        PrivacySwitch("每日提醒显示数量",summary) {
            activity.setSummaryCounts(it)
            summary = it
        }
        PrivacySwitch("桌面小组件显示数量",widget) {
            activity.privacyPrefs().edit().putBoolean("widgetCounts",it).apply()
            widget = it
            TodayWidget.refresh(activity)
        }
        Text("关闭数量显示后只保留打开提示。来电姓名和速览可在「来电显示与一键拨号」中设置。",fontSize = 13.sp,color = Muted)
    }
}

@Composable
fun LockedPage(unlock: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
            Icon(Icons.Outlined.Lock,null,Modifier.size(42.dp),tint = Pine)
            Text("久见已锁定",Modifier.padding(vertical = 22.dp),fontSize = 22.sp)
            Primary("验证身份",click = unlock)
        }
    }
}
