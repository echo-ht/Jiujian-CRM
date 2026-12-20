package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.json.*

internal const val CHAT_LIMIT = 5800
internal const val CHAT_EDIT_LIMIT = 32000

internal enum class ChatPart(val label: String,val field: String) {
    SUMMARY("互动摘要","summary"), UPDATE("对方近况","update"), NEED("正在寻找","need"),
    OFFER("可提供","offer"), TOPIC("下次话题","topic"), PROMISE("我答应的","promise"), ACTION("建议待办","action")
}

internal data class ChatReview(val name: String,val fields: Map<ChatPart,String>,val due: Long?) {
    fun chosen(parts: Set<ChatPart>) = fields.filter { it.key in parts && it.value.isNotBlank() }.mapValues { it.value.trim() }
}

internal fun parseChat(json: JsonObject,chatDate: LocalDate? = null): ChatReview {
    fun field(key: String) = json[key]?.jsonPrimitive?.let {
        require(it.isString && it.content.length <= 1200)
        it.content.trim()
    }.orEmpty()
    val fields = ChatPart.entries.associateWith { field(it.field) }
    require(fields.values.any { it.isNotBlank() })
    val due = runCatching { LocalDate.parse(field("due")).toEpochDay() }.getOrNull()?.takeIf { it in -365000..365000 }
    return ChatReview(field("name").safePrefix(60),fields,due?.takeIf {
        fields.getValue(ChatPart.PROMISE).isNotBlank() && (chatDate == null || it >= chatDate.toEpochDay())
    })
}

private data class ChatLine(val speaker: String?,val body: String,val original: String) {
    val mine get() = speaker == "我"
}

private val chatTime = Regex("""^(?:(?:今天|昨天|前天|上午|下午|晚上)\s*){0,2}\d{1,2}[:：]\d{2}(?:[:：]\d{2})?\s*""")
private val chatSentence = Regex("""[。；]|(?<=[？?！!])""")
private val chatSpeaker = Regex("""^([^：:]{1,20})[：:]\s*""")
private val uncertain = Regex("""[？?]|吗|么[，。！! ]*$|能否|是否|要不要|可不可以|方便不|不方便|不一定|可能|不能|没法|无法|不再|不用|别忘|提醒我|不[会能想]|先不|暂不""")
private val commitment = Regex("""发给|给你发|帮你|介绍|联系|负责|答应|提交|提供|安排|提醒|转给|寄给|带给|我来|帮忙|转账|还你""")
private val updateWords = Regex("搬到|分公司|入职|换工作|离职|创业|最近|准备|升职")

private fun speakerPrefix(raw: String) = chatSpeaker.find(raw)?.takeUnless {
    it.groupValues[1].last().isDigit() && raw.getOrNull(it.value.length)?.isDigit() == true
}

// Preserve the exact input between boundaries, including CRLF and blank lines.
// A timestamp and a standalone name travel with the message they introduce.
internal fun chatMessages(text: String): List<String> = buildList {
    val block = StringBuilder()
    var labelled = false
    var pendingHeader = false
    for (line in text.split('\n')) {
        val raw = line.trim()
        val body = raw.replaceFirst(chatTime,"")
        val prefix = speakerPrefix(body)
        val newMessage = raw != body || prefix != null
        if (block.isNotEmpty() && !pendingHeader && (newMessage || !labelled)) {
            add(block.toString())
            block.clear()
            labelled = false
        }
        if (block.isNotEmpty()) block.append('\n')
        else if (line.isEmpty() && !pendingHeader) {
            add("")
            continue
        }
        block.append(line)
        if (prefix != null) labelled = true
        pendingHeader = when {
            raw.isEmpty() -> pendingHeader
            body.isEmpty() -> true
            else -> prefix != null && prefix.value.length == body.length
        }
    }
    if (block.isNotEmpty()) add(block.toString())
}

private fun chatLines(text: String) = buildList {
    for (message in chatMessages(text)) {
        var speaker: String? = null
        for (line in message.lineSequence()) for (part in line.split(chatSentence)) {
            val raw = part.trim().replaceFirst(chatTime,"")
            val prefix = speakerPrefix(raw)
            if (prefix != null) speaker = prefix.groupValues[1].trim()
            val body = raw.drop(prefix?.value?.length ?: 0).trim()
            if (body.isNotEmpty()) add(ChatLine(speaker,body,raw))
        }
    }
}

private val needPattern = Regex("^(?:正在|在|想|需要)?(?:寻找|找|需要|求推荐)(.+)")
private val offerPattern = Regex("^(?:可以提供|可提供|擅长|主营)(.+)")
private val closed = Regex("取消|作废|撤回|不用|无需|不需要|不再|不必|不要发|别发|不提供|已(?:经)?(?:解决|找到|落实|搞定|完成|发过|发给|发了)|找到.{0,30}了")
private val moveDate = Regex("改到|改为|改成|改期|推迟到|延期到")
private val genericClose = Regex("""^(?:好的?[，,]?|那就|这(?:个|件事)|先|就|已经|已|也|暂时){0,4}(?:取消|作废|不用(?:发)?|无需|不需要|不必|解决|找到|完成|搞定)(?:了|吧|啦|！|!){0,3}$""")
private val genericMove = Regex("^(?:那就|这个|这件事|时间)?(?:" + moveDate.pattern + ")")
private val filler = Regex("明天|后天|今天|周[一二三四五六日天]|发给你|给你发|我会|答应|帮你|提供|需要|寻找|介绍|负责|安排|提交|我来|提醒|转给|寄给|带给|帮忙|联系|已经|[，、, ]")
private val tentative = Regex("可能|也许|不一定|还没|尚未|没有|没找到|如果|假如|是否|未必|不确定")
private val shipping = Regex("不用发|别发|不要发|取消发送|无需发|不必发|已(?:经)?发")
private val completedSend = Regex("已(?:经)?发(?:给你|过|了)")

internal fun hasCorrection(text: String) = closed.containsMatchIn(text) || moveDate.containsMatchIn(text)
internal fun hasChatCommitment(text: String) = commitment.containsMatchIn(text)

private data class Candidate(val kind: ChatPart,val value: String,val speaker: String,val dateText: String = value) {
    // A shared industry prefix ("摄影") alone cannot identify "摄影报价".
    private val subjects = filler.split(value).filter { it.length >= 2 }
    fun match(body: String): Int = subjects.maxOfOrNull {
        when {
            it in body -> it.length + 1
            body.startsWith(it.takeLast(2)) && it.takeLast(2) !in listOf("团队","服务") -> 1
            else -> 0
        }
    } ?: 0
}

private fun correctionTarget(active: List<Candidate>,line: ChatLine,body: String,move: Boolean,
                             justClosed: Boolean): Candidate? {
    if (tentative.containsMatchIn(body) || (!line.mine && completedSend.containsMatchIn(body))) return null
    val kind = when {
        move || shipping.containsMatchIn(body) -> ChatPart.PROMISE
        "找到" in body || "不需要" in body -> ChatPart.NEED
        "不提供" in body -> ChatPart.OFFER
        else -> null
    }
    val candidates = active.filter {
        (kind == null || it.kind == kind) && (it.kind == ChatPart.PROMISE || it.speaker == line.speaker)
    }
    val scored = candidates.map { it to it.match(body) }
    val best = scored.maxOfOrNull { it.second } ?: return null
    // Ambiguous references leave the candidates in the editable checklist.
    return when {
        best > 0 -> scored.singleOrNull { it.second == best }?.first
        genericMove.containsMatchIn(body) || (!justClosed && genericClose.matches(body)) -> candidates.singleOrNull()
        else -> null
    }
}

private fun currentItems(lines: List<ChatLine>): List<Candidate> {
    val active = mutableListOf<Candidate>()
    var justClosed = false
    for (line in lines) {
        val body = line.body
        if ('?' in body || '？' in body || body.endsWith("吗")) continue
        if (hasCorrection(body)) {
            val changes = body.split('，',',').filter(::hasCorrection)
            for (clause in if (changes.size > 1) changes else listOf(body)) {
                val shift = moveDate.find(clause)
                val target = correctionTarget(active,line,clause,shift != null,justClosed) ?: continue
                justClosed = shift == null
                if (shift == null) active.remove(target)
                else {
                    val change = clause.substring(shift.range.first)
                    active[active.indexOf(target)] = target.copy(value = target.value+"（"+change+"）",dateText = change)
                }
            }
            continue
        }
        justClosed = false
        if (uncertain.containsMatchIn(body)) continue
        if (line.mine) {
            if (commitment.containsMatchIn(body)) active.add(Candidate(ChatPart.PROMISE,body,"我"))
        } else if (line.speaker != null && !inactiveResource(body.removePrefix("我").trim())) {
            val resource = body.removePrefix("我").trim()
            needPattern.find(resource)?.let { active.add(Candidate(ChatPart.NEED,it.groupValues[1],line.speaker)) }
            offerPattern.find(resource)?.let { active.add(Candidate(ChatPart.OFFER,it.groupValues[1],line.speaker)) }
        }
    }
    return active
}

internal fun localChat(text: String,date: LocalDate): ChatReview {
    val lines = chatLines(text)
    val other = lines.filterNot { it.mine }
    val items = currentItems(lines)
    fun item(kind: ChatPart) = items.firstOrNull { it.kind == kind }
    fun after(pattern: String,values: List<String>): String {
        val regex = Regex(pattern)
        return values.firstNotNullOfOrNull { regex.find(it)?.groupValues?.last()?.trim() }.orEmpty()
    }
    val promise = item(ChatPart.PROMISE)
    val due = promise?.dateText?.let { time ->
        parsePhrase(time,emptyList(),date).date.takeIf {
            it > date || (it == date && "今天" in time)
        }?.toEpochDay()
    }
    val name = other.mapNotNull { it.speaker }.firstOrNull {
        it !in listOf("对方","时间","待办","提醒我") && it.any(Char::isLetter)
    }.orEmpty()
    val raw = text.split('\n','。','；').map(String::trim).filter(String::isNotEmpty)
    return ChatReview(name,mapOf(
        ChatPart.SUMMARY to raw.take(8).joinToString("。").safePrefix(800),
        ChatPart.UPDATE to other.firstOrNull { updateWords.containsMatchIn(it.body) }?.original.orEmpty(),
        ChatPart.NEED to item(ChatPart.NEED)?.value.orEmpty(),
        ChatPart.OFFER to item(ChatPart.OFFER)?.value.orEmpty(),
        ChatPart.TOPIC to after("(?:下次聊|下回聊|下次问问)(.+)",raw),
        ChatPart.PROMISE to promise?.value.orEmpty(),ChatPart.ACTION to after("(?:提醒我|待办[：:]|记得)(.+)",raw)
    ).mapValues { it.value.safePrefix(1200) },due)
}

internal data class ChatImport(val contact: Person,val newContact: Boolean,val day: Long,
                              val selected: Map<ChatPart,String>,val due: Long?,val actionDay: Long) {
    // All selected changes go through one book revision and one encrypted write.
    fun apply(book: Book): Book {
        require(contact.active && contact.name.isNotBlank() && selected.isNotEmpty() && day in -365000..365000)
        require(if (newContact) contact.id !in book.people else book.people[contact.id] == contact)
        require(selected.values.all { it.isNotBlank() && it.length <= 1200 })
        fun list(key: ChatPart) = splitInterests(selected[key].orEmpty())
        val topic = selected[ChatPart.TOPIC]
        val next = contact.copy(needs = (contact.needs + list(ChatPart.NEED)).distinct(),
            offers = (contact.offers + list(ChatPart.OFFER)).distinct(),
            topics = if (topic == null || topic in contact.topics.lines()) contact.topics
                else listOf(contact.topics,topic).filter(String::isNotBlank).joinToString("\n"))
        var result = if (newContact || next != contact) book.save(next) else book
        fun add(category: Category,kind: String,note: String,date: Long) {
            require(date in -365000..365000)
            if (result.events.values.none { !it.deleted && !it.trashed && it.personId == contact.id && it.singlePerson &&
                    it.category == category && it.kind == kind && it.day == date && it.note.trim() == note }) {
                result = result.record(Encounter(personId = contact.id,day = date,kind = kind,note = note,category = category))
            }
        }
        val notes = listOfNotNull(selected[ChatPart.SUMMARY],selected[ChatPart.UPDATE]?.let { "近况 · $it" })
        if (notes.isNotEmpty()) add(Category.TALK,"消息",notes.joinToString("\n"),day)
        selected[ChatPart.PROMISE]?.let { add(Category.TASK,"我答应的",it,requireNotNull(due)) }
        selected[ChatPart.ACTION]?.let { add(Category.TASK,"其他",it,actionDay) }
        return result
    }
}
