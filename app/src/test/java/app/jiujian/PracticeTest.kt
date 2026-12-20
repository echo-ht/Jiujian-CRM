package app.jiujian

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PracticeTest {
    private val first = """{"reply":"这个期限太紧了。","quote":"今晚","psychology":"可能感到压力","other":"可能还有安排","risk":"没有确认时间","alternative":"明天方便吗？","reason":"保留选择"}"""
    private val review = """{"turn":1,"quote":"今晚","progress":"从要求到协商","strength":"明确提出需求","psychology":"时间可能带来压力","other":"也可能确实没有空","pitfall":"单方面决定期限","alternative":"你看什么时候方便？","reason":"邀请对方参与","next":"先核对时间","exercise":"下一次提出一个开放式问题"}"""
    private val plan = PracticePlan(customScene,title = "讨论交付",actors = listOf(
        Actor("甲","老同学","谨慎","能协调时间","最近忙"),Actor("乙",resources = "能决定预算")))
    private val request = plan.request(emptyList(),"今晚能交吗？")
    private fun answer(json: String,r: PracticeRequest) = parsePractice(Json.parseToJsonElement(json).jsonObject,r)
    private val a = Round("今晚能交吗？",answer(first,request) as Reaction)

    @Test fun personalDataStaysLocalByDefaultAndOnlySelectedNotesAreUsed() {
        val today = LocalDate.now()
        val p = Person(name = "顾言",company = "云端工作室",wechat = "wx_secret",phone = "13812345678",
            extra = mapOf("沟通风格" to "直接","QQ" to "62345123","证件" to "绝密字段"),
            segment = "同学",context = "和顾言在云端工作室合作",offers = listOf("摄影"),needs = listOf("场地"),
            notes = "私人观点 138-1234-5678 wx_secret foo@example.com 62345123")
        val past = listOf(Encounter(personId = p.id,kind = "通话",note = "未选择的记录",day = today.toEpochDay()))
        val seed = practiceSeed(p,contactBrief(p,past,today),today)
        val setup = PracticePlan(customScene,actors = listOf(seed.actor))
        val automatic = setup.request(emptyList(),"早上好").text
        for (s in listOf("直接","摄影","同学","场地")) assertTrue(s in automatic)
        assertFalse("私人观点" in automatic)
        val privatePlan = setup.copy(actors = listOf(seed.actor.copy(shareNotes = true)),goal = "内部目标",limits = "私人底线")
        val role = privatePlan.request(emptyList(),"你好").text
        val manual = privatePlan.request(listOf(a)).text
        for (secret in listOf("私人观点","内部目标","私人底线")) {
            assertFalse(secret in role)
            assertTrue(secret in manual)
        }
        for (s in listOf("未选择的记录","绝密字段","wx_secret","顾言","云端工作室","1234","example.com","62345","近90天"))
            assertFalse(s,s in manual)
        val stop = past.first().copy(category = Category.NOTE,note = FEEDBACK + STOP)
        assertEquals(Actor(),practiceSeed(p,contactBrief(p,listOf(stop),today),today).actor)
    }

    @Test fun everySceneWorksWithOptionalInputsAndBoundedDialogue() {
        for (scene in scenes) assertTrue(PracticePlan(scene).request(emptyList(),"你好").text.contains(scene.name))
        for (s in listOf("讨论交付","甲","老同学","谨慎","能协调时间","最近忙","乙","能决定预算"))
            assertTrue(s in request.text)
        assertThrows(IllegalArgumentException::class.java) { plan.request(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { plan.request(emptyList()," ") }
        assertThrows(IllegalArgumentException::class.java) { plan.request(List(MAX_ROUNDS) { a },"再来") }
        assertTrue(plan.request(List(MAX_ROUNDS) { a }).review)
        assertFalse(plan.copy(actors = List(5) { Actor() }).valid)
        assertFalse(plan.copy(goal = "原".repeat(1500)).valid)
    }

    @Test fun reviewAndRedoUseOnlyTheSpokenBranchAndVerifyCitations() {
        val second = plan.request(listOf(a),"那可以明天吗？")
        assertTrue("这个期限太紧了" in second.text)
        assertFalse("保留选择" in second.text)
        assertFalse("可能感到压力" in second.text)
        assertThrows(IllegalArgumentException::class.java) { answer(first,second) }
        val b = Round(second.lines.last(),a.response.copy(quote = "明天",reply = "可以"))
        val all = plan.request(listOf(a,b))
        assertTrue("可以明天吗" in all.text)
        assertEquals("今晚",(answer(review,all) as Debrief).quote)
        for (invalid in listOf(review.replace(":1,",":2,"),review.replace(":1,",":8,"),
            review.replace("今晚","后天"),review.replace("明确提出需求",""))) {
            assertThrows(IllegalArgumentException::class.java) { answer(invalid,all) }
        }
        val retry = plan.request(listOf(a,b).take(1),"你什么时候方便？")
        assertFalse("可以明天吗" in retry.text)
        assertEquals(listOf(a.mine,"你什么时候方便？"),retry.lines)
    }

    @Test fun serviceReceivesTheExactPreviewForRoleplayAndReview() {
        val config = AssistantConfig(true,"https://demo.example/chat/completions","demo")
        MockWebServer().use { server ->
            server.start()
            val client = AssistantClient(OkHttpClient.Builder().addInterceptor {
                it.proceed(it.request().newBuilder().url(server.url("/chat/completions")).build())
            }.build())
            for ((input,content) in listOf(request to first,plan.request(listOf(a)) to review,
                request to first.replace("今晚","虚构台词"))) {
                server.enqueue(MockResponse().setBody(buildJsonObject {
                    putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content",content) } } }
                }.toString()))
                if (content.contains("虚构")) {
                    assertThrows(AssistantError::class.java) { runBlocking { client.practice(config,input) } }
                } else {
                    val result = runBlocking { client.practice(config,input) }
                    assertEquals(input.review,result is Debrief)
                }
                val data = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
                val messages = data.getValue("messages").jsonArray
                assertEquals(2,messages.size)
                assertEquals(if (input.review) REVIEW_PROMPT else ROLE_PROMPT,messages.first().jsonObject.getValue("content").jsonPrimitive.content)
                assertEquals(input.text,messages.last().jsonObject.getValue("content").jsonPrimitive.content)
            }
        }
    }
}
