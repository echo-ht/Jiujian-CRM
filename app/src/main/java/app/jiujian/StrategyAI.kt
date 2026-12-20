package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.json.*

internal enum class Counsel(val label: String,val instruction: String) {
    PLAN("制定周期计划","按确认入口、核实需求、商定条件、验收复盘的顺序恰好返回四项。当前阶段以前的任务只说明已完成的阶段范围，不补编结果，不要求用户重做。重点写清当前阶段第一步、验收依据和遇阻后的独立办法。检查日不等于已获对方承诺的交付日。"),
    CHALLENGE("反方谋士","只站在指定角色能知道的事实里，找出最可能改变决策的一处问题，有独立依据时最多三项。不要为了反对而捏造对方的想法。title 写质疑，upside 写对方的收益与其他选择，cost 写可能拒绝的原因，risk 写我方依赖的前提，signal 写另一种解释和能推翻质疑的反证。action 只给低成本核实动作，test 写核实到什么就够了，exit 写前提不成立时怎么收住。"),
    COMPARE("局势推演","按用户输入顺序恰好返回两项，title 逐字等于对应选项。两个方案用同一组事实和同一把尺子比较。summary 先说更倾向哪条、决定性的差异和什么情况下会改选。资料不足就点明需要核对的一件事。每条都写出近期收益、长期代价、最坏局面、可逆性、转向信号和退路，不拿一个方案的理想情况对比另一个的最坏情况。"),
    OPTIONS("三策会诊","恰好返回三条不同策略，依次是低成本验证、有条件互惠、完全独立的备选。独立推进时三条都只走公开途径。summary 直接推荐一条并说明什么时候改选。顶层增加 lenses 对象，psychology、bargain、game、relationship 均为非空字符串，各不超过 180 字。分别写两种可核实的解释、能交换的条件、各方的替代办法、对长期关系的影响。没依据推断心理时，写两种情境解释和验证办法。别把普通请教写成利益博弈。"),
    NEXT("多轮推演","仅用当前角色能知道的原始材料及本角色连续对话。只模拟对最新行动的两种不同反应，恰好返回两项。title 用一句该角色可能说的原话，两项不能只是换词。action 写我方如何接，test 写可观察的核实办法。保持前后一致，已答过的问题不重复问。区分模拟与实际反馈，quote 只来自原始材料。若已明确拒绝，两种应对都要尊重拒绝，不能换人继续施压。"),
    BRIEF("解读简报","像在用户出门前做一次简短交代。第一句说今天先做哪一件和原因，必要时补一句什么可以等。按重要性返回一至三项，不凑满。先处理明确到期的承诺，再看期限与冲突。不同目标涉及同一人时，提醒先核对能否合并沟通。只看到有待办或冲突的数量时，不推测具体事项，不替用户约时间，也不声称已完成或已提醒。")
}

internal fun String.canQuote(): Boolean = trim().let { it.codePointCount(0,it.length) >= 2 }

internal data class StrategyQuery(val mode: Counsel,val text: String,val options: List<String> = emptyList(),
                                  val turns: List<ForecastTurn> = emptyList()) {
    // Keep plan titles local. A role sees only its own consecutive turns, never
    // another role's hypothetical response or the private starting choice.
    val visibleTurns get() = turns.takeLastWhile { it.actor == turns.last().actor }
        .mapIndexed { i,t -> if (i == 0) t.copy(previous = "") else t }
    private val facts = text.split('\n')
    private val choices = if (options.isEmpty()) "" else "比较选择\n"+options.joinToString("\n")+"\n\n"
    val context = if (turns.isEmpty()) packContext(facts,prefix = choices)
        else packContext(facts + "" + forecastRows(visibleTurns),prefix = "原始材料\n")
    val payload get() = context.text
    private val evidence = facts.mapIndexedNotNull { i,line ->
        if (i in context.omitted) null else line.evidenceBody().takeIf { it.canQuote() }
    }
    val hasEvidence get() = evidence.isNotEmpty()
    fun supports(quote: String) = quote.canQuote() && evidence.any { quote in it }
    val valid get() = hasEvidence && context.valid &&
        (if (mode == Counsel.NEXT) turns.size in 1..MAX_FORECAST && turns.all { it.valid } else turns.isEmpty()) &&
        (mode != Counsel.COMPARE || (options.size == 2 && options.distinct().size == 2 &&
            options.all { it.isNotBlank() && it.length <= 32 && '\n' !in it }))
    val instruction get() = STRATEGIST+"\n"+mode.instruction
}

internal data class StrategyOption(val title: String,val move: Milestone,val upside: String,val cost: String,
                                   val risk: String,val signal: String,val exit: String)
internal data class Lenses(val psychology: String,val bargain: String,val game: String,val relationship: String)
internal data class CounselReply(val quote: String,val summary: String,val actions: List<StrategyOption>,val lenses: Lenses? = null)

internal const val MAX_FORECAST = 16
internal data class ForecastTurn(val actor: String,val previous: String,val action: String) {
    val valid get() = actor.isNotBlank() && actor.length <= 32 && previous.length <= 32 &&
        action.isNotBlank() && action.length <= 240
}

private fun forecastRows(turns: List<ForecastTurn>) = turns.mapIndexed { i,t ->
    val prior = if (i == 0) "起点方案" else "上一轮假设反应"
    val origin = if (t.previous.isBlank()) "" else " · $prior「${t.previous}」"
    "模拟第 ${i+1} 轮$origin\n我方拟行动 · ${t.action}\n本轮角色 · ${t.actor}"
}

internal fun forecastText(turns: List<ForecastTurn>) = forecastRows(turns).joinToString("\n")

internal fun CounselReply.turn(ordinal: Int,actor: String) =
    actions[ordinal].let { ForecastTurn(actor,it.title,it.move.action) }

internal fun parseCounsel(json: JsonObject,q: StrategyQuery): CounselReply {
    fun JsonObject.field(key: String,max: Int = 160): String {
        val p = getValue(key).jsonPrimitive
        val s = p.content.trim()
        require(p.isString && s.isNotEmpty() && s.length <= max)
        if (key == "action" || key == "summary") require(s !in setOf("待核实","待确认","未知","暂无","无"))
        return s
    }
    val quote = json.field("quote",120)
    require(q.valid && q.supports(quote))
    val rows = json.getValue("actions").jsonArray.map {
        val obj = it.jsonObject
        StrategyOption(obj.field("title",32),Milestone(obj.field("action"),obj.field("test")),
            obj.field("upside"),obj.field("cost"),obj.field("risk"),obj.field("signal"),obj.field("exit"))
    }
    when (q.mode) {
        Counsel.PLAN -> require(rows.size == 4)
        Counsel.OPTIONS -> require(rows.size == 3 && rows.map { it.move.action }.distinct().size == 3)
        Counsel.NEXT -> require(rows.size == 2 && rows[0].title != rows[1].title)
        Counsel.COMPARE -> require(rows.map { it.title } == q.options)
        else -> require(rows.size in 1..3)
    }
    val lenses = if (q.mode == Counsel.OPTIONS) json.getValue("lenses").jsonObject.run {
        Lenses(field("psychology",180),field("bargain",180),field("game",180),field("relationship",180))
    } else null
    return CounselReply(quote,json.field("summary",300),rows,lenses)
}

// The counterparty is not given internal decisions, actual contact profiles, limits, or private logs.
internal fun StrategyGoal.contextFor(mode: Counsel,day: Long): String = buildString {
    appendLine("今天 ${LocalDate.ofEpochDay(day)}")
    if (mode == Counsel.CHALLENGE) {
        appendLine("请仅从对方已知的情况提出质疑。")
        return@buildString
    }
    appendLine("目标 $title")
    appendLine("成功条件 $success")
    appendLine("截止 ${LocalDate.ofEpochDay(finish)}")
    if (mode == Counsel.PLAN) steps.indices.forEach {
        appendLine("${it+1} · ${stageNames[it]} · 预计检查日 ${LocalDate.ofEpochDay(checkpoint(it))}")
    }
    appendLine("当前阶段 ${stage+1} · ${stageNames[stage]}")
    appendLine("拟行动 ${current.action}")
    appendLine(if (contact.isEmpty()) "完全独立推进，只使用公开渠道，不安排联系人请托。" else "只考虑当前选定的合作对象，并保留独立渠道。")
    if (resources.isNotBlank()) appendLine("资源 $resources")
    routeFeedback().takeLast(5).forEach {
        appendLine("实际反馈 ${LocalDate.ofEpochDay(it.day)} ${it.kind} ${it.detail}")
    }
}.trim()
