package app.jiujian

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LifecycleFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun await(text: String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun press(label: String) = ui.onNodeWithText(label).performScrollTo().performClick()

    @Test fun recreateWhileSavingFirstPerson() {
        await("添加第一位联系人")
        val journal = ui.activity.journal
        val vault = Vault(ui.activity)
        try {
            ui.onNodeWithText("添加第一位联系人").performClick()
            ui.onNodeWithText("姓名 *").performTextReplacement("Lin")
            // Stall the I/O thread at the real write boundary until the editor is re-created.
            synchronized(Vault::class.java) {
                ui.onNodeWithText("保存").assertIsEnabled().performClick()
                ui.waitUntil(5000) { journal.writing }
                ui.activityRule.scenario.recreate()
                await("新建联系人")
            }
            ui.waitUntil(15000) { !journal.writing }
            assertEquals("Lin",vault.read().book.profiles().single().person.name)
            await("记录互动")
            ui.onNodeWithText("新建联系人").assertDoesNotExist()
            ui.onNodeWithText("记录互动").performClick()
            ui.onNodeWithText("通话").performClick()
            synchronized(Vault::class.java) {
                ui.onNodeWithText("保存").assertIsEnabled().performClick()
                ui.waitUntil(5000) { journal.writing }
                ui.activityRule.scenario.recreate()
                await("新增记录")
            }
            ui.waitUntil(15000) { !journal.writing }
            await("联系前速览")
            ui.activityRule.scenario.recreate()
            await("联系前速览")
            val book = vault.read().book
            assertEquals(book.profiles().single().person.id,book.timeline().single().personId)
            assertEquals("通话",book.timeline().single().kind)
        } finally { vault.write(DeviceData()) }
    }

    @Test fun recreateDuringFeedbackAndPreview() {
        await("添加第一位联系人")
        val journal = ui.activity.journal
        val vault = Vault(ui.activity)
        val day = LocalDate.now().toEpochDay()
        val g = StrategyGoal("门店回访试点","确认合作意向",day,day+29)
        val field = "实际情况与经验（选填）"
        val note = "不方便引荐"
        fun checkDraft(stage: String) {
            assertSame("Journal changed at $stage",journal,ui.activity.journal)
            ui.runOnIdle {
                assertEquals("Draft changed at $stage",note,journal.feedbackDraft.value?.note)
            }
        }
        fun checkEditor(stage: String) {
            await(field)
            checkDraft(stage)
            ui.onNodeWithText(field).performScrollTo().assertIsDisplayed().assertTextContains(note)
        }
        try {
            ui.runOnIdle { journal.saveDesk(journal.data!!,StrategyDesk(listOf(g))) }
            await("每日军师简报")
            ui.onNodeWithText(g.title).performClick()
            await("目标详情")
            press("记录实际结果")
            press("本次被拒")
            ui.onNodeWithText(field).performScrollTo().performTextInput(note)
            // Synchronize with Compose before destroying the Activity. Check the original
            // draft and the rendered value independently at every transition.
            checkEditor("before recreation")
            ui.activityRule.scenario.recreate()
            checkEditor("after recreation")
            press("预览调整")
            await("核对计划变化")
            checkDraft("before preview recreation")
            ui.onNodeWithText(note).assertExists()
            ui.activityRule.scenario.recreate()
            await("核对计划变化")
            checkDraft("after preview recreation")
            ui.onNodeWithText(note).assertExists()
            ui.onNodeWithContentDescription("返回").performClick()
            checkEditor("after returning from preview")
            assertTrue(vault.read().strategy.goals.single().history.isEmpty())
            press("预览调整")
            await("核对计划变化")
            press("确认采纳")
            ui.waitUntil(15000) { journal.data?.strategy?.goals?.singleOrNull()?.history?.size == 1 }
            ui.runOnIdle { assertNull(journal.feedbackDraft.value) }
            assertEquals(note,vault.read().strategy.goals.single().history.single().detail)
        } finally { vault.write(DeviceData()) }
    }
}
