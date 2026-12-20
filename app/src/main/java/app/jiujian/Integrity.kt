package app.jiujian

import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId

internal fun compareCopies(local: Book,remote: Book,baseline: Map<String,String>): String {
    val a = local.tokens()
    val b = remote.tokens()
    var left = 0
    var right = 0
    var both = 0
    for (id in a.keys + b.keys) {
        if (a[id] == b[id]) continue
        when {
            id !in b || baseline[id] == b[id] -> left++
            id !in a || baseline[id] == a[id] -> right++
            else -> both++
        }
    }
    return "本机独有或单方改动 $left 项，云端 $right 项，双方版本不同 $both 项。\n按联系人、足迹和关系的修订统计，含删除标记。实际冲突以同步时为准。"
}

internal fun mediaResult(count: Int,failures: List<String>) =
    if (failures.isEmpty()) "已校验 $count 个附件，未发现缺失或损坏。"
    else "$count 个附件中有 ${failures.size} 个缺失或无法校验。请核对完整备份。\n" +
        failures.take(5).joinToString("、") { it.take(60) } + if (failures.size > 5) " 等" else ""

internal fun checkLocal(data: DeviceData,store: MediaStore): String {
    var current = data.book.checkData()
    for (frame in data.versions) {
        if (Thread.interrupted()) throw InterruptedException()
        current = frame.rewind(current).checkData()
    }
    val refs = (data.book.media() + data.retained()).distinct()
    val failures = mutableListOf<String>()
    for (ref in refs) {
        if (Thread.interrupted()) throw InterruptedException()
        try { store.read(ref) } catch (_: Exception) { failures.add(ref.name) }
    }
    return "本机资料和 ${data.versions.size} 个恢复点结构正常。\n" + mediaResult(refs.size,failures)
}

internal fun DeviceData.backupStatus(today: LocalDate,zone: ZoneId = ZoneId.systemDefault()): String {
    val last = maxOf(automatic?.last ?: 0L,logs.filter { it.ok && it.action in setOf("自动备份","手动备份") }
        .maxOfOrNull { it.time } ?: 0L)
    if (last == 0L) return "暂无近期备份成功记录。建议导出完整备份并验证。"
    val day = Instant.ofEpochMilli(last).atZone(zone).toLocalDate()
    val gap = today.toEpochDay() - day.toEpochDay()
    return when {
        gap < 0 -> "请核对系统时间和备份日期。"
        gap >= 30 -> "距上次成功备份已 $gap 天，建议再备份一次。"
        else -> "最近一次备份成功  $day"
    }
}
