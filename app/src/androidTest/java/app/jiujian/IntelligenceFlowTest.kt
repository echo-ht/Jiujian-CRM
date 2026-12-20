package app.jiujian

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class IntelligenceFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val today = LocalDate.now()
    private val day = today.toEpochDay()
    private val person = Person(name = "顾言")
    private val book = Book().save(person)
    private val goal = StrategyGoal("签下门店试点","签约并收到首款",day,day+29,contact = person.id,limits = "最低三千")
    private val desk = StrategyDesk(listOf(goal)).startWatching(book,day)
    private val index = StrategyIndex(book,desk,day)
    private val config = AssistantConfig(true,OPENAI_BASE,"demo")

    private fun await(text: String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun press(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun choose(text: String,i: Int) = ui.onAllNodesWithText(text)[i].performScrollTo().performClick()
    private fun fill(label: String,text: String) =
        ui.onNodeWithText(label).performScrollTo().performTextReplacement(text)
    private fun capture(name: String) {
        val dir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        File(dir,"strategy-$name.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)
        }
    }

    private fun screen(content: @Composable () -> Unit) {
        await("添加第一位联系人")
        val activity = ui.activity
        ui.runOnIdle {
            activity.setContent {
                MaterialTheme(colorScheme = daylight) {
                    Surface(color = daylight.background) {
                        Column(Modifier.fillMaxSize()) { content() }
                    }
                }
            }
        }
    }

    @Test fun savePersonalStrengthAndLessonAcrossRestartThenDeleteSource() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.activity.journal
        val first = goal.copy(contact = "").result(Outcome.PASS,day,"已经同意演示")
        try {
            ui.runOnIdle { journal.saveDesk(journal.data!!,StrategyDesk(listOf(first))) }
            // Passing a stage moves its check-in into the future, so today has no digest.
            ui.waitUntil(15000) { !journal.writing && journal.data?.strategy?.goals?.singleOrNull() == first }
            ui.onNodeWithText("谋士").performClick()
            await("我的长期记忆")
            ui.onNodeWithText("我的长期记忆").performClick()
            fill("擅长的事","把技术方案讲清楚")
            fill("沟通习惯","先发一页材料")
            press("保存个人偏好")
            await(first.title)
            ui.onNodeWithText(first.title).performClick()
            press("记忆")
            press("提炼经验")
            fill("什么情况下适用","门店试点")
            fill("下次怎么做，为什么","先演示已有能力，再决定是否定制")
            ui.activityRule.scenario.recreate()
            await("确认跨目标复用")
            ui.onNodeWithText("什么情况下适用").assertTextContains("门店试点")
            ui.onNodeWithText("下次怎么做，为什么").assertTextContains("先演示已有能力，再决定是否定制")
            capture("lesson")
            press("确认跨目标复用")
            ui.waitUntil(15000) { !journal.writing && journal.data?.strategy?.wisdom?.lessons?.size == 1 }
            await("编辑已确认经验")
            ui.runOnIdle { assertNull(journal.lessonDraft.value) }
            ui.activityRule.scenario.recreate()
            ui.waitForIdle()
            val saved = vault.read().strategy
            assertEquals("把技术方案讲清楚",saved.wisdom.profile.strengths)
            assertEquals(1,saved.wisdom.lessons.size)
            ui.runOnIdle { journal.saveDesk(journal.data!!,saved.remove(first)) }
            ui.waitUntil(15000) { journal.data?.strategy?.goals?.isEmpty() == true }
            assertTrue(vault.read().strategy.wisdom.lessons.isEmpty())
        } finally { vault.write(DeviceData()) }
    }

    @Test fun offersReviewedLessonWithoutOriginalAndKeepsItOutOfTheOtherRole() {
        val previous = goal.copy(id = uid()).result(Outcome.PASS,day,"未授权原文")
        val memory = Wisdom(SelfProfile("产品演示")).put(previous,0,LessonType.WORKED,"连锁试点","先演示后定制")
        val d = StrategyDesk(listOf(previous,goal),wisdom = memory)
        val session = CounselSession()
        val sources = StrategyIndex(book,d,day)
        screen {
            CounselScreen(Counsel.OPTIONS,config,goal.title,goal,sources,{},{},{},{ _,_ -> },session)
        }
        ui.onNodeWithText("可选依据 · 仅在本机查看").assertDoesNotExist()
        press("加入这条经验")
        ui.runOnIdle {
            assertTrue("先演示后定制" in session.draft!!)
            assertFalse("未授权原文" in session.draft!!)
            assertFalse("产品演示" in session.draft!!)
        }
        ui.onNodeWithText("长期记忆 · 按需加入").performScrollTo()
        capture("memory")
    }

    @Test fun newFeedbackCreatesReviewableShiftAndNoSilentEdits() {
        val updated = book.record(Encounter(personId = person.id,day = day,kind = "其他",
            category = Category.NOTE,note = FEEDBACK+"我主动 · 提出改期"))
        val changed = StrategyIndex(updated,desk,day)
        val saved = mutableListOf<StrategyGoal>()
        val marked = mutableListOf<StrategyDesk>()
        screen {
            GoalBoard(goal,changed,desk,remember { CounselSession() },config,today,false,{},{},{},
                { g,_ -> saved.add(g) },{},updateDesk = { d,done -> marked.add(d); done() })
        }
        await("原时间可能有变")
        capture("signal")
        press("预览调整建议")
        await("核对计划变化")
        assertTrue(saved.isEmpty())
        ui.onNodeWithContentDescription("返回").performClick()
        press("这些变化已看过")
        ui.runOnIdle {
            val seen = marked.single()
            assertTrue(Situation(StrategyIndex(updated,seen,day),goal).shifts.isEmpty())
            assertEquals(goal,seen.goals.single())
        }
        press("预览调整建议")
        press("确认采纳")
        ui.runOnIdle { assertTrue("新时间" in saved.single().current.action) }
    }

    @Test fun simulateTwoRolesRetryThenRewindAndOnlyAdoptOneAction() {
        val sent = mutableListOf<StrategyQuery>()
        val saved = mutableListOf<StrategyGoal>()
        val seed = StrategyOption("先看演示",Milestone("发送一页通用材料","确认阅读范围"),
            "低成本核实意向","准备一小时","可能不回复","是否提出具体问题","走公开报名")
        val opening = CounselReply("门店试点","先确认决策权，不承诺免费定制。",listOf(seed,
            seed.copy(title = "小范围付费试点"),seed.copy(title = "公开征集")),
            Lenses("可能担心效果，也可能尚无预算。","以演示换取明确反馈。","双方都有备选。","保留拒绝的余地。"))
        screen {
            GoalBoard(goal,index,desk,remember { CounselSession() },config,today,false,{},{},{},
                { g,_ -> saved.add(g) },{}) { _,q ->
                sent.add(q)
                if (q.mode == Counsel.OPTIONS) opening else {
                    if (sent.size == 2) throw AssistantError("本轮超时，请重试")
                    CounselReply(if (q.turns.size == 1) "看材料" else "收到报价","两种可能，仍需验证。",listOf(
                        seed.copy(title = "愿意试用",move = Milestone("先确认试用期","确认时间")),
                        seed.copy(title = "婉拒",move = Milestone("改查公开渠道","核实入口"))))
                }
            }
        }
        press("三策会诊")
        fill("本次分析材料","门店试点 · 内部观察")
        press("确认发送并分析")
        await("四个角度")
        capture("options")
        choose("推演对方反应",0)
        ui.onNodeWithText("确认发送并分析").assertIsNotEnabled()
        fill("对方知道的情况","好")
        ui.onNodeWithText("确认发送并分析").assertIsNotEnabled()
        fill("本轮角色","店长")
        fill("我方拟行动","仅给店长的折扣")
        fill("对方知道的情况","旧角色私有资料")
        fill("本轮角色","门店负责人")
        ui.onNodeWithText("确认发送并分析").assertIsNotEnabled()
        fill("我方拟行动","发送一页通用材料")
        fill("对方知道的情况","对方只答应看材料")
        press("确认发送并分析")
        await("本轮超时，请重试")
        press("确认发送并分析")
        await("模拟路径 · 未发生")
        choose("沿这条继续推演",0)
        fill("本轮角色","采购审批人")
        ui.onNodeWithText("确认发送并分析").assertIsNotEnabled()
        fill("我方拟行动","确认预算")
        fill("对方知道的情况","采购方只收到报价")
        press("确认发送并分析")
        await("多轮推演 · 第 2 轮")
        await("模拟路径 · 未发生")
        capture("rounds")
        press("查看完整模拟路径")
        ui.onNodeWithText("本轮角色 · 门店负责人",substring = true).assertExists()
        press("收起模拟路径")
        press("回到上一轮换个选择")
        await("多轮推演 · 第 1 轮")
        assertTrue(saved.isEmpty())
        choose("采用这个选择",1)
        press("预览调整")
        press("确认采纳")
        ui.runOnIdle {
            assertEquals(4,sent.size)
            assertEquals(sent[1],sent[2])
            assertEquals(listOf("门店负责人","采购审批人"),sent.last().turns.map { it.actor })
            assertTrue(sent.drop(1).none { "旧角色私有资料" in it.payload || "仅给店长的折扣" in it.payload })
            assertTrue(sent.drop(1).none { "内部观察" in it.payload })
            assertTrue(sent.drop(1).none { "先看演示" in it.payload })
            assertFalse("对方只答应看材料" in sent.last().payload)
            assertFalse("门店负责人" in sent.last().payload)
            assertFalse("愿意试用" in sent.last().payload)
            assertEquals("改查公开渠道",saved.single().current.action)
            assertFalse(saved.single().history.any { it.real() })
        }
    }

    @Test fun failedLessonWritePreservesDraftAndRetryStaysOnMemory() {
        val first = goal.result(Outcome.PASS,day,"已经同意演示")
        val d = desk.put(first,goal.revision)
        var date by mutableStateOf(today)
        val retained = mutableStateOf<LessonDraft?>(null)
        val attempts = mutableListOf<Lesson>()
        screen {
            key(date) {
                val index = StrategyIndex(book,d,date.toEpochDay())
                GoalBoard(first,index,d,remember { CounselSession() },config,date,false,{},{},{},{ _,_ -> },{},
                    lessonDraft = retained,updateDesk = { candidate,done ->
                        attempts.add(candidate.wisdom.lessons.single())
                        if (attempts.size == 2) done()
                    })
            }
        }
        press("记忆")
        press("提炼经验")
        fill("什么情况下适用","门店试点")
        fill("下次怎么做，为什么","先约时间")
        press("确认跨目标复用")
        ui.runOnIdle { date = today.plusDays(1) }
        ui.onNodeWithText("什么情况下适用").assertTextContains("门店试点")
        ui.onNodeWithText("下次怎么做，为什么").assertTextContains("先约时间")
        press("确认跨目标复用")
        await("目标详情")
        ui.onNodeWithText("提炼经验").assertExists()
        ui.runOnIdle { assertEquals(2,attempts.size); assertEquals(attempts.first(),attempts.last()) }
    }

    @Test fun adoptionFromAnalysisReviewsOnlyTheOriginEvenAfterPreviewBack() {
        val b = book.record(Encounter(personId = person.id,day = day,kind = "其他",
            category = Category.NOTE,note = FEEDBACK+"我主动 · 提出改期"))
            .record(Encounter(personId = person.id,day = day,kind = "通话",note = "另一次互动"))
        val i = StrategyIndex(b,desk,day)
        val saved = mutableListOf<StrategyDesk>()
        val seed = StrategyOption("先核实",Milestone("核实改期","收到确认"),"节约时间","半小时","落空","时间确认","撤回")
        screen {
            GoalBoard(goal,i,desk,remember { CounselSession() },config,today,false,{},{},{},
                { _,_ -> error("应保留变化来源") },{},saveShift = { next,origin ->
                    saved.add(desk.put(next,goal.revision).reviewed(i,next,origin))
                }) { _,_ -> CounselReply("改期","先核实",listOf(seed,seed,seed)) }
        }
        choose("结合变化分析",0)
        press("确认发送并分析")
        await("判断与未知")
        choose("采用这个选择",0)
        press("预览调整")
        ui.onNodeWithContentDescription("返回").performClick()
        assertTrue(saved.isEmpty())
        press("预览调整")
        press("确认采纳")
        ui.runOnIdle {
            val result = saved.single()
            val next = result.goals.single()
            assertEquals("核实改期",next.current.action)
            assertEquals(ShiftSource.TALK,Situation(StrategyIndex(b,result,day),next).shifts.single().origin)
        }
    }
}
