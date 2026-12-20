package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import java.time.LocalDate

@Composable
fun PhraseScreen(book: Book,today: LocalDate,back: () -> Unit,continuous: Boolean,toggle: (Boolean) -> Unit,start: (Person,String,Phrase) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    val phrase = remember(book,text,today) { parsePhrase(text,book.people.values,today) }
    val person = book.people[selected]?.takeIf { it.active } ?: phrase.candidates.singleOrNull()
    Header("一句话记录",back) {
        TextButton({ toggle(!continuous) }) { Text(if (continuous) "连续记录中" else "连续记录") }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = gutter,vertical = 6.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("写下人物、时间和事情。识别在本机完成。",color = Muted)
            Field("例如 明天提醒我给顾言打电话",text,lines = 3) { text = it; selected = "" }
            Dictation { text = appendText(text,it); selected = "" }
            Column(Modifier.fillMaxWidth().background(Mint,CardShape).padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Section("识别结果","选择联系人") { picking = true }
                if (person != null) Text(person.name + "  " + person.company,fontWeight = Bold,color = Pine)
                else Text(if (phrase.candidates.size > 1) "匹配到多人，请选择一位主联系人" else "请写上联系人姓名或手动选择",color = Muted)
                if (text.isNotBlank()) {
                    Text("${phrase.date}  ·  ${phrase.category.label}  ·  ${phrase.kind}")
                    if (phrase.amount.isNotEmpty()) Text("金额  ¥${phrase.amount}")
                    if (phrase.warning.isNotEmpty()) Text(phrase.warning,color = Rust)
                }
            }
            Text("未来日期按待办处理。下一页可修改类型、时间和参与人，保存后才会写入。",fontSize = 14.sp,color = Muted)
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = gutter,vertical = 10.dp)) {
            Primary("继续编辑",text.isNotBlank() && person != null) { person?.let { start(it,text,phrase) } }
        }
    }
    if (picking) PersonPicker(book.people.values,{ picking = false }) { selected = it.id; picking = false }
}
