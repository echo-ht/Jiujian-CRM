package app.jiujian

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import java.time.LocalDate
import kotlin.math.abs

internal data class ContactPlan(val profile: Profile,val interval: Int,val samples: Int) {
    val due = requireNotNull(profile.latest).day + interval
}

internal data class WeekSummary(
    val monday: Long, val daily: List<Int>, val reached: Int, val previous: Int,
    val due: Int, val tasks: Int, val occasions: Int, val plans: List<ContactPlan>
)

internal fun weekly(book: Book, profiles: List<Profile>, timeline: List<Encounter>, today: LocalDate): WeekSummary {
    val now = today.toEpochDay()
    val start = now - today.dayOfWeek.value + 1
    val daily = MutableList(7) { 0 }
    val reached = mutableSetOf<String>()
    val previous = mutableSetOf<String>()
    val days = mutableMapOf<String,MutableList<Long>>()
    var tasks = 0
    // The visible timeline is newest first. Repeated messages on one date count as one sample.
    for (event in timeline) {
        if (event.pending && event.day <= now + 6 && (event.snooze ?: now) <= now + 6) tasks++
        if (event.category != Category.TALK || event.day > now) continue
        if (event.day >= start) daily[(event.day-start).toInt()]++
        for (id in event.participants) {
            if (event.day >= start) reached.add(id)
            else if (event.day >= start-7) previous.add(id)
            val recent = days.getOrPut(id) { mutableListOf() }
            if (recent.size < 6 && recent.lastOrNull() != event.day) recent.add(event.day)
        }
    }
    val plans = profiles.mapNotNull { profile ->
        if (profile.due != null || profile.person.interval != 0 || profile.latest == null || profile.latest.day > now) return@mapNotNull null
        val recent = days[profile.person.id] ?: return@mapNotNull null
        if (recent.size < 3) return@mapNotNull null
        val gaps = recent.zipWithNext { newer,older -> newer-older }.sorted()
        val median = (gaps[(gaps.size-1)/2] + gaps[gaps.size/2])/2.0
        val interval = listOf(7,14,30,60,90,180,365).minBy { abs(it - median) }
        ContactPlan(profile,interval,recent.size)
    }.sortedBy { it.due }
    val dates = book.anniversaries(today,today.plusDays(6)).size +
        profiles.count { it.person.nextBirthday(today)?.toEpochDay() in now..now+6 }
    return WeekSummary(start,daily,reached.size,previous.size,profiles.count { (it.due ?: Long.MAX_VALUE) <= now+6 },tasks,dates,plans)
}

@Composable
internal fun WeeklyScreen(model: Journal,book: Book,profiles: List<Profile>,timeline: List<Encounter>,today: LocalDate,
                          back: () -> Unit,show: (Person) -> Unit) {
    val report = remember(book,today) { weekly(book,profiles,timeline,today) }
    val monday = LocalDate.ofEpochDay(report.monday)
    val sunday = monday.plusDays(6)
    var chosen by remember(report) { mutableStateOf<ContactPlan?>(null) }
    Header("每周人脉简报",back)
    LazyColumn(contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(White,CardShape).padding(18.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${monday.monthValue} 月 ${monday.dayOfMonth} 日 — ${sunday.monthValue} 月 ${sunday.dayOfMonth} 日",color = Muted)
                Text("联系 ${report.reached} 人  ·  互动 ${report.daily.sum()} 次",fontWeight = Bold,fontSize = 23.sp)
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.Bottom) {
                    val max = report.daily.max().coerceAtLeast(1)
                    report.daily.forEachIndexed { i,count ->
                        val current = i+1 == today.dayOfWeek.value
                        Column(Modifier.weight(1f),horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(if (count == 0) "" else count.toString(),fontSize = 12.sp,color = Pine)
                            Box(Modifier.width(20.dp).height((4+58f*count/max).dp)
                                .background(if (current || count > 0) Pine else Mint,RoundedCornerShape(7.dp)))
                            Text("一二三四五六日"[i].toString(),color = if (current) Pine else Muted,fontWeight = if (current) Bold else null)
                        }
                    }
                }
                Text("上周共联系 ${report.previous} 人。多人互动按一次计算，人数按联系人去重。",color = Muted,fontSize = 13.sp)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().background(Mint,CardShape).padding(16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("从今天起七天内，含逾期",fontWeight = Bold,color = Pine)
                Text("联系 ${report.due} 人  ·  待办 ${report.tasks} 项  ·  纪念日及生日 ${report.occasions} 个",fontSize = 14.sp)
            }
        }
        item {
            Section("建议联系周期")
            Text("按最近 3–6 个互动日的间隔中位数推荐，跳过已有计划的人。",color = Muted,fontSize = 14.sp)
        }
        if (report.plans.isEmpty()) item { Text("暂无新建议。记录更多互动后再来看看。",color = Muted) }
        items(report.plans,key = { it.profile.person.id }) { plan ->
            val person = plan.profile.person
            Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp)) {
                Row(Modifier.fillMaxWidth().clickable { show(person) },verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Avatar(person)
                    Column(Modifier.weight(1f)) {
                        Text(person.name,fontWeight = Bold)
                        Text("最近 ${plan.samples} 个互动日",color = Muted,fontSize = 13.sp)
                    }
                    Badge("每 ${plan.interval} 天")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("下次联系  ${dateLabel(plan.due,today)}",Modifier.weight(1f),fontSize = 14.sp)
                    TextButton({ chosen = plan },enabled = !model.syncing && !model.writing) { Text("采用计划") }
                }
            }
        }
    }
    chosen?.let { plan ->
        val p = plan.profile.person
        val next = if (plan.due < today.toEpochDay()) "已经到期，将在今日显示" else "下次联系日期为 ${dateLabel(plan.due,today)}"
        Confirm("为${p.name}设置周期？","按上次互动起每 ${plan.interval} 天提醒。$next。",{ chosen = null }) {
            model.edit({ it.save(p.copy(interval = plan.interval)) },back)
        }
    }
}

@Composable
internal fun Guide(today: LocalDate,back: () -> Unit,add: () -> Unit) {
    val day = today.toEpochDay()
    val friend = remember(day) { Person(name = "林溪",tags = listOf("大学同学"),city = "上海",interval = 14,created = day-50) }
    var done by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val book = remember(friend,done) {
        val example = Book(people = mapOf(friend.id to friend))
            .record(Encounter(personId = friend.id,day = day-14,kind = "见面",note = "一起看了摄影展，约好下次去湖边拍照。"))
        if (done) example.record(Encounter(personId = friend.id,day = day,kind = "消息",note = "约好周末去拍日落。")) else example
    }
    val profile = book.profiles().single()
    Header("体验久见",back)
    Form {
        Text("示例资料只在这里展示，退出后清空。",color = Pine)
        Section("1  记住一个人")
        Row(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(friend)
            Column(Modifier.weight(1f)) { Text(friend.name,fontWeight = Bold); Text("大学同学 · 上海",color = Muted) }
            Badge("每 14 天")
        }
        Section("2  记下最近的互动")
        book.timeline().forEach { e ->
            Column(Modifier.fillMaxWidth().background(White,CardShape).padding(16.dp)) {
                Text("${dateLabel(e.day,today)} · ${e.kind}",color = Pine,fontWeight = Bold)
                Text(e.note)
            }
        }
        Section("3  到期时再联系")
        Text("下次联系  ·  ${dateLabel(requireNotNull(profile.due),today)}",fontWeight = Bold,color = Pine)
        if (!done) Primary("试记一次消息") { done = true }
        else Text("记录互动后，下次联系会顺延 14 天。",color = Muted)
        OutlinedButton(add,Modifier.fillMaxWidth()) { Text("添加我的联系人") }
    }
}
