package app.jiujian

import android.os.Bundle
import android.content.Intent
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.LocalDate

class MainActivity : FragmentActivity() {
    internal val journal by viewModels<Journal>()
    internal val inbox by viewModels<ImageInbox>()
    private var shortcut by mutableStateOf<String?>(null)
    private var incoming by mutableStateOf<String?>(null)

    private fun receive(source: Intent) {
        shortcutTarget(source)?.let { shortcut = it; return }
        sharedScreenshot(source)?.let { image ->
            if (inbox.pending != null || inbox.session != null || incoming != null)
                android.widget.Toast.makeText(this,"请先处理上一条分享或聊天草稿",android.widget.Toast.LENGTH_LONG).show()
            else inbox.pending = image
            source.removeExtra(Intent.EXTRA_STREAM)
            source.clipData = null
            return
        }
        val value = sharedText(source) ?: return
        when {
            value.length > 32000 -> android.widget.Toast.makeText(this,"分享文字超过 32000 字，请分段分享",android.widget.Toast.LENGTH_LONG).show()
            incoming != null || inbox.pending != null -> android.widget.Toast.makeText(this,"请先处理上一条分享",android.widget.Toast.LENGTH_LONG).show()
            else -> incoming = value
        }
        // An incoming share must not replace the activity's original launch identity.
        source.removeExtra(Intent.EXTRA_TEXT)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("shared",incoming)
        outState.putString("shortcut",shortcut)
    }

    lateinit var privacy: Privacy
        private set
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        privacy = Privacy(this)
        if (savedInstanceState == null) {
            receive(intent)
            installQuickAction(applicationContext)
        } else {
            incoming = savedInstanceState.getString("shared")
            shortcut = savedInstanceState.getString("shortcut")
        }
        setContent {
            val dark = when (privacy.theme) {
                "深色" -> true
                "浅色" -> false
                else -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            LaunchedEffect(dark) {
                val style = if (dark) androidx.activity.SystemBarStyle.dark(0) else androidx.activity.SystemBarStyle.light(0,0)
                enableEdgeToEdge(style,style)
            }
            MaterialTheme(colorScheme = if (dark) night else daylight) {
                val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                if (privacy.locked) LockedPage { privacy.authenticate() }
                else saved.SaveableStateProvider("journal") { Jiujian(journal,incoming,shortcut,{ shortcut = null },{ incoming = null },inbox) }
            }
        }
    }
    override fun onStop() {
        if (!isChangingConfigurations) privacy.onBackground()
        super.onStop()
    }
}

val Pine @Composable get() = MaterialTheme.colorScheme.primary
val Ink @Composable get() = MaterialTheme.colorScheme.onSurface
val Muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val Mint @Composable get() = MaterialTheme.colorScheme.primaryContainer
val Rust @Composable get() = MaterialTheme.colorScheme.error
val Peach @Composable get() = MaterialTheme.colorScheme.errorContainer
val White @Composable get() = MaterialTheme.colorScheme.surface
val CardShape = RoundedCornerShape(22.dp)
internal val daylight = lightColorScheme(
    primary = Color(0xFF175D51), onPrimary = Color.White, primaryContainer = Color(0xFFE0F1E9), onPrimaryContainer = Color(0xFF175D51),
    secondaryContainer = Color(0xFFE0F1E9), onSecondaryContainer = Color(0xFF175D51),
    background = Color(0xFFF6F7F3), surface = Color.White, surfaceContainer = Color.White,
    onBackground = Color(0xFF193A35), onSurface = Color(0xFF193A35), onSurfaceVariant = Color(0xFF62756F),
    outline = Color(0xFFA6B8B1), outlineVariant = Color(0xFFDCE5DF), error = Color(0xFFAF4D2B), errorContainer = Color(0xFFFFEBDD)
)
private val night = darkColorScheme(
    primary = Color(0xff91dec4), onPrimary = Color(0xff07372d), primaryContainer = Color(0xff1c4037),
    onPrimaryContainer = Color(0xffa1eed2), secondaryContainer = Color(0xff225044), onSecondaryContainer = Color(0xffc5f7e2),
    background = Color(0xff0f1917), surface = Color(0xff192623), surfaceContainer = Color(0xff192623),
    onBackground = Color(0xffe1f1ea), onSurface = Color(0xffe1f1ea), onSurfaceVariant = Color(0xffb0c5bd),
    outline = Color(0xff79938a), outlineVariant = Color(0xff38534a), error = Color(0xffffb493), errorContainer = Color(0xff573326)
)

enum class Page(val label: String = "", val icon: ImageVector? = null) {
    Today("今日", Icons.Outlined.WbSunny),
    People("人脉", Icons.Outlined.PeopleAlt),
    Quick("新建", Icons.Outlined.AddCircle),
    Activity("足迹", Icons.Outlined.History),
    Settings("我的", Icons.Outlined.Settings),
    Details, Strategy, Coach, CoachSettings, Practice, PracticeSettings, Editor, Record, Transfer, Duplicates, Bin, Explore, Suggestions, Storage, Templates, Assistant, Dashboard, Plans, Gathering, Greetings, Phrase, Recovery, Weekly, Guide, Batch, Updates, UsageNotice, CallerId, ChatIntake, ChatSettings, Dossier, Introductions
}

@Composable
internal fun Jiujian(model: Journal, incoming: String?, shortcut: String?, used: () -> Unit, consume: () -> Unit,inbox: ImageInbox = remember { ImageInbox() }) {
    val data = model.data
    model.preview?.let { MediaPreview(model,it) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(model) { model.messages.collect { snack.showSnackbar(it) } }
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); today = LocalDate.now() } }
    var tab by rememberSaveable { mutableStateOf(Page.Today) }
    var page by rememberSaveable { mutableStateOf(Page.Today) }
    val pages = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var strategyOrigin by rememberSaveable { mutableStateOf(Page.Today) }
    var strategyGoal by rememberSaveable { mutableStateOf("") }
    fun strategist(id: String = "") {
        strategyOrigin = page
        strategyGoal = id
        page = Page.Strategy
    }
    var practiceOrigin by rememberSaveable { mutableStateOf(Page.Settings) }
    var introOrigin by rememberSaveable { mutableStateOf(Page.Today) }
    fun opportunities() { introOrigin = page; page = Page.Introductions }
    var chatOrigin by rememberSaveable { mutableStateOf(Page.Today) }
    fun intake(image: android.net.Uri? = null) {
        chatOrigin = page
        inbox.session = ChatSession(image,today)
        inbox.pending = null
        page = Page.ChatIntake
    }
    var planOrigin by rememberSaveable { mutableStateOf(Page.Today) }
    var origin by rememberSaveable { mutableStateOf(Page.Today) }
    var selected by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf("") }
    var favorite by rememberSaveable { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf("速览") }
    var entry by rememberSaveable { mutableStateOf("") }
    var initial by rememberSaveable { mutableStateOf(Category.TALK) }
    var seed by rememberSaveable { mutableStateOf("") }
    var plannedDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var plannedKind by rememberSaveable { mutableStateOf("") }
    var plannedAmount by rememberSaveable { mutableStateOf("") }
    var continuous by rememberSaveable { mutableStateOf(false) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var batch by remember { mutableStateOf<List<Profile>?>(null) }
    var quick by remember { mutableStateOf(false) }
    var stack by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val person = data?.book?.people?.get(selected)?.takeIf { it.active }
    val busy = model.syncing || model.writing
    val dial = rememberDialer()

    LaunchedEffect(page) {
        if (page != Page.Batch) batch = null
        if (page != Page.Dossier) model.dossierDraft = null
        if (page != Page.Strategy) model.feedbackDraft.value = null
        if (page != Page.Introductions) model.introductionDraft.value = null
        if (page != Page.Record && page != Page.Phrase) continuous = false
        if (page != Page.Record) {
            seed = ""; plannedDay = null; plannedKind = ""; plannedAmount = ""
        }
        if (page != Page.Editor && page != Page.Record) model.drafts.clear()
    }
    fun goBack() {
        if (model.writing) return
        if (page == Page.Details && stack.isNotEmpty()) {
            selected = stack.last()
            stack = ArrayList(stack.dropLast(1))
            section = "关系网"
            return
        }
        page = when {
            page == Page.Dossier -> Page.Details
            page == Page.Introductions -> introOrigin
            page == Page.ChatSettings -> Page.ChatIntake
            page == Page.ChatIntake -> { inbox.session = null; chatOrigin }
            page == Page.Strategy -> strategyOrigin
            page == Page.PracticeSettings -> Page.Practice
            page == Page.Practice -> practiceOrigin
            page == Page.CoachSettings -> Page.Coach
            page == Page.Coach -> Page.Details
            page == Page.Gathering || page == Page.Greetings -> planOrigin
            (page == Page.Editor || page == Page.Record) && person != null -> Page.Details
            page == Page.Details && origin in listOf(Page.Introductions,Page.Explore,Page.Suggestions,Page.Dashboard,Page.Plans,Page.Weekly) -> origin
            else -> tab
        }
    }
    fun show(p: Person) {
        if (page != Page.Editor) origin = page
        stack = arrayListOf()
        selected = p.id
        section = "速览"
        page = Page.Details
    }
    fun create(category: Category) { seed = ""; entry = ""; initial = category; page = Page.Record }
    fun update(e: Encounter) { model.edit({ it.record(e) }) {} }
    fun meeting(id: String) {
        planOrigin = page
        entry = id
        page = Page.Gathering
    }
    fun open(e: Encounter) {
        if (e.gathering) { meeting(e.id); return }
        show(data!!.book.people.getValue(e.personId))
        section = when(e.category) {
            Category.TASK -> "待办"
            Category.GIFT -> "礼簿"
            else -> "时间线"
        }
    }
    fun add() { origin = tab; selected = ""; page = Page.Editor }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 900
    val split = wide && (page == Page.People || (page == Page.Details && origin == Page.People))
    fun navigate(item: Page) {
        if (item == Page.Quick) quick = true else { tab = item; page = item }
    }
    BackHandler(page != tab && !model.writing) { goBack() }
    BackHandler(model.writing) {}
    Scaffold(
        modifier = Modifier.imePadding(),
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (!wide && page == tab && data != null) {
                NavigationBar(containerColor = White, tonalElevation = 0.dp) {
                    Page.entries.filter { it.icon != null }.forEach { item ->
                        NavigationBarItem(tab == item, { navigate(item) },
                            icon = { NavSymbol(item) }, label = { Text(item.label) })
                    }
                }
            }
        },
        floatingActionButton = {
            if (data != null && page == Page.People && !busy) {
                FloatingActionButton(::add, containerColor = Pine, contentColor = White,
                    shape = RoundedCornerShape(20.dp)) { Icon(Icons.Outlined.Add, "添加联系人") }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            if (data == null) {
                if (model.locked) Text("本机资料无法解密或读取，已停止写入。\n请勿卸载或清除应用数据。", Modifier.align(Alignment.Center))
                else CircularProgressIndicator(Modifier.align(Alignment.Center))
                return@Box
            }
            ConflictReview(model.review,model::dismissReview,model::decide)
            val timeline = remember(data.book) { data.book.timeline() }
            val profiles = remember(data.book) { data.book.profiles(timeline) }
            val ready = page !in listOf(Page.ChatIntake,Page.ChatSettings,Page.Dossier,Page.Introductions,Page.Strategy,Page.Practice,Page.PracticeSettings,Page.Coach,Page.CoachSettings,Page.Editor,Page.Record,Page.Gathering,Page.Greetings,Page.Assistant,Page.Templates,Page.Phrase,Page.Batch,Page.Updates,Page.UsageNotice,Page.Guide) &&
                !busy && !quick && !choosing && model.preview == null && model.review.isEmpty()
            val shot = inbox.pending
            if (shot != null && ready && incoming == null) LaunchedEffect(shot) { intake(shot) }
            if (shortcut != null && incoming == null && shot == null && ready) {
                val link = remember(shortcut) { parseCallLink(shortcut) }
                val candidates = link?.ids.orEmpty().mapNotNull { data.book.people[it]?.takeIf(Person::active) }
                fun openContact(target: Person) {
                    show(target)
                    if (link?.day != null) {
                        create(Category.TALK)
                        plannedKind = "通话"
                        plannedDay = link.day
                    }
                    used()
                }
                if (link != null && link.ids.size > 1 && candidates.isNotEmpty()) {
                    PersonPicker(candidates,used) { openContact(it) }
                } else LaunchedEffect(shortcut) {
                    val target = if (link == null) data.book.people[shortcut] else candidates.singleOrNull()
                    when {
                        shortcut.isEmpty() && profiles.isEmpty() -> add()
                        shortcut.isEmpty() -> { initial = Category.TALK; choosing = true }
                        target?.active == true -> { openContact(target); return@LaunchedEffect }
                        else -> android.widget.Toast.makeText(model.getApplication<android.app.Application>(),"联系人已移除或不可用",android.widget.Toast.LENGTH_SHORT).show()
                    }
                    used()
                }
            }
            if (incoming != null && ready) {
                if (sharing && profiles.isNotEmpty()) {
                    PersonPicker(data.book.people.values, { sharing = false }) {
                        sharing = false
                        show(it)
                        create(Category.NOTE)
                        seed = incoming
                        consume()
                    }
                } else SharedNote(incoming,profiles.isNotEmpty(),{ sharing = false; consume() },::add) { sharing = true }
            }
            if (quick) AlertDialog(onDismissRequest = { quick = false }, title = { Text("快速新建") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val readyToRecord = profiles.isNotEmpty() && !busy
                        FilledTonalButton({ quick = false; add() },Modifier.fillMaxWidth(),enabled = !busy) {
                            Icon(Icons.Outlined.PersonAddAlt,null)
                            Text("添加联系人",Modifier.padding(start = 8.dp))
                        }
                        Button({ quick = false; page = Page.Phrase },Modifier.fillMaxWidth(),enabled = readyToRecord) {
                            Icon(Icons.Outlined.EditNote,null)
                            Text("一句话记录",Modifier.padding(start = 8.dp))
                        }
                        FilledTonalButton({ quick = false; intake() },Modifier.fillMaxWidth(),enabled = !busy) {
                            Icon(Icons.Outlined.PhotoLibrary,null)
                            Text("聊天截图录入",Modifier.padding(start = 8.dp))
                        }
                        Category.entries.chunked(2).forEach { types ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                types.forEach { type ->
                                    OutlinedButton({ quick = false; initial = type; choosing = true },Modifier.weight(1f),
                                        contentPadding = PaddingValues(8.dp),enabled = readyToRecord) { Text("＋  " + type.label) }
                                }
                                if (types.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }, confirmButton = { TextButton({ quick = false }) { Text("取消") } })
            if (choosing) PersonPicker(data.book.people.values, { choosing = false },profiles.sortedByDescending { it.latest?.day }
                .filter { it.latest != null || it.person.favorite }.take(8).map { it.person.id }) {
                choosing = false
                show(it)
                create(initial)
            }
            @Composable
            fun directory() {
                pages.SaveableStateProvider("people") {
                    People(profiles,today,query,{ query = it },tag,{ tag = it },favorite,
                        { favorite = !favorite },{ show(it); origin = Page.People },::add,
                        { batch = it; page = Page.Batch },timeline,{ p,type ->
                            show(p)
                            origin = Page.People
                            if (type == null) page = Page.Coach else create(type)
                        },dial) { page = Page.Explore }
                }
            }
            Row(Modifier.fillMaxSize()) {
                if (wide && (page == tab || split)) {
                    NavigationRail(containerColor = White) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            Page.entries.filter { it.icon != null }.forEach { item ->
                                NavigationRailItem(tab == item,{ navigate(item) },
                                    icon = { NavSymbol(item) },label = { Text(item.label) })
                            }
                        }
                    }
                }
                if (split) {
                    Column(Modifier.width(374.dp).fillMaxHeight()) { directory() }
                    VerticalDivider()
                }
                Box(Modifier.weight(1f).fillMaxHeight(),contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = if (wide) 800.dp else 640.dp).fillMaxSize()) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                when (page) {
                    Page.Quick -> Unit
                    Page.ChatIntake -> {
                        val session = inbox.session
                        if (session == null) LaunchedEffect(Unit) { goBack() }
                        else ChatIntakeScreen(model,data,today,session,::goBack,{ page = Page.ChatSettings }) { saved ->
                            inbox.session = null
                            show(saved)
                            origin = tab
                        }
                    }
                    Page.ChatSettings -> AssistantSettings(model,data.assistant,::goBack)
                    Page.Dossier -> if (person == null) LaunchedEffect(Unit) { page = tab }
                        else key(data.book,person.id,today) { DossierScreen(model,data,person,today,::goBack) }
                    Page.Introductions -> IntroductionScreen(model,data,today,::goBack,::show)
                    Page.Strategy -> StrategyScreen(model,data,today,strategyGoal,
                        person?.takeIf { strategyOrigin == Page.Details },::goBack)
                    Page.Today -> Today(profiles, timeline, data.book, today,data.strategy,::strategist, ::show, ::add,
                        { tab = Page.Settings; page = tab }, { tab = Page.Activity; page = tab }, ::update, ::open,
                        { page = Page.Plans },{ page = Page.Dashboard },{ page = Page.Weekly },{ page = Page.Guide },::opportunities) { page = Page.Suggestions }
                    Page.Guide -> Guide(today,::goBack,::add)
                    Page.Weekly -> WeeklyScreen(model,data.book,profiles,timeline,today,::goBack,::show)
                    Page.Updates -> Updates(model,::goBack)
                    Page.UsageNotice -> UsageNotice(::goBack)
                    Page.CallerId -> CallerIdScreen(::goBack)
                    Page.Batch -> {
                        val rows = batch
                        if (rows == null) LaunchedEffect(Unit) { goBack() }
                        else BatchScreen(model,rows,::goBack)
                    }
                    Page.People -> if (split) {
                        Title("人脉资源","从左侧选择联系人查看档案") {
                            TextButton({ page = Page.Dashboard }) { Text("人脉看板") }
                        }
                        ExchangeScreen(data.book,::show,::opportunities,data.strategy,today)
                    } else directory()
                    Page.Explore -> pages.SaveableStateProvider("explore") {
                        Explore(model,data,profiles,timeline,today,::goBack,::show,::opportunities)
                    }
                    Page.Activity -> pages.SaveableStateProvider("activity") {
                        ActivityFeed(timeline, data.book, today, ::open, ::update, ::show,
                            { tab = Page.People; page = tab })
                    }
                    Page.Settings -> SyncScreen(model, data, busy, model.syncing, model::sync, model::disconnect) {
                        if (it == Page.Practice) practiceOrigin = Page.Settings
                        if (it == Page.Strategy) strategist() else page = it
                    }
                    Page.Suggestions -> Suggestions(data.book,today,::goBack,::show)
                    Page.Dashboard -> pages.SaveableStateProvider("dashboard") {
                        Dashboard(data.book,today,::goBack,::show)
                    }
                    Page.Plans -> pages.SaveableStateProvider("plans") {
                        Plans(data.book,today,::goBack,::open,::update) { party ->
                            if (party) meeting("") else { planOrigin = page; page = Page.Greetings }
                        }
                    }
                    Page.Greetings -> Greetings(model,data.book,today,::goBack)
                    Page.Gathering -> {
                        val existing = timeline.find { it.id == entry && it.gathering }
                        if (entry.isNotEmpty() && existing == null) LaunchedEffect(Unit) { goBack() }
                        else GatheringEditor(model,data.book,existing,today,::goBack)
                    }
                    Page.Recovery -> RecoveryCenter(model,data,::goBack)
                    Page.PracticeSettings -> AssistantSettings(model,data.assistant,::goBack)
                    Page.Practice -> {
                        val contact = person?.takeIf { practiceOrigin == Page.Details }
                        val profile = remember(contact,data.book,today) { contact?.let {
                            practiceSeed(it,contactBrief(it,data.book.events.values.toList(),today),today)
                        } }
                        key(contact?.id,data.assistant) {
                            PracticeScreen(data.assistant,profile,::goBack,
                                { page = Page.PracticeSettings })
                        }
                    }
                    Page.CoachSettings -> AssistantSettings(model,data.assistant,::goBack)
                    Page.Coach -> if (person == null) LaunchedEffect(Unit) { page = tab }
                        else key(person.id,data.book,data.assistant,today) {
                            Coach(person,data.book,today,data.assistant,::goBack,{ page = Page.CoachSettings },
                                { category,text,day ->
                                    create(category)
                                    seed = text
                                    plannedDay = day
                                    plannedKind = if (category == Category.TASK) "其他" else "下次聊"
                                })
                        }
                    Page.Phrase -> PhraseScreen(data.book,today,::goBack,continuous,{ continuous = it }) { p,text,parsed ->
                        show(p)
                        create(parsed.category)
                        seed = text
                        plannedDay = parsed.date.toEpochDay()
                        plannedKind = parsed.kind
                        plannedAmount = parsed.amount
                    }
                    Page.Templates -> TemplateLibrary(model,data.templates,::goBack)
                    Page.Assistant -> AssistantSettings(model,data.assistant,::goBack)
                    Page.Storage -> StorageScreen(model,data,::goBack)
                    Page.Transfer -> Transfer(data.book, model, ::goBack)
                    Page.Duplicates -> ResolveDuplicates(data.book, model, ::goBack)
                    Page.Bin -> Recycle(data.book, model, ::goBack)
                    Page.Editor -> {
                        // The callback may belong to a destroyed Activity. A restored form
                        // must recognize its own committed row before allowing another save.
                        val draftId = rememberSaveable { uid() }
                        val created = data.book.people[draftId]
                        if (created != null) LaunchedEffect(created.id) {
                            if (created.active) show(created) else page = tab
                        } else if (selected.isNotEmpty() && person == null) {
                            LaunchedEffect(Unit) { page = tab }
                        } else Editor(person, data.book, today, busy, ::goBack) { edited ->
                            val row = if (person == null) edited.copy(id = draftId) else edited
                            model.edit({ it.save(row) }) {
                                if (person != null) page = Page.Details
                            }
                        }
                    }
                    Page.Record, Page.Details -> if (person == null) {
                        LaunchedEffect(Unit) { page = tab }
                    } else if (page == Page.Record) {
                        val draftId = rememberSaveable { uid() }
                        val created = data.book.events[draftId]
                        val existing = timeline.firstOrNull { it.id == entry }
                        fun finishRecord(category: Category) {
                            section = when (category) {
                                Category.TASK -> "待办"
                                Category.GIFT -> "礼簿"
                                Category.LIFE -> "人生大事"
                                Category.TALK -> if (section == "时间线") section else "速览"
                                else -> "时间线"
                            }
                            page = if (continuous) Page.Phrase else Page.Details
                        }
                        if (created != null) {
                            LaunchedEffect(created.id) { finishRecord(created.category) }
                        } else if (entry.isNotEmpty() && (existing == null || existing.deleted || existing.trashed)) {
                            LaunchedEffect(Unit) { goBack() }
                        } else EntryEditor(person, data.book, existing, initial, today, busy, ::goBack, seed,plannedDay,plannedKind,plannedAmount,data.templates,data.assistant) { e ->
                            val row = if (existing == null) e.copy(id = draftId) else e
                            model.edit({ it.record(row) }) {
                                if (existing != null) finishRecord(row.category)
                            }
                        }
                    } else key(person.id) {
                        Details(person, data.book, timeline, today, busy, data.assistant, section, { section = it },
                            ::goBack, { page = Page.Editor }, ::create,
                            { if (it.gathering) meeting(it.id) else { entry = it.id; page = Page.Record } }, ::update,
                            { model.edit({ it.save(person.copy(favorite = !person.favorite)) }) {} },
                            { model.edit({ it.save(person.copy(trashed = true)) }) { page = tab } },
                            { next ->
                                stack = ArrayList((stack + selected).takeLast(40))
                                selected = next.id
                                section = "关系网"
                            },
                            { text -> create(Category.NOTE); seed = text },
                            { text -> create(Category.GIFT); seed = text; plannedKind = "送出" },
                            { b -> model.edit({ it.connect(b) }) {} },{ page = Page.Coach },
                            { practiceOrigin = Page.Details; page = Page.Practice },{ dial(person) },{ strategist() },{ page = Page.Dossier })
                    }
                }
                }
                }
            }
        }
    }
}

@Composable
private fun NavSymbol(item: Page) {
    if (item == Page.Quick) Icon(Icons.Outlined.Add,null,
        Modifier.background(Pine,CircleShape).padding(5.dp).size(22.dp),tint = MaterialTheme.colorScheme.onPrimary)
    else Icon(requireNotNull(item.icon),null)
}
