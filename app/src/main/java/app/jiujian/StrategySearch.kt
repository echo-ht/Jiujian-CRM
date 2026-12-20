package app.jiujian

import java.time.LocalDate
import kotlin.math.sqrt
import kotlinx.serialization.json.*

// The corpus is scoped to one live Book/goal snapshot. Never cache quotations across edits.
internal data class Evidence(val owner: String,val source: String,val revision: String,
                             val label: String,val text: String)
internal data class EvidenceHit(val evidence: Evidence,val score: Double,val reason: String)

internal fun StrategyIndex.evidence(g: StrategyGoal,peopleSearch: Boolean): List<Evidence> = buildList {
    if (!peopleSearch) {
        g.history.asReversed().forEachIndexed { i,row ->
            if (row.day <= day && row.detail.isNotBlank() && Outcome.entries.any { it.label == row.kind })
                add(Evidence("",g.id+"/"+(g.history.lastIndex-i),g.revision.toString(),
                    "${LocalDate.ofEpochDay(row.day)} · ${row.kind}",row.detail))
        }
    }
    for ((id,p) in people) {
        if (id in g.refused) continue
        if (peopleSearch && id == g.contact) continue
        if (!peopleSearch && id != g.contact) continue
        fun profile(label: String,items: List<String>) {
            val text = items.filter { it.isNotBlank() }.joinToString("、")
            if (text.isNotEmpty()) add(Evidence(id,"$id/$label",p.revision,label,text))
        }
        profile("可用资源",p.offers+p.extra["资源"].orEmpty())
        profile("需求",p.needs)
        desk.wisdom.facts.filter { it.owner == id && it.current(day) && it.valid(book) &&
            it.refs.all { source -> book.events.getValue(source.event).day <= day } }.forEach { fact ->
            add(Evidence(id,"fact/"+fact.id,fact.text.toByteArray().sha(),
                "${LocalDate.ofEpochDay(fact.reviewed)} · 已确认动态",fact.text))
        }
        profile("档案",p.tags + listOf(p.company,p.city,p.topics) + p.interests)
        rows[id].orEmpty().filter { it.note.isNotBlank() }.forEach { e ->
            add(Evidence(id,e.id,e.revision,"${LocalDate.ofEpochDay(e.day)} · ${e.category.label}",e.note))
        }
    }
}

// Sparse vectors: literal bigrams and stronger, inspectable domain concepts.
// Unknown vocabulary still matches literally. No embeddings are persisted.
private val domains = listOf(
    "零售 门店 商场 连锁 商超 商铺 店长", "引荐 牵线 介绍人 转介 转介绍 搭桥",
    "招聘 招人 人才 猎头 求职 内推 岗位", "融资 投资人 风投 创投 天使轮 基金",
    "供应商 供货 供应链 采购 货源 厂商", "推广 营销 投放 获客 引流 宣传",
    "试点 试用 内测 试运行 试销", "教育 学校 校园 教学 院校", "物流 仓储 快递 运输 配送",
    "签约 签单 合同 协议 签署", "结款 付款 首款 收款 回款 到账 账期",
    "审批 决策人 拍板 决定权 批准", "场地 会场 场馆 展厅 空间租赁", "法务 法律 律师 诉讼",
    "培训 讲师 授课 课程 教练", "展会 会展 博览会 展览 参展", "创业 孵化器 创始人 初创",
    "电商 网店 淘宝 天猫 京东", "媒体 记者 新闻 采访 报道", "软件 开发 编程 工程师 程序员"
).map { it.split(" ") }
private val words = Regex("""[\u3400-\u9fff]{2,}|[a-zA-Z0-9]{2,}""")

private fun vector(text: String): Map<String,Double> = buildMap {
    for (match in words.findAll(text)) {
        val token = match.value.lowercase()
        if (token.first().code > 127) {
            for (i in 0 until token.lastIndex) put(token.substring(i,i+2),1.0)
        } else put(token,1.0)
    }
    for (group in domains) if (group.any { it in text }) put("#"+group.first(),3.0)
}

internal fun rankEvidence(query: String,docs: List<Evidence>,byPerson: Boolean = false): List<EvidenceHit> {
    val q = vector(query)
    if (q.isEmpty()) return emptyList()
    val norm = sqrt(q.values.sumOf { it*it })
    val hits = docs.mapNotNull { doc ->
        val v = vector(doc.text)
        val shared = q.keys.filter { it in v }
        if (shared.isEmpty()) return@mapNotNull null
        val score = shared.sumOf { q.getValue(it)*v.getValue(it) } / (norm * sqrt(v.values.sumOf { it*it }))
        val reason = shared.take(3).joinToString("、") { if (it.startsWith("#")) it.drop(1)+"相关" else "「$it」" }
        EvidenceHit(doc,score,reason)
    }.sortedByDescending { it.score }
    return (if (byPerson) hits.distinctBy { it.evidence.owner } else hits).take(12)
}

internal fun parseSimilarity(raw: String,count: Int): List<Double> {
    val data = Json.parseToJsonElement(raw).jsonObject.getValue("data").jsonArray
    require(data.size == count+1)
    val vectors = data.map { it.jsonObject }.sortedBy { it.getValue("index").jsonPrimitive.int }.mapIndexed { i,item ->
        require(item.getValue("index").jsonPrimitive.int == i)
        val values = item.getValue("embedding").jsonArray
        require(values.size in 1..8192)
        val v = DoubleArray(values.size) { values[it].jsonPrimitive.double }
        val norm = sqrt(v.sumOf { it*it })
        require(norm.isFinite() && norm > 0)
        DoubleArray(v.size) { v[it]/norm }
    }
    val q = vectors.first()
    return vectors.drop(1).map { v ->
        require(v.size == q.size)
        v.indices.sumOf { v[it]*q[it] }
    }
}
