package app.jiujian

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@Composable
internal fun WisdomScreen(desk: StrategyDesk,busy: Boolean,back: () -> Unit,save: (Wisdom) -> Unit) {
    val memory = desk.wisdom
    var p by remember(memory.profile) { mutableStateOf(memory.profile) }
    var removing by remember { mutableStateOf<Lesson?>(null) }
    Header("我的长期记忆",back)
    Form {
        Panel("我的做事方式",true) {
            Hint("只在本机加密保存。可逐项加入分析草稿，目标里的具体条件优先。不要写私人底价。")
            Field("擅长的事",p.strengths,lines = 2) { p = p.copy(strengths = it.take(300)) }
            Field("长期可用的资源",p.resources,lines = 2) { p = p.copy(resources = it.take(300)) }
            Field("沟通习惯",p.style) { p = p.copy(style = it.take(200)) }
            Field("时间与风险偏好",p.pace) { p = p.copy(pace = it.take(200)) }
            Primary("保存个人偏好",!busy && p != memory.profile) { save(memory.copy(profile = p)) }
        }
        Text("已确认的经验 · ${memory.lessons.size}")
        Hint("在「目标详情 → 记忆」从实际反馈中提炼经验。删除来源目标或同步后原反馈消失，相关经验也会移除。")
        memory.lessons.forEach { item ->
            val g = desk.goals.firstOrNull { it.id == item.goal } ?: return@forEach
            Panel(item.type.label+" · "+item.condition) {
                Text(item.advice)
                Hint("来自「${g.title}」 · ${LocalDate.ofEpochDay(item.day)}")
                TextButton({ removing = item },enabled = !busy) { Text("移除经验",color = Rust) }
            }
        }
    }
    removing?.let { l ->
        Confirm("移除这条经验？","保留目标和原反馈。",{ removing = null }) { save(memory.copy(lessons = memory.lessons-l)) }
    }
}

// Keep unsaved text in the activity's ViewModel, never in the saved state Bundle.
internal class LessonDraft(g: StrategyGoal,val row: Int,memory: Wisdom) {
    private val goalId = g.id
    private val fingerprint = g.history[row].digest()
    private val existing = memory.lessons.find { it.goal == goalId && it.row == row && it.fingerprint == fingerprint }
    var type by mutableStateOf(existing?.type ?: LessonType.CONDITIONAL)
    var condition by mutableStateOf(existing?.condition.orEmpty())
    var advice by mutableStateOf(existing?.advice.orEmpty())

    fun matches(g: StrategyGoal) = goalId == g.id && g.history.getOrNull(row)?.digest() == fingerprint
}

@Composable
internal fun LessonEditor(g: StrategyGoal,draft: LessonDraft,memory: Wisdom,busy: Boolean,back: () -> Unit,save: (Wisdom) -> Unit) {
    val source = g.history[draft.row]
    Header("提炼经验",back)
    Form {
        Panel("${LocalDate.ofEpochDay(source.day)} · ${source.kind}",true) {
            if (source.detail.isNotBlank()) Text(source.detail)
            Hint("只总结可复用的做法，省略姓名、底价和对他人动机的猜测。")
        }
        Chips(LessonType.entries.map { it.label },draft.type.label) { label -> if (!busy) draft.type = LessonType.entries.first { it.label == label } }
        Field("什么情况下适用",draft.condition,lines = 2) { if (!busy) draft.condition = it.take(120) }
        Field("下次怎么做，为什么",draft.advice,lines = 4) { if (!busy) draft.advice = it.take(300) }
        Hint("仅在本机跨目标推荐，原始反馈不会随经验带到别的目标。加入 AI 草稿仍需单独选择。")
        Primary("确认跨目标复用",!busy && draft.condition.isNotBlank() && draft.advice.isNotBlank()) {
            save(memory.put(g,draft.row,draft.type,draft.condition,draft.advice))
        }
    }
}

@Composable
internal fun MemoryChoices(memory: Wisdom,goal: StrategyGoal,add: (String) -> Unit) {
    val fields = memory.profile.fields()
    val related = remember(memory,goal) { memory.relevant(goal) }
    val others = memory.lessons.filter { it.goal != goal.id && it !in related }
    var show by remember { mutableStateOf(false) }
    if (fields.isEmpty() && related.isEmpty() && others.isEmpty()) return
    Panel("长期记忆 · 按需加入") {
        Hint("过往经验仅作参考。本次条件优先，选择后可在草稿里删改。")
        fields.forEach { (label,value) ->
            TextButton({ add("个人偏好 · $label · $value") }) { Text("加入$label · $value") }
        }
        if (related.isNotEmpty()) Text("相关经验 · ${related.size}")
        (if (show) related+others else related.take(3)).forEach { l ->
            Text(l.type.label+" · "+l.condition)
            Hint(l.advice)
            TextButton({ add(l.excerpt()) }) { Text("加入这条经验") }
        }
        if (others.isNotEmpty() || related.size > 3) TextButton({ show = !show }) {
            Text(if (show) "收起经验" else "查看其他目标经验")
        }
    }
}

@Composable
internal fun ShiftPanel(changes: List<Shift>,busy: Boolean,review: () -> Unit,
                        apply: (Shift) -> Unit,assess: (Shift) -> Unit) {
    if (changes.isEmpty()) return
    Panel("局势有变化",true) {
        changes.forEach { shift ->
            Text(shift.title,color = if (shift.priority == 0) Rust else Pine)
            Hint(shift.source)
            Text(shift.move.action)
            Hint("核实条件 · "+shift.move.test)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ apply(shift) },Modifier.weight(1f),enabled = !busy) {
                    Text(if (shift.independent) "预览独立路径" else "预览调整建议")
                }
                TextButton({ assess(shift) },enabled = !busy) { Text("结合变化分析") }
            }
        }
        Hint("仅供核对。标记已读不会完成待办或更改目标。")
        TextButton(review,enabled = !busy) { Text("这些变化已看过") }
    }
}
