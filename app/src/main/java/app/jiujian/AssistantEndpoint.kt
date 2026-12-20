package app.jiujian

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Serializable
enum class AssistantProtocol(val label: String,val suffix: String) {
    CHAT("Chat Completions","/chat/completions"),
    RESPONSES("Responses","/responses"),
    EXACT("自定义完整地址","")
}

internal const val OPENAI_BASE = "https://api.openai.com/v1"
internal data class AssistantRoutes(val protocol: AssistantProtocol,val request: HttpUrl,val models: HttpUrl?)

private fun safeUrl(address: String): HttpUrl? {
    val value = address.trim()
    if (!value.startsWith("https://",true) || value.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    if (value.substringAfter("://").substringBefore('/').let { it.isBlank() || '@' in it }) return null
    return value.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
    }
}

private fun String.explicitProtocol() = when {
    endsWith(AssistantProtocol.RESPONSES.suffix) -> AssistantProtocol.RESPONSES
    endsWith(AssistantProtocol.CHAT.suffix) -> AssistantProtocol.CHAT
    else -> null
}

// Null protocol is the pre-1.5 format. Keep nonstandard full URLs verbatim.
private fun HttpUrl.inferredProtocol(): AssistantProtocol {
    val path = encodedPath.trimEnd('/')
    return path.explicitProtocol() ?: if (path.isEmpty() || path.endsWith("/v1") || path.endsWith("/models"))
        AssistantProtocol.CHAT else AssistantProtocol.EXACT
}

private fun HttpUrl.basePath(): String {
    val path = encodedPath.trimEnd('/')
    if (path.isEmpty()) return "/v1"
    return path.removeSuffix(path.explicitProtocol()?.suffix ?: "/models")
}

private fun HttpUrl.at(path: String) = newBuilder().encodedPath(path).build()
private fun String.headerValue() = all { it.code in 33..126 }

@Serializable
data class AssistantConfig(val enabled: Boolean = false,val endpoint: String = "",
                           val model: String = "",val token: String = "",
                           val availableModels: List<String> = emptyList(),
                           val protocol: AssistantProtocol? = null,
                           val organization: String = "",val project: String = "",val stream: Boolean = false) {
    internal fun selectedProtocol() = protocol ?: safeUrl(endpoint)?.inferredProtocol() ?: AssistantProtocol.CHAT

    internal fun routes(): AssistantRoutes? {
        val url = safeUrl(endpoint) ?: return null
        val api = protocol ?: url.inferredProtocol()
        if (api == AssistantProtocol.EXACT) return AssistantRoutes(api,url,null)
        val base = url.basePath()
        return AssistantRoutes(api,url.at(base+api.suffix),url.at(base+"/models"))
    }

    fun withEndpoint(value: String): AssistantConfig {
        val next = value.trim()
        if (next == endpoint) return this
        val url = safeUrl(next)
        val api = if (protocol == AssistantProtocol.EXACT) protocol else url?.encodedPath?.trimEnd('/')?.explicitProtocol()
            ?: if (selectedProtocol() == AssistantProtocol.EXACT && url?.inferredProtocol() == AssistantProtocol.CHAT)
                AssistantProtocol.CHAT else selectedProtocol()
        val updated = copy(endpoint = next,protocol = api)
        val previous = routes()
        val sameService = previous != null && previous.models != null && previous.models == updated.routes()?.models
        return if (sameService) updated else updated.copy(token = "",organization = "",project = "",availableModels = emptyList())
    }

    fun withProtocol(api: AssistantProtocol): AssistantConfig {
        if (selectedProtocol() == api) return this
        val url = safeUrl(endpoint)
        val address = when {
            url == null -> endpoint
            api == AssistantProtocol.EXACT -> copy(protocol = AssistantProtocol.CHAT).routes()!!.request.toString()
            url.encodedPath.trimEnd('/').explicitProtocol() == null -> endpoint
            url.basePath().isEmpty() -> url.at(api.suffix).toString()
            else -> url.at(url.basePath()).toString()
        }
        val next = copy(endpoint = address,protocol = api)
        return if (routes()?.models == next.routes()?.models) next else next.copy(availableModels = emptyList())
    }

    fun withToken(value: String) = if (value.trim() == token) this else
        copy(token = value.trim(),availableModels = emptyList())

    internal fun headersValid() = token.headerValue() && project.headerValue() && organization.headerValue()
    internal fun serviceUrl() = routes()?.request?.takeIf { headersValid() }
    internal fun modelsUrl() = routes()?.models?.takeIf { headersValid() }
    internal fun destination() = routes()?.request?.toString() ?: "地址无效"
    fun valid() = serviceUrl() != null && model.isNotBlank() && model.length <= 160 && model.none(Char::isISOControl)
}

internal fun AssistantConfig.embeddingUrl() = modelsUrl()?.let { it.newBuilder().setPathSegment(it.pathSize-1,"embeddings").build() }
