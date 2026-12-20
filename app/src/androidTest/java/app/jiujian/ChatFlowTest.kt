package app.jiujian

import android.content.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ChatFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun await(text: String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun schemesOnlyReachExpectedPackages() {
        val sent = mutableListOf<Intent>()
        var deny = false
        val context = object : ContextWrapper(ui.activity) {
            override fun startActivity(intent: Intent) {
                sent.add(intent)
                if (deny) throw SecurityException()
                if (intent.data?.scheme == "mqq") throw ActivityNotFoundException()
            }
        }
        val qq = ChatAccount(Messenger.QQ,"999999999999")
        assertTrue(requestChat(context,qq))
        assertEquals(listOf("mqq","mqqwpa"),sent.map { it.data?.scheme })
        for (intent in sent) {
            assertEquals(Intent.ACTION_VIEW,intent.action)
            assertEquals("com.tencent.mobileqq",intent.getPackage())
            assertEquals("im",intent.data?.host)
            assertEquals("/chat",intent.data?.path)
            assertEquals("999999999999",intent.data?.getQueryParameter("uin"))
            assertEquals("wpa",intent.data?.getQueryParameter("chat_type"))
        }
        val wx = ChatAccount(Messenger.WECHAT,"demo_invalid_test_account")
        assertTrue(requestChat(context,wx))
        assertEquals("com.tencent.mm",sent.last().getPackage())
        assertEquals("weixin://dl/chat?username=demo_invalid_test_account",sent.last().dataString)
        assertFalse(requestChat(context,qq.copy(id = "12345&uin=45678")))
        assertEquals(3,sent.size)
        deny = true
        assertFalse(requestChat(context,wx))
        assertEquals(4,sent.size)
    }

    @Test fun createTapAndEditChatAccounts() {
        await("添加第一位联系人")
        val activity = ui.activity
        val vault = Vault(activity)
        val prefs = activity.getSharedPreferences("chat-links",Context.MODE_PRIVATE)
        val clipboard = requireNotNull(activity.getSystemService(ClipboardManager::class.java))
        fun awaitForeground() {
            if (ui.runOnIdle { activity.hasWindowFocus() }) return
            // The emulator can have a system window above an already resumed
            // activity. A singleTask relaunch alone then leaves focus unchanged.
            val ci = InstrumentationRegistry.getArguments().getString("ciEmulator") == "true"
            fun shell(command: String): String {
                val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
                return android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
            }
            fun focus() = shell("dumpsys window displays").lineSequence()
                .filter { "mCurrentFocus=" in it || "mFocusedApp=" in it }.joinToString()
            if (ci) {
                val window = focus()
                android.util.Log.i("ChatFlowTest","Restoring contact window. $window")
                shell("input keyevent KEYCODE_WAKEUP")
                shell("wm dismiss-keyguard")
                if ("Application Not Responding: com.android.systemui" in window || "Application Not Responding: System UI" in window)
                    shell("input keyevent KEYCODE_BACK")
                shell("input keyevent KEYCODE_HOME")
                shell("am start -W -n ${activity.packageName}/app.jiujian.MainActivity")
            } else {
                ui.runOnIdle {
                    activity.startActivity(Intent(activity,MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
            }
            try {
                ui.waitUntil(15000) { ui.runOnUiThread { activity.hasWindowFocus() } }
            } catch (error: ComposeTimeoutException) {
                if (ci) throw AssertionError("Contact window still lacks focus. ${focus()}",error)
                throw error
            }
            await("记录互动")
        }
        fun awaitCopy(value: String) {
            // Compose can be idle before Android restores foreground clipboard access.
            var result: ClipData? = null
            ui.waitUntil(15000) {
                result = clipboard.primaryClip
                result?.getItemAt(0)?.text?.toString() == value
            }
            val clip = requireNotNull(result)
            assertEquals(value,clip.getItemAt(0).text.toString())
            assertTrue(clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true)
        }
        try {
            ui.onNodeWithText("添加第一位联系人").performClick()
            ui.onAllNodes(hasSetTextAction())[0].performTextInput("顾言")
            ui.onNodeWithText("电话").performScrollTo().performTextInput("2025550136")
            ui.onNodeWithText("微信号").performScrollTo().performTextInput("demo_invalid_test_account")
            ui.onNodeWithText("QQ 号").performScrollTo().performTextInput("999999999999")
            ui.onNodeWithText("保存").performClick()
            await("记录互动")
            ui.onNodeWithContentDescription("拨打电话").assertExists()
            ui.onNodeWithText("demo_invalid_test_account").assertHasClickAction()
            ui.onNodeWithText("999999999999").assertHasClickAction()
            // No Tencent clients on the test emulator. Exercise real failure UI and clipboard.
            awaitForeground()
            ui.onNodeWithText("demo_invalid_test_account").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
            awaitCopy("demo_invalid_test_account")
            ui.onNodeWithText("999999999999").performClick()
            await("仅复制QQ号")
            ui.onNodeWithText("无法打开会话链接",substring = true).assertExists()
            ui.onNodeWithText("仅复制QQ号").performClick()
            awaitCopy("999999999999")
            ui.onNodeWithContentDescription("微信联系选项").performClick()
            await("尝试直达会话")
            ui.onNode(isToggleable() and hasAnyAncestor(isDialog())).performClick()
            ui.onNodeWithText("关闭").performClick()
            ui.activityRule.scenario.recreate()
            await("记录互动")
            ui.onNodeWithText("demo_invalid_test_account").performClick()
            await("仅复制微信号")
            ui.onNodeWithText("无法打开会话链接",substring = true).assertExists()
            ui.onNodeWithText("关闭").performClick()
            ui.onNodeWithContentDescription("编辑资料").performClick()
            ui.onNodeWithText("QQ 号").performScrollTo().performTextClearance()
            ui.onNodeWithText("保存").performClick()
            await("记录互动")
            ui.onNodeWithText("999999999999").assertDoesNotExist()
            val book = vault.read().book
            assertEquals("demo_invalid_test_account",book.profiles().single().person.accounts().single().id)
            assertTrue(book.events.isEmpty())
        } finally {
            prefs.edit().clear().apply()
            vault.write(DeviceData())
        }
    }
}
