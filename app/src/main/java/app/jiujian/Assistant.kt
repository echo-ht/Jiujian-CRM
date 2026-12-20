package app.jiujian

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

enum class AssistantMode(val title: String, val instruction: String) {
    COACH("关系分析",COACH_PROMPT),
    EXTRACT("整理互动",EXTRACT_PROMPT),
    SUGGEST("生成联系建议",SUGGEST_PROMPT)
}

data class AssistantResult(val text: String,val place: String = "",val next: String = "",val advice: Advice? = null) {
    fun asNote() = listOfNotNull(text.takeIf { it.isNotBlank() }?.let { "摘要  $it" },
        next.takeIf { it.isNotBlank() }?.let { "待跟进  $it" }).joinToString("\n")
}

class AssistantError(message: String) : IOException(message)

private fun parseModels(raw: String): List<String> {
    val data = Json.parseToJsonElement(raw).jsonObject.getValue("data").jsonArray
    val ids = data.mapNotNull { entry ->
        val id = (entry as? JsonObject)?.get("id") as? JsonPrimitive
        id?.takeIf { it.isString }?.content?.trim()?.takeIf {
            it.length in 1..160 && it.none(Char::isISOControl)
        }
    }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
    if (ids.isEmpty()) throw AssistantError("没有可选模型，请检查权限或手动输入模型名称")
    return ids
}

private fun jsonReply(content: String) = Json.parseToJsonElement(
    content.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()).jsonObject

private fun parseReply(content: String,mode: AssistantMode,input: String): AssistantResult {
    if (mode == AssistantMode.SUGGEST) {
        if ("[暂停联系]" in content) throw AssistantError("对方已表示不想再联系，建议先暂停。")
        return AssistantResult(content)
    }
    val fields = jsonReply(content)
    if (mode == AssistantMode.COACH) return AssistantResult("",advice = parseAdvice(fields,input))
    fun field(key: String): String {
        val value = fields[key]?.jsonPrimitive ?: return ""
        require(value.isString)
        return value.content.trim()
    }
    val result = AssistantResult(field("summary"),field("place"),field("next"))
    require(result.text.isNotEmpty() || result.place.isNotEmpty() || result.next.isNotEmpty())
    return result
}

// This client accepts only the text explicitly reviewed by the user, never a Book or Person.
class AssistantClient(transport: OkHttpClient = OkHttpClient()) {
    private val client = transport.newBuilder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).readTimeout(45,TimeUnit.SECONDS).callTimeout(60,TimeUnit.SECONDS).build()

    // Deep comparison can take longer than a short draft, especially without streaming.
    private val reasoningClient = client.newBuilder().readTimeout(100,TimeUnit.SECONDS)
        .callTimeout(125,TimeUnit.SECONDS).build()

    suspend fun ask(config: AssistantConfig,mode: AssistantMode,text: String): AssistantResult =
        complete(config,mode.instruction,text) { parseReply(it,mode,text) }

    internal suspend fun chatReview(config: AssistantConfig,text: String,date: java.time.LocalDate): ChatReview {
        require(text.isNotBlank() && text.length <= CHAT_LIMIT)
        return complete(config,CHAT_INSTRUCTION,"聊天日期 $date\n$text") { parseChat(jsonReply(it),date) }
    }

    internal suspend fun dossier(config: AssistantConfig,rows: List<Encounter>,day: Long): List<ProfileFact> =
        complete(config,DOSSIER_INSTRUCTION,dossierInput(rows)) { parseDossier(jsonReply(it),rows,day) }

    internal suspend fun counsel(config: AssistantConfig,query: StrategyQuery): CounselReply {
        require(query.valid)
        return complete(config,query.instruction,query.payload,query.mode == Counsel.OPTIONS || query.mode == Counsel.NEXT) { parseCounsel(jsonReply(it),query) }
    }

    internal suspend fun embed(config: AssistantConfig,model: String,query: String,clips: List<String>): List<Double> {
        require(config.enabled && config.valid() && model.isNotBlank() && model.length <= 160)
        require(query.isNotBlank() && query.length <= 240 && clips.size in 1..12 && clips.all { it.isNotBlank() && it.length <= 360 })
        val payload = buildJsonObject {
            put("model",model)
            put("encoding_format","float")
            putJsonArray("input") { add(query); clips.forEach { add(it) } }
        }
        val request = Request.Builder().url(requireNotNull(config.embeddingUrl()))
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        return execute(request,config,2*1024*1024,"向量缺失或格式无效，请检查嵌入模型") {
            parseSimilarity(it,clips.size)
        }
    }

    internal suspend fun research(config: AssistantConfig,query: String,day: Long): List<ChannelHit> {
        require(config.enabled && config.valid() && config.selectedProtocol() == AssistantProtocol.RESPONSES)
        require(query.isNotBlank() && query.length <= 240)
        val payload = buildJsonObject {
            put("model",config.model)
            put("input",query)
            put("instructions",RESEARCH_PROMPT)
            put("store",false)
            put("stream",false)
            putJsonArray("tools") { addJsonObject { put("type","web_search") } }
            put("tool_choice","required")
        }
        val request = Request.Builder().url(requireNotNull(config.serviceUrl()))
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        return execute(request,config,1024*1024,"没有可核对的搜索引用，请更换关键词或检查模型是否支持网页搜索") {
            channelResults(it,day)
        }
    }

    internal suspend fun practice(config: AssistantConfig,request: PracticeRequest): PracticeAnswer =
        complete(config,if (request.review) REVIEW_PROMPT else ROLE_PROMPT, request.text) {
            parsePractice(jsonReply(it),request)
        }

    private suspend fun <T> complete(config: AssistantConfig,instruction: String,text: String,deep: Boolean = false,parse: (String) -> T): T {
        require(config.enabled && config.valid() && text.isNotBlank() && text.length <= 6000)
        val route = requireNotNull(config.routes())
        val payload = config.payload(route,instruction,text)
        val request = Request.Builder().url(route.request)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        return execute(request,config,if (config.stream) 2*1024*1024 else 256*1024,
            "模型回复格式不正确或过长，请检查协议与模型",transport = if (deep) reasoningClient else client) {
            parse(replyContent(it,route.protocol))
        }
    }

    suspend fun test(config: AssistantConfig) {
        complete(config,"只回复 OK，不能添加任何其他文字。","连接测试") { text ->
            if (!text.equals("OK",ignoreCase = true)) throw AssistantError("已收到回复，但模型没有按要求返回 OK")
        }
    }

    suspend fun models(config: AssistantConfig): List<String> {
        require(config.enabled)
        val request = Request.Builder().url(requireNotNull(config.modelsUrl())).get()
        return execute(request,config,2*1024*1024,"模型列表格式不兼容或过长，请手动输入",parse = ::parseModels)
    }

    private suspend fun <T> execute(builder: Request.Builder,config: AssistantConfig,limit: Int,
                                    invalidResponse: String,transport: OkHttpClient = client,parse: (String) -> T): T {
        if (config.token.isNotEmpty()) builder.header("Authorization","Bearer ${config.token}")
        if (config.organization.isNotEmpty()) builder.header("OpenAI-Organization",config.organization)
        if (config.project.isNotEmpty()) builder.header("OpenAI-Project",config.project)
        val request = builder.build()
        return suspendCancellableCoroutine { continuation ->
            val call = transport.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call,e: IOException) {
                    continuation.resumeWithException(AssistantError(when (e) {
                        is java.io.InterruptedIOException -> "请求超时，请稍后重试或切换模型"
                        is javax.net.ssl.SSLException -> "无法建立安全连接，请检查服务证书"
                        else -> "请求失败，请检查网络与服务地址"
                    }))
                }
                override fun onResponse(call: Call,response: Response) {
                    val result = try {
                        response.use { res ->
                            if (!res.isSuccessful) throw AssistantError(when (res.code) {
                                400,422 -> "接口不接受此请求，请核对协议和模型，或关闭流式接收"
                                401 -> "身份验证失败，请检查 API 密钥"
                                403 -> "访问被拒绝，请检查密钥、项目与模型权限"
                                404,405 -> "未找到接口或模型，请检查请求路径与模型名称"
                                429 -> "请求受限，请稍后再试"
                                in 300..399 -> "接口要求跳转，请填写最终地址"
                                else -> "模型接口返回 HTTP ${res.code}"
                            })
                            val raw = requireNotNull(res.body).byteStream().limited(limit).decodeToString()
                            parse(raw)
                        }
                    } catch (e: Exception) {
                        continuation.resumeWithException(e as? AssistantError ?: AssistantError(invalidResponse))
                        return
                    }
                    continuation.resume(result)
                }
            })
        }
    }
}
