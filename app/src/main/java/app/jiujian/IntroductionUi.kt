package app.jiujian

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.*

@Composable
private fun introductionRows(book: Book,desk: StrategyDesk,today: LocalDate): List<Introduction>? {
    var rows by remember(book,desk.stopped,desk.wisdom.dismissedMatches,today) { mutableStateOf<List<Introduction>?>(null) }
    LaunchedEffect(book,desk.stopped,desk.wisdom.dismissedMatches,today) {
        rows = withContext(Dispatchers.Default) { introductions(book,desk,today.toEpochDay()) }
    }
    return rows
}

@Composable
internal fun IntroductionHint(book: Book,desk: StrategyDesk,today: LocalDate,open: () -> Unit) {
    val rows = introductionRows(book,desk,today) ?: return
    val current = rows.filterNot { it.token in desk.wisdom.dismissedMatches }
    val first = current.firstOrNull() ?: return
    Panel("牵线机会 · ${current.size} 组") {
        Text("${first.seeker.name} 需要${first.need}，${first.provider.name} 可提供${first.offer}。")
        Hint(first.reason+" · 请先核实需求和双方意愿")
        TextButton(open) { Text("查看牵线机会") }
    }
}

internal class IntroductionDraft(match: Introduction) {
    val token = match.token
    var toSeeker by mutableStateOf(match.message(true))
    var toProvider by mutableStateOf(match.message(false))
}

@Composable
internal fun IntroductionScreen(model: Journal,data: DeviceData,today: LocalDate,back: () -> Unit,show: (Person) -> Unit) {
    val desk = data.strategy
    val memory = desk.wisdom
    val all = introductionRows(data.book,desk,today)
    var hidden by remember { mutableStateOf(false) }
    var selected by model.introductionDraft
    val draft = selected
    val chosen = draft?.let { saved -> all?.firstOrNull {
        it.token == saved.token && it.token !in memory.dismissedMatches
    } }
    LaunchedEffect(all,draft) {
        if (all != null && chosen == null && selected === draft) selected = null
    }
    fun close() { if (selected == null) back() else selected = null }
    BackHandler { close() }
    Header(if (chosen == null) "牵线机会" else "拟定引荐话术",::close)
    if (chosen != null && draft != null) {
        Form {
            Panel("先分别征求同意",true) {
                Text("默认草稿省略双方姓名、联系方式和原始需求。请确认双方都愿意后再介绍。")
                Hint("只在本机生成，不会发给 AI 或自动发送。")
            }
            DraftField("先问需求方 · ${chosen.seeker.name}",draft.toSeeker) { draft.toSeeker = it }
            DraftField("再问提供方 · ${chosen.provider.name}",draft.toProvider) { draft.toProvider = it }
        }
        return
    }
    if (all == null) { LinearProgressIndicator(Modifier.fillMaxWidth()); return }
    val rows = all.filter { (it.token in memory.dismissedMatches) == hidden }
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Panel("按档案供需匹配",true) {
                Text("只使用「正在寻找」和「可提供」。相近领域由本机词表判断，最多展示 500 组。")
                Hint("不推荐已暂停联系的人。供需可能已过期，请先核对。暂不考虑的组合仅在本机隐藏。")
                TextButton({ hidden = !hidden }) { Text(if (hidden) "返回推荐" else "查看暂不考虑") }
            }
        }
        if (rows.isEmpty()) item {
            Text(if (hidden) "暂无已隐藏的组合。" else "暂无匹配。可在联系人档案补充供需，或查看暂不考虑的组合。")
        }
        items(rows,key = { it.token }) { m ->
            Panel(m.reason) {
                Text("正在寻找 · ${m.need}")
                Text("可以提供 · ${m.offer}")
                TextButton({ show(m.seeker) }) { Text("需求方 · ${m.seeker.name}") }
                TextButton({ show(m.provider) }) { Text("提供方 · ${m.provider.name}") }
                if (!hidden) Primary("拟定引荐话术") { selected = IntroductionDraft(m) }
                OutlinedButton({
                    val revised = if (hidden) memory.dismissedMatches-m.token else memory.dismissedMatches+m.token
                    model.saveDesk(data,desk.copy(wisdom = memory.copy(dismissedMatches = revised)))
                },Modifier.fillMaxWidth(),enabled = !model.writing && !model.syncing) {
                    Text(if (hidden) "恢复推荐" else "暂不考虑")
                }
            }
        }
    }
}

@Composable
private fun DraftField(label: String,text: String,change: (String) -> Unit) {
    val c = LocalContext.current
    Panel(label) {
        Field("征询草稿",text,lines = 3) { change(it.take(1000)) }
        TextButton({
            val ok = runCatching {
                val clip = ClipData.newPlainText("征询草稿",text)
                clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE",true) }
                requireNotNull(c.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
            }.isSuccess
            Toast.makeText(c,if (ok) "已复制草稿" else "复制失败，请检查剪贴板权限",Toast.LENGTH_SHORT).show()
        },enabled = text.isNotBlank()) { Text("复制这份草稿") }
    }
}
