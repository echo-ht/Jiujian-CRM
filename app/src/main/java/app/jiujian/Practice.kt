package app.jiujian

import kotlinx.serialization.json.*

internal data class Scene(val name: String,val situation: String,val goal: String,val opener: String,val tip: String)

internal val customScene = Scene("自定义","","","今天有件事想和你商量一下，现在方便吗？",
    "可以写明时间、地点、冲突和希望练习的环节。多人场景请分别添加角色，尽量使用代称。")
internal val scenes = listOf(
    Scene("聚会破冰","朋友组局，桌上大多数人互不熟悉。对方是刚坐下的邻座。",
        "自然开启话题，找到共同兴趣，也给旁人参与的机会。",
        "我第一次来这家店，你有什么推荐吗？","先聊共同处境。对方只简短回答时别连续追问职业、收入或家庭。"),
    Scene("见面谈话","经朋友介绍第一次见面，对方只有二十分钟。",
        "弄清对方关心什么，约定一个双方都愿意的下一步。",
        "谢谢你抽空。你今天最想先聊哪一块？","留意时间和轮流说话。先复述对方的顾虑，再讲自己的方案。"),
    Scene("联络感情","很久没联系的老朋友，最近偶然有了共同话题。",
        "了解近况，真诚恢复联系，允许对方暂时不回应。",
        "今天路过以前常去的那家店，想起了你。最近过得怎么样？","只说真实经历。别把问候变成追问，也不要用人情要求对方回应。"),
    Scene("打电话","给一位同事打电话，对方可能正在忙。模拟通话，只能听见说话和停顿。",
        "先确认是否方便，用半分钟讲清来意并确认后续安排。",
        "现在方便说两分钟吗？不方便的话我晚点发文字。","别把沉默当同意。听不清时复述确认，结束前说清谁在什么时候做什么。"),
    Scene("请人帮忙","想请一位有相关经验的朋友看一页材料，对方最近比较忙。",
        "说清具体请求、时间成本和替代方案，给对方拒绝的空间。",
        "能不能请你花十分钟看一下第一页？这周忙的话完全没关系。","别把大事说成举手之劳，也别先许下模糊的人情。被拒绝后道谢并收住。"),
    Scene("合作谈判","客户希望压低报价、提前交付，需求范围和验收标准还没明确。",
        "问清优先级、权限和交付范围，再谈条件交换，避免单方面承诺。",
        "如果预算和日期都不能改，我们能先对齐第一阶段必须交付的内容吗？","先问清范围和变更成本。让步要有交换条件，保留核实时间与退出选项。"),
    Scene("拒绝与修复","熟人再次提出超出自己能力的要求，对方有些失望。",
        "承认对方感受，说明实际限制，坚定而有礼貌地拒绝。",
        "我知道这件事对你很重要，但这次我确实没法接下来。","表达理解不等于承诺。只给真正能做到的替代方案，不必过度解释。"),
    customScene
)
internal val reactions = listOf("友好健谈","自然回应","忙碌谨慎","强势质疑")
internal const val MAX_ROUNDS = 24
internal const val MAX_LINE = 220
internal const val MAX_ACTORS = 4
internal data class Actor(val alias: String = "",val relationship: String = "",val traits: String = "",
                          val resources: String = "",val extra: String = "",
                          val notes: String = "",val shareNotes: Boolean = false) {
    val fields get() = linkedMapOf("称呼" to alias,"初始关系" to relationship,"性格与沟通习惯" to traits,
        "资源与权限" to resources,"补充" to extra,
        "用户的私人观察（仅供教练参考，可能有误）" to if (shareNotes) notes else "").filterValues { it.isNotBlank() }
}

internal data class PracticeSeed(val name: String,val actor: Actor,val stats: String,val stop: Boolean)

// Use only the selected profile, never a contact list or raw meeting records.
// Mask common identifiers on this device. Free text still needs human review.
internal fun practiceSeed(person: Person,brief: ContactBrief,today: java.time.LocalDate): PracticeSeed {
    val stop = brief.contactPaused
    if (stop) return PracticeSeed(person.name,Actor(),"",true)
    val identifiers = (listOf(person.name,person.company,person.phone) +
        person.accounts().map { it.id } + personPhones(person)).map { it.trim() }
        .filter(String::isNotEmpty).distinct().sortedByDescending { it.length }
    val email = Regex("""[\w.+-]+@[\w.-]+\.[A-Za-z]{2,}""")
    val phone = Regex("""[+＋]?[0-9０-９](?:[ ()（）-]*[0-9０-９]){6,}""")
    fun clean(value: String,cap: Int): String {
        var result = value.trim().replace(email,"[邮箱]").replace(phone,"[号码]")
        for (id in identifiers) result = result.replace(id,"[已隐去]",ignoreCase = true)
        return if (result.length <= cap) result else result.take(cap).dropLastWhile { it.isHighSurrogate() } + "…"
    }
    fun join(vararg parts: String) = parts.filter(String::isNotBlank).joinToString("；")
    fun tags(title: String,list: List<String>) = if (list.isEmpty()) "" else title + list.joinToString("、")
    val actor = Actor(
        relationship = clean(join(person.segment,person.tags.joinToString("、"),person.context),160),
        traits = clean(person.extra.filterKeys { it in setOf("性格","性格特点","沟通习惯","沟通风格") }
            .values.joinToString("；"),100),
        resources = clean(join(tags("能提供 ",person.offers),tags("在寻找 ",person.needs),
            person.extra["资源"].orEmpty()),200),
        extra = clean(join(person.likes,tags("兴趣 ",person.interests),tags("避开 ",person.avoid),person.topics),180),
        notes = clean(person.notes,320)
    )
    return PracticeSeed(person.name,actor,brief.summary(today),false)
}

internal data class PracticePlan(
    val scene: Scene = scenes.first(),val style: String = reactions[1],
    val situation: String = scene.situation,val goal: String = scene.goal,val limits: String = "",
    val title: String = "",val actors: List<Actor> = listOf(Actor())
) {
    val label get() = title.trim().ifBlank { scene.name }
    val length get() = title.length+situation.length+goal.length+limits.length+
        actors.sumOf { actor -> actor.fields.values.sumOf { it.length } }
    val valid get() = actors.size in 1..MAX_ACTORS && title.length <= 32 && length <= 1400
}

internal sealed interface PracticeAnswer
internal data class Reaction(val reply: String,val quote: String,val psychology: String,val other: String,
    val risk: String,val alternative: String,val reason: String) : PracticeAnswer
internal data class Debrief(val turn: Int,val quote: String,val progress: String,val strength: String,
    val psychology: String,val other: String,val pitfall: String,val alternative: String,val reason: String,
    val next: String,val exercise: String) : PracticeAnswer
internal data class Round(val mine: String,val response: Reaction)
internal data class PracticeRequest(val text: String,val lines: List<String>,val review: Boolean,val originalLength: Int = text.length)

// Only spoken lines belong to the simulation. Coaching, discarded branches and
// contact records are deliberately not part of conversation history.
internal fun PracticePlan.request(history: List<Round>,line: String? = null,
                                  selectedRounds: Set<Int>? = null): PracticeRequest {
    require(valid && history.size <= MAX_ROUNDS)
    if (line == null) require(history.isNotEmpty())
    else require(history.size < MAX_ROUNDS && line.isNotBlank() && line.length <= MAX_LINE)
    val words = history.map { it.mine } + listOfNotNull(line)
    fun quoted(value: String) = JsonPrimitive(value).toString()
    val review = line == null
    val setup = buildString {
        appendLine("场景  ${quoted(label)} · $style")
        if (situation.isNotBlank()) appendLine("角色与背景  ${quoted(situation)}")
        actors.forEachIndexed { index,profile ->
            val actor = if (review) profile else profile.copy(shareNotes = false)
            if (actor.fields.isNotEmpty() || actors.size > 1) {
                appendLine("模拟角色 ${index+1}")
                for ((key,value) in actor.fields) appendLine("  $key  ${quoted(value)}")
            }
        }
        if (review && goal.isNotBlank()) appendLine("仅教练可知的练习目标  ${quoted(goal)}")
        if (review && limits.isNotBlank()) appendLine("仅教练可知的底线和备选  ${quoted(limits)}")
    }
    val rounds = history.mapIndexed { i,round ->
        "第${i+1}轮 我  ${quoted(round.mine)}\n模拟对方  ${quoted(round.response.reply)}"
    }
    val latest = if (line == null) "" else "第${words.size}轮 我  ${quoted(line)}"
    val suffix = if (history.isEmpty() || review) latest else "\n$latest"
    val context = if (selectedRounds == null) {
        packContext(rounds,if (review) 6000 else 5600,setup,suffix)
    } else {
        require(review && selectedRounds.isNotEmpty() && selectedRounds.all { it in rounds.indices })
        val omitted = rounds.indices.toSet() - selectedRounds
        val excerpts = rounds.mapIndexedNotNull { i,text ->
            when {
                i in selectedRounds -> text
                i == 0 || i-1 in selectedRounds -> EXCERPT
                else -> null
            }
        }
        ContextWindow(setup + excerpts.joinToString("\n"),setup.length + rounds.joinToString("\n").length,
            omitted = omitted)
    }
    require(context.valid) { "演练内容过长" }
    // Keep ordinals stable for citations and retries, without validating against hidden turns.
    return PracticeRequest(context.text,words.mapIndexed { i,word ->
        if (i in context.omitted) "" else word
    },review,context.originalLength)
}

internal fun parsePractice(obj: JsonObject, request: PracticeRequest): PracticeAnswer {
    fun field(key: String,max: Int = 320): String {
        val value = obj.getValue(key).jsonPrimitive
        require(value.isString)
        return value.content.trim().also { require(it.length in 1..max) }
    }
    val index = if (request.review) {
        val v = obj.getValue("turn").jsonPrimitive
        require(!v.isString)
        v.int
    } else request.lines.size
    require(index in 1..request.lines.size)
    val quote = field("quote",MAX_LINE)
    require(quote in request.lines[index-1])
    val psych = field("psychology")
    val other = field("other")
    val alternative = field("alternative",MAX_LINE)
    val reason = field("reason")
    return if (request.review) Debrief(index,quote,field("progress"),field("strength"),psych,other,
        field("pitfall"),alternative,reason,field("next"),field("exercise"))
    else {
        val reply = field("reply",240)
        require(JsonPrimitive(reply).toString().length <= 360)
        Reaction(reply,quote,psych,other,field("risk"),alternative,reason)
    }
}
