package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Serializable
data class PublicChannel(val title: String,val url: String,val found: Long,val verified: Long? = null) {
    internal fun valid(): Boolean {
        if (title.isBlank() || title.length > 200 || title.any { it.isISOControl() }) return false
        if (url.length > 2048 || url.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
        val target = url.toHttpUrlOrNull() ?: return false
        val host = target.host.trimEnd('.')
        return target.isHttps && target.username.isEmpty() && target.password.isEmpty() &&
            '.' in host && !host.endsWith(".local") && !host.endsWith(".localhost") &&
            host.any { it in 'a'..'z' } && ':' !in host && target.port == 443
    }
}

internal data class ChannelHit(val link: PublicChannel,val summary: String)

internal fun channelResults(raw: String,day: Long): List<ChannelHit> {
    val root = Json.parseToJsonElement(raw).jsonObject
    require(root["status"]?.jsonPrimitive?.content == "completed" && root["error"].let { it == null || it == JsonNull })
    fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
    val output = root.getValue("output").jsonArray.map { it.jsonObject }
    require(output.any { it.string("type") == "web_search_call" && it.string("status") == "completed" })
    val hits = mutableListOf<ChannelHit>()
    val answers = mutableListOf<JsonObject>()
    for (message in output) {
        if (message.string("type") != "message" || message.string("role") != "assistant" ||
            message.string("status") != "completed") continue
        for (part in message.getValue("content").jsonArray.map { it.jsonObject }) {
            if (part.string("type") != "output_text") continue
            answers.add(part)
            val text = part.string("text")
            for (item in (part["annotations"] as? JsonArray).orEmpty()) {
                val a = item.jsonObject
                if (a.string("type") != "url_citation") continue
                val start = a["start_index"]?.jsonPrimitive?.intOrNull ?: continue
                val end = a["end_index"]?.jsonPrimitive?.intOrNull ?: continue
                if (start !in text.indices || end !in start+1..text.length) continue
                val link = PublicChannel(a.string("title").trim(),a.string("url"),day)
                if (link.valid()) hits.add(ChannelHit(link,text.substring(0,start).substringAfterLast('\n').trim().takeLast(260)))
            }
        }
    }
    val only = answers.singleOrNull()
    if (only != null && only.string("text").trim() == "未找到可核实的入口" &&
        ("annotations" !in only || only["annotations"]?.jsonArray?.isEmpty() == true)) return emptyList()
    return hits.distinctBy { it.link.url }.take(8).also { require(it.isNotEmpty()) }
}

internal fun PublicChannel.label() = if (verified == null) "待核实 · ${LocalDate.ofEpochDay(found)} 查询"
    else "本人已核实 · ${LocalDate.ofEpochDay(verified)}"
