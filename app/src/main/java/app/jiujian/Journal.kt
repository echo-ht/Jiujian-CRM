package app.jiujian

import android.app.Application
import android.net.Uri
import java.time.LocalDate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class Journal(app: Application) : AndroidViewModel(app) {
    private val resolver = app.contentResolver
    private val vault = Vault(app)
    var review by mutableStateOf<List<Difference>>(emptyList())
        private set
    private var pendingConfig: Cloud? = null
    private var pendingDecisions = emptyMap<String,Decision>()
    fun dismissReview() {
        review = emptyList()
        pendingConfig = null
        pendingDecisions = emptyMap()
    }
    fun decide(decisions: Map<String,Decision>) {
        val config = pendingConfig ?: return
        val all = pendingDecisions + decisions
        dismissReview()
        runSync(config,all)
    }
    var storageRevision by mutableStateOf(0)
        private set
    val media = MediaStore(java.io.File(app.noBackupFilesDir,"media"))
    private val engine = SyncEngine(store = media)
    // Draft keys stay in this process. Only the random draft ID is saved with the activity.
    var preview by mutableStateOf<MediaRef?>(null)
    // Private text must survive activity recreation without being copied to saved state.
    internal var dossierDraft: DossierDraft? = null
    internal val introductionDraft = mutableStateOf<IntroductionDraft?>(null)
    internal val feedbackDraft = mutableStateOf<FeedbackDraft?>(null)
    internal val lessonDraft = mutableStateOf<LessonDraft?>(null)
    val drafts = mutableMapOf<String, List<MediaRef>>()
    private val feedback = Channel<String>(Channel.UNLIMITED)
    val messages = feedback.receiveAsFlow()
    var data by mutableStateOf<DeviceData?>(null)
        private set
    var locked by mutableStateOf(false)
        private set
    var writing by mutableStateOf(false)
        private set
    var syncing by mutableStateOf(false)
        private set

    var checking by mutableStateOf(false)
        private set
    var release by mutableStateOf<String?>(null)
        private set
    private val checks = app.getSharedPreferences("updates",0)

    var autoCheck by mutableStateOf(checks.getBoolean("automatic",false))
        private set

    fun setAutomaticUpdates(enabled: Boolean) {
        autoCheck = enabled
        checks.edit().putBoolean("automatic",enabled).apply()
    }

    fun checkUpdate(manual: Boolean = true) {
        if (checking) return
        checking = true
        viewModelScope.launch {
            try {
                checks.edit().putLong("day",LocalDate.now().toEpochDay()).apply()
                val tag = withContext(Dispatchers.IO) { latestRelease() }
                release = tag
                when {
                    tag == null -> if (manual) feedback.send("暂未找到公开正式版")
                    newer(tag,BuildConfig.VERSION_NAME) -> feedback.send("久见 $tag 可用，请到「我的」查看")
                    manual -> feedback.send("当前已是最新版本")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                if (manual) feedback.send("无法检查更新，请稍后重试或查看 GitHub 发布页")
            } finally { checking = false }
        }
    }

    init {
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val saved = vault.read().also { media.clean(it.book,it.retained()) }
                    val watching = saved.strategy.startWatching(saved.book,LocalDate.now().toEpochDay())
                    if (watching === saved.strategy) saved else saved.copy(strategy = watching).also {
                        // Watch metadata can be rebuilt even when the device is out of space.
                        runCatching { vault.write(it) }
                    }
                }
                data = loaded
                if (loaded.automatic?.due(LocalDate.now()) == true) runBackup(loaded,loaded.automatic)
                if (loaded.config.auto) sync(loaded.config)
                if (autoCheck && checks.getLong("day",-1L) != LocalDate.now().toEpochDay())
                    checkUpdate(manual = false)
            } catch (_: Exception) { locked = true }
        }
    }

    private suspend fun persist(value: DeviceData,title: String = "编辑资料"): Boolean {
        val prior = data
        writing = true
        return try {
            val (next,changed) = withContext(Dispatchers.IO) {
                val changed = value.book !== prior?.book && value.book != prior?.book
                val result = if (changed && prior != null) value.copy(automatic = value.automatic?.copy(pending = true),
                    versions = prior.historyFor(value.book,title)).pruneFacts() else value
                vault.write(result,checkCapacity = changed)
                result to changed
            }
            if (changed) dismissReview()
            data = next
            feedbackDraft.value?.let { draft ->
                if (next.strategy.goals.none(draft::matches)) feedbackDraft.value = null
            }
            lessonDraft.value?.let { draft ->
                if (next.strategy.goals.none(draft::matches)) lessonDraft.value = null
            }
            TodayWidget.refresh(getApplication<Application>())
            val plan = next.automatic
            if (changed && plan != null && plan.due(LocalDate.now())) runBackup(next,plan)
            true
        } catch (_: BackupTooLarge) {
            feedback.send("此次更改未保存。" + BACKUP_TOO_LARGE)
            false
        } catch (_: Exception) {
            feedback.send("无法写入本机，请检查可用空间后重试")
            false
        } finally { writing = false }
    }

    private fun releaseFolder(tree: String) {
        runCatching { resolver.releasePersistableUriPermission(Uri.parse(tree),TREE_ACCESS) }
    }

    private suspend fun runBackup(before: DeviceData, plan: BackupPlan, requestAccess: Boolean = false) {
        writing = true
        val prior = before.automatic
        val replacing = plan.tree != prior?.tree
        try {
            withContext(Dispatchers.IO) {
                if (requestAccess) resolver.takePersistableUriPermission(Uri.parse(plan.tree),TREE_ACCESS)
                exportAutomatic(resolver,plan,before.book,media)
            }
            val next = before.copy(automatic = plan.copy(last = System.currentTimeMillis(),pending = false))
            if (persist(next.logged("自动备份",true,"已写入完整加密备份"))) {
                if (prior != null && replacing) releaseFolder(prior.tree)
                feedback.send("已自动备份")
            } else if (replacing) releaseFolder(plan.tree)
        } catch (e: Exception) {
            if (replacing) releaseFolder(plan.tree)
            val reason = if (e is BackupTooLarge) BACKUP_TOO_LARGE else "请检查目录授权和剩余空间"
            persist(before.logged("自动备份",false,reason))
            feedback.send("自动备份失败，$reason")
        } finally { writing = false }
    }

    fun configureBackup(plan: BackupPlan?) {
        val before = data ?: return
        if (syncing || writing) return
        viewModelScope.launch {
            if (plan == null) {
                if (persist(before.copy(automatic = null))) before.automatic?.let { releaseFolder(it.tree) }
            } else if (plan.password.length >= 10 && plan.password.isNotBlank()) runBackup(before,plan,requestAccess = plan.last == 0L)
        }
    }

    fun clearHistory() {
        val before = data ?: return
        if (!writing && !syncing) viewModelScope.launch {
            persist(before.copy(versions = emptyList()))
        }
    }

    fun restore(id: String) {
        val before = data ?: return
        if (writing || syncing) return
        writing = true
        viewModelScope.launch {
            try {
                val restored = withContext(Dispatchers.IO) {
                    val old = before.version(id)
                    require(old.media().all(media::exists))
                    before.book.restore(old)
                }
                if (persist(before.copy(book = restored,dirty = true,config = before.config.copy(auto = false))
                    .logged("历史恢复",true,"已恢复本机资料并暂停自动同步"),"历史恢复"))
                    feedback.send("已恢复，自动同步已暂停，请核对后手动同步")
            } catch (_: Exception) {
                feedback.send("版本或附件不可用，未恢复")
            } finally { writing = false }
        }
    }

    fun clearLogs() {
        val before = data ?: return
        if (!writing && !syncing) viewModelScope.launch { persist(before.copy(logs = emptyList())) }
    }

    fun cleanUnused() {
        val before = data ?: return
        if (syncing || writing || drafts.isNotEmpty() || preview != null) return
        viewModelScope.launch {
            writing = true
            try {
                withContext(Dispatchers.IO) { media.clean(before.book,before.retained()) }
                storageRevision++
                feedback.send("已刷新附件占用")
            } catch (_: Exception) { feedback.send("清理失败") }
            finally { writing = false }
        }
    }

    fun edit(change: (Book) -> Book, success: () -> Unit) =
        commit("编辑资料",{ change(it) },success)

    internal fun editBatch(people: List<Person>, action: BatchAction, value: String, success: () -> Unit) =
        commit("批量编辑",{ book -> withContext(Dispatchers.Default) { book.batch(people,action,value) } },success)

    private fun commit(title: String, change: suspend (Book) -> Book, success: () -> Unit) {
        if (writing || syncing) return
        val before = data ?: return
        viewModelScope.launch {
            writing = true
            val after = try {
                val candidate = change(before.book)
                withContext(Dispatchers.Default) { candidate.checkData() }
            } catch (_: Exception) {
                writing = false
                feedback.send("资料已有变更，请重新打开")
                return@launch
            }
            if (persist(before.copy(book = after, dirty = true),title)) success()
        }
    }

    fun saveTemplates(templates: List<RecordTemplate>, success: () -> Unit) {
        val before = data ?: return
        if (writing || syncing || templates.any { !it.valid() }) return
        viewModelScope.launch {
            if (persist(before.copy(templates = templates))) success()
        }
    }

    internal fun saveDesk(source: DeviceData,next: StrategyDesk,done: () -> Unit = {}) {
        if (writing || syncing) return
        viewModelScope.launch {
            if (source !== data) {
                feedback.send("资料已更改，请核对后重试")
                return@launch
            }
            writing = true
            try {
                val watching = withContext(Dispatchers.Default) {
                    next.startWatching(source.book,LocalDate.now().toEpochDay())
                }
                if (persist(source.copy(strategy = watching))) done()
            } finally { writing = false }
        }
    }

    internal fun memorySync(source: DeviceData,preview: MemoryPreview? = null,
                            choices: Map<String,Boolean> = emptyMap(),done: (MemoryPreview?) -> Unit) {
        if (writing || syncing || source.synced == 0L) return
        if (source !== data || (preview != null && preview.source !== source)) {
            feedback.trySend("资料已更改，请重新预览")
            return
        }
        syncing = true
        viewModelScope.launch {
            try {
                if (preview == null) {
                    done(withContext(Dispatchers.IO) { engine.previewMemory(source) })
                } else {
                    val merged = withContext(Dispatchers.IO) {
                        val applied = engine.publishMemory(preview,choices)
                        applied.copy(strategy = applied.strategy.startWatching(applied.book,LocalDate.now().toEpochDay()))
                    }
                    if (persist(merged)) feedback.send("谋士记忆已同步")
                    else feedback.send("云端已合并，本机未保存，请再次同步")
                    done(null)
                }
            } catch (e: Exception) {
                done(null)
                feedback.send((e as? SyncError)?.message ?: "记忆同步失败，请检查网络和云端文件")
            } finally { syncing = false }
        }
    }

    fun saveAssistant(config: AssistantConfig, success: () -> Unit) {
        val before = data ?: return
        if (writing || syncing || (config.enabled && !config.valid())) return
        viewModelScope.launch {
            if (persist(before.copy(assistant = config))) success()
        }
    }

    fun saveGroups(groups: List<SmartGroup>, success: () -> Unit) {
        if (writing || syncing) return
        val before = data ?: return
        viewModelScope.launch {
            if (persist(before.copy(groups = groups))) success()
        }
    }

    fun disconnect() {
        if (writing || syncing) return
        val before = data ?: return
        viewModelScope.launch {
            if (persist(before.copy(config = Cloud(), synced = 0,baseline = emptyMap(),memoryBase = null))) feedback.send("已清除本机同步设置")
        }
    }

    fun sync(config: Cloud) = runSync(config,emptyMap())

    private fun runSync(config: Cloud,choices: Map<String,Decision>) {
        if (writing || syncing) return
        val before = data ?: return
        val operation = if (config.s3) "S3 同步" else "WebDAV 同步"
        syncing = true
        viewModelScope.launch {
            try {
                val merged = withContext(Dispatchers.IO) {
                    val same = before.synced != 0L && config.s3 == before.config.s3 && before.config.user == config.user &&
                        config.target() == before.config.target()
                    engine.sync(before.book,config,requireExisting = same || choices.isNotEmpty()) { remote ->
                        before.book.reconcile(remote,if (same) before.baseline else emptyMap(),choices)
                    }
                }
                if (persist(before.copy(book = merged, config = config, baseline = merged.tokens(),synced = System.currentTimeMillis(), dirty = false)
                        .logged(operation,true,"已合并 · ${merged.people.values.count { it.active }} 位联系人 · ${merged.timeline().size} 条记录"),operation)) {
                    feedback.send("同步完成，已保存配置")
                }
            } catch (e: ReviewRequired) {
                pendingConfig = config
                pendingDecisions = choices
                review = e.conflicts
            } catch (e: SyncError) {
                persist(before.logged(operation,false,e.message ?: "同步失败"))
                feedback.send(e.message ?: "同步失败")
            } catch (_: Exception) {
                persist(before.logged(operation,false,"连接失败，请检查网络、地址和证书"))
                feedback.send("连接失败，请检查网络、地址和证书")
            } finally { syncing = false }
        }
    }

    fun backup(uri: android.net.Uri, password: String, exporting: Boolean) {
        if (writing || syncing) return
        val before = data ?: return
        writing = true
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    require(uri.scheme == "content")
                    if (exporting) {
                        checkBackupSize(CloudFile.size(before.book))
                        requireNotNull(resolver.openOutputStream(uri,"wt")).use {
                            PortableBackup.writePrepared(it,before.book,password,media)
                        }
                        null
                    } else {
                        val incoming = requireNotNull(resolver.openInputStream(uri)).use {
                            PortableBackup.read(it,password,media)
                        }
                        before.book.merge(incoming).checkData()
                    }
                }
                if (result == null) {
                    persist(before.logged("手动备份",true,"已导出加密备份"))
                    feedback.send("加密备份已导出")
                }
                else if (persist(before.copy(book = result,dirty = true).logged("合并备份",true,"已合并本机资料"),"合并备份")) feedback.send("备份已合并，请核对资料后同步")
            } catch (_: BackupTooLarge) {
                persist(before.logged("手动备份",false,BACKUP_TOO_LARGE))
                feedback.send(BACKUP_TOO_LARGE)
            } catch (_: Exception) {
                persist(before.logged(if (exporting) "手动备份" else "合并备份",false,"文件操作失败"))
                feedback.send(if (exporting) "备份失败，请检查文件位置和大小" else "合并失败，请检查备份口令和文件，未修改本机资料")
            } finally { writing = false }
        }
    }
}
