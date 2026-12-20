package app.jiujian

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CallerFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun await(text: String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun safeDialingWithoutPlacingCalls() {
        await("添加第一位联系人")
        val actions = mutableListOf<Intent>()
        var grant = true
        var fail = false
        val context = object : ContextWrapper(ui.activity) {
            override fun checkSelfPermission(permission: String) = if (permission != Manifest.permission.CALL_PHONE)
                super.checkSelfPermission(permission) else if (grant) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
            override fun startActivity(intent: Intent) {
                if (fail && intent.action == Intent.ACTION_CALL) throw SecurityException()
                actions.add(intent)
            }
        }
        fun checkDial(action: String,raw: String = "202-555-0136") {
            val size = actions.size
            ui.runOnIdle { dialContact(context,raw) }
            assertEquals(size + 1,actions.size)
            assertEquals(action,actions.last().action)
            assertEquals(dialDigits(raw),actions.last().data?.schemeSpecificPart)
        }
        try {
            assertFalse(CallerPrefs.directCall(context))
            checkDial(Intent.ACTION_DIAL)
            CallerPrefs.setDirectCall(context,true)
            checkDial(Intent.ACTION_CALL)
            checkDial(Intent.ACTION_DIAL,"10086")
            grant = false
            checkDial(Intent.ACTION_DIAL)
            grant = true
            fail = true
            checkDial(Intent.ACTION_DIAL)
            val size = actions.size
            ui.runOnIdle {
                dialContact(context,"Room 2301")
                dialContact(context,"2025550136 转 99")
            }
            assertEquals(size,actions.size)
        } finally { CallerPrefs.setDirectCall(context,false) }
    }

    @Test fun sharedCallerMustChooseBeforeRecording() {
        await("添加第一位联系人")
        val c = ui.activity
        val vault = Vault(c)
        val book = Book().addAll(listOf(Person(id="a",name="顾言",phone="2025550136",favorite=true),
            Person(id="b",name="林溪",phone="2025550136，2025550197"),Person(id="c",name="其他人")))
        try {
            ui.runOnIdle { c.journal.edit({ book }) {} }
            await("联系建议")
            ui.runOnIdle { c.startActivity(callIntent(c,listOf("a","b"),true)) }
            await("选择联系人")
            val dialog = hasAnyAncestor(isDialog())
            ui.onNode(hasText("其他人") and dialog).assertDoesNotExist()
            ui.onNode(hasText("林溪") and dialog).performClick()
            await("新增记录")
            ui.onNodeWithText("与 林溪").assertExists()
            ui.onNodeWithTag("chip-通话").assertIsSelected()
            assertTrue(vault.read().book.events.isEmpty())
            ui.onNodeWithContentDescription("返回").performClick()
            await("记录互动")
            ui.onNodeWithContentDescription("拨打电话").performClick()
            await("拨打 林溪")
            ui.onNodeWithText("2025550197").assertExists()
            ui.onNodeWithText("取消").performClick()
            assertTrue(vault.read().book.events.isEmpty())
        } finally { vault.write(DeviceData()) }
    }

    @Test fun callerSettings() {
        await("添加第一位联系人")
        val c = ui.activity
        try {
            ui.onNodeWithText("我的").performClick()
            ui.onNodeWithText("来电显示与一键拨号").performScrollTo().performClick()
            await("开启来电显示")
            ui.onAllNodes(isToggleable())[0].performClick()
            await("识别来电")
            assertTrue(CallerPrefs.enabled(c))
            assertFalse(CallerPrefs.visibility(c).brief)
            assertFalse(CallerPrefs.visibility(c).lockName)
            val dir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
            if (dir != null) File(dir,"caller-settings.png").outputStream().use {
                ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)
            }
            ui.onAllNodes(isToggleable())[0].performClick()
            ui.runOnIdle { assertFalse(CallerPrefs.enabled(c)) }
        } finally { ui.runOnIdle { CallerPrefs.setEnabled(c,false) } }
    }
}
