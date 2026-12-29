package app.jiujian

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class RelationshipFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun await(text: String) {
        ui.waitUntil(20000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun press(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun capture(name: String) {
        val dir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        File(dir,"$name.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)
        }
    }

    @Test fun shareImageReadsOnlyOnConfirmationAndKeepsUnsavedTextInMemory() {
        await("添加第一位联系人")
        val activity = ui.activity
        val resolver = activity.contentResolver
        val image = Intent(activity,MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("image/png")
        assertNull(sharedScreenshot(image.putExtra(Intent.EXTRA_STREAM,Uri.parse("file:///data/example.png"))))
        if (android.os.Build.VERSION.SDK_INT < 29) return
        val uri = requireNotNull(resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put("_display_name","jj-test-${uid()}.png")
                put("mime_type","image/png")
                put("is_pending",1)
            }))
        try {
            val bitmap = Bitmap.createBitmap(1100,640,Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.WHITE)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 80f }
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawText("明天发送报价",50f,180f,paint)
            canvas.drawText("13812345678",50f,360f,paint)
            requireNotNull(resolver.openOutputStream(uri)).use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
            image.putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ui.runOnIdle { activity.startActivity(image) }
            await("识别分享的截图")
            ui.runOnIdle { assertEquals("",activity.inbox.session!!.text) }
            press("识别分享的截图")
            ui.waitUntil(30000) { activity.inbox.session?.text?.filter(Char::isDigit)?.contains("13812345678") == true }
            ui.activityRule.scenario.recreate()
            await("核对或粘贴聊天文字")
            assertTrue(ui.activity.inbox.session!!.text.filter(Char::isDigit).contains("13812345678"))
            assertTrue(Vault(ui.activity).read().book.events.isEmpty())
            ui.onNodeWithContentDescription("返回").performClick()
            await("放弃这份草稿？")
            ui.onNodeWithText("确认").performClick()
            await("添加第一位联系人")
            assertNull(ui.activity.inbox.session)
        } finally { resolver.delete(uri,null,null) }
    }

    @Test fun reviewedIntakeCreatesOnlySelectedRecordsAndSupportsVerifiedProfile() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.activity.journal
        try {
            ui.onNodeWithText("新建").performClick()
            await("聊天截图录入")
            press("聊天截图录入")
            await("核对或粘贴聊天文字")
            val paste = "我：周五交付\n"+"甲：好啊。\n".repeat(5500)+"甲：计划取消了，请不要再联系。"
            ui.onNodeWithText("核对或粘贴聊天文字").performTextReplacement(paste)
            ui.onNodeWithText("本机整理").assertIsNotEnabled()
            ui.onNodeWithText("已保留全部",substring = true).assertExists()
            ui.runOnIdle { assertEquals(paste,ui.activity.inbox.session!!.text) }
            ui.onNodeWithText("核对或粘贴聊天文字")
                .performTextReplacement("张总：\n准备在深圳开分公司\n正在寻找办公室装修团队\n我：\n明天介绍一位设计师")
            press("本机整理")
            await("核对聊天记录")
            ui.onNodeWithText("确认并保存所选内容").assertIsNotEnabled()
            press("新建联系人")
            ui.onNodeWithText("新联系人姓名").assertTextContains("张总")
            press("保存对方近况")
            press("保存正在寻找")
            capture("chat-review")
            press("保存我答应的")
            ui.onNodeWithText("修改我答应的").performTextReplacement("明天引荐设计师")
            ui.onNodeWithContentDescription("返回").performClick()
            await("返回修改聊天文字？")
            ui.onNodeWithText("取消").performClick()
            ui.activityRule.scenario.recreate()
            await("核对聊天记录")
            assertTrue(vault.read().book.people.isEmpty())
            press("确认并保存所选内容")
            await("记录互动")
            val b = vault.read().book
            assertEquals(2,b.events.size)
            assertEquals(listOf("办公室装修团队"),b.people.values.single().needs)
            assertEquals("我答应的",b.events.values.single { it.pending }.kind)
            assertEquals("明天引荐设计师",b.events.values.single { it.pending }.note)
            val source = b.events.values.single { !it.pending }
            assertFalse("设计师" in source.note)
            press("动态人物档案")
            await("查看原文并整理")
            press("查看原文并整理")
            val field = "动态描述"
            val confirmed = "已确认在筹备深圳分公司"
            fun checkEditor(expected: String, stage: String) {
                await("核对人物动态")
                assertSame("Journal changed $stage",journal,ui.activity.journal)
                ui.runOnIdle {
                    assertEquals("Draft changed $stage",expected,journal.dossierDraft?.editing?.value?.text)
                }
                ui.onNodeWithText(field).performScrollTo().assertIsDisplayed().assertTextContains(expected)
            }
            // Let Compose apply each edit before destroying the Activity. Edit again after
            // recreation to catch stale callbacks that still update the original editor.
            for (note in listOf("待核实深圳分公司计划",confirmed)) {
                ui.onNodeWithText(field).performScrollTo().performTextReplacement(note)
                checkEditor(note,"before recreation")
                ui.activityRule.scenario.recreate()
                checkEditor(note,"after recreation")
                assertTrue(vault.read().strategy.wisdom.facts.isEmpty())
            }
            press("我已核实，保存为已确认")
            await("已确认")
            capture("dossier")
            val fact = vault.read().strategy.wisdom.facts.single()
            assertEquals(FactState.CONFIRMED,fact.state)
            assertEquals(confirmed,fact.text)
            press("核对与修改")
            press("标记为已过期")
            await("已过期")
            ui.runOnIdle { journal.edit({ it.record(source.copy(trashed = true)) }) {} }
            await("记录一次单人互动后，就能在这里回看变化。")
            assertTrue(vault.read().strategy.wisdom.facts.isEmpty())
        } finally { vault.write(DeviceData()) }
    }

    @Test fun todayIntroductionsCanBeDeferredAndRestoredWithoutSharingDetails() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.activity.journal
        val b = Book().save(Person(name = "顾言",needs = listOf("办公室装修团队"),phone = "2025550136"))
            .save(Person(name = "林溪",offers = listOf("商业空间设计")))
        try {
            ui.runOnIdle { journal.edit({ b }) {} }
            await("查看牵线机会")
            press("查看牵线机会")
            await("拟定引荐话术")
            capture("introductions")
            press("拟定引荐话术")
            await("先问需求方 · 顾言")
            ui.onNodeWithText("2025550136",substring = true).assertDoesNotExist()
            ui.onNodeWithText("办公室装修团队",substring = true).assertDoesNotExist()
            ui.onAllNodesWithText("征询草稿")[0].performScrollTo().performTextReplacement("需求方的修改")
            ui.onAllNodesWithText("征询草稿")[1].performScrollTo().performTextReplacement("提供方的修改")
            ui.activityRule.scenario.recreate()
            await("先问需求方 · 顾言")
            ui.onAllNodesWithText("征询草稿")[0].assertTextContains("需求方的修改")
            ui.onAllNodesWithText("征询草稿")[1].assertTextContains("提供方的修改")
            ui.onNodeWithContentDescription("返回").performClick()
            await("暂不考虑")
            press("暂不考虑")
            await("暂无匹配。可在联系人档案补充供需，或查看暂不考虑的组合。")
            assertEquals(1,vault.read().strategy.wisdom.dismissedMatches.size)
            press("查看暂不考虑")
            press("恢复推荐")
            await("暂无已隐藏的组合。")
            press("返回推荐")
            await("拟定引荐话术")
            assertTrue(vault.read().strategy.wisdom.dismissedMatches.isEmpty())
            assertEquals(b,vault.read().book)
        } finally { vault.write(DeviceData()) }
    }
}
