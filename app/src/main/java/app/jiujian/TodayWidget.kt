package app.jiujian

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.Toast
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.util.concurrent.Executors

internal fun Context.widgetCounts() = privacyPrefs().getBoolean("widgetCounts",false)

class TodayWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(AppWidgetManager.ACTION_APPWIDGET_UPDATE,
                Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_MY_PACKAGE_REPLACED)) {
            super.onReceive(context,intent)
            return
        }
        val pending = goAsync()
        refresh(context) { pending.finish() }
    }

    companion object {
        private val executor = Executors.newSingleThreadExecutor()

        fun refresh(context: Context, finish: () -> Unit = {}) {
            val app = context.applicationContext
            executor.execute {
                try {
                    val manager = AppWidgetManager.getInstance(app)
                    val ids = manager.getAppWidgetIds(ComponentName(app,TodayWidget::class.java))
                    if (ids.isEmpty()) return@execute
                    val book = if (!app.widgetCounts()) null else runCatching { Vault(app).read().book }.getOrNull()
                    manager.updateAppWidget(ids,views(app,if (!app.widgetCounts()) null else book,LocalDate.now()))
                } catch (_: Exception) {
                    // Launcher may have removed the last widget during this update.
                } finally { finish() }
            }
        }

        internal fun views(context: Context, book: Book?, today: LocalDate): RemoteViews {
            val view = RemoteViews(context.packageName,R.layout.today_widget)
            val open = Intent(context,MainActivity::class.java).setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            view.setOnClickPendingIntent(R.id.widget_open,PendingIntent.getActivity(context,9,open,PendingIntent.FLAG_IMMUTABLE))
            view.setTextViewText(R.id.widget_date,"久见   ·   ${today.monthValue} 月 ${today.dayOfMonth} 日")
            if (book != null) {
                val day = today.toEpochDay()
                val timeline = book.timeline()
                val people = book.profiles(timeline)
                val due = people.count { (it.due ?: Long.MAX_VALUE) <= day }
                val tasks = timeline.count { it.remindOn(day) && it.day <= day }
                val dates = people.count { it.person.nextBirthday(today) == today } + book.anniversaries(today,today).size
                view.setTextViewText(R.id.widget_header,"$due 人待联系")
                view.setTextViewText(R.id.widget_details,"$tasks 项待办到期 · $dates 个纪念日或生日")
            } else {
                view.setTextViewText(R.id.widget_header,"打开久见")
                view.setTextViewText(R.id.widget_details,"今日数量已隐藏")
            }
            return view
        }
    }
}

@Composable
fun WidgetSettings() {
    val context = LocalContext.current
    val manager = AppWidgetManager.getInstance(context)
    Section("桌面小组件")
    PinShortcut()
    Text("显示待联系、到期待办及当天纪念日与生日的数量。可在「外观与隐私」中隐藏数量。长按桌面也可添加。",fontSize = 13.sp,color = Muted)
    if (manager.isRequestPinAppWidgetSupported) {
        OutlinedButton({
            val sent = runCatching {
                manager.requestPinAppWidget(ComponentName(context,TodayWidget::class.java),null,null)
            }.getOrDefault(false)
            if (!sent) Toast.makeText(context,"请长按桌面，从小组件列表添加久见",Toast.LENGTH_SHORT).show()
        }) { Text("添加到桌面") }
    }
}
