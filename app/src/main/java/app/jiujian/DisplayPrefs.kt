package app.jiujian

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences

// Receivers can run before the first activity after an upgrade. Publish the entire
// migration in one edit, preserving what was actually visible in 2.0.2.
@Synchronized
internal fun Context.privacyPrefs(): SharedPreferences {
    val prefs = getSharedPreferences("privacy",Context.MODE_PRIVATE)
    if (!prefs.getBoolean("independentDisplay",false)) {
        val locked = prefs.getBoolean("lock",false)
        val caller = getSharedPreferences("caller_id",Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("shield",locked || prefs.getBoolean("shield",false))
            .putBoolean("summaryCounts",!locked)
            .putBoolean("widgetCounts",!locked)
            .putBoolean("callerName",!locked)
            .putBoolean("followupName",!locked)
            .putBoolean("lockName",!locked && caller.getBoolean("lockName",false))
            .putBoolean("optInBrief",!locked && caller.getBoolean("optInBrief",false))
            .putBoolean("independentDisplay",true)
            .apply()
    }
    return prefs
}

// Preserve the pending action without repeating the alert or leaving old details visible.
internal fun Context.redactNotice(id: Int,redact: Notification.Builder.() -> Unit) {
    val manager = getSystemService(NotificationManager::class.java) ?: return
    try {
        val posted = manager.activeNotifications.firstOrNull { it.id == id }?.notification ?: return
        val safe = Notification.Builder.recoverBuilder(this,posted).apply(redact).setOnlyAlertOnce(true)
        manager.notify(id,safe.build())
    } catch (_: Exception) {
        manager.cancel(id)
    }
}
