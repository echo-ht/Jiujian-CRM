package app.jiujian

// Store QQ in the existing encrypted custom fields so older devices can still sync.
internal const val QQ_FIELD = "QQ"

internal enum class Messenger(val label: String, val packageName: String, val accountPattern: Regex) {
    WECHAT("微信", "com.tencent.mm", Regex("[a-zA-Z0-9_-]{4,32}")),
    QQ("QQ", "com.tencent.mobileqq", Regex("[1-9][0-9]{4,11}"))
}

internal fun chatField(key: String): Messenger? = when (key.trim().lowercase().replace(" ","")) {
    "qq","qq号","qq号码","qq账号","qqnumber","企鹅号" -> Messenger.QQ
    "微信","微信号","wechat","wechatid","wx" -> Messenger.WECHAT
    else -> null
}

internal fun qqFields(value: String): Map<String,String> =
    if (value.isBlank()) emptyMap() else mapOf(QQ_FIELD to value.trim())

internal data class ChatAccount(val app: Messenger, val id: String) {
    val canRequestChat get() = app.accountPattern.matches(id)
}

private val separators = Regex("[,，、;；\n]+")
internal fun chatAccounts(app: Messenger, raw: String): List<ChatAccount> {
    if (raw.isBlank()) return emptyList()
    val values = raw.split(separators).map { part ->
        val text = part.trim()
        if (app == Messenger.QQ) text.map { if (it in '０'..'９') '0' + (it - '０') else it }.joinToString("")
        else text
    }.filter(String::isNotBlank)
    // Never extract a partial ID from a note, URL or malformed account list.
    if (values.isEmpty() || values.any { !app.accountPattern.matches(it) })
        return listOf(ChatAccount(app,raw.trim()))
    return values.distinct().map { ChatAccount(app,it) }
}

internal fun Person.accounts(): List<ChatAccount> = buildList {
    addAll(chatAccounts(Messenger.WECHAT,wechat))
    for ((key,value) in extra) {
        val app = chatField(key) ?: continue
        addAll(chatAccounts(app,value))
    }
}.distinct()

internal fun Person.accountText(app: Messenger) = accounts().filter { it.app == app }.joinToString("，") { it.id }
