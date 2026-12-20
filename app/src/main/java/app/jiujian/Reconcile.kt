package app.jiujian

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

// Store only IDs and revision tokens. The encrypted vault already contains the current values.
fun Book.tokens(): Map<String,String> = buildMap {
    for ((id,p) in people) put("p$id","${p.changed}/${p.revision}")
    for ((id,e) in events) put("e$id","${e.changed}/${e.revision}")
    for ((id,b) in bonds) put("b$id","${b.changed}/${b.revision}")
}

data class Difference(val key: String,val title: String,val local: String,val remote: String,
                      val left: String,val right: String)
data class Decision(val difference: Difference,val useLocal: Boolean)
class ReviewRequired(val conflicts: List<Difference>) : Exception()

private val fieldNames = mapOf("name" to "姓名","phone" to "电话","company" to "公司","wechat" to "微信",
    "extra" to "自定义资料","segment" to "分类","birthday" to "生日","firstDue" to "下次联系","interval" to "联系周期",
    "tags" to "标签","city" to "城市","notes" to "备注","note" to "内容","kind" to "类型","day" to "日期",
    "favorite" to "星标","trashed" to "回收站","location" to "地点","done" to "完成","family" to "家人",
    "deleted" to "删除","role" to "关系","reverse" to "反向关系","others" to "参与人","personId" to "联系人",
    "topics" to "话题","likes" to "喜好","offers" to "资源","needs" to "需求","interests" to "兴趣",
    "wishes" to "心愿","avoid" to "忌讳","avatar" to "头像","files" to "附件","cents" to "金额",
    "context" to "认识经过","history" to "经历","anniversaries" to "纪念日","replies" to "邀请回复",
    "from" to "起点","to" to "终点","lunar" to "农历","pinned" to "置顶","lead" to "提前提醒天数",
    "repayBy" to "约定归还日","settled" to "归还日","snooze" to "稍后提醒","met" to "相识日期","created" to "建档日期",
    "category" to "类别","cadence" to "重复周期","anchorDay" to "重复日","start" to "开始","end" to "结束",
    "organization" to "单位","education" to "就读","label" to "名称")

private fun JsonElement.display(field: String,book: Book): String = when (this) {
    JsonNull -> "未填"
    is JsonArray -> joinToString("、") { it.display(field,book) }.ifBlank { "无" }
    is JsonObject -> when (field) {
        "avatar","files" -> getValue("name").jsonPrimitive.content + " · " + getValue("id").jsonPrimitive.content.take(8)
        "extra" -> entries.joinToString("，") { (k,v) -> "$k " + v.jsonPrimitive.content }
        "replies" -> entries.joinToString("，") { (k,v) ->
            (book.people[k]?.name ?: k) + " " + Reply.valueOf(v.jsonPrimitive.content).label
        }
        else -> entries.joinToString("，") { (k,v) -> (fieldNames[k] ?: k) + " " + v.display(k,book) }
    }.ifBlank { "无" }
    is JsonPrimitive -> when {
        !isString && booleanOrNull != null -> if (boolean) "是" else "否"
        field in listOf("firstDue","day","repayBy","snooze","met","settled","created","start","end") && longOrNull != null ->
            java.time.LocalDate.ofEpochDay(long).toString()
        field == "category" -> Category.valueOf(content).label
        field == "cadence" -> Cadence.valueOf(content).label
        field == "cents" && longOrNull != null -> money(long)
        field in listOf("personId","others","from","to") -> book.people[content]?.name ?: content
        else -> content.ifBlank { "空" }
    }
}

private fun Book.fields(key: String): JsonObject {
    val id = key.drop(1)
    val json = when (key.first()) {
        'p' -> codec.encodeToString(people.getValue(id))
        'e' -> codec.encodeToString(events.getValue(id))
        else -> codec.encodeToString(bonds.getValue(id))
    }
    return Json.parseToJsonElement(json).jsonObject
}

private fun Book.describe(key: String): String {
    val id = key.drop(1)
    return when (key.first()) {
        'p' -> "联系人 · " + people.getValue(id).name
        'e' -> events.getValue(id).let { "${it.category.label} · ${people[it.personId]?.name} · ${it.kind}" }
        else -> bonds.getValue(id).let { "关系 · ${people[it.from]?.name}与${people[it.to]?.name}" }
    }
}

// Called again after every conditional-write collision. A choice applies only to
// the exact pair of revisions that was presented.
fun Book.reconcile(remote: Book,baseline: Map<String,String>,choices: Map<String,Decision> = emptyMap()): Book {
    val localTokens = tokens()
    val cloudTokens = remote.tokens()
    val pending = mutableListOf<Difference>()
    val resolved = mutableMapOf<String,Boolean>()
    for ((key,left) in localTokens) {
        val right = cloudTokens[key] ?: continue
        if (left == right) continue
        val id = key.drop(1)
        if (key.first() == 'p' && (people.getValue(id).deleted || remote.people.getValue(id).deleted)) continue
        if (key.first() == 'e' && (events.getValue(id).deleted || remote.events.getValue(id).deleted)) continue
        // A one-sided change follows the last common version, even with clock skew.
        if (baseline[key] == left || baseline[key] == right) {
            resolved[key] = baseline[key] == right
            continue
        }
        val a = fields(key)
        val b = remote.fields(key)
        val keys = a.keys.filter { it != "revision" && it != "changed" && a[it] != b[it] }
        if (keys.isEmpty()) continue
        fun details(obj: JsonObject,book: Book) = keys.joinToString("\n") {
            (fieldNames[it] ?: it) + "  " + obj.getValue(it).display(it,book)
        }
        val difference = Difference(key,describe(key),details(a,this),details(b,remote),left,right)
        val choice = choices[key]
        if (choice?.difference == difference) resolved[key] = choice.useLocal else pending.add(difference)
    }
    if (pending.isNotEmpty()) throw ReviewRequired(pending)
    val merged = merge(remote)
    val peopleOut = merged.people.toMutableMap()
    val eventsOut = merged.events.toMutableMap()
    val bondsOut = merged.bonds.toMutableMap()
    for ((key,useLocal) in resolved) {
        val id = key.drop(1)
        val source = if (useLocal) this else remote
        val time = maxOf(localTokens.getValue(key).substringBefore('/').toLong(),cloudTokens.getValue(key).substringBefore('/').toLong())
        // Preserve the winning revision if it already wins by timestamp.
        when (key.first()) {
            'p' -> {
                val p = source.people.getValue(id)
                if (p != peopleOut[id]) peopleOut[id] = p.copy(changed = time+1,revision = uid())
            }
            'e' -> {
                val e = source.events.getValue(id)
                if (e != eventsOut[id]) eventsOut[id] = e.copy(changed = time+1,revision = e.nextRevision())
            }
            else -> {
                val b = source.bonds.getValue(id)
                if (b != bondsOut[id]) bondsOut[id] = b.copy(changed = time+1,revision = uid())
            }
        }
    }
    return Book(people = peopleOut,events = eventsOut,bonds = bondsOut).prune().checkData()
}
