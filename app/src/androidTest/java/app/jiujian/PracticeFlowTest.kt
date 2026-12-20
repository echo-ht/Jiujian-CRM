package app.jiujian

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PracticeFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun await(text: String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun press(text: String) = ui.onNodeWithText(text).performClick()
    private fun scrollPress(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun snapshot(name: String) {
        val dir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        File(dir,"$name.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)
        }
    }

    @Test fun standalonePracticeNeedsNoContactOrCredentialsToSeeLocalTips() {
        await("添加第一位联系人")
        press("我的")
        scrollPress("对话演练")
        await("练习场景")
        press("请人帮忙")
        ui.onNodeWithText(scenes.first { it.name == "请人帮忙" }.opener).assertExists()
        scrollPress("配置 AI 助手")
        await("启用 AI 助手")
        ui.onNodeWithContentDescription("返回").performClick()
        await("练习场景")
        ui.onNodeWithContentDescription("返回").performClick()
        await("人脉管理")
    }

    @Test fun longReviewChoosesOriginalTurnsWithoutLosingDraft() {
        await("添加第一位联系人")
        val activity = ui.activity
        val sent = mutableListOf<PracticeRequest>()
        val config = AssistantConfig(true,"https://demo.example/chat/completions","demo")
        val initial = PracticePlan(customScene,goal="私".repeat(600),limits="底".repeat(600))
        ui.runOnIdle {
            activity.setContent {
                MaterialTheme(colorScheme = daylight) {
                    Column(Modifier.fillMaxSize()) {
                        PracticeScreen(config,null,{},{},initial) { _,r ->
                            sent.add(r)
                            if (r.review) Debrief(13,"我会","进展","优点","心理","其他","风险","改写","原因","计划","练习")
                            else Reaction("乙".repeat(190),"我会","心理","其他","风险","改写","原因")
                        }
                    }
                }
            }
        }
        scrollPress("进入练习")
        repeat(13) { i ->
            ui.onNode(hasSetTextAction()).performTextReplacement("我会到第$i 场"+"甲".repeat(180))
            press("预览这一轮")
            scrollPress("确认发送并模拟")
            await("结束并复盘")
        }
        ui.onNode(hasSetTextAction()).performTextReplacement("保留的草稿")
        press("结束并复盘")
        await("选择复盘轮次")
        assertEquals(13,sent.size)
        press("返回对话")
        ui.onNode(hasSetTextAction()).assertTextContains("保留的草稿")
        press("结束并复盘")
        ui.onNodeWithText("附上目标、底线和已勾选的私人备注").performScrollTo().performClick()
        ui.onNodeWithText("预览所选轮次",substring = true).performScrollTo().performClick()
        scrollPress("确认发送并复盘")
        await("演练复盘")
        assertEquals(14,sent.size)
        val r = sent.last()
        assertTrue(r.review && "第13轮" in r.text && "保留的草稿" !in r.text && "底底" !in r.text)
        assertEquals(1,r.lines.count { it.isNotBlank() })
        ui.onNodeWithText("本次分析 1 / 13 轮",substring = true).assertExists()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNode(hasSetTextAction()).assertTextContains("保留的草稿")
        press("查看复盘")
        scrollPress("从这一轮重练")
        ui.onNode(hasSetTextAction()).performTextReplacement("只修改重练稿")
        press("取消重练")
        ui.onNode(hasSetTextAction()).assertTextContains("保留的草稿")
    }

    @Test fun simulateReviseReviewAndRepeatWithoutWritingAnEncounter() {
        await("添加第一位联系人")
        val activity = ui.activity
        val vault = Vault(activity)
        val sent = mutableListOf<PracticeRequest>()
        val config = AssistantConfig(true,"https://demo.example/chat/completions","demo")
        val profile = PracticeSeed("顾言",Actor(relationship = "合作两年",traits = "谨慎",resources = "可以调配两名设计师",
            notes = "内部观察"),"近90天互动 2 次",false)
        ui.runOnIdle {
            activity.setContent {
                MaterialTheme(colorScheme = daylight) {
                    Surface {
                        Column(Modifier.fillMaxSize()) {
                            PracticeScreen(config,profile,{},{}) { _,request ->
                                sent.add(request)
                                when {
                                    request.review -> Debrief(1,"先确认","从抢时间转向确认范围，明确了第一步。",
                                        "先询问可交付范围，让对方有表达顾虑的空间。",
                                        "表明愿意分阶段推进，可能减轻被迫承诺的压力。",
                                        "对方也可能只是暂时没有排期，需要再确认。",
                                        "未核实验收人就确定交付日，容易产生返工。",
                                        "周五先看一版草图，谁来确认方向？","将时间和验收边界放在一起。",
                                        "先问优先级，等对方确认后再定时间。","下一次先复述对方的顾虑，再提一个开放式问题。")
                                    sent.size == 1 -> throw AssistantError("模拟网络中断")
                                    else -> Reaction(if (sent.size == 2) "周五太赶了，需求还没确定。" else "周五可以先看草图，细节下周补。",request.lines.last(),
                                        "把截止时间说成既定安排，可能让对方觉得没有选择。",
                                        "对方也可能只是在提醒你先确认范围。","不要替对方承诺排期。",
                                        "先确认一下，周五能看到哪部分？","把硬性要求换成协商，便于对方提出可行方案。")
                                }
                            }
                        }
                    }
                }
            }
        }
        await("练习场景")
        press("自定义")
        ui.onNodeWithText("场景名称（选填）").performScrollTo().performTextInput("项目交付")
        snapshot("practice-setup")
        ui.onNodeWithText("资源与决定权").performScrollTo().assertTextContains("可以调配两名设计师")
        ui.onNodeWithText("将这段备注作为我的观察发给 AI").performScrollTo()
        snapshot("practice-actor")
        scrollPress("＋ 添加角色")
        ui.onNodeWithText("角色 2").assertExists()
        scrollPress("进入练习")
        await("我的开场")
        ui.onNode(hasSetTextAction()).performTextInput("周五一定得交。")
        press("预览这一轮")
        await("发送前核对")
        assertTrue(sent.isEmpty())
        scrollPress("确认发送并模拟")
        await("模拟网络中断")
        scrollPress("确认发送并模拟")
        await("重说这句")
        assertEquals(sent[0],sent[1])
        assertFalse("内部观察" in sent[0].text || "顾言" in sent[0].text)
        assertTrue("可以调配两名设计师" in sent[0].text)
        snapshot("practice-chat")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("用这个说法重练"))
        scrollPress("用这个说法重练")
        await("重练第 1 轮")
        press("预览这一轮")
        scrollPress("确认发送并模拟")
        await("重说这句")
        assertFalse("一定得交" in sent.last().text)
        ui.onNode(hasSetTextAction()).performTextInput("那么草图谁来确认？")
        press("预览这一轮")
        scrollPress("确认发送并模拟")
        await("结束并复盘")
        press("结束并复盘")
        scrollPress("确认发送并复盘")
        await("演练复盘")
        assertTrue(sent.last().review)
        assertEquals(2,sent.last().lines.size)
        assertFalse("一定得交" in sent.last().text)
        snapshot("practice-review")
        ui.onNodeWithContentDescription("返回").performClick()
        press("查看复盘")
        assertEquals(5,sent.size)
        scrollPress("从这一轮重练")
        await("重练第 1 轮")
        ui.onNode(hasSetTextAction()).assertTextContains("周五先看一版草图，谁来确认方向？")
        press("取消重练")
        press("查看复盘")
        scrollPress("清空并重新练习")
        await("练习场景")
        assertTrue(vault.read().book.events.isEmpty())
        assertEquals(5,sent.size)
    }
}
