package app.jiujian

import androidx.activity.compose.setContent
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class JournalFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun await(label: String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun snapshot(name: String) {
        val dir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        File(dir, "$name.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun plansAndBirthdayInTodayView() {
        await("添加第一位联系人")
        val day = LocalDate.now()
        val vault = Vault(ui.activity)
        val p1 = Person(name = "顾言", tags = listOf("大学同学"), city = "上海", topics = "上次看的展览怎么样？", likes = "手冲咖啡，不吃香菜", firstDue = day.toEpochDay(), favorite = true)
        val p2 = Person(name = "沈知夏", company = "设计师", firstDue = day.toEpochDay()-2)
        val p3 = Person(name = "许明远", birthday = day.plusDays(2).toString().takeLast(5))
        val sample = Book().save(p1).save(p2).save(p3)
            .record(Encounter(personId = p2.id, day = day.toEpochDay()-16, kind = "见面", note = "下回一起去看展。"))
        val journal = ui.runOnIdle { androidx.lifecycle.ViewModelProvider(ui.activity)[Journal::class.java] }
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("该联系了")
            snapshot("today")
            ui.onNodeWithText("顾言").performClick()
            await("记录互动")
            snapshot("profile")
        } finally {
            vault.write(DeviceData())
        }
    }

    @Test fun addRecordReopenDeleteAndCheckKeystore() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        try {
            snapshot("welcome")
            ui.onNodeWithText("添加第一位联系人").performClick()
            ui.onNodeWithText("姓名 *").performTextReplacement("Lin")
            ui.onNodeWithText("姓名 *").assertTextContains("Lin")
            ui.onNodeWithText("保存").assertIsDisplayed().assertIsEnabled().performClick()
            await("记录互动")
            assertEquals("Lin",vault.read().book.profiles().single().person.name)
            ui.onNodeWithText("记录互动").performClick()
            ui.onNodeWithText("通话").performClick()
            ui.onNodeWithText("保存互动").performScrollTo().performClick()
            await("联系前速览")
            ui.onNodeWithText("上次通话",substring = true).assertExists()
            val stored = vault.read()
            assertEquals("通话", stored.book.timeline().single().kind)
            assertEquals("Lin", stored.book.profiles().single().person.name)
            ui.activityRule.scenario.recreate()
            await("联系前速览")
            ui.onNodeWithText("上次通话",substring = true).assertExists()
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithText("人脉").performClick()
            ui.onNodeWithText("Lin").performClick()
            ui.onNodeWithContentDescription("删除联系人").performClick()
            ui.onNodeWithText("确认").performClick()
            await("人脉册还是空的")
            assertTrue(vault.read().book.profiles().isEmpty())
        } finally {
            // A failed assertion after saving Lin must not block other empty-book scenarios.
            vault.write(DeviceData())
        }
    }

    @Test fun lunarAndSummary() {
        assertEquals(LocalDate.of(2027,2,6),LunarDates.next("01-01",LocalDate.of(2026,12,13)))
        val spring = LocalDate.of(2024,2,10)
        assertEquals(spring, Person(lunar = true,birthday = "01-01").nextBirthday(spring.minusDays(2)))
        val p = Person(name = "顾言", lunar = true, birthday = "01-01", firstDue = spring.toEpochDay())
        val b = Book().save(p).record(Encounter(personId = p.id, day = spring.toEpochDay(), kind = "约见",
            note = "下周见面", category = Category.TASK))
        assertEquals("1 人待联系 · 1 项待办到期 · 1 人近期生日", dailySummary(b,spring,3))
        assertNull(dailySummary(b,spring.minusDays(5),1))
    }

    @Test fun sharedTimelineGraphGiftAndPromise() {
        await("添加第一位联系人")
        val day = LocalDate.now().toEpochDay()
        val p = Person(name = "顾言", company = "设计师", city = "上海", topics = "下次一起去看展", firstDue = day)
        val friend = Person(name = "沈知夏")
        val other = Person(name = "许明远")
        val sample = Book().save(p).save(friend).save(other)
            .connect(Bond(p.id,friend.id,"介绍人","被介绍人"))
            .connect(Bond(p.id,other.id,"同学"))
            .connect(Bond(friend.id,other.id,"同事"))
            .record(Encounter(personId = p.id, others = listOf(friend.id),day = day-2,kind = "聚餐",note = "聊到国庆旅行。",location = "杭州"))
            .record(Encounter(personId = p.id, day = day-5, kind = "送出", note = "乔迁新居", category = Category.GIFT, cents = 60000))
            .record(Encounter(personId = p.id, day = day+3, kind = "我答应的", note = "寄一份摄影集", category = Category.TASK))
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { androidx.lifecycle.ViewModelProvider(ui.activity)[Journal::class.java] }
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("寄一份摄影集")
            ui.onNodeWithText("寄一份摄影集").performClick()
            await("完成")
            ui.onNodeWithText("完成").performClick()
            await("重新打开")
            assertFalse(vault.read().book.timeline().any { it.pending })
            ui.onNodeWithText("时间线").performClick()
            await("聚餐 · 沈知夏")
            snapshot("timeline")
            ui.onNodeWithTag("chip-礼簿").performClick()
            await("¥600.00")
            snapshot("ledger")
            ui.onNodeWithText("关系网").performScrollTo().performClick()
            await("沈知夏 · 介绍人")
            snapshot("network")
            ui.onNodeWithText("沈知夏 · 介绍人").performScrollTo().performClick()
            await("顾言 · 被介绍人")
        } finally {
            vault.write(DeviceData())
        }
    }

    @Test fun darkModeAndRecovery() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val person = Person(name = "叶青",trashed = true)
        val sample = Book().save(person).save(Person(name = "陈默",firstDue = LocalDate.now().toEpochDay()))
        val journal = ui.runOnIdle { androidx.lifecycle.ViewModelProvider(ui.activity)[Journal::class.java] }
        val privacy = ui.activity.privacy
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("该联系了")
            ui.onNodeWithText("我的").performClick()
            await("回收站 1")
            ui.onNodeWithTag("chip-深色").performClick()
            ui.waitForIdle()
            assertEquals("深色",privacy.theme)
            snapshot("privacy")
            ui.onNodeWithText("回收站 1").performClick()
            await("恢复")
            snapshot("bin")
            ui.onNodeWithText("恢复").performClick()
            await("回收站为空")
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithText("导入导出").performClick()
            await("从手机通讯录选择号码")
            snapshot("transfer")
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithText("人脉").performClick()
            await("叶青")
            snapshot("people-dark")
            assertEquals(2,vault.read().book.profiles().size)
        } finally {
            ui.runOnIdle { privacy.chooseTheme("跟随系统") }
            vault.write(DeviceData())
        }
    }

    @Test fun photosInCalendarAndAnniversaryReminder() {
        await("添加第一位联系人")
        val today = LocalDate.now()
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { androidx.lifecycle.ViewModelProvider(ui.activity)[Journal::class.java] }
        val raw = java.io.ByteArrayOutputStream()
        val bmp = Bitmap.createBitmap(1800,1100,Bitmap.Config.ARGB_8888)
        val brush = android.graphics.Paint()
        android.graphics.Canvas(bmp).apply {
            drawColor(0xfff8ddbb.toInt())
            drawCircle(1190f,330f,164f,brush.apply { color = 0xffed8355.toInt() })
            drawCircle(1420f,2020f,1480f,brush.apply { color = 0xff7bada7.toInt() })
            drawCircle(70f,2110f,1670f,brush.apply { color = 0xff216761.toInt() })
        }
        bmp.compress(Bitmap.CompressFormat.JPEG,90,raw)
        bmp.recycle()
        val jpeg = compactPhoto(raw.toByteArray(),false)
        val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(jpeg,0,jpeg.size,opts)
        assertEquals(1600,opts.outWidth)
        val image = journal.media.add(jpeg,"落日.jpg",true)
        val file = journal.media.add("行程".toByteArray(),"徒步路线.txt",false)
        val p = Person(name = "林溪",history = listOf(Experience("晨光","设计师",today.minusYears(1).toEpochDay())),
            anniversaries = listOf(Anniversary("第一次一起徒步",today.toEpochDay())))
        val sample = Book().save(p).record(Encounter(personId = p.id,day = today.toEpochDay(),kind = "见面",
            note = "从山顶看日落，约好明年再来。",files = listOf(image,file)))
        assertEquals("1 个近期纪念日",dailySummary(sample,today,0))
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("近期纪念日")
            ui.onNodeWithText("足迹").performClick()
            await("徒步路线.txt")
            ui.onNodeWithText("徒步路线.txt").performScrollTo()
            snapshot("media")
            ui.onNodeWithText("徒步路线.txt").performClick()
            await("另存到设备")
            ui.onNodeWithText("关闭").performClick()
            ui.onNodeWithTag("chip-日历").performClick()
            await("按日期查看记录、生日和联系计划")
            snapshot("calendar")
            ui.onNodeWithContentDescription("上个月").performClick()
            await("这天没有记录或安排")
            ui.onNodeWithText("今天").performClick()
            await("第一次一起徒步")
            assertArrayEquals(jpeg,journal.media.read(vault.read().book.timeline().single().files.first()))
        } finally {
            vault.write(DeviceData())
        }
    }

    @Test fun exploreGroupsAtlasAndYear() {
        await("添加第一位联系人")
        val today = LocalDate.now()
        val day = today.toEpochDay()
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { androidx.lifecycle.ViewModelProvider(ui.activity)[Journal::class.java] }
        val a = Person(name = "顾言",city = "上海",firstDue = day,tags = listOf("同学"))
        val b = Person(name = "周也",city = "北京",firstDue = day-3)
        val c = Person(name = "余遥",city = "深圳",interval = 60)
        var sample = Book().save(a).save(b).save(c).save(Person(name = "林溪",city = "上海市"))
        for (m in 1..today.monthValue) {
            val date = today.withMonth(m).withDayOfMonth(1)
            repeat(m % 4 + 1) {
                sample = sample.record(Encounter(personId = c.id,others = listOf(a.id),day = date.toEpochDay(),
                    kind = "见面",note = "同行",location = "西湖"))
            }
        }
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("该联系了")
            ui.onNodeWithText("人脉").performClick()
            ui.onNodeWithText("人脉分析").performClick()
            await("联系节奏 · 4 人")
            snapshot("rhythm")
            ui.onNodeWithTag("chip-智能分组").performClick()
            ui.onNodeWithText("＋ 新建分组").performClick()
            ui.onAllNodes(hasSetTextAction())[0].performTextInput("Plan")
            ui.onNodeWithText("保存分组").performClick()
            ui.waitUntil(15000) { ui.onAllNodesWithContentDescription("编辑分组").fetchSemanticsNodes().isNotEmpty() }
            assertEquals("Plan",vault.read().groups.single().name)
            snapshot("groups")
            ui.onNodeWithTag("chip-城市地图").performScrollTo().performClick()
            await("已标出 3 个城市 · 4 人")
            ui.onNodeWithText("林溪").assertHasClickAction()
            ui.onNodeWithText("顾言").assertHasClickAction()
            snapshot("cities")
            ui.onNodeWithText("上海").performClick()
            await("上海 · 2 人")
            ui.onNodeWithText("顾言").performScrollTo().performClick()
            await("记录互动")
            ui.onNodeWithContentDescription("返回").performClick()
            await("上海 · 2 人")
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithText("足迹").performClick()
            ui.onNodeWithTag("chip-年度").performClick()
            await("${today.year} · 年度人脉报告")
            snapshot("review")
            ui.onNodeWithContentDescription("1月互动 2 次").performClick()
            await("1 月 · 2 次互动，已筛选下方记录")
        } finally {
            vault.write(DeviceData())
        }
    }

    @Test fun homeWidgetOnlyRendersCountsAndCanHideThem() {
        val today = LocalDate.now()
        val sample = Book().save(Person(name = "顾言",firstDue = today.toEpochDay()))
        ui.runOnIdle {
            fun text(book: Book?): String {
                val view = TodayWidget.views(ui.activity,book,today).apply(ui.activity,android.widget.FrameLayout(ui.activity))
                return view.findViewById<android.widget.TextView>(R.id.widget_header).text.toString()
            }
            assertEquals("1 人待联系",text(sample))
            assertEquals("打开久见",text(null))
        }
    }

    @Test fun followUpRemindersLedgerAndStorage() {
        await("添加第一位联系人")
        val today = LocalDate.now()
        val day = today.toEpochDay()
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val p = Person(name = "林溪",favorite = true,topics = "一起去看新开的摄影展")
        val q = Person(name = "陈默",birthday = today.toString().takeLast(5),likes = "烘焙和手冲咖啡")
        val task = Encounter(personId = p.id,day = day+2,kind = "约见",category = Category.TASK,
            note = "确认周末看展时间",lead = 3,cadence = Cadence.WEEKLY)
        val loan = Encounter(personId = p.id,day = day-5,kind = "借出",category = Category.GIFT,
            note = "相机押金",cents = 30000,repayBy = day)
        val sample = Book().save(p).save(q).record(task).record(loan)
            .record(Encounter(personId = p.id,day = day-54,kind = "见面",note = "去书店挑了一本摄影集"))
        assertEquals("1 项待办即将到期 · 1 笔借还到期 · 1 人近期生日",dailySummary(sample,today,0))
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("联系建议")
            ui.onNodeWithText("联系建议").performClick()
            await("今天生日")
            snapshot("assistant")
            ui.onNodeWithContentDescription("返回").performClick()
            await("稍后提醒")
            ui.onNodeWithText("稍后提醒").performScrollTo().performClick()
            ui.onNodeWithText("明天再提醒").performClick()
            ui.waitUntil(10000) { journal.data?.book?.events?.get(task.id)?.snooze == day+1 }
            assertEquals(day+2,vault.read().book.events.getValue(task.id).day)
            ui.onNodeWithText("足迹").performClick()
            ui.onNodeWithText("更多筛选").performClick()
            ui.onNodeWithText("置顶").performClick()
            await("清除筛选")
            ui.onNodeWithText("清除筛选").performClick()
            ui.onNodeWithTag("chip-待办").performScrollTo().performClick()
            ui.onNodeWithText("取消稍后提醒").performScrollTo().performClick()
            await("稍后提醒")
            snapshot("tasks")
            ui.onNodeWithText("完成").performClick()
            await("本期已完成，下期单独管理")
            assertEquals(day+9,vault.read().book.timeline().single { it.pending }.day)
            ui.onNodeWithTag("chip-礼簿").performScrollTo().performClick()
            await("待收回")
            snapshot("loans")
            ui.onNodeWithText("标记归还").performScrollTo().performClick()
            ui.onNodeWithText("确认").performClick()
            await("撤销归还")
            assertEquals(day,vault.read().book.events.getValue(loan.id).settled)
            ui.onNodeWithText("我的").performClick()
            ui.onNodeWithText("数据管理").performClick()
            await("本机资料与附件")
            snapshot("storage")
            ui.runOnIdle { journal.sync(Cloud(url = "http://invalid.test")) }
            await("WebDAV 同步")
            assertFalse(vault.read().logs.first().ok)
            assertTrue(vault.read().config.url.isBlank())
        } finally {
            vault.write(DeviceData())
        }
    }

    @Test fun receiveSharedTextAsEditableNote() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val p = Person(name = "姜荷")
        val journal = ui.runOnIdle { ui.activity.journal }
        try {
            ui.runOnIdle { journal.edit({ Book().save(p) }) {} }
            await("联系建议")
            ui.onNodeWithText("我的").performClick()
            val original = ui.activity.intent.cloneFilter()
            ui.runOnIdle {
                val intent = android.content.Intent(ui.activity,MainActivity::class.java)
                    .setAction(android.content.Intent.ACTION_SEND)
                    .putExtra(android.content.Intent.EXTRA_TEXT,"下次一起逛书店")
                assertNull(sharedText(intent.setType("image/jpeg")))
                ui.activity.startActivity(intent.setType("text/plain"))
            }
            await("保存分享内容")
            assertTrue(original.filterEquals(ui.activity.intent))
            ui.onNodeWithText("选择联系人").performClick()
            ui.onNodeWithText("姜荷").performClick()
            await("新增记录")
            assertTrue(vault.read().book.timeline().isEmpty())
            ui.onNodeWithText("语音输入").performScrollTo().performClick()
            await("使用系统语音识别？")
            ui.onNodeWithText("取消").performClick()
            ui.onNodeWithText("保存").performClick()
            await("下次一起逛书店")
            ui.waitUntil(10000) { journal.data?.book?.timeline()?.size == 1 }
            val note = vault.read().book.timeline().single()
            assertEquals(Category.NOTE,note.category)
            assertEquals("下次一起逛书店",note.note)
        } finally {
            vault.write(DeviceData())
        }
    }

    @Test fun noBackupPermissionKeepsTheLocalBookAndDiscardsNewCredentials() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val sample = Book().save(Person(name = "叶青"))
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("联系建议")
            val invalid = BackupPlan("content://app.jiujian.invalid/tree/example","test-secret-only")
            ui.runOnIdle { journal.configureBackup(invalid) }
            ui.waitUntil(15000) { journal.data?.logs?.firstOrNull()?.action == "自动备份" }
            val stored = vault.read()
            assertEquals(sample,stored.book)
            assertFalse(stored.logs.first().ok)
            assertFalse(stored.logs.first().detail.contains(invalid.password))
            assertNull(stored.automatic)
        } finally {
            vault.write(DeviceData())
        }
    }

    private fun tapNode(view: GraphView,id: String) {
        val n = view.nodes.single { it.id == id }
        ui.onNodeWithContentDescription("关系图谱，共 ${view.nodes.size} 人").performTouchInput {
            val x = center.x + (n.x-.5f)*(width-72.dp.toPx())
            val y = center.y + (n.y-.5f)*(height-84.dp.toPx()) - 10.dp.toPx()
            click(Offset(x,y))
        }
    }

    @Test fun largeCityAndNineDirectConnections() {
        val names = listOf("顾言","林溪","周也","沈知夏","王宇","陆瑶","许明远","陈一","李静","安然","郑茜","乔安","张三","陆其")
        var sample = Book().addAll(names.mapIndexed { i,name -> Person(id = "m$i",name = name,city = "上海") })
        for (i in 1..9) sample = sample.connect(Bond("m0","m$i","同学"))
        seeded(sample) { _,_ ->
            click("人脉")
            click("人脉分析")
            ui.onNodeWithTag("chip-城市地图").performScrollTo().performClick()
            await("已标出 1 个城市 · 14 人")
            snapshot("cities-many")
            ui.onNode(hasScrollToIndexAction())
                .performScrollToNode(hasText("顾言"))
            ui.onNodeWithText("顾言").performClick()
            await("记录互动")
            ui.onNodeWithTag("chip-关系网").performScrollTo().performClick()
            await("关系网 · 9")
            ui.onNodeWithContentDescription("关系图谱，共 10 人").assertExists()
            snapshot("network-many")
            tapNode(Relations(sample).view("m0"),"m9")
            await("关系网 · 1")
        }
    }

    @Test fun noEdgesStillShowsEveryoneAndUnmappedCitiesAreReachable() {
        val sample = Book().addAll(listOf(
            Person(id="a",name="顾言",city="杭州"),
            Person(id="b",name="沈知夏",city="杭州市"),
            Person(id="c",name="乔安",city="湖边小镇"),
            Person(id="d",name="陆瑶")))
        seeded(sample) { _,_ ->
            click("人脉")
            click("人脉分析")
            ui.onNodeWithTag("chip-关系图谱").performScrollTo().performClick()
            await("全局关系图谱")
            snapshot("graph-independent")
            tapNode(Relations(sample).view(),"d")
            await("陆瑶的关系网")
            await("直接关系 · 0 人")
            ui.onNodeWithContentDescription("关系图谱，共 1 人").assertExists()
            click("全部人脉")
            ui.onNodeWithTag("chip-城市地图").performScrollTo().performClick()
            await("已标出 1 个城市 · 2 人")
            ui.onNodeWithText("湖边小镇").assertExists()
            ui.onNodeWithText("未填城市").performScrollTo().performClick()
            await("未填城市 · 1 人")
            ui.onNodeWithText("陆瑶").assertExists()
            click("找人")
            ui.onNode(hasSetTextAction()).performTextInput("guyan")
            ui.onNode(hasText("顾言") and hasAnyAncestor(isDialog())).performClick()
            await("杭州 · 2 人")
            click("全部城市")
            ui.onNodeWithText("沈知夏").performScrollTo().performClick()
            await("记录互动")
        }
    }

    @Test fun graphAndPinyinToLifeEvents() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val names = listOf("张三","沈知夏","顾言","许明远","乔安","林溪","陈一","周也","陆瑶")
        val sample = names.foldIndexed(Book()) { i,b,name -> b.save(Person(id = i.toString(),name = name)) }
            .connect(Bond("0","1","同学")).connect(Bond("1","2","朋友")).connect(Bond("1","3","同事"))
            .connect(Bond("3","4","朋友")).connect(Bond("0","4","朋友"))
            .connect(Bond("5","6","同学")).connect(Bond("6","7","同学")).connect(Bond("7","5","同学"))
            .record(Encounter(personId = "0",day = LocalDate.now().toEpochDay(),kind = "毕业",note = "研究生毕业",category = Category.LIFE))
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("联系建议")
            ui.onNodeWithText("人脉").performClick()
            ui.onNodeWithText("人脉分析").performClick()
            ui.onNodeWithTag("chip-关系图谱").performScrollTo().performClick()
            await("全局关系图谱")
            ui.onNodeWithContentDescription("关系图谱，共 9 人").assertExists()
            snapshot("graph-all")
            val graph = Relations(sample)
            tapNode(graph.view(),"1")
            await("沈知夏的关系网")
            await("直接关系 · 3 人")
            snapshot("graph-person")
            tapNode(graph.view("1"),"2")
            await("顾言的关系网")
            await("直接关系 · 1 人")
            ui.onNodeWithText("全部人脉").performClick()
            await("全局关系图谱")
            ui.onNodeWithText("选择起点").performScrollTo().performClick()
            ui.onNode(hasText("张三") and hasAnyAncestor(isDialog())).performClick()
            ui.onNodeWithText("选择终点").performScrollTo().performClick()
            ui.onNode(hasSetTextAction()).performTextInput("guyan")
            await("顾言")
            ui.onNode(hasText("顾言") and hasAnyAncestor(isDialog())).performClick()
            val graphList = ui.onNode(hasScrollAction() and hasAnyDescendant(hasText("张三")))
            graphList.performScrollToNode(hasText("最短路径 · 2 步"))
            await("最短路径 · 2 步")
            snapshot("graph")
            graphList.performScrollToNode(hasText("共同好友 · 1 人"))
            await("共同好友 · 1 人")
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("zs")
            await("已显示 1 / 9 位联系人")
            ui.onNodeWithText("张三").performClick()
            await("记录互动")
            ui.onNodeWithTag("chip-人生大事").performScrollTo().performClick()
            await("人生大事 · 1")
            ui.onNodeWithText("研究生毕业").assertExists()
        } finally {
            vault.write(DeviceData())
        }
    }

    @Test fun createTemplateAndReviewAssistantInput() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val sample = Book().save(Person(name = "顾言",interests = listOf("摄影"),phone = "123456"))
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("联系建议")
            ui.onNodeWithText("我的").performClick()
            ui.onNodeWithText("记录模板").performScrollTo().performClick()
            await("内置模板")
            snapshot("templates")
            ui.onNodeWithText("新建模板").performClick()
            ui.onAllNodes(hasSetTextAction())[0].performTextInput("Review")
            ui.onAllNodes(hasSetTextAction())[1].performTextInput("Hello ")
            ui.onNodeWithText("＋ 姓名").performScrollTo().performClick()
            ui.onNodeWithText("保存模板").performClick()
            await("我的模板")
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithText("AI 助手").performScrollTo().performClick()
            await("启用 AI 助手")
            assertFalse(vault.read().assistant.enabled)
            snapshot("assistant-settings")
            ui.onNodeWithContentDescription("返回").performClick()
            ui.runOnIdle { journal.saveAssistant(AssistantConfig(true,"https://example.org/chat","demo")) {} }
            ui.waitUntil(15000) { journal.data?.assistant?.enabled == true }
            ui.onNodeWithText("人脉").performClick()
            ui.onNodeWithText("顾言").performClick()
            await("AI · 生成联系建议")
            ui.onNodeWithText("AI · 生成联系建议").performClick()
            await("确认发送")
            ui.onNode(hasSetTextAction()).assertTextContains("对方兴趣  摄影")
            ui.onNode(hasText("123456",substring = true) and hasAnyAncestor(isDialog())).assertDoesNotExist()
            ui.onNodeWithText("取消").performClick()
            assertTrue(vault.read().book.events.isEmpty())
            ui.onNodeWithText("记录互动").performClick()
            ui.onNodeWithText("套用模板").performClick()
            ui.onNodeWithText("Review").performClick()
            ui.onNodeWithText("保存").performClick()
            await("联系前速览")
            assertEquals("Hello 顾言",vault.read().book.timeline().single().note)
        } finally {
            vault.write(DeviceData())
        }
    }

    @Test fun monthlyAndShortcutFlow() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val day = LocalDate.now().toEpochDay()
        val p = Person(name = "顾言",firstDue = day-3)
        val q = Person(name = "林溪")
        var sample = Book().save(p).save(q)
        for (n in 0..19) sample = sample.record(Encounter(personId = q.id,day = day-n/2,
            note = "登山",kind = if (n%3 == 0) "见面" else "消息"))
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("人脉看板")
            ui.onNodeWithText("人脉看板").performClick()
            await("每天的互动")
            snapshot("monthly")
            ui.onNodeWithTag("chip-关系健康").performClick()
            await("超过计划 3 天")
            snapshot("signals")
            ui.onNodeWithText("顾言").performClick()
            await("记录互动")
            ui.onNodeWithContentDescription("返回").performClick()
            await("超过计划 3 天")
            ui.runOnIdle { ui.activity.startActivity(shortcutIntent(ui.activity,q.id)) }
            await("记录互动")
            ui.onNodeWithText("林溪").assertExists()
            ui.runOnIdle { ui.activity.startActivity(shortcutIntent(ui.activity,null)) }
            await("选择联系人")
            ui.onNodeWithText("顾言").performClick()
            await("新增记录")
            ui.onNodeWithText("与 顾言").assertExists()
            assertEquals(20,vault.read().book.events.size)
        } finally { vault.write(DeviceData()) }
    }

    @Test fun gatheringAttendanceAndGreetingBatch() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val today = LocalDate.now()
        val p = Person(name = "顾言")
        val q = Person(name = "林溪")
        val plan = Encounter(personId = p.id,others = listOf(q.id),kind = PARTY,category = Category.TASK,
            day = today.toEpochDay(),note = "周末茶会",location = "湖畔茶室",replies = mapOf(p.id to Reply.YES,q.id to Reply.NO))
        val sample = Book().save(p).save(q).record(plan)
        assertEquals(LocalDate.of(2024,2,10),Festival.SPRING.next(LocalDate.of(2024,1,1),p,today))
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("聚会与问候")
            ui.onNodeWithText("聚会与问候").performClick()
            ui.onNodeWithText("周末茶会").performClick()
            await("聚会详情")
            snapshot("gathering")
            ui.onNode(hasScrollAction() and hasAnyDescendant(hasText("选择名单")))
                .performScrollToNode(hasText("聚会结束，核对到场"))
            ui.onNodeWithText("聚会结束，核对到场").performClick()
            ui.onNodeWithText("记录见面 · 1 人").performClick()
            await("筹备聚会")
            assertEquals(listOf(p.id),vault.read().book.timeline().single { !it.gathering }.participants)
            ui.onNodeWithTag("chip-问候计划").performClick()
            ui.onNodeWithText("安排问候").performClick()
            ui.onNodeWithText("选择名单").performClick()
            ui.onNodeWithText("全选结果").performClick()
            ui.onNodeWithText("确定 · 2 人").performClick()
            await("创建 2 项问候")
            snapshot("greetings")
            ui.onNodeWithText("创建 2 项问候").performScrollTo().performClick()
            await("待办 · 2")
            assertEquals(2,vault.read().book.timeline().count { it.kind == GREETING && it.pending })
        } finally { vault.write(DeviceData()) }
    }

    @Test fun bundledOcrAndConsent() {
        await("添加第一位联系人")
        ui.onNodeWithText("添加第一位联系人").performClick()
        ui.onNodeWithText("从名片照片识别").performClick()
        await("选择一张名片照片")
        ui.onNodeWithText("取消").performClick()
        val bitmap = Bitmap.createBitmap(1200,600,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 84f }
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawText("久见工作室",80f,140f,paint)
        canvas.drawText("2025550136",80f,320f,paint)
        val text = try { recognizeCard(bitmap) } finally { bitmap.recycle() }
        assertTrue(text.filter(Char::isDigit).contains("2025550136"))
        assertTrue(Vault(ui.activity).read().book.people.isEmpty())
    }

    @Test fun sentenceGoesToDraftAndReviewRestores() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val person = Person(name = "Lin")
        try {
            ui.runOnIdle { journal.edit({ Book().save(person) }) {} }
            await("联系建议")
            ui.onNodeWithText("新建").performClick()
            ui.onNodeWithText("一句话记录").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("Lin 2029-04-12")
            await("2029-04-12  ·  待办  ·  我答应的")
            snapshot("phrase")
            ui.onNodeWithText("继续编辑").assertIsDisplayed().performClick()
            await("新增记录")
            assertTrue(vault.read().book.events.isEmpty())
            ui.onNodeWithText("保存").performClick()
            await("待办 · 1")
            assertEquals(LocalDate.of(2029,4,12).toEpochDay(),vault.read().book.timeline().single().day)
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithText("我的").performClick()
            ui.onNodeWithText("恢复中心").performClick()
            await("本机历史 · 2 个恢复点")
            snapshot("recovery")
            ui.onNodeWithText("预览恢复 · 回退 1 次变更").performClick()
            await("确认")
            ui.onNodeWithText("确认").performClick()
            await("本机历史 · 3 个恢复点")
            assertTrue(vault.read().book.events.values.single().trashed)
            assertEquals(1,vault.read().book.profiles().size)
        } finally { vault.write(DeviceData()) }
    }

    @Test fun resourcesAndGiftDraft() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val lin = Person(name = "林溪",segment = "同学",offers = listOf("活动摄影"),wishes = listOf("速写本"),avoid = listOf("咖啡"))
        val book = Book().save(lin).save(Person(name = "沈知夏",segment = "同事",needs = listOf("活动摄影")))
        try {
            ui.runOnIdle { journal.edit({ book }) {} }
            await("联系建议")
            ui.onNodeWithText("人脉").performClick()
            ui.onNodeWithText("筛选").performClick()
            ui.onNodeWithTag("chip-同学").performClick()
            ui.onNodeWithText("查看 1 人").performClick()
            await("已显示 1 / 2 位联系人")
            ui.onNodeWithText("人脉分析").performClick()
            ui.onNodeWithTag("chip-人脉资源").performScrollTo().performClick()
            await("可牵线 · 1 组")
            snapshot("resources")
            ui.onNodeWithText("林溪").performClick()
            await("记录互动")
            ui.onNodeWithTag("chip-礼簿").performScrollTo().performClick()
            await("送礼参考")
            snapshot("presents")
            ui.onNodeWithText("记入礼簿").performScrollTo().performClick()
            await("新增记录")
            ui.onNodeWithText("保存").performClick()
            await("礼簿 · 1")
            assertEquals("速写本",vault.read().book.timeline().single().note)
            ui.onNodeWithText("记入礼簿").assertDoesNotExist()
        } finally { vault.write(DeviceData()) }
    }

    @Test fun compareBothRevisions() {
        await("添加第一位联系人")
        val row = Difference("pa","联系人 · 林溪","公司  青山设计","公司  海风工作室","a","b")
        var selected: Decision? = null
        ui.runOnIdle {
            ui.activity.setContent {
                androidx.compose.material3.MaterialTheme {
                    ConflictReview(listOf(row),{}) { selected = it[row.key] }
                }
            }
        }
        await("保留云端")
        ui.onNodeWithText("确认并重新同步").assertIsNotEnabled()
        ui.onNodeWithText("保留云端").performClick()
        ui.onNodeWithText("确认并重新同步").performClick()
        ui.runOnIdle { assertEquals(Decision(row,false),selected) }
    }

    @Test fun wideDirectoryShowsListAndDetails() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val config = android.content.res.Configuration(ui.activity.resources.configuration).apply { screenWidthDp = 1080 }
        try {
            ui.runOnIdle { journal.edit({ Book().save(Person(name = "林溪")).save(Person(name = "沈知夏")) }) {} }
            await("联系建议")
            ui.runOnIdle {
                ui.activity.setContent {
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalConfiguration provides config,
                        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1f)
                    ) {
                        androidx.compose.material3.MaterialTheme { Jiujian(journal,null,null,{},{}) }
                    }
                }
            }
            ui.onNodeWithText("人脉").performClick()
            await("从左侧选择联系人查看档案")
            ui.onNodeWithText("林溪").performClick()
            await("记录互动")
            ui.onNodeWithText("沈知夏").assertExists()
            ui.onNodeWithText("已显示 2 / 2 位联系人").assertExists()
            snapshot("wide")
        } finally { vault.write(DeviceData()) }
    }

    @Test fun sampleNeverTouchesTheVaultAndUpdatesAreOptional() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val before = vault.read()
        ui.onNodeWithText("体验示例人脉",substring = true).performClick()
        ui.onNodeWithText("试记一次消息").performScrollTo().performClick()
        await("记录互动后，下次联系会顺延 14 天。")
        snapshot("guide")
        ui.onNodeWithContentDescription("返回").performClick()
        await("添加第一位联系人")
        assertEquals(before,vault.read())
        ui.onNodeWithText("我的").performClick()
        ui.onNodeWithText("使用风险与免责声明").performScrollTo().performClick()
        await("责任限制")
        ui.onNodeWithText("责任限制").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("检查更新").performClick()
        await("查看 GitHub 发布页")
        ui.onNodeWithText("立即检查").assertIsEnabled()
        ui.onNodeWithText("GitHub 只读令牌").assertDoesNotExist()
        snapshot("updates")
    }

    @Test fun weeklyAdoptionPersistsAndStopsSuggesting() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val day = LocalDate.now().toEpochDay()
        val p = Person(name = "林溪")
        val q = Person(name = "顾言",interval = 30)
        var sample = Book().save(p).save(q)
        for (delta in listOf(0,1,1,2,5,14,28,42)) {
            val who = if (delta == 0 || delta >= 14) p else q
            sample = sample.record(Encounter(personId = who.id,day = day-delta,kind = "消息",note = "展览"))
        }
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("每周简报")
            ui.onNodeWithText("每周简报").performClick()
            await("每 14 天")
            snapshot("weekly")
            ui.onNodeWithText("采用计划").performScrollTo().performClick()
            ui.onNodeWithText("确认").performClick()
            await("每周简报")
            assertEquals(14,vault.read().book.people.getValue(p.id).interval)
            ui.onNodeWithText("每周简报").performClick()
            await("暂无新建议。记录更多互动后再来看看。")
        } finally { vault.write(DeviceData()) }
    }

    @Test fun batchAppliesOnlyToSearchResults() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val sample = Book().save(Person(name = "林溪",city = "上海",company = "青山设计"))
            .save(Person(name = "顾言",city = "杭州")).save(Person(name = "沈知夏",city = "上海",tags = listOf("大学同学")))
        try {
            ui.runOnIdle { journal.edit({ sample }) {} }
            await("每周简报")
            ui.onNodeWithText("人脉").performClick()
            ui.onNodeWithText("星标优先").performClick()
            ui.onNodeWithText("最近互动").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("城市:上海")
            await("已显示 2 / 3 位联系人")
            ui.onNodeWithText("批量").performClick()
            ui.onNodeWithText("全选结果").performClick()
            await("应用到 2 人")
            snapshot("batch")
            ui.onNodeWithText("应用到 2 人").performClick()
            ui.onNodeWithText("确认").performClick()
            await("已显示 2 / 3 位联系人")
            val edited = vault.read()
            assertEquals("批量编辑",edited.versions.first().title)
            assertEquals(sample,edited.version(edited.versions.first().id))
            val people = edited.book.people.values
            assertEquals(2,people.count { it.favorite })
            assertFalse(people.single { it.name == "顾言" }.favorite)
        } finally { vault.write(DeviceData()) }
    }

    private fun seeded(book: Book, test: (Journal,Vault) -> Unit) {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        try {
            ui.runOnIdle { journal.edit({ book }) {} }
            await("联系建议")
            test(journal,vault)
        } finally { vault.write(DeviceData()) }
    }

    private fun click(text: String) = ui.onNodeWithText(text).performClick()

    @Test fun mergeCanBeCancelledAndRetainsThePrimaryPlan() {
        val book = Book().addAll(listOf(
            Person(id = "a",name = "顾言",phone = "00000000000",interval = 7),
            Person(id = "b",name = "小顾",phone = "+86 00000000000",favorite = true,firstDue = 23000)
        )).record(Encounter(personId = "b",day = 20000,kind = "通话",note = "读书会"))
        seeded(book) { _,vault ->
            click("我的")
            click("重复联系人")
            await("电话相同")
            ui.onAllNodesWithText("以此为主")[0].performClick()
            click("取消")
            assertEquals(book,vault.read().book)
            ui.onAllNodesWithText("以此为主")[0].performClick()
            click("确认")
            await("未发现疑似重复")
            val data = vault.read()
            val merged = data.book.profiles().single()
            assertEquals("顾言",merged.person.name)
            assertEquals("读书会",merged.latest?.note)
            assertEquals(20007L,merged.due)
            assertTrue(merged.person.favorite)
            assertTrue(data.versions.isEmpty())
        }
    }

    @Test fun recycleRechecksPendingPurgeAndRestoresEntry() {
        val book = Book().save(Person(id = "a",name = "林溪",trashed = true))
            .save(Person(id = "b",name = "顾言"))
            .record(Encounter(personId = "b",day = 20000,kind = "通话",note = "约球",trashed = true))
        seeded(book) { journal,vault ->
            click("我的")
            click("回收站 2")
            await("足迹 · 1")
            snapshot("recycle")
            ui.onAllNodesWithText("永久删除")[0].performClick()
            await("永久删除？")
            ui.runOnIdle { journal.edit({ it.save(Person(id = "c",name = "新档案")) }) {} }
            ui.waitUntil(15000) { ui.onAllNodesWithText("永久删除？").fetchSemanticsNodes().isEmpty() }
            assertTrue(vault.read().book.people.getValue("a").trashed)
            ui.onAllNodesWithText("永久删除")[0].performClick()
            click("确认")
            ui.waitUntil(15000) { ui.onAllNodesWithText("恢复").fetchSemanticsNodes().size == 1 }
            assertTrue(vault.read().versions.isEmpty())
            click("恢复")
            await("回收站为空")
            val result = vault.read().book
            assertTrue(result.people.getValue("a").deleted)
            assertTrue(result.people.getValue("c").active)
            assertEquals("约球",result.timeline().single().note)
        }
    }

    @Test fun staleProfileDraftSurvivesRecreationWithoutOverwriting() {
        seeded(Book().save(Person(id = "a",name = "Lin"))) { journal,vault ->
            click("人脉")
            click("Lin")
            ui.onNodeWithContentDescription("切换星标").performClick()
            ui.waitUntil(15000) { journal.data?.book?.people?.get("a")?.favorite == true }
            ui.onNodeWithContentDescription("编辑资料").performClick()
            val name = ui.onNodeWithText("姓名 *")
            name.performScrollTo().performTextReplacement("Lin Chen")
            // Confirm the field has consumed the edit before requesting activity recreation.
            name.assertTextContains("Lin Chen")
            ui.waitForIdle()
            ui.activityRule.scenario.recreate()
            await("编辑资料")
            ui.onNodeWithText("姓名 *").assertTextContains("Lin Chen")
            ui.runOnIdle { journal.edit({ it.save(it.people.getValue("a").copy(city = "杭州")) }) {} }
            await("档案已在其他操作中更改，请先复制需要保留的内容，返回后重新编辑。")
            ui.onNodeWithText("保存").assertIsNotEnabled()
            ui.onNodeWithContentDescription("返回").performClick()
            await("记录互动")
            val saved = vault.read().book.people.getValue("a")
            assertTrue(saved.favorite)
            assertEquals("杭州",saved.city)
            assertEquals("Lin",saved.name)
        }
    }

    @Test fun privacyAndFailedS3SetupLeaveSavedSettingsUntouched() {
        seeded(Book().save(Person(name = "顾言"))) { journal,vault ->
            click("我的")
            ui.runOnIdle {
                val window = ui.activity.window
                val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
                try {
                    ui.activity.privacy.changeShield(true)
                    assertTrue((window.attributes.flags and flag) != 0)
                } finally { ui.activity.privacy.changeShield(false) }
                assertEquals(0,window.attributes.flags and flag)
            }
            // Bring the vertical form into view before hitting a chip in the horizontal row.
            ui.onNodeWithText("保存并立即同步").performScrollTo()
            ui.onNodeWithTag("chip-S3").performScrollTo().assertIsDisplayed().performClick()
            ui.onNodeWithTag("chip-S3").assertIsSelected()
            ui.onNodeWithText("存储桶（路径式访问）").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("保存并立即同步").performScrollTo().assertIsDisplayed()
            snapshot("sync-settings")
            click("保存并立即同步")
            ui.waitUntil(15000) { !journal.syncing && journal.data?.logs?.firstOrNull()?.action == "S3 同步" }
            val data = vault.read()
            assertEquals(Cloud(),data.config)
            assertFalse(data.logs.first().ok)
            assertTrue(data.logs.first().detail.contains("HTTPS"))
        }
    }

    @Test fun exportAndVoiceRequireConfirmation() {
        seeded(Book().save(Person(name = "顾言"))) { _,vault ->
            click("我的")
            click("导入导出")
            ui.onNodeWithText("导出 CSV").performScrollTo().performClick()
            await("导出明文档案？")
            click("取消")
            ui.onNodeWithContentDescription("返回").performClick()
            click("新建")
            click("一句话记录")
            click("语音输入")
            await("使用系统语音识别？")
            click("取消")
            ui.onNodeWithText("继续编辑").assertIsNotEnabled()
            assertTrue(vault.read().book.events.isEmpty())
        }
    }

    @Test fun coachLocalMemoryAndFeedbackDraft() {
        val p = Person(name = "林溪",topics = "摄影展顺利吗",needs = listOf("场地"))
        val sample = Book().save(p).record(Encounter(personId = p.id,day = LocalDate.now().toEpochDay()-3,
            kind = "通话",note = "讨论下个月的摄影展"))
        seeded(sample) { _,vault ->
            click("人脉")
            click("林溪")
            ui.onNodeWithText("对话演练").performScrollTo().performClick()
            await("练习场景")
            ui.onNodeWithText("林溪 · 档案信息仅作练习参考").assertExists()
            ui.onNodeWithContentDescription("返回").performClick()
            await("记录互动")
            ui.onNodeWithText("关系分析").performScrollTo().performClick()
            await("联系前先看")
            snapshot("coach")
            ui.onNodeWithText("配置 AI 助手").performScrollTo().performClick()
            await("启用 AI 助手")
            ui.onNodeWithContentDescription("返回").performClick()
            await("联系前先看")
            ui.onNodeWithText("最近一次由谁发起").performScrollTo()
            ui.onNodeWithTag("chip-我主动").performScrollTo().performClick()
            ui.onNodeWithText("单独记下这次反馈").performScrollTo().performClick()
            await("新增记录")
            assertEquals(sample,vault.read().book)
            click("保存")
            await("时间线")
            ui.waitUntil(15000) { vault.read().book.events.size == 2 }
            val feedback = vault.read().book.timeline().first()
            assertEquals(Category.NOTE,feedback.category)
            assertTrue(feedback.note.startsWith(FEEDBACK))
        }
    }

    @Test fun configureBaseTestResponsesAndPersistTheActualRoute() {
        await("添加第一位联系人")
        val activity = ui.activity
        val vault = Vault(activity)
        val journal = activity.journal
        val tested = mutableListOf<AssistantConfig>()
        val fetched = mutableListOf<AssistantConfig>()
        try {
            ui.runOnIdle {
                activity.setContent {
                    androidx.compose.material3.MaterialTheme(colorScheme = daylight) {
                        androidx.compose.material3.Surface(color = daylight.background) {
                            androidx.compose.foundation.layout.Column {
                                AssistantSettings(journal,AssistantConfig(true),{},testConnection = {
                                    tested.add(it)
                                },loadModels = {
                                    fetched.add(it)
                                    listOf("chat-fast","text-pro")
                                })
                            }
                        }
                    }
                }
            }
            fun press(label: String) = ui.onNodeWithText(label).performScrollTo().performClick()
            press("填入 OpenAI 地址")
            ui.onNodeWithText("/v1/chat/completions").assertExists()
            ui.onNodeWithText("Chat Completions").assertIsSelected()
            press("Responses")
            ui.onNodeWithText("Responses").assertIsSelected()
            ui.onNodeWithText("/v1/responses").assertExists()
            ui.onNodeWithContentDescription("查看请求地址").performClick()
            ui.onNodeWithText("GET  https://api.openai.com/v1/models").assertExists()
            ui.onNodeWithText("https://api.openai.com/v1/responses").assertExists()
            ui.onNodeWithContentDescription("收起请求地址").performClick()
            ui.onNodeWithText("API 密钥").performScrollTo().performTextInput("test-key")
            assertTrue(tested.isEmpty() && fetched.isEmpty())
            press("拉取模型")
            await("选择模型")
            click("text-pro")
            assertEquals("https://api.openai.com/v1/models",fetched.single().modelsUrl().toString())
            assertTrue(tested.isEmpty())
            press("测试连接")
            await("模型连接正常")
            assertEquals("https://api.openai.com/v1/responses",tested.single().destination())
            assertEquals("test-key",tested.single().token)
            assertFalse(vault.read().assistant.enabled)
            ui.onNodeWithText("服务连接").performScrollTo()
            snapshot("assistant-connection")
            press("Chat Completions")
            ui.onNodeWithText("模型连接正常").assertDoesNotExist()
            ui.onNodeWithText("切换模型（2）").assertExists()
            press("Responses")
            press("高级设置")
            ui.onNodeWithText("组织 ID（选填）").performScrollTo().performTextInput("org-demo")
            ui.onNodeWithText("切换模型（2）").assertDoesNotExist()
            ui.onNodeWithText("流式接收").performScrollTo()
            snapshot("assistant-advanced")
            press("保存设置")
            ui.waitUntil(15000) { journal.data?.assistant?.model == "text-pro" }
            val saved = vault.read().assistant
            assertEquals(OPENAI_BASE,saved.endpoint)
            assertEquals(AssistantProtocol.RESPONSES,saved.protocol)
            assertEquals("test-key",saved.token)
            assertEquals("org-demo",saved.organization)
        } finally { vault.write(DeviceData()) }
    }

    @Test fun discoverSearchPersistAndSwitchOffline() {
        await("添加第一位联系人")
        val vault = Vault(ui.activity)
        val journal = ui.runOnIdle { ui.activity.journal }
        val choices = listOf("chat-fast","chat-pro","other")
        var calls = 0
        fun settings(base: AssistantConfig) {
            ui.runOnIdle {
                ui.activity.setContent {
                    androidx.compose.material3.MaterialTheme(colorScheme = daylight) {
                        androidx.compose.material3.Surface(color = daylight.background) {
                            androidx.compose.foundation.layout.Column {
                                AssistantSettings(journal,base,{}) {
                                    if (++calls > 1) throw AssistantError("模拟离线")
                                    choices
                                }
                            }
                        }
                    }
                }
            }
        }
        fun press(label: String) = ui.onNodeWithText(label).performScrollTo().performClick()
        try {
            settings(AssistantConfig(true,"https://example.org/v1/chat/completions"))
            ui.onNodeWithText("保存设置").assertIsNotEnabled()
            assertEquals(0,calls)
            press("拉取模型")
            await("选择模型")
            ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("PRO")
            ui.onNodeWithText("chat-fast").assertDoesNotExist()
            click("chat-pro")
            await("切换模型（3）")
            assertFalse(vault.read().assistant.enabled)
            press("保存设置")
            ui.waitUntil(15000) { journal.data?.assistant?.model == "chat-pro" }
            val saved = vault.read().assistant
            assertEquals(choices,saved.availableModels)
            settings(saved)
            press("刷新列表")
            await("模拟离线")
            press("切换模型（3）")
            click("chat-fast")
            press("保存设置")
            ui.waitUntil(15000) { journal.data?.assistant?.model == "chat-fast" }
            assertEquals(2,calls)
            assertEquals(saved.copy(model = "chat-fast"),vault.read().assistant)
            settings(vault.read().assistant)
            ui.onNodeWithText("保存设置").performScrollTo()
            snapshot("assistant-models")
        } finally { vault.write(DeviceData()) }
    }

    @Test fun coachPreviewAndAdviceRequireExplicitActions() {
        await("添加第一位联系人")
        val day = LocalDate.now()
        val p = Person(name = "林溪",phone = "00000000000")
        val config = AssistantConfig(true,"https://example.org/chat","演示模型",availableModels = listOf("演示模型","另一模型"))
        val book = Book().save(p).record(Encounter(personId = p.id,day = day.toEpochDay()-2,kind = "通话",note = "谈过周末办摄影展"))
        var request = ""
        var saved = ""
        var due: Long? = null
        ui.runOnIdle {
            ui.activity.setContent {
                androidx.compose.material3.MaterialTheme(colorScheme = daylight) {
                    androidx.compose.material3.Surface {
                        androidx.compose.foundation.layout.Column {
                            Coach(p,book,day,config,{},{},{ type,text,date ->
                                assertEquals(Category.TASK,type)
                                saved = text
                                due = date
                            }) { service,input ->
                                assertEquals("另一模型",service.model)
                                request = input
                                Advice("谈过周末办摄影展","有具体共同话题，亲疏仍需更多依据。","愿意讨论，未必有档期。",
                                    "可以先提供场地清单。","尚未约定合作时间。","先确认需求，再提出分工。","是否需要场地信息？",
                                    "两天后发一条简短消息，先问需求。",2,"周末的展准备得怎么样？","需要我整理几处场地吗？","留出空间，不连续催问。")
                            }
                        }
                    }
                }
            }
        }
        await("联系前先看")
        ui.onAllNodesWithText("谈过周末办摄影展",substring = true)[1].performScrollTo().performClick()
        ui.onNodeWithText("预览 AI 分析资料").performScrollTo().performClick()
        await("发送前核对")
        ui.onNodeWithText("仅本次切换模型").performScrollTo().performClick()
        ui.onNodeWithText("另一模型").performClick()
        ui.onNodeWithText("本次模型  另一模型").assertExists()
        assertEquals("演示模型",config.model)
        snapshot("coach-review")
        val longInput = "谈过周末办摄影展\n" + List(70) { "第$it 段" + "讨论细节".repeat(25) }.joinToString("\n")
        val excerpt = longInput.contextWindow()
        assertTrue(excerpt.compressed)
        ui.onNode(hasSetTextAction()).performTextReplacement(longInput)
        ui.onNodeWithText(excerpt.text).assertExists()
        assertTrue(request.isEmpty())
        ui.onNodeWithText("确认发送并分析").performScrollTo().performClick()
        await("沟通建议")
        assertEquals(excerpt.text,request)
        assertTrue(request.contains("谈过周末办摄影展"))
        assertFalse(request.contains(p.name) || request.contains(p.phone))
        snapshot("coach-advice")
        assertTrue(saved.isEmpty())
        ui.onNodeWithText("拟一条跟进待办").performScrollTo()
        ui.onNodeWithTag("chip-直接").performScrollTo().performClick()
        ui.onNodeWithText("拟一条跟进待办").performScrollTo()
        snapshot("coach-action")
        click("拟一条跟进待办")
        assertTrue(saved.contains("需要我整理几处场地吗？"))
        assertEquals(day.toEpochDay()+2,due)
    }

    @Test fun directoryQueryAndLongPressLaunchDraft() {
        val p = Person(name = "顾言")
        val b = Book().save(p).save(Person(name = "叶青")).record(Encounter(personId = p.id,
            day = LocalDate.now().toEpochDay(),kind = "见面",note = "关于摄影展的讨论"))
        seeded(b) { _,vault ->
            click("人脉")
            ui.onNode(hasSetTextAction()).performTextInput("足迹:摄影")
            await("已显示 1 / 2 位联系人")
            ui.onNodeWithText("关于摄影展的讨论",substring = true).assertExists()
            snapshot("find")
            ui.onNodeWithText("顾言").performTouchInput { longClick() }
            click("添加待办")
            await("新增记录")
            ui.onNodeWithText("与 顾言").assertExists()
            ui.onNodeWithText("保存").assertIsNotEnabled()
            assertEquals(b,vault.read().book)
        }
    }

    @Test fun integrityCheckLeavesTheVaultAlone() {
        seeded(Book().save(Person(name = "林溪"))) { _,vault ->
            val before = vault.read()
            click("我的")
            click("数据管理")
            await("数据安全检查")
            ui.onNodeWithText("检查本机").performScrollTo().performClick()
            ui.waitUntil(15000) { ui.onAllNodesWithText("未发现缺失或损坏",substring = true).fetchSemanticsNodes().isNotEmpty() }
            snapshot("integrity")
            assertEquals(before,vault.read())
        }
    }
}
