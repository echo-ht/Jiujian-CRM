package app.jiujian

import kotlinx.serialization.json.*

internal fun AssistantConfig.payload(route: AssistantRoutes,instruction: String,input: String) = buildJsonObject {
    put("model",model)
    put("stream",stream)
    // Older Chat Completions gateways may reject optional OpenAI parameters.
    if (route.protocol == AssistantProtocol.RESPONSES || route.request.host == "api.openai.com")
        put("store",false)
    if (route.protocol == AssistantProtocol.RESPONSES) {
        put("instructions",instruction)
        put("input",input)
    } else {
        putJsonArray("messages") {
            addJsonObject { put("role","system"); put("content",instruction) }
            addJsonObject { put("role","user"); put("content",input) }
        }
    }
}

private fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.array(key: String) = (get(key) as? JsonArray).orEmpty()
private fun JsonObject.checkError() {
    if (get("error") != null && get("error") != JsonNull || string("type") == "error")
        throw AssistantError("服务返回错误，请检查模型和接口权限")
}

private fun incomplete(): Nothing = throw AssistantError("回复未完成，请缩短输入或切换模型")
private fun refused(): Nothing = throw AssistantError("模型未接受这次请求，请调整输入")
private fun checkFinish(reason: String?) {
    when (reason) {
        "length" -> incomplete()
        "content_filter" -> refused()
        "function_call","tool_calls" -> throw AssistantError("模型返回了工具调用，请选择能直接回复文字的模型")
        null,"stop" -> Unit
        else -> incomplete()
    }
}

private fun JsonObject.parts(): String {
    if (!string("refusal").isNullOrBlank()) refused()
    return when (val value = get("content")) {
        is JsonPrimitive -> value.takeIf { it.isString }?.content.orEmpty()
        is JsonArray -> value.joinToString("") {
            val part = it.jsonObject
            when (part.string("type")) {
                "text","output_text" -> part.string("text").orEmpty()
                "refusal" -> refused()
                else -> ""
            }
        }
        else -> ""
    }
}

private fun JsonObject.responseText(): String {
    checkError()
    if (string("status") !in listOf(null,"completed")) incomplete()
    // 'output' can start with one or more reasoning or tool items. Never
    // display their hidden content as the assistant's reply.
    val messages = array("output").mapNotNull { item ->
        val obj = item.jsonObject
        if (obj.string("type") != "message" || obj.string("role") !in listOf(null,"assistant")) return@mapNotNull null
        if (obj.string("status") !in listOf(null,"completed")) incomplete()
        obj.parts()
    }
    return if (messages.isEmpty()) string("output_text").orEmpty() else messages.joinToString("\n")
}

private fun JsonObject.chatText(): String {
    checkError()
    val choice = getValue("choices").jsonArray.first().jsonObject
    checkFinish(choice.string("finish_reason"))
    return choice.getValue("message").jsonObject.parts()
}

private fun streamText(raw: String,responses: Boolean): String {
    val result = StringBuilder()
    var finished = false
    val data = mutableListOf<String>()
    // SSE records are separated by an empty line. Usage-only records can have
    // no choices. A partial response must never reach the CRM as a valid result.
    for (line in (raw + "\n\n").lineSequence()) {
        if (line.startsWith("data:")) data.add(line.substring(5).removePrefix(" "))
        if (line.isNotEmpty() || data.isEmpty()) continue
        val body = data.joinToString("\n").trim()
        data.clear()
        if (body.isEmpty()) continue
        if (body == "[DONE]") {
            if (responses) incomplete()
            finished = true
            break
        }
        val event = Json.parseToJsonElement(body).jsonObject
        event.checkError()
        if (responses) {
            when (event.string("type")) {
                "response.failed","response.incomplete","response.cancelled" -> incomplete()
                "response.refusal.delta","response.refusal.done" -> refused()
                "response.output_text.delta" -> result.append(event.string("delta").orEmpty())
                "response.completed" -> {
                    val response = event.getValue("response").jsonObject
                    return response.responseText().ifEmpty { result.toString() }
                }
            }
        } else {
            val choice = event.array("choices").firstOrNull { (it.jsonObject["index"] as? JsonPrimitive)?.intOrNull in listOf(0,null) }
                ?.jsonObject ?: continue
            val reason = choice.string("finish_reason")
            checkFinish(reason)
            if (reason == "stop") finished = true
            result.append((choice["delta"] as? JsonObject)?.parts().orEmpty())
        }
        if (result.length > 8000) throw AssistantError("模型回复过长，请缩短输入")
    }
    if (!finished) incomplete()
    return result.toString()
}

internal fun replyContent(raw: String,protocol: AssistantProtocol): String {
    val text = raw.removePrefix("\uFEFF").trim()
    val responses = protocol == AssistantProtocol.RESPONSES
    val content = if (text.startsWith("{")) {
        val root = Json.parseToJsonElement(text).jsonObject
        if (responses) root.responseText() else root.chatText()
    } else streamText(text,responses)
    return content.trim().also { require(it.length in 1..8000) }
}
