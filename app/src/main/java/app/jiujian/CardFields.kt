package app.jiujian

data class CardFields(val name: String,val company: String,val phone: String,val wechat: String,val email: String,val qq: String = "")

private val cardPhone = Regex("""(?<![\dA-Za-z])(?:\+?86[ -]?)?(?:1[3-9]\d[ -]?\d{4}[ -]?\d{4}|0\d{2,3}[ -]?\d{7,8})(?!\d)""")
private val cardMail = Regex("""[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}""",RegexOption.IGNORE_CASE)
private val organization = Regex("""公司|集团|工作室|事务所|学院|大学|研究院|医院|\b(?:Ltd|Inc|LLC|Corp)\b""",RegexOption.IGNORE_CASE)
private val cardRole = Regex("""经理|总监|主管|工程师|顾问|设计师|负责人|创始人|董事长|销售|主任|地址|手机|电话|中国|微信|邮箱|网址|传真|[省市区路街]$""")

fun readCard(text: String): CardFields {
    val clean = text.replace('：',':').map {
        if (it in '０'..'９') '0' + (it - '０') else it
    }.joinToString("")
    val lines = clean.lines().map(String::trim).filter { it.isNotEmpty() }
    fun labeled(label: String): String {
        val re = Regex("^(?:$label) *:? *(.+)$",RegexOption.IGNORE_CASE)
        return lines.firstNotNullOfOrNull { re.matchEntire(it)?.groupValues?.get(1)?.trim() }.orEmpty()
    }
    val company = labeled("公司名称|单位|Company|公司(?= *:)").ifEmpty { lines.firstOrNull { organization.containsMatchIn(it) }.orEmpty() }
    val name = labeled("姓名|Name|联系人").ifBlank {
        lines.asSequence().filter { it != company && !organization.containsMatchIn(it) && !cardRole.containsMatchIn(it) }
            .map { it.substringBefore(' ').takeIf { part -> part.length > 1 && part.all { ch -> ch in '一'..'龥' } }
                ?: it.replace(" ","") }.firstOrNull { it.matches(Regex("[一-龥]{2,4}")) }.orEmpty()
    }
    val accountLine = Regex("""^(?:微信号?|WeChat|WX|QQ(?:号码?|账号)?)\s*:?""", RegexOption.IGNORE_CASE)
    val phone = lines.filterNot { accountLine.containsMatchIn(it) }.firstNotNullOfOrNull { cardPhone.find(it) }?.value.orEmpty().replace(" ","").replace("-","")
    val wx = labeled("微信号|微信|WeChat|WX").substringBefore(' ')
        .takeIf { it.matches(Regex("[A-Za-z0-9_-]{4,32}")) }.orEmpty()
    val qq = labeled("QQ号码|QQ号|QQ账号|QQ").substringBefore(' ')
        .takeIf { Messenger.QQ.accountPattern.matches(it) }.orEmpty()
    return CardFields(name,company,phone,wx,cardMail.find(clean)?.value.orEmpty(),qq)
}
