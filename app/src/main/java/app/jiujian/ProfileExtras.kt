package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*

@Composable
fun FamilyEditor(rows: List<Relative>, change: (List<Relative>) -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(-1) }
    Section("家庭成员","＋ 添加家人") { index = rows.size }
    Text("适合记录没有单独建档的家人。已建档的亲友可在「关系网」中关联。",fontSize = 13.sp,color = Muted)
    rows.forEachIndexed { i,r ->
        Row(Modifier.fillMaxWidth().background(White,CardShape).clickable { index = i }.padding(14.dp)) {
            Text(r.role + " · " + r.name,Modifier.weight(1f))
            Text(r.birthday.ifBlank { "编辑" },color = Pine)
        }
    }
    if (index < 0) return
    val old = rows.getOrNull(index)
    var role by rememberSaveable { mutableStateOf(old?.role.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var birthday by rememberSaveable { mutableStateOf(old?.birthday.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
    val valid = validBirthday(birthday.trim(),false)
    AlertDialog(onDismissRequest = { index = -1 },title = { Text("家庭成员") },text = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("称谓，如女儿",role) { role = it }
            Field("姓名或昵称",name) { name = it }
            Field("公历生日，可选，如 02-14",birthday) { birthday = it }
            Text(if (valid) "生日会在近期纪念日和日历中显示" else "请输入有效的月和日",
                color = if (valid) Muted else Rust,fontSize = 13.sp)
            Field("备注",note) { note = it }
            if (old != null) TextButton({
                change(rows.filterIndexed { i,_ -> i != index })
                index = -1
            }) { Text("移除此项",color = Rust) }
        }
    },confirmButton = {
        TextButton({
            val member = Relative(role.trim(),name.trim(),birthday.trim(),note.trim())
            change(rows.toMutableList().apply { if (index == size) add(member) else this[index] = member })
            index = -1
        },enabled = name.isNotBlank() && role.isNotBlank() && valid) { Text("确定") }
    },dismissButton = { TextButton({ index = -1 }) { Text("取消") } })
}

@Composable
fun FamilyCard(p: Person,edit: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Section("家庭成员","编辑家人",edit)
        p.family.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Badge(r.role)
                Text(r.name,Modifier.weight(1f),fontWeight = Bold)
                if (r.birthday.isNotEmpty()) Text(r.birthday + " 生日",fontSize = 13.sp,color = Pine)
            }
            if (r.note.isNotBlank()) Text(r.note,color = Muted,fontSize = 14.sp)
        }
    }
}
