package app.jiujian

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.*

private const val SUMMARY = "app.jiujian.SUMMARY"
private const val CHANNEL = "daily"
private fun prefs(c: Context) = c.getSharedPreferences("daily", Context.MODE_PRIVATE)

fun scheduleSummary(c: Context) {
    val alarm = c.getSystemService(AlarmManager::class.java) ?: return
    val intent = Intent(c, DailyReceiver::class.java).setAction(SUMMARY)
    val pending = PendingIntent.getBroadcast(c, 1, intent, PendingIntent.FLAG_IMMUTABLE)
    if (!prefs(c).getBoolean("enabled", false)) {
        alarm.cancel(pending)
        c.getSystemService(NotificationManager::class.java)?.cancel(10)
        return
    }
    val now = ZonedDateTime.now()
    val time = now.toLocalDate().atTime(prefs(c).getInt("hour",9),0).atZone(now.zone)
    val next = if (time <= now) time.plusDays(1) else time
    alarm.set(AlarmManager.RTC_WAKEUP,next.toInstant().toEpochMilli(),pending)
}

fun dailySummary(book: Book, date: LocalDate, lead: Int): String? {
    val day = date.toEpochDay()
    val timeline = book.timeline()
    val people = book.profiles(timeline)
    val due = people.count { (it.due ?: Long.MAX_VALUE) <= day }
    val tasks = timeline.count { it.remindOn(day) && it.day <= day }
    val early = timeline.count { it.remindOn(day) && it.day > day }
    val loans = timeline.count { it.loanDue(day) }
    val occasions = book.anniversaries(date,date.plusDays(lead.toLong())).size
    val birthdays = people.count { it.person.nextBirthday(date)?.toEpochDay() in day..day+lead }
    return listOfNotNull(
        if (due > 0) "$due 人待联系" else null,
        if (tasks > 0) "$tasks 项待办到期" else null,
        if (early > 0) "$early 项待办即将到期" else null,
        if (loans > 0) "$loans 笔借还到期" else null,
        if (occasions > 0) "$occasions 个近期纪念日" else null,
        if (birthdays > 0) "$birthdays 人近期生日" else null
    ).joinToString(" · ").ifBlank { null }
}

internal fun reminderText(content: String, hideCounts: Boolean) =
    if (hideCounts) "打开久见查看今日提醒" else content

internal fun Context.summaryCounts() = privacyPrefs().getBoolean("summaryCounts",false)

// Serialize hiding counts with the final read and post on the receiver thread.
private val summaryLock = Any()

internal fun Context.setSummaryCounts(show: Boolean) {
    synchronized(summaryLock) {
        privacyPrefs().edit().putBoolean("summaryCounts",show).apply()
        if (!show) redactNotice(10) { setContentText(reminderText("",true)) }
    }
}

class DailyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        scheduleSummary(context)
        if (intent.action != SUMMARY || !prefs(context).getBoolean("enabled",false)) return
        val result = goAsync()
        kotlin.concurrent.thread {
            try {
                val today = LocalDate.now()
                val data = Vault(context).read()
                val desk = data.strategy
                val summary = dailySummary(data.book,today,prefs(context).getInt("lead",3))
                val goals = desk.digest && desk.goals.isNotEmpty() &&
                    desk.brief(StrategyIndex(data.book,desk,today.toEpochDay())).isNotEmpty()
                val content = listOfNotNull(summary,if (goals) "有军师简报" else null)
                    .joinToString(" · ").ifBlank { return@thread }
                val manager = context.getSystemService(NotificationManager::class.java) ?: return@thread
                if (!manager.areNotificationsEnabled() || !prefs(context).getBoolean("enabled",false)) return@thread
                if (Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return@thread
                manager.createNotificationChannel(NotificationChannel(CHANNEL, "每日提醒", NotificationManager.IMPORTANCE_DEFAULT))
                val open = PendingIntent.getActivity(context,0, Intent(context,MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
                synchronized(summaryLock) {
                    if (!prefs(context).getBoolean("enabled",false)) return@thread
                    manager.notify(10,Notification.Builder(context,CHANNEL)
                        .setSmallIcon(android.R.drawable.ic_popup_reminder)
                        .setContentTitle("久见 · 今日提醒").setContentText(reminderText(content,!context.summaryCounts()))
                        .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build())
                }
            } catch (_: Exception) {
                // If the device key is unavailable, skip today's summary without altering the vault.
            } finally { result.finish() }
        }
    }
}

@Composable
fun ReminderSettings() {
    val c = LocalContext.current
    val store = prefs(c)
    var enabled by remember { mutableStateOf(store.getBoolean("enabled",false)) }
    var hour by remember { mutableIntStateOf(store.getInt("hour",9)) }
    var lead by remember { mutableIntStateOf(store.getInt("lead",3)) }
    var denied by remember { mutableStateOf(false) }
    fun setEnabled(on: Boolean) {
        denied = on && c.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() != true
        enabled = on && !denied
        store.edit().putBoolean("enabled",enabled).apply()
        scheduleSummary(c)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        setEnabled(it)
        denied = !it
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Text("每日系统提醒",Modifier.weight(1f))
        Switch(enabled, {
            if (it && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else setEnabled(it)
        })
    }
    if (denied) Text("请先在系统设置中允许久见发送通知", color = Rust)
    if (enabled) {
        Chips(listOf("8","9","12","18","21").map { "$it 点" }, "$hour 点") {
            hour = it.substringBefore(" ").toInt()
            store.edit().putInt("hour",hour).apply()
            scheduleSummary(c)
        }
        Text("生日和纪念日提醒范围", color = Muted, fontSize = 14.sp)
        val options = mapOf("当天" to 0, "提前 1 天" to 1, "提前 3 天" to 3, "提前 7 天" to 7)
        Chips(options.keys.toList(),options.entries.first { it.value == lead }.key) {
            lead = options.getValue(it)
            store.edit().putInt("lead",lead).apply()
        }
        Text("按本机时间汇总到期联系、待办、借还、生日和纪念日。数量可在「外观与隐私」中隐藏。无事时不打扰，省电模式下可能延迟。", color = Muted,fontSize = 13.sp)
    }
}
