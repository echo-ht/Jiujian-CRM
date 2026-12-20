package app.jiujian

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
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

class StrategyFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun awaitStep(step: String, condition: () -> Boolean) {
        try {
            ui.waitUntil(15000,condition)
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError("Timed out at $step",timeout)
        }
    }

    private fun await(text: String) {
        awaitStep("show $text") { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun press(label: String) = ui.onNodeWithText(label).performScrollTo().performClick()
    private fun back() = ui.onNodeWithContentDescription("返回").performClick()
    private fun snapshot(name: String) {
        val dir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        File(dir,"$name.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)
        }
    }

    @Test fun createOfflineGoalReviewReopenAndDeleteWithoutCreatingContacts() {
        await("添加第一位联系人")
        val activity = ui.activity
        val vault = Vault(activity)
        val journal = activity.journal
        try {
            ui.onNodeWithText("谋士").performClick()
            await("新建目标")
            ui.onNodeWithText("新建目标").performClick()
            ui.onNodeWithText("想办成什么事").performTextInput("签下首个门店试点")
            ui.onNodeWithText("怎样算办成（选填）").performTextInput("确认合作并收到首款")
            press("创建并查看计划")
            await("目标详情")
            snapshot("strategy-goal")
            press("周期")
            snapshot("strategy-cycle")
            press("行动")
            press("先演练")
            await("练习场景")
            back()
            await("目标详情")
            press("记录实际结果")
            press("达到阶段条件")
            press("预览调整")
            await("核对计划变化")
            assertEquals(0,vault.read().strategy.goals.single().stage)
            press("确认采纳")
            ui.waitUntil(15000) { journal.data?.strategy?.goals?.singleOrNull()?.stage == 1 }
            back()
            await("全部目标")
            back()
            await("添加第一位联系人")
            ui.activityRule.scenario.recreate()
            await("添加第一位联系人")
            ui.onNodeWithText("谋士").performClick()
            await("签下首个门店试点")
            ui.onNodeWithText("签下首个门店试点").performClick()
            press("记忆")
            ui.onNodeWithText("达到阶段条件",substring = true).assertExists()
            press("删除目标与记忆")
            ui.onNodeWithText("确认").performClick()
            ui.waitUntil(15000) { journal.data?.strategy?.goals?.isEmpty() == true }
            val saved = vault.read()
            assertTrue(saved.strategy.goals.isEmpty())
            assertEquals(Book(),saved.book)
        } finally { vault.write(DeviceData()) }
    }

    @Test fun onRefusalReplanIndependentlyAndShowTheNewBrief() {
        await("添加第一位联系人")
        val activity = ui.activity
        val vault = Vault(activity)
        val journal = activity.journal
        val person = Person(name = "顾言",offers = listOf("门店培训"))
        val day = LocalDate.now().toEpochDay()
        val g = StrategyGoal("门店回访试点","确认合作意向",day,day+29,contact = person.id)
        try {
            ui.runOnIdle { journal.edit({ it.save(person) }) {} }
            awaitStep("save contact") { !journal.writing && journal.data?.book?.people?.size == 1 }
            ui.runOnIdle { journal.saveDesk(journal.data!!,StrategyDesk(listOf(g))) }
            await("每日军师简报")
            snapshot("strategy-digest")
            ui.onNodeWithText(g.title).performClick()
            await("目标详情")
            press("路径")
            ui.onNodeWithText("当前协助人 · 顾言").assertExists()
            snapshot("strategy-path")
            press("行动")
            press("记录实际结果")
            press("本次被拒")
            val field = "实际情况与经验（选填）"
            // The recreation test covers keyboard input. Here set the complete response
            // without moving the preview button under an opening software keyboard.
            ui.onNodeWithText(field).performScrollTo().performTextReplacement("不方便引荐")
            ui.onNodeWithText(field).assertTextContains("不方便引荐")
            ui.runOnIdle {
                assertEquals(Outcome.DECLINE,journal.feedbackDraft.value?.result)
                assertEquals("不方便引荐",journal.feedbackDraft.value?.note)
            }
            press("预览调整")
            await("核对计划变化")
            ui.onNodeWithText("不方便引荐").assertExists()
            back()
            await(field)
            ui.onNodeWithText(field).assertTextContains("不方便引荐")
            press("预览调整")
            await("核对计划变化")
            ui.onNodeWithText("顾言 → 独立推进").assertExists()
            snapshot("strategy-replan")
            assertEquals(person.id,vault.read().strategy.goals.single().contact)
            press("确认采纳")
            awaitStep("persist independent plan") {
                !journal.writing && journal.data?.strategy?.goals?.singleOrNull()?.contact == ""
            }
            await("目标详情")
            val saved = vault.read()
            val revised = saved.strategy.goals.single()
            assertTrue(person.id in revised.refused)
            assertTrue(saved.book.events.isEmpty())
            press("路径")
            ui.onNodeWithText("选择此人").assertDoesNotExist()
            back()
            await("每日军师简报")
            ui.onNodeWithText(revised.current.action).assertExists()
        } finally { vault.write(DeviceData()) }
    }

    @Test fun challengeThenCompareAndDraftOnlyOneSelectedAction() {
        await("添加第一位联系人")
        val activity = ui.activity
        val today = LocalDate.now()
        val day = today.toEpochDay()
        val goal = StrategyGoal("签下首个付费试点","收到首款",day,day+29,limits = "底价三千")
        val desk = StrategyDesk(listOf(goal))
        val config = AssistantConfig(true,OPENAI_BASE,"demo")
        val sent = mutableListOf<StrategyQuery>()
        val saved = mutableListOf<StrategyGoal>()
        ui.runOnIdle {
            activity.setContent {
                MaterialTheme(colorScheme = daylight) {
                    Surface(color = daylight.background) {
                        Column(Modifier.fillMaxSize()) {
                            val session = remember { CounselSession() }
                            val index = remember { StrategyIndex(Book(),desk,day) }
                            GoalBoard(goal,index,desk,session,config,today,false,{},{},{},{ g,_ -> saved.add(g) },{}) { _,q ->
                                sent.add(q)
                                val a = StrategyOption("谁有权决定？",Milestone("先确认审批人","拿到审批流程"),
                                    "降低沟通成本","目前没有预算","意向不代表承诺","可能还在比较，先确认预算","转向其他门店")
                                if (q.mode == Counsel.CHALLENGE) CounselReply("看材料","还没同意引荐。",listOf(a))
                                else CounselReply("首款","优先核实审批人。",listOf(a.copy(title = q.options[0]),
                                    a.copy(title = q.options[1],move = Milestone("筛选新门店","确认公开入口"))))
                            }
                        }
                    }
                }
            }
        }
        press("反方谋士")
        ui.onNodeWithText("对方知道的情况").performScrollTo().performTextInput("朋友只答应看材料")
        press("确认发送并分析")
        await("判断与未知")
        snapshot("strategy-challenge")
        press("带入局势推演")
        await("选择 A")
        assertTrue(saved.isEmpty())
        press("确认发送并分析")
        await("判断与未知")
        snapshot("strategy-compare")
        assertTrue(sent.none { "底价三千" in it.payload })
        assertTrue("意向不代表承诺" in sent.last().payload)
        ui.onAllNodesWithText("采用这个选择")[1].performScrollTo().performClick()
        press("预览调整")
        assertTrue(saved.isEmpty())
        press("确认采纳")
        ui.runOnIdle {
            assertEquals("筛选新门店",saved.single().current.action)
            assertEquals(0,saved.single().stage)
            assertTrue(saved.single().history.none { it.kind == Outcome.PASS.label })
        }
    }
    private fun screen(content: @androidx.compose.runtime.Composable () -> Unit) {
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

    @Test fun deeperSearchPreviewsContactAndRecallsOlderEvidenceWithoutSendingIt() {
        val today = LocalDate.now()
        val day = today.toEpochDay()
        val p = Person(name = "顾言",notes = "私密备注")
        val old = Encounter(personId = p.id,day = day-40,kind = "通话",note = "负责商场连锁培训")
        var book = Book().save(p).record(old)
        repeat(8) { book = book.record(old.copy(id = uid(),day = day-it,note = "闲聊")) }
        val goal = StrategyGoal("门店试点","收到首款",day,day+10)
        val desk = StrategyDesk(listOf(goal))
        val index = StrategyIndex(book,desk,day)
        val saved = mutableListOf<StrategyGoal>()
        screen {
            GoalBoard(goal,index,desk,remember { CounselSession() },AssistantConfig(true,OPENAI_BASE,"demo"),
                today,false,{},{},{},{ g,_ -> saved.add(g) },{})
        }
        press("路径")
        press("深搜人脉")
        await(old.note)
        ui.onNodeWithText("私密备注").assertDoesNotExist()
        snapshot("strategy-search")
        press("预览外部向量重排")
        ui.onNodeWithText("片段 1 · 最多 360 字").assertTextContains(old.note)
        back()
        press("预览选择此人")
        ui.onNodeWithText("独立推进 → 顾言").assertExists()
        assertTrue(saved.isEmpty())
        press("确认采纳")
        ui.runOnIdle { assertEquals(p.id,saved.single().contact) }
    }

    @Test fun analysisOnlyTakesSelectedOriginalAndCheckedChannel() {
        val day = LocalDate.now().toEpochDay()
        val checked = PublicChannel("报名简章","https://example.org/apply",day,day)
        val unchecked = PublicChannel("其他入口","https://example.org/new",day)
        val p = Person(name = "顾言")
        val note = "有连锁经营经验"
        val book = Book().save(p).record(Encounter(personId = p.id,day = day-8,kind = "通话",note = note))
        val g = StrategyGoal("门店试点","试用",day,day+10,contact = p.id,channels = listOf(checked,unchecked))
        val index = StrategyIndex(book,StrategyDesk(listOf(g)),day)
        val session = CounselSession()
        screen {
            CounselScreen(Counsel.PLAN,AssistantConfig(),g.title,g,index,{},{},{},{ _,_ -> },session)
        }
        ui.onNodeWithText("加入来源 · 其他入口").assertDoesNotExist()
        press("检索记忆")
        await(note)
        press("加入分析草稿")
        press("加入来源 · 报名简章")
        ui.runOnIdle {
            assertTrue(session.draft!!.contains(note))
            assertTrue(session.draft!!.contains(checked.url))
            assertFalse(session.draft!!.contains(unchecked.url))
        }
    }

    @Test fun researchNeedsAnExplicitPublicQueryAndCheck() {
        val day = LocalDate.now().toEpochDay()
        val g = StrategyGoal("私密目标","完成",day,day+30,limits = "底线")
        val c = PublicChannel("公开招募简章","https://example.org/apply",day)
        val requests = mutableListOf<String>()
        val saved = mutableListOf<PublicChannel>()
        screen {
            ChannelScreen(g,day,AssistantConfig(true,OPENAI_BASE,"demo"),{},{},{ items,_ -> saved.addAll(items) }) { _,query,_ ->
                requests.add(query)
                listOf(ChannelHit(c,"查看官网的申请条件和受理期限。"))
            }
        }
        ui.onNodeWithText("确认联网查询").assertIsNotEnabled()
        ui.onNodeWithText("公开查询词").performTextInput("零售协会 公开招募")
        press("确认联网查询")
        await(c.title)
        ui.onNodeWithText("查看原文 · example.org").performScrollTo()
        snapshot("strategy-channels")
        press("收藏到此目标")
        ui.runOnIdle {
            assertEquals(listOf("零售协会 公开招募"),requests)
            assertNull(saved.single().verified)
        }
    }

    @Test fun memoryPreviewNeedsDecisionAndPreservesLocalBudget() {
        val day = LocalDate.now().toEpochDay()
        val g = StrategyGoal("门店试点","合作",day,day+20,limits = "本机秘密")
        val config = Cloud(url = "https://example.org/",user = "test",secret = "demo",password = "only-for-test")
        val a = DeviceData(config = config,synced = 1,strategy = StrategyDesk(listOf(g.result(Outcome.WAIT,day,"还在等答复"))))
        val b = StrategyDesk(listOf(g.result(Outcome.PASS,day,"已收到确认"))).shared()
        val results = mutableListOf<DeviceData>()
        screen {
            MemorySyncScreen(a,false,{}) { preview,choices,done ->
                if (preview == null) done(MemoryPreview(a,b,null,null))
                else results.add(preview.resolve(choices))
            }
        }
        press("读取云端并预览")
        ui.onNodeWithText("确认合并并同步").assertIsNotEnabled()
        ui.onNodeWithText("本机秘密",substring = true).assertDoesNotExist()
        press("保留云端")
        ui.onNodeWithText("确认合并并同步").performScrollTo()
        snapshot("strategy-sync")
        assertTrue(results.isEmpty())
        press("确认合并并同步")
        ui.runOnIdle {
            val merged = results.single().strategy.goals.single()
            assertEquals(1,merged.stage)
            assertEquals(g.limits,merged.limits)
        }
    }

    @Test fun handPickedSemanticSearchOnlySendsReviewedClips() {
        val today = LocalDate.now().toEpochDay()
        val g = StrategyGoal("寻找婚礼摄影","拿到样片",today,today+10)
        val a = Person(name = "顾言",offers = listOf("活动跟拍"))
        val b = Person(name = "林夏",offers = listOf("朋友的私密信息"))
        val index = StrategyIndex(Book().save(a).save(b),StrategyDesk(listOf(g)),today)
        val sent = mutableListOf<String>()
        val picked = mutableListOf<String>()
        screen {
            EvidenceScreen(index,g,true,AssistantConfig(true,OPENAI_BASE,"demo"),{},{ _,_,query,clips ->
                assertEquals(g.title,query)
                sent.addAll(clips)
                listOf(0.9)
            }) { picked.add(it.owner) }
        }
        await("自选资料做向量检索")
        press("自选资料做向量检索")
        ui.onNodeWithText("活动跟拍").performClick()
        ui.onNodeWithText("朋友的私密信息").performClick()
        ui.onNodeWithText("预览所选片段 · 2").assertIsDisplayed().performClick()
        ui.onNodeWithText("片段 2 · 最多 360 字").performScrollTo().performTextClearance()
        ui.onNodeWithText("片段 1 · 最多 360 字").performScrollTo().performTextReplacement("现场拍摄")
        assertTrue(sent.isEmpty())
        snapshot("strategy-vectors")
        press("确认发送并重排")
        await("恢复本机排序")
        ui.onNodeWithText("活动跟拍").assertExists()
        ui.onNodeWithText("朋友的私密信息").assertDoesNotExist()
        press("预览选择此人")
        ui.runOnIdle {
            assertEquals(listOf("现场拍摄"),sent)
            assertEquals(listOf(a.id),picked)
        }
    }

    @Test fun channelResultsSurviveBookmarkPreviewWithoutAnotherRequest() {
        val today = LocalDate.now()
        val day = today.toEpochDay()
        val g = StrategyGoal("门店试点","确认试用",day,day+10)
        val desk = StrategyDesk(listOf(g))
        val session = ResearchSession("demo").apply {
            visible = true
            query = "公开报名"
            results = listOf(ChannelHit(PublicChannel("公开报名简章","https://example.org/apply",day),"查看原文"))
        }
        val index = StrategyIndex(Book(),desk,day)
        screen {
            GoalBoard(g,index,desk,remember { CounselSession() },AssistantConfig(true,OPENAI_BASE,"demo"),
                today,false,{},{},{},{ _,_ -> },{},session)
        }
        press("收藏到此目标")
        await("核对计划变化")
        back()
        ui.onNodeWithText("公开报名简章").assertExists()
        ui.onNodeWithText("公开查询词").assertTextContains("公开报名")
    }
}
