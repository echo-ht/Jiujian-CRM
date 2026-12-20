package app.jiujian

// Count UTF-16 units like AssistantClient. No model-specific tokenizer, stored
// summaries or additional requests. Always rebuild from the selected branch.
internal const val EXCERPT = "【本机摘录】"
internal data class ContextWindow(val text: String,val originalLength: Int = text.length,
                                  val limit: Int = 6000,val omitted: Set<Int> = emptySet()) {
    val compressed get() = text.length < originalLength
    val valid get() = text.isNotBlank() && text.length <= limit
}

// Bound date components to keep matching linear even for long pasted numbers.
private val protectedFact = Regex(
    """拒绝|婉拒|谢绝|不再|不要|不想|不希望|别再|请勿|不必|别给|别找|别发|不愿|不行|不考虑|不接|不可以|不允许|勿扰|不方便|不同意|不接受|不联系|别联系|停止|暂停|恢复联系|""" +
    """延期|推迟|找到了|已发|没同意|未同意|先别|算了|更正|""" +
    """承诺|答应|约定|说好|商定|确认过|我会|我来|我负责|定在|说定|计划变更|截止|到期|最晚|期限|目标|底线|限制|条件|""" +
    """本次目的|发起情况|对方反应|我观察到的情况|我的备选|我能提供的帮助|实际反馈|完全独立|当前阶段|^拟行动 |只考虑|不安排联系人|预计检查日|已有联系计划|""" +
    """(?:今天|明天|后天|周[一二三四五六日天]|\d{1,2}月\d{1,2}日).{0,16}(?:前|交|发|见|约|聊)"""
)

// One block is a whole source line or a complete exchange. Keep original
// ordering and mark every gap. Never truncate protected evidence to make it fit.
internal fun packContext(blocks: List<String>,limit: Int = 6000,prefix: String = "",suffix: String = ""): ContextWindow {
    val original = prefix + blocks.joinToString("\n") + suffix
    val full = ContextWindow(original,limit = limit)
    if (original.length <= limit * 85 / 100 || blocks.size <= 2) return full
    val keep = BooleanArray(blocks.size)
    var used = prefix.length + suffix.length - 1
    fun include(i: Int) {
        keep[i] = true
        used += blocks[i].length + 1
    }
    for (i in blocks.indices) {
        if (i == 0 || i >= blocks.size-2 || protectedFact.containsMatchIn(blocks[i]) ||
            hasCorrection(blocks[i]) || (limit == CHAT_LIMIT && hasChatCommitment(blocks[i]))) include(i)
    }
    val target = limit * 70 / 100
    for (i in blocks.indices.reversed()) {
        if (!keep[i] && used + blocks[i].length + 1 <= target) include(i)
    }
    val omitted = mutableSetOf<Int>()
    val pieces = mutableListOf<String>()
    for (i in blocks.indices) {
        if (keep[i]) pieces.add(blocks[i]) else {
            omitted.add(i)
            if (keep[i-1]) pieces.add(EXCERPT)
        }
    }
    val compact = prefix + pieces.joinToString("\n") + suffix
    if (compact.length >= original.length || compact.length > limit) return full
    return ContextWindow(compact,original.length,limit,omitted)
}

internal fun String.contextWindow(limit: Int = 6000): ContextWindow =
    if (length <= limit * 85 / 100) ContextWindow(this,limit = limit)
    else packContext(if (limit == CHAT_LIMIT) chatMessages(this) else split('\n'),limit)

// Match the actual sent evidence, never generated field names, omitted
// material, option titles or simulated dialogue.
private val headings = listOf("本次目的","发起情况","对方反应","我观察到的情况","我能提供的帮助",
    "我的备选和底线","目标","成功条件","截止","当前阶段","拟行动","资源","实际反馈","指定视角")
internal fun String.evidenceBody(): String {
    val line = trim()
    if (line == EXCERPT || line.startsWith("指定视角 · ") ||
        line == "请仅从对方已知的情况提出质疑。") return ""
    val key = headings.firstOrNull { line == it || line.startsWith("$it ") }
    return if (key == null) line else line.removePrefix(key).trimStart()
}

internal fun String.supportsQuote(quote: String): Boolean = quote.canQuote() &&
    lineSequence().any { quote in it.evidenceBody() }

internal fun String.safePrefix(limit: Int) = take(limit).dropLastWhile { it.isHighSurrogate() }
internal fun String.safeSuffix(limit: Int) = takeLast(limit).dropWhile { it.isLowSurrogate() }

internal fun String.excerpt(limit: Int,tail: Boolean = false): String = when {
    length <= limit -> this
    tail -> "$EXCERPT\n" + safeSuffix(limit)
    else -> safePrefix(limit) + "\n$EXCERPT"
}
