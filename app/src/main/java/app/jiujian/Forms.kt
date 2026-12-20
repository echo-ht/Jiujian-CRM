package app.jiujian

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import java.time.*
import kotlinx.serialization.encodeToString
import java.time.format.DateTimeFormatter

@Composable
fun Header(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
        Text(title, Modifier.weight(1f), fontWeight = Bold, fontSize = 20.sp)
        actions()
    }
}

@Composable
fun Field(label: String, value: String, type: KeyboardType = KeyboardType.Text,
          lines: Int = 1, secret: Boolean = false, maxLines: Int = Int.MAX_VALUE, change: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = lines == 1, minLines = lines, maxLines = maxLines, keyboardOptions = KeyboardOptions(keyboardType = type),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = White, focusedContainerColor = White),
        visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (!secret) null else { {
            IconButton({ visible = !visible }) {
                Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    if (visible) "隐藏" else "显示")
            }
        } })
}

@Composable
fun Primary(label: String, enabled: Boolean = true, click: () -> Unit) {
    Button(click, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled, shape = RoundedCornerShape(17.dp)) {
        Text(label, fontSize = 16.sp, fontWeight = Bold)
    }
}

@Composable
fun Form(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal = gutter).padding(top = 6.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
fun Chips(options: List<String>, selected: String, choose: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { item -> FilterChip(selected == item, { choose(item) }, { Text(item) }, Modifier.testTag("chip-$item")) }
    }
}

@Composable
fun PickDate(title: String, day: Long?, today: LocalDate, pastOnly: Boolean = false, clearable: Boolean = !pastOnly, onDate: (Long?) -> Unit) {
    val context = LocalContext.current
    val date = day?.let(LocalDate::ofEpochDay) ?: today
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton({
            android.app.DatePickerDialog(context, { _, y, m, d ->
                onDate(LocalDate.of(y,m+1,d).toEpochDay())
            }, date.year, date.monthValue-1, date.dayOfMonth).apply {
                if (pastOnly) datePicker.maxDate = System.currentTimeMillis()
            }.show()
        }, Modifier.weight(1f)) {
            Icon(Icons.Outlined.CalendarMonth, null)
            Text("  $title  ${if (day == null) "未设置" else date}")
        }
        if (clearable && day != null) IconButton({ onDate(null) }) { Icon(Icons.Outlined.Clear, "清除日期") }
    }
}

@Composable
fun Editor(original: Person?, book: Book, today: LocalDate, busy: Boolean, back: () -> Unit, save: (Person) -> Unit) {
    val base = remember { original ?: Person() }
    val openedRevision = rememberSaveable { original?.revision.orEmpty() }
    val stale = openedRevision != original?.revision.orEmpty()
    val avatar = rememberDraft(listOfNotNull(base.avatar))
    var interests by rememberSaveable { mutableStateOf(base.interests.joinToString("、")) }
    var familyJson by rememberSaveable { mutableStateOf(codec.encodeToString(base.family)) }
    val family = remember(familyJson) { codec.decodeFromString<List<Relative>>(familyJson) }
    var historyJson by rememberSaveable { mutableStateOf(codec.encodeToString(base.history)) }
    var datesJson by rememberSaveable { mutableStateOf(codec.encodeToString(base.anniversaries)) }
    val history = remember(historyJson) { codec.decodeFromString<List<Experience>>(historyJson) }
    val dates = remember(datesJson) { codec.decodeFromString<List<Anniversary>>(datesJson) }
    var name by rememberSaveable { mutableStateOf(base.name) }
    var company by rememberSaveable { mutableStateOf(base.company) }
    var phone by rememberSaveable { mutableStateOf(base.phone) }
    var wechat by rememberSaveable { mutableStateOf(base.wechat) }
    val qqKey = base.extra.keys.firstOrNull { chatField(it) == Messenger.QQ } ?: QQ_FIELD
    var qq by rememberSaveable { mutableStateOf(base.extra[qqKey].orEmpty()) }
    var tags by rememberSaveable { mutableStateOf(base.tags.joinToString("，")) }
    var note by rememberSaveable { mutableStateOf(base.notes) }
    var birthday by rememberSaveable { mutableStateOf(base.birthday) }
    var interval by rememberSaveable { mutableStateOf(base.interval.toString()) }
    var due by rememberSaveable { mutableStateOf(base.firstDue) }
    var lunar by rememberSaveable { mutableStateOf(base.lunar) }
    var city by rememberSaveable { mutableStateOf(base.city) }
    var met by rememberSaveable { mutableStateOf(base.met) }
    var context by rememberSaveable { mutableStateOf(base.context) }
    var likes by rememberSaveable { mutableStateOf(base.likes) }
    var topics by rememberSaveable { mutableStateOf(base.topics) }
    var segment by rememberSaveable { mutableStateOf(base.segment) }
    var offers by rememberSaveable { mutableStateOf(base.offers.joinToString("、")) }
    var needs by rememberSaveable { mutableStateOf(base.needs.joinToString("、")) }
    var wishes by rememberSaveable { mutableStateOf(base.wishes.joinToString("、")) }
    var avoid by rememberSaveable { mutableStateOf(base.avoid.joinToString("、")) }
    var extras by rememberSaveable { mutableStateOf((base.extra - qqKey).entries.joinToString("\n") { it.key + "：" + it.value }) }
    val rows = extras.lineSequence().filter { it.isNotBlank() }.map { it.split('：',':', limit = 2).map(String::trim) }.toList()
    val validRows = rows.none { it.first() == qqKey } && rows.all { it.size == 2 && it.none(String::isBlank) } && rows.distinctBy { it.first() }.size == rows.size
    val validDate = validBirthday(birthday.trim(), lunar)
    val validInterval = interval.toIntOrNull() in 0..3650
    val submit = {
        save(base.copy(segment = segment.trim(),offers = splitInterests(offers),needs = splitInterests(needs),
            wishes = splitInterests(wishes),avoid = splitInterests(avoid),family = family,interests = splitInterests(interests),avatar = avatar.files.firstOrNull(), history = history, anniversaries = dates, name = name.trim(), company = company.trim(), phone = phone.trim(), wechat = wechat.trim(),
            tags = tags.split(',', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            lunar = lunar, city = city.trim(), met = met, context = context.trim(), likes = likes.trim(),
            topics = topics.trim(), extra = rows.associate { it[0] to it[1] } +
                (if (qq.isBlank()) emptyMap() else mapOf(qqKey to qq.trim())),
            notes = note.trim(), birthday = birthday.trim(), interval = interval.toInt(), firstDue = due))
    }
    Header(if (original == null) "新建联系人" else "编辑资料", back) {
        TextButton(submit, enabled = !busy && !stale && !avatar.loading && name.isNotBlank() && validDate && validInterval && validRows) { Text("保存") }
    }
    Form {
        if (stale) Text("档案已在其他操作中更改，请先复制需要保留的内容，返回后重新编辑。",color = Rust)
        CardScan { card ->
            if (name.isBlank()) name = card.name
            if (company.isBlank()) company = card.company
            if (phone.isBlank()) phone = card.phone
            if (wechat.isBlank()) wechat = card.wechat
            if (qq.isBlank()) qq = card.qq
            if (card.email.isNotBlank() && rows.none { it.first() in listOf("邮箱","电子邮箱","Email") })
                extras = appendText(extras,"邮箱：" + card.email)
        }
        MediaPicker(avatar,avatar = true)
        Field("姓名 *", name) { name = it }
        Field("公司 / 职业", company) { company = it }
        Field("常住城市", city) { city = it }
        Field("电话", phone, KeyboardType.Phone) { phone = it }
        Field("微信号", wechat) { wechat = it }
        Field("QQ 号", qq, KeyboardType.Ascii) { qq = it }
        if (chatAccounts(Messenger.QQ,qq).any { !it.canRequestChat })
            Text("QQ 号请填 5 至 12 位数字，多个号码用逗号分隔。当前内容只能复制。",color = Rust)
        Field("标签，用逗号分隔", tags) { tags = it }
        Chips(listOf("公历生日","农历生日"), if (lunar) "农历生日" else "公历生日") { lunar = it == "农历生日" }
        if (lunar) Text("按非闰月提醒，小月三十按廿九过。", color = Muted)
        Field("生日（月-日，如 03-21）", birthday) { birthday = it }
        if (!validDate) Text("请输入有效的月和日，如 03-21", color = Rust)
        Section("关于这个人")
        PickDate("相识日期", met, today, pastOnly = true, clearable = true) { met = it }
        Field("怎么认识的", context) { context = it }
        Field("兴趣爱好，用逗号分隔",interests) { interests = it }
        Field("喜好与忌口", likes) { likes = it }
        Field("下次聊什么", topics) { topics = it }
        Field("私人备注", note, lines = 3) { note = it }
        Section("分类与资料")
        Categories(book,segment,{ segment = it },rows.map { it.first() } + qqKey) { key,value ->
            extras = appendText(extras,"$key：$value")
        }
        Field("自定义资料，每行一项，如 学校：复旦", extras, lines = 2) { extras = it }
        if (rows.any { it.first() == qqKey }) Text("请在上方 QQ 号一栏填写，多个号码用逗号分隔",color = Rust)
        else if (!validRows) Text("每行填写不同的字段名和内容，中间用冒号分隔", color = Rust)
        Section("人脉资源与送礼")
        Text("用逗号或顿号分隔。资源与需求按相同关键词匹配，送礼参考会过滤含避开词的建议。",color = Muted,fontSize = 13.sp)
        Field("可提供，如摄影、法律咨询",offers) { offers = it }
        Field("正在寻找，如摄影、场地",needs) { needs = it }
        Field("礼物心愿",wishes) { wishes = it }
        Field("送礼避开关键词",avoid) { avoid = it }
        FamilyEditor(family) { familyJson = codec.encodeToString(it) }
        ProfileDatesEditor(history,dates,today,{ historyJson = codec.encodeToString(it) },{ datesJson = codec.encodeToString(it) })
        Text("联系提醒", fontWeight = Bold, fontSize = 18.sp)
        PickDate("下次联系", due, today) { due = it }
        val options = mapOf("不重复" to "0", "每周" to "7", "两周" to "14", "30 天" to "30", "90 天" to "90")
        Chips(options.keys.toList(), options.entries.find { it.value == interval }?.key ?: "") { interval = options.getValue(it) }
        Field("联系周期（天，0 表示不重复）", interval, KeyboardType.Number) { interval = it.filter(Char::isDigit).take(4) }
        if (!validInterval) Text("周期范围为 0 到 3650 天", color = Rust)
        Text("指定日期优先。该日或之后记录互动，就会按周期重新计算。未指定时，从最近互动或建档日算起。可在「我的」开启系统提醒。",
            fontSize = 13.sp, lineHeight = 21.sp, color = Muted)
    }
}

@Composable
fun Confirm(title: String, hint: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { Text(hint) },
        dismissButton = { TextButton(dismiss) { Text("取消") } },
        confirmButton = { TextButton({ dismiss(); confirm() }) { Text("确认", color = Rust) } })
}

@Composable
fun SyncScreen(model: Journal, data: DeviceData, busy: Boolean, syncing: Boolean, sync: (Cloud) -> Unit, clear: () -> Unit, open: (Page) -> Unit) {
    var c by remember(data.config) { mutableStateOf(data.config) }
    var disconnect by remember { mutableStateOf(false) }
    val last = if (data.synced == 0L) "尚未连接云端" else "上次同步  " +
        Instant.ofEpochMilli(data.synced).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    Title("我的", if (syncing) "正在加密同步…" else last) {
        val available = model.release?.takeIf { newer(it,BuildConfig.VERSION_NAME) }
        FilledTonalButton({ open(Page.Updates) }) { Text(available?.let { "新版 $it" } ?: "检查更新") }
    }
    Form {
        ToolsRow(data.book,open)
        CallerIdSettingsEntry { open(Page.CallerId) }
        PrivacySettings()
        OutlinedButton({ open(Page.UsageNotice) },Modifier.fillMaxWidth()) {
            Text("使用风险与免责声明")
        }
        ReminderSettings()
        WidgetSettings()
        BackupControls(model)
        Section("云同步")
        Column(Modifier.fillMaxWidth().background(Mint,CardShape).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (data.dirty) "本机有未同步的更改" else "资料加密保存在本机", fontWeight = Bold, color = Pine)
            Text("多台设备请使用相同位置和同步口令。同步会双向合并资料，包括删除操作。忘记口令将无法解密云端文件。", fontSize = 14.sp, lineHeight = 22.sp)
        }
        Chips(listOf("WebDAV", "S3"), if (c.s3) "S3" else "WebDAV") {
            if (c.s3 != (it == "S3")) c = Cloud(s3 = it == "S3")
        }
        if (c.s3) {
            Field("S3 端点，如 https://s3.us-east-1.amazonaws.com", c.url, KeyboardType.Uri) { c = c.withEndpoint(it) }
            Field("存储桶（路径式访问）", c.bucket) { c = c.copy(bucket = it.trim()) }
            Field("区域", c.region) { c = c.copy(region = it.trim()) }
        } else {
            Field("已有的 WebDAV 目录（https://…）", c.url, KeyboardType.Uri) { c = c.withEndpoint(it) }
        }
        if (data.synced != 0L && data.config.url != c.url && c.secret.isEmpty())
            Text("更换服务器后，请重新输入账号、访问密钥和同步口令。",color = Muted,fontSize = 13.sp)
        Field(if (c.s3) "Access Key ID" else "用户名", c.user) { c = c.copy(user = it) }
        Field(if (c.s3) "Secret Access Key" else "应用密码", c.secret, KeyboardType.Password, secret = true) { c = c.copy(secret = it) }
        Field("独立同步口令（至少 10 个字符）", c.password, KeyboardType.Password, secret = true) { c = c.copy(password = it) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("冷启动时自动同步", Modifier.weight(1f))
            Switch(c.auto, { c = c.copy(auto = it) })
        }
        Primary(if (syncing) "正在同步…" else "保存并立即同步", !busy) { sync(c) }
        Text("成功后才保存设置。同一条资料两端都改过时，先核对再同步。永久删除仍优先，并清空本机恢复历史。主文件为 jiujian-v1.enc，附件单独加密同步。已移除的云端附件不会自动清理。请使用支持强 ETag 和条件写入的服务。", color = Muted, fontSize = 13.sp)
        if (data.synced != 0L) TextButton({ disconnect = true }, enabled = !busy) { Text("清除同步设置", color = Rust) }
    }
    if (disconnect) Confirm("断开同步？","仅移除本机连接和口令，本机人脉与云端文件都会保留。", { disconnect = false }, clear)
}
