package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch

@Composable
fun GraphScreen(book: Book,show: (Person) -> Unit) {
    val graph = remember(book) { Relations(book) }
    var circle by rememberSaveable { mutableStateOf("") }
    var independent by rememberSaveable { mutableStateOf(false) }
    var start by rememberSaveable { mutableStateOf("") }
    var end by rememberSaveable { mutableStateOf("") }
    var picking by remember { mutableIntStateOf(0) }
    val source = graph.people[start]
    val target = if (source != null) graph.people[end] else null
    val selected = graph.circles.find { it.first() == circle }
    val singles = independent && graph.isolated > 0
    val path = remember(graph,start,end) { graph.shortest(start,end) }
    val common = remember(graph,start,end) { graph.common(start,end) }
    val view = remember(graph,start,target,circle,singles) {
        graph.view(if (target == null) start else "",circle,singles)
    }
    val rows = remember(view,start) { view.nodes.filter { it.id != start } }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun overview(group: String = "",onlyIndependent: Boolean = false) {
        start = ""; end = ""; circle = group; independent = onlyIndependent
        scope.launch { list.scrollToItem(0) }
    }
    fun focus(id: String) {
        start = id; end = ""; circle = ""; independent = false
        scope.launch { list.scrollToItem(0) }
    }
    if (picking != 0) PersonPicker(graph.people.values.filter { picking != 2 || it.id != start },{ picking = 0 }) {
        if (picking == 2 && source != null) end = it.id else focus(it.id)
        picking = 0
    }
    LazyColumn(state = list,contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            val title = when {
                target != null -> "关系路径"
                source != null -> "${source.name}的关系网"
                else -> "全局关系图谱"
            }
            Section(title,if (source != null) "全部人脉" else "") { overview() }
            val summary = when {
                target != null -> "${source?.name} → ${target.name}"
                source != null -> "直接关系 · ${graph.degree(start)} 人"
                else -> "${graph.people.size} 人 · ${graph.circles.size} 个圈子 · ${graph.edges.size} 条关系 · ${graph.isolated} 人未关联"
            }
            Text(summary,color = Muted,fontSize = 14.sp)
        }
        if (graph.people.isEmpty()) {
            item { Empty(Icons.Outlined.Hub,"还没有联系人","添加联系人后，每个人都会在这里拥有一个节点。") }
            return@LazyColumn
        }
        if (source == null && graph.circles.isNotEmpty()) item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected == null && !singles,{ overview() },{ Text("全部人脉") }) }
                if (graph.isolated > 0) item {
                    FilterChip(singles,{ overview(onlyIndependent = true) },{ Text("未关联 · ${graph.isolated} 人") })
                }
                itemsIndexed(graph.circles) { i,group ->
                    FilterChip(selected == group,{ overview(group.first()) },{ Text("圈子 ${i+1} · ${group.size} 人") })
                }
            }
        }
        item { GraphPanel(graph,view,start,end,path,::focus) }
        item {
            Text(when {
                source != null && target == null && graph.degree(start) == 0 -> "还没有登记关系。可打开档案，在「关系网」添加关系。"
                source != null && target == null -> "点其他人切换中心，橙线表示他们彼此认识。选择终点可查路径。"
                else -> "点人查看关系网，双指缩放、拖动平移。灰色节点还没有登记关系。"
            },fontSize = 13.sp,color = Muted)
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton({ picking = 1 },Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Search,null,Modifier.size(18.dp))
                    Text(source?.name ?: "选择起点",maxLines = 1,overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton({ picking = 2 },Modifier.weight(1f),enabled = source != null && graph.people.size > 1) {
                    Text(target?.name ?: "选择终点",maxLines = 1,overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (source != null && target != null) {
            item { Section(if (path.isEmpty()) "没有已知关系路径" else "最短路径 · ${path.size-1} 步","回到起点") { focus(start) } }
            itemsIndexed(path) { i,id ->
                val p = graph.people.getValue(id)
                val hint = if (i == 0) "起点" else {
                    val prev = path[i-1]
                    "是${graph.people.getValue(prev).name}的${graph.label(prev,id)}"
                }
                RelationRow(p,hint,show)
            }
            item { Section("共同好友 · ${common.size} 人") }
            items(common) { id ->
                RelationRow(graph.people.getValue(id),"${source.name}的${graph.label(start,id)} · ${target.name}的${graph.label(end,id)}",show)
            }
        } else {
            if (source != null) item { RelationRow(source,"打开档案",show) }
            else item { Section("图中联系人 · ${view.nodes.size} 人") }
            items(rows,key = { it.id }) { node ->
                val p = graph.people.getValue(node.id)
                val hint = when {
                    source != null -> graph.label(start,node.id)
                    node.group < 0 -> "未关联"
                    else -> "圈子 ${node.group+1} · ${graph.degree(node.id)} 位联系人"
                }
                RelationRow(p,hint,show) { focus(node.id) }
            }
        }
    }
}

@Composable
private fun RelationRow(person: Person,hint: String,show: (Person) -> Unit,focus: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().clip(CardShape).background(White).clickable {
        if (focus != null) focus() else show(person)
    }.padding(12.dp),horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
        Avatar(person)
        Column(Modifier.weight(1f)) {
            Text(person.name,fontWeight = Bold)
            Text(listOf(hint,person.city,person.company).filter(String::isNotBlank).joinToString(" · "),fontSize = 14.sp,color = Muted)
        }
        if (focus != null) IconButton({ show(person) }) {
            Icon(Icons.Outlined.Person,"查看${person.name}的档案",tint = Pine)
        }
    }
}
