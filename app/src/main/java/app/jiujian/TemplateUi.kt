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
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*

@Composable
fun TemplateLibrary(model: Journal,custom: List<RecordTemplate>,back: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf("") }
    var remove by remember { mutableStateOf<RecordTemplate?>(null) }
    val busy = model.syncing || model.writing
    Header("记录模板",back) {
        TextButton({ editing = "new" },enabled = !busy) { Text("新建模板") }
    }
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("新建足迹时按类型选择模板。自定义模板只在本机加密保存，内置模板可复制后修改。",fontSize = 14.sp,color = Muted) }
        for ((section,rows) in listOf("我的模板" to custom,"内置模板" to presets)) {
            if (rows.isEmpty()) continue
            item { Section(section) }
            items(rows,key = { it.id }) { tpl ->
                Column(Modifier.fillMaxWidth().background(White,CardShape).padding(14.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tpl.title,Modifier.weight(1f),fontWeight = Bold)
                        Badge(tpl.category.label + " · " + tpl.kind)
                    }
                    Text(tpl.body,maxLines = 6,fontSize = 14.sp,color = Muted)
                    Row {
                        TextButton({ editing = tpl.id },enabled = !busy) { Text(if (tpl in presets) "复制并编辑" else "编辑模板") }
                        if (tpl !in presets) TextButton({ remove = tpl },enabled = !busy) { Text("删除模板",color = Rust) }
                    }
                }
            }
        }
    }
    if (editing.isNotBlank()) {
        val base = remember(editing) {
            custom.find { it.id == editing } ?: presets.find { it.id == editing }?.copy(id = uid()) ?: RecordTemplate()
        }
        TemplateEditor(base,busy,{ editing = "" }) { value ->
            model.saveTemplates(listOf(value) + custom.filterNot { it.id == value.id }) { editing = "" }
        }
    }
    remove?.let { t ->
        Confirm("删除「${t.title}」？","已经保存的足迹会保留。",{ remove = null }) { model.saveTemplates(custom - t) {} }
    }
}

@Composable
private fun TemplateEditor(base: RecordTemplate,busy: Boolean,close: () -> Unit,save: (RecordTemplate) -> Unit) {
    var title by rememberSaveable { mutableStateOf(base.title) }
    var category by rememberSaveable { mutableStateOf(base.category) }
    var kind by rememberSaveable { mutableStateOf(base.kind) }
    var body by rememberSaveable { mutableStateOf(base.body) }
    val result = base.copy(title = title.trim(),category = category,kind = kind,body = body)
    AlertDialog(onDismissRequest = close,title = { Text("编辑记录模板") },text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("模板名称",title) { title = it.take(40) }
            Chips(Category.entries.map { it.label },category.label) { label ->
                category = Category.entries.first { it.label == label }
                kind = category.choices.first()
            }
            Chips(category.choices,kind) { kind = it }
            Field("模板正文",body,lines = 4) { body = it.take(8000) }
            Row {
                TextButton({ body = body + "{姓名}" }) { Text("＋ 姓名") }
                TextButton({ body = body + "{日期}" }) { Text("＋ 日期") }
            }
            Text("套用时替换为当前联系人和所选日期。",color = Muted,fontSize = 13.sp)
        }
    },confirmButton = {
        TextButton({ save(result) },enabled = result.valid() && !busy) { Text("保存模板") }
    },dismissButton = { TextButton(close) { Text("取消") } })
}

@Composable
fun TemplatePicker(custom: List<RecordTemplate>,category: Category,apply: (RecordTemplate) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open = true }) { Icon(Icons.Outlined.Description,null); Text("套用模板") }
    if (open) AlertDialog(onDismissRequest = { open = false },title = { Text(category.label + "模板") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("将切换子类型并在已有文字后追加。可在「我的」管理模板。",color = Muted,fontSize = 13.sp)
                LazyColumn(Modifier.heightIn(max = 340.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items((custom + presets).filter { it.category == category }) { tpl ->
                        Column(Modifier.fillMaxWidth().background(Mint,CardShape).clickable {
                            apply(tpl)
                            open = false
                        }.padding(14.dp)) {
                            Text(tpl.title,fontWeight = Bold,color = Pine)
                            Text(tpl.body,maxLines = 3,fontSize = 13.sp)
                        }
                    }
                }
            }
        },confirmButton = { TextButton({ open = false }) { Text("取消") } })
}
