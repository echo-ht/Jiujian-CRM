package app.jiujian

import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PrivacyFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun upgradePreservesEffectiveVisibilityOnlyOnceEvenWhenAReceiverRunsFirst() {
        val c = object : ContextWrapper(ui.activity) {
            override fun getSharedPreferences(name: String,mode: Int) =
                super.getSharedPreferences("upgrade-test-$name",mode)
        }
        val prefs = c.getSharedPreferences("privacy",0)
        val caller = c.getSharedPreferences("caller_id",0)
        try {
            caller.edit().clear().putBoolean("lockName",true).putBoolean("optInBrief",true).apply()
            for (locked in listOf(true,false)) {
                prefs.edit().clear().putBoolean("lock",locked).putBoolean("shield",false).apply()
                assertEquals(!locked,c.widgetCounts())
                assertEquals(!locked,c.summaryCounts())
                assertEquals(locked,prefs.getBoolean("shield",false))
                assertEquals(CallerVisibility(!locked,!locked,!locked),CallerPrefs.visibility(c))
                assertEquals(!locked,CallerPrefs.followupName(c))
                prefs.edit().putBoolean("lock",!locked).apply()
                assertEquals(!locked,c.widgetCounts())
                assertEquals(!locked,c.summaryCounts())
                assertEquals(locked,prefs.getBoolean("shield",false))
                assertEquals(CallerVisibility(!locked,!locked,!locked),CallerPrefs.visibility(c))
                assertEquals(!locked,CallerPrefs.followupName(c))
            }
            prefs.edit().clear().putBoolean("shield",true).apply()
            assertTrue(c.privacyPrefs().getBoolean("shield",false))
        } finally {
            prefs.edit().clear().apply()
            caller.edit().clear().apply()
        }
    }

    @Test fun lockStillGuardsEntryWhileDisplaySwitchesRemainEditableAndIndependent() {
        val prefs = ui.activity.privacyPrefs()
        val saved = prefs.all
        try {
            prefs.edit().putBoolean("lock",true).putBoolean("shield",false)
                .putBoolean("widgetCounts",true).putBoolean("summaryCounts",true)
                .putBoolean("callerName",true).putBoolean("followupName",true)
                .putBoolean("optInBrief",false).putBoolean("lockName",false).apply()
            ui.activityRule.scenario.recreate()
            ui.onNodeWithText("久见已锁定").assertExists()
            val activity = ui.activity
            val flag = WindowManager.LayoutParams.FLAG_SECURE
            // Mount the settings in isolation. No test credential or unlock path in production.
            ui.runOnIdle {
                assertTrue(activity.privacy.enabled)
                assertEquals(0,activity.window.attributes.flags and flag)
                activity.setContent {
                    MaterialTheme(colorScheme = daylight) { Surface { Form { PrivacySettings() } } }
                }
            }
            val lock = ui.onNodeWithText("应用锁")
            val shield = ui.onNodeWithText("隐藏最近任务预览并限制截屏")
            val summary = ui.onNodeWithText("每日提醒显示数量")
            val widget = ui.onNodeWithText("桌面小组件显示数量")
            lock.assertIsOn()
            shield.assertIsOff().assertIsEnabled().performClick()
            ui.runOnIdle { assertTrue((activity.window.attributes.flags and flag) != 0) }
            summary.assertIsOn().performClick()
            widget.assertIsOn()
            ui.runOnIdle { assertFalse(activity.summaryCounts()); assertTrue(activity.widgetCounts()) }
            widget.performClick()
            summary.performClick()
            shield.performClick()
            lock.assertIsOn()
            ui.runOnIdle {
                assertEquals(0,activity.window.attributes.flags and flag)
                assertTrue(activity.summaryCounts())
                assertFalse(activity.widgetCounts())
                activity.setContent {
                    MaterialTheme(colorScheme = daylight) {
                        Surface { Column(Modifier.fillMaxSize()) { CallerIdScreen {} } }
                    }
                }
            }
            fun toggle(label: String) = ui.onNodeWithContentDescription(label).performScrollTo().assertIsEnabled().performClick()
            toggle("锁屏显示姓名")
            toggle("浮窗显示联系速览")
            toggle("解锁时来电显示姓名")
            toggle("通话后提醒显示姓名")
            ui.runOnIdle {
                assertEquals(CallerVisibility(false,true,true),CallerPrefs.visibility(activity))
                assertFalse(CallerPrefs.followupName(activity))
                assertFalse(CallerPrefs.enabled(activity))
                assertTrue(CallerPrefs.postCallPrompt(activity))
            }
            ui.activityRule.scenario.recreate()
            ui.onNodeWithText("久见已锁定").assertExists()
            val next = ui.activity
            assertFalse(next.privacy.shield)
            assertFalse(next.widgetCounts())
            assertTrue(next.summaryCounts())
            assertEquals(CallerVisibility(false,true,true),CallerPrefs.visibility(next))
            assertFalse(CallerPrefs.followupName(next))
        } finally {
            val edit = prefs.edit().clear()
            for ((key,value) in saved) when (value) {
                is Boolean -> edit.putBoolean(key,value)
                is String -> edit.putString(key,value)
            }
            edit.apply()
        }
    }
}
