package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

internal const val MEMORY_FILE = "jiujian-strategy-v1.enc"
private val memoryHeader = "JJSTRAT1".toByteArray()

// Keep only hashes on the device so deleting a goal also discards its old text.
@Serializable
data class MemoryBase(val location: String,val tokens: Map<String,String>,val synced: Long)

internal fun Cloud.memoryLocation() = "$s3\n$user\n${target()}".toByteArray().sha()
private fun StrategyGoal.token() = codec.encodeToString(this).toByteArray().sha()

@Serializable
data class ContactStop(val person: String,val token: String)

@Serializable
internal data class SharedMemory(
    val version: Int,
    val goals: Map<String,StrategyGoal>,
    val removed: Set<String>,
    val stops: Set<ContactStop>,
    val resumed: Set<String>
) {
    fun check(): SharedMemory {
        require(version == 1 && goals.keys.none { it in removed })
        require(stops.all { it.token !in resumed && it.person.isNotBlank() && it.token.isNotBlank() })
        val tasks = mutableSetOf<String>()
        for ((id,g) in goals) {
            require(id.isNotBlank() && g.id == id && g.revision > 0 && g.limits.isEmpty())
            require(g.title.isNotBlank() && g.success.isNotBlank() && g.routeStart in g.start..g.finish)
            require(g.steps.size == 4 && g.stage in g.steps.indices && g.steps.all { it.action.isNotBlank() && it.test.isNotBlank() })
            require(g.contact.isEmpty() || g.contact !in g.refused)
            require(g.task.isEmpty() || (g.contact.isNotEmpty() && tasks.add(g.task)))
            require(g.channels.distinctBy { it.url }.size == g.channels.size)
            for (c in g.channels) {
                require(c.valid())
                LocalDate.ofEpochDay(c.found)
                c.verified?.let { LocalDate.ofEpochDay(it) }
            }
            for (day in listOf(g.start,g.finish,g.due) + g.history.map { it.day }) LocalDate.ofEpochDay(day)
        }
        return this
    }

    fun encrypt(password: String) =
        CloudFile.encryptBytes(codec.encodeToString(check()).toByteArray(),password,memoryHeader)
}

internal fun readMemory(bytes: ByteArray,password: String) = codec.decodeFromString<SharedMemory>(
    CloudFile.decryptBytes(bytes,password,memoryHeader).decodeToString()).check()

internal fun StrategyDesk.shared() = SharedMemory(1,goals.associate { it.id to it.copy(limits = "") },removed,activeStops(),resumed)

internal enum class MemoryChange(val label: String) {
    SAME("一致"), UP("上传本机"), DOWN("采用云端"), REMOVE("两端删除"), CONFLICT("两端均有修改")
}

internal data class MemoryRow(val id: String,val local: StrategyGoal?,val cloud: StrategyGoal?,val change: MemoryChange)

internal class MemoryPreview(val source: DeviceData,val remote: SharedMemory?,val tag: String?,base: MemoryBase?) {
    private val local = source.strategy.shared()
    private val removed = local.removed + remote?.removed.orEmpty()
    // Only undo stops that were actually reviewed. A concurrent new stop still wins.
    private val resumed = local.resumed + remote?.resumed.orEmpty()
    private val stops = (local.stops + remote?.stops.orEmpty()).filterTo(mutableSetOf()) { it.token !in resumed }
    val stopped = stops.mapTo(mutableSetOf()) { it.person }
    val rows = (local.goals.keys + remote?.goals.orEmpty().keys).map { id ->
        val here = local.goals[id]
        val there = remote?.goals?.get(id)
        val token = base?.tokens?.get(id)
        val change = when {
            id in removed -> MemoryChange.REMOVE
            here == there -> MemoryChange.SAME
            there == null -> MemoryChange.UP
            here == null -> MemoryChange.DOWN
            token == here.token() -> MemoryChange.DOWN
            token == there.token() -> MemoryChange.UP
            else -> MemoryChange.CONFLICT
        }
        MemoryRow(id,here,there,change)
    }

    // A one-sided edit is automatic. Explicit choices apply to this exact preview only.
    fun resolve(choices: Map<String,Boolean>): DeviceData {
        val privateTerms = source.strategy.goals.associate { it.id to it.limits }
        val goals = rows.mapNotNull { row ->
            val goal = when (row.change) {
                MemoryChange.REMOVE -> return@mapNotNull null
                MemoryChange.SAME,MemoryChange.UP -> row.local
                MemoryChange.DOWN -> row.cloud
                MemoryChange.CONFLICT -> if (choices.getValue(row.id)) row.local else row.cloud
            }!!
            val refused = row.local?.refused.orEmpty() + row.cloud?.refused.orEmpty()
            if (goal.contact.isNotEmpty() && goal.contact in refused)
                throw SyncError("所选目标仍关联已拒绝的人，请改选另一版或先调整路径")
            goal.copy(limits = privateTerms[row.id].orEmpty(),refused = refused)
        }
        val tasks = goals.map { it.task }.filter { it.isNotBlank() }
        if (tasks.distinct().size != tasks.size) throw SyncError("多个目标关联同一待办，请在其中一端解除重复关联后重试")
        val desk = source.strategy.copy(goals = goals,removed = removed,stopped = stopped,stops = stops,resumed = resumed,
            wisdom = source.strategy.wisdom.retained(goals))
        val tokens = desk.shared().check().goals.mapValues { it.value.token() }
        return source.copy(strategy = desk,memoryBase = MemoryBase(source.config.memoryLocation(),tokens,System.currentTimeMillis()))
    }
}
