package app.jiujian

import java.time.LocalDate
import kotlinx.serialization.Serializable

@Serializable
data class RecordTemplate(val id: String = uid(),val title: String = "",val category: Category = Category.TALK,
                          val kind: String = category.choices.first(),val body: String = "") {
    fun render(person: Person,date: LocalDate): String =
        body.replace("{日期}",date.toString()).replace("{姓名}",person.name)

    fun valid() = title.isNotBlank() && title.length <= 40 && body.isNotBlank() &&
        body.length <= 8000 && kind in category.choices
}

val presets = listOf(
    RecordTemplate("dinner","朋友聚餐",Category.TALK,"聚餐","和{姓名}聚餐\n近况与趣事：\n口味和忌口：\n下次约定："),
    RecordTemplate("visit","上门拜访",Category.TALK,"见面","{日期} 拜访{姓名}\n最近在忙：\n需要帮忙的事：\n下次联系："),
    RecordTemplate("business","商务会面",Category.TALK,"见面","与{姓名}的会面\n需求：\n达成共识：\n待确认：\n下一步与时间："),
    RecordTemplate("call","电话回访",Category.TALK,"通话","沟通重点：\n对方反馈：\n后续安排："),
    RecordTemplate("moment","人生节点",Category.LIFE,"里程碑","{日期} · {姓名}\n发生了什么：\n想记住的细节："),
    RecordTemplate("gift","节日送礼",Category.GIFT,"送出","节日：\n礼物：\n对方反应："),
    RecordTemplate("promise","跟进承诺",Category.TASK,"我答应的","答应{姓名}：\n完成标准："),
    RecordTemplate("idea","聊天灵感",Category.NOTE,"下次聊","想和{姓名}聊：\n话题来源：")
)

fun appendText(original: String,addition: String) = listOf(original,addition).filter { it.isNotBlank() }.joinToString("\n")
