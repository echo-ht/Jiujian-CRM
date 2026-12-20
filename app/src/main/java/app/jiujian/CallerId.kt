package app.jiujian

import android.Manifest
import android.app.*
import android.app.role.RoleManager
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telephony.TelephonyManager
import kotlinx.coroutines.*

internal const val CHANNEL_CALLER = "caller_id"
internal const val CHANNEL_FOLLOWUP = "caller_followup"
private const val NOTIFY_CALLER = 20
private const val NOTIFY_FOLLOWUP = 21

internal fun Context.granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
internal fun Context.screenLocked() = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false ||
    getSystemService(android.os.PowerManager::class.java)?.isInteractive != true

internal object CallerPrefs {
    private fun store(c: Context) = c.getSharedPreferences("caller_id",Context.MODE_PRIVATE)
    fun enabled(c: Context) = store(c).getBoolean("enabled",false)
    fun visibility(c: Context) = with(c.privacyPrefs()) {
        CallerVisibility(getBoolean("callerName",false),getBoolean("lockName",false),getBoolean("optInBrief",false))
    }
    fun followupName(c: Context) = c.privacyPrefs().getBoolean("followupName",false)
    fun postCallPrompt(c: Context) = store(c).getBoolean("postCallPrompt",true)
    fun directCall(c: Context) = store(c).getBoolean("optInDirect",false)
    fun setEnabled(c: Context,v: Boolean) {
        store(c).edit().putBoolean("enabled",v).apply()
        if (!v) CallerRuntime.reset(c)
    }
    fun setName(c: Context,v: Boolean) = setDisplay(c,"callerName",v)
    fun setLockName(c: Context,v: Boolean) = setDisplay(c,"lockName",v)
    fun setShowBrief(c: Context,v: Boolean) = setDisplay(c,"optInBrief",v)
    private fun setDisplay(c: Context,key: String,v: Boolean) {
        c.privacyPrefs().edit().putBoolean(key,v).apply()
        CallerRuntime.refreshDisplay(c)
    }
    fun setFollowupName(c: Context,v: Boolean) {
        c.privacyPrefs().edit().putBoolean("followupName",v).apply()
        if (!v) c.redactNotice(NOTIFY_FOLLOWUP) { setContentTitle("通话已结束") }
    }
    fun setPostCallPrompt(c: Context,v: Boolean) {
        store(c).edit().putBoolean("postCallPrompt",v).apply()
        if (!v) c.getSystemService(NotificationManager::class.java)?.cancel(NOTIFY_FOLLOWUP)
    }
    fun setDirectCall(c: Context,v: Boolean) = store(c).edit().putBoolean("optInDirect",v).apply()

    fun hasScreeningRole(c: Context) = Build.VERSION.SDK_INT >= 29 && runCatching {
        c.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
    }.getOrDefault(false)
    fun hasState(c: Context) = c.granted(Manifest.permission.READ_PHONE_STATE)
    fun hasPhonePermissions(c: Context) = hasState(c) && c.granted(Manifest.permission.READ_CALL_LOG)
    fun hasOverlayPermission(c: Context) = Settings.canDrawOverlays(c)
    fun notifications(c: Context,channel: String): Boolean {
        val manager = c.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE &&
            (Build.VERSION.SDK_INT < 33 || c.granted(Manifest.permission.POST_NOTIFICATIONS))
    }
}

// Service and receiver callbacks are serialized on the main looper. A lookup can only publish
// into the exact session that started it, even when the next call has the same number.
internal object CallerRuntime {
    private class Session(val number: String,val trackState: Boolean,val overlapping: Boolean) {
        var card: CallerCard? = null
        var answered = false
        var dismissed = false
        var lookup: Job? = null
    }
    private var current: Session? = null
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var screenReceiver: BroadcastReceiver? = null

    private fun clearDisplay(app: Context) {
        CallerOverlay.dismiss(app)
        app.getSystemService(NotificationManager::class.java)?.cancel(NOTIFY_CALLER)
        screenReceiver?.let { runCatching { app.unregisterReceiver(it) } }
        screenReceiver = null
    }

    private fun finish(app: Context) {
        val previous = current
        current = null
        previous?.lookup?.cancel()
        main.removeCallbacksAndMessages(null)
        clearDisplay(app)
    }

    fun reset(context: Context) {
        val app = context.applicationContext
        finish(app)
        app.getSystemService(NotificationManager::class.java)?.cancel(NOTIFY_FOLLOWUP)
    }

    private fun expire(app: Context,session: Session,ms: Long) {
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ if (current === session) finish(app) },ms)
    }

    fun onIncoming(context: Context,raw: String,done: () -> Unit = {}) {
        val app = context.applicationContext
        if (!CallerPrefs.enabled(app)) { done(); return }
        val number = normalizePhone(raw)
        val old = current
        if (number.isNotEmpty() && old?.number == number && !old.answered) { done(); return }
        finish(app)
        if (number.length < 5) { done(); return }
        val session = Session(number,CallerPrefs.hasState(app),old?.answered == true)
        current = session
        expire(app,session,if (session.trackState) 90_000 else 8_000)
        val brief = CallerPrefs.visibility(app).brief && !app.screenLocked()
        session.lookup = scope.launch {
            try {
                val card = withContext(Dispatchers.IO) {
                    matchCaller(Vault(app).read().book,raw,includeBrief = brief)
                }
                if (current !== session || !CallerPrefs.enabled(app)) return@launch
                if (card == null) { finish(app); return@launch }
                session.card = card
                if (!session.dismissed) render(app,session,card)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (current === session) finish(app)
            } finally { done() }
        }
    }

    // Updating display preferences must not discard an answered call or its follow-up.
    fun refreshDisplay(context: Context) {
        val app = context.applicationContext
        val session = current
        clearDisplay(app)
        if (session != null && !session.dismissed) session.card?.let { render(app,session,it) }
    }

    private fun render(app: Context,session: Session,card: CallerCard) {
        val visibility = CallerPrefs.visibility(app)
        val display = visibility.display(card,app.screenLocked())
        if (screenReceiver == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context,intent: Intent) {
                    if (current !== session) return
                    when (intent.action) {
                        Intent.ACTION_SCREEN_OFF -> {
                            session.dismissed = true
                            clearDisplay(app)
                        }
                        Intent.ACTION_USER_PRESENT -> refreshDisplay(app)
                    }
                }
            }
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) }
            androidx.core.content.ContextCompat.registerReceiver(app,receiver,filter,
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
            screenReceiver = receiver
        }
        if (CallerPrefs.hasOverlayPermission(app) && CallerOverlay.show(app,card.ids,display,session.answered) {
                if (current === session) {
                    session.dismissed = true
                    clearDisplay(app)
                }
            }) return
        if (!session.answered && CallerPrefs.notifications(app,CHANNEL_CALLER)) {
            val manager = app.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(NotificationChannel(CHANNEL_CALLER,"来电显示",NotificationManager.IMPORTANCE_HIGH).apply {
                setShowBadge(false)
                setSound(null,null)
            })
            // Notifications never carry the private brief, even in expanded views or history.
            val notification = Notification.Builder(app,CHANNEL_CALLER)
                .setSmallIcon(android.R.drawable.sym_action_call)
                .setContentTitle(display.title)
                .setContentText(if (card.shared) "点此选择联系人" else "久见 · 来电识别")
                .setCategory(Notification.CATEGORY_CALL)
                .setVisibility(if (visibility.lockName) Notification.VISIBILITY_PUBLIC else Notification.VISIBILITY_SECRET)
                .setContentIntent(open(app,card,false)).setAutoCancel(true)
                .setTimeoutAfter(if (session.trackState) 45_000 else 8_000).build()
            manager.notify(NOTIFY_CALLER,notification)
        }
    }

    fun onOffhook(context: Context) {
        val s = current ?: return
        if (!s.trackState || s.answered) return
        val app = context.applicationContext
        s.answered = true
        app.getSystemService(NotificationManager::class.java)?.cancel(NOTIFY_CALLER)
        CallerOverlay.connected()
        expire(app,s,4 * 60 * 60_000L)
        main.postDelayed({
            if (current === s) { s.dismissed = true; clearDisplay(app) }
        },15_000)
    }

    fun onIdle(context: Context) {
        val s = current
        val app = context.applicationContext
        finish(app)
        if (s == null || !s.trackState || s.overlapping || !s.answered || !CallerPrefs.enabled(app) ||
            !CallerPrefs.postCallPrompt(app) || !CallerPrefs.notifications(app,CHANNEL_FOLLOWUP)) return
        val card = s.card ?: return
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL_FOLLOWUP,"通话后记录",NotificationManager.IMPORTANCE_DEFAULT))
        val title = followupTitle(card,CallerPrefs.followupName(app),app.screenLocked())
        manager.notify(NOTIFY_FOLLOWUP,Notification.Builder(app,CHANNEL_FOLLOWUP)
            .setSmallIcon(android.R.drawable.sym_action_call).setContentTitle(title)
            .setContentText("点此补记通话，保存后才会写入")
            .setVisibility(Notification.VISIBILITY_SECRET).setAutoCancel(true)
            .setContentIntent(open(app,card,true)).setTimeoutAfter(2 * 60 * 60_000L).build())
    }

    private fun open(app: Context,card: CallerCard,record: Boolean) =
        PendingIntent.getActivity(app,if (record) NOTIFY_FOLLOWUP else NOTIFY_CALLER,callIntent(app,card.ids,record),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT)
}

class CallerScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        if (Build.VERSION.SDK_INT >= 29 && callDetails.callDirection != Call.Details.DIRECTION_INCOMING) return
        // Never delay ringing for vault I/O. Jiujian never screens out calls.
        respondToCall(callDetails,CallResponse.Builder().build())
        CallerRuntime.onIncoming(applicationContext,callDetails.handle?.schemeSpecificPart.orEmpty())
    }
}

class PhoneStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val app = context.applicationContext
        if (!CallerPrefs.enabled(app)) return
        when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                @Suppress("DEPRECATION")
                val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
                if (number.isNullOrBlank()) return // The OS also sends an unnumbered copy.
                val pending = goAsync()
                CallerRuntime.onIncoming(app,number) { pending.finish() }
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> CallerRuntime.onOffhook(app)
            TelephonyManager.EXTRA_STATE_IDLE -> CallerRuntime.onIdle(app)
        }
    }
}
