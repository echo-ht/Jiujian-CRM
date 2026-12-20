package app.jiujian

import kotlinx.serialization.encodeToString

enum class ContactFormat(val suffix: String, val mime: String) {
    CSV("csv","text/csv"), JSON("json","application/json"), VCARD("vcf","text/vcard")
}

private fun quote(value: String): String {
    // Quoting alone does not stop spreadsheet formulas.
    val prefix = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@', '\'')) "'" else ""
    return "\"" + prefix + value.replace("\"", "\"\"") + "\""
}

private fun csvRows(raw: String): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    val cell = StringBuilder()
    var row = mutableListOf<String>()
    var quoted = false
    var closed = false
    var i = 0
    fun flush() {
        require(row.size < 128)
        row.add(cell.toString())
        cell.clear()
        closed = false
    }
    while (i < raw.length) {
        val c = raw[i++]
        require(!closed || c == ',' || c == '\n' || c == ' ' || c == '\t')
        when (c) {
            '"' -> when {
                quoted && raw.getOrNull(i) == '"' -> { cell.append('"'); i++ }
                quoted -> { quoted = false; closed = true }
                else -> { require(cell.isBlank()); cell.clear(); quoted = true }
            }
            ',' -> if (quoted) cell.append(c) else flush()
            '\n' -> if (quoted) cell.append(c) else {
                flush()
                if (row.any { it.isNotBlank() }) rows.add(row)
                row = mutableListOf()
                require(rows.size <= 5001)
            }
            else -> if (!closed) cell.append(c)
        }
    }
    require(!quoted)
    return rows
}

private fun parseCsv(text: String): List<Person> {
    val rows = csvRows(text.trimEnd('\n') + "\n")
    val headers = rows.first().map { it.trim().lowercase() }
    require(headers.count { it in listOf("姓名","name","full name") } == 1)
    val own = headers.lastOrNull() == "久见格式"
    return rows.drop(1).map { row ->
        require(row.size <= headers.size || row.drop(headers.size).all { it.isBlank() })
        fun read(vararg names: String): String {
            val s = row.getOrNull(headers.indexOfFirst { it in names }).orEmpty().trim()
            return if (own) s.removePrefix("'") else s
        }
        Person(name = read("姓名","name","full name"), phone = read("电话","手机","手机号","phone","mobile"),
            wechat = read("微信","微信号","wechat"), extra = qqFields(read("qq","qq号","qq号码","qq账号","qq 号")),
            company = read("公司","company"), city = read("城市","city"),
            notes = read("备注","notes"), tags = read("标签","tags").split(',', '，','|').map { it.trim() }.filter { it.isNotBlank() })
    }
}

private fun escape(s: String) = s.replace("\\","\\\\").replace("\r","").replace("\n","\\n")
    .replace(";", "\\;").replace(",", "\\,")

private fun unescape(s: String) = Regex("""\\(.)""").replace(s) {
    if (it.groupValues[1].equals("n",true)) "\n" else it.groupValues[1]
}

private fun parseCards(text: String): List<Person> {
    val cards = mutableListOf<Person>()
    var fields: MutableMap<String,String>? = null
    for (line in text.replace(Regex("\n[ \\t]"),"").lineSequence()) {
        val header = line.substringBefore(':').uppercase()
        val value = line.substringAfter(':',"")
        when (header.substringBefore(';').substringAfterLast('.')) {
            "BEGIN" -> if (value.equals("VCARD",true)) { require(fields == null); fields = mutableMapOf() }
            "END" -> if (value.equals("VCARD",true)) {
                val f = requireNotNull(fields)
                cards += Person(name = f["FN"] ?: f["N"].orEmpty().split(';').filter { it.isNotBlank() }.joinToString(" "),
                    phone = f["TEL"].orEmpty().removePrefix("tel:"), company = f["ORG"].orEmpty(),
                    notes = f["NOTE"].orEmpty(), wechat = f["X-WECHAT"].orEmpty(), city = f["X-CITY"].orEmpty(),
                    extra = qqFields(f["X-QQ"].orEmpty()))
                fields = null
                require(cards.size <= 5000)
            }
            "FN","N","TEL","ORG","NOTE","X-WECHAT","X-QQ","X-CITY" -> {
                require("QUOTED-PRINTABLE" !in header)
                fields?.putIfAbsent(header.substringBefore(';').substringAfterLast('.'),unescape(value))
            }
        }
    }
    require(fields == null)
    return cards
}

fun readContacts(raw: String): List<Person> {
    val text = raw.removePrefix("\uFEFF").replace("\r\n","\n").replace('\r','\n').trim()
    val rows = when {
        text.startsWith('[') -> codec.decodeFromString<List<Person>>(text)
        text.startsWith("BEGIN:VCARD",true) -> parseCards(text)
        else -> parseCsv(text)
    }
    require(rows.size in 1..5000)
    return rows.map { p ->
        require(p.name.isNotBlank() && p.active && p.avatar == null && p.mergedInto == null && validBirthday(p.birthday,p.lunar))
        p.copy(name = p.name.trim(), id = uid(), revision = uid(), changed = 0)
    }.also { normalized ->
        // Validate nested JSON fields before preview, not halfway through import.
        Book(people = normalized.associateBy { it.id }).checkData()
    }
}

fun writeContacts(rows: List<Person>, format: ContactFormat): String {
    require(rows.isNotEmpty() && rows.all { it.active } && rows.size <= 5000)
    return when (format) {
        ContactFormat.CSV -> "\uFEFF姓名,电话,微信,QQ,公司,城市,标签,备注,久见格式\r\n" + rows.joinToString("\r\n") {
            listOf(it.name,it.phone,it.accountText(Messenger.WECHAT),it.accountText(Messenger.QQ),it.company,it.city,it.tags.joinToString("|"),it.notes,"1").joinToString(",",transform = ::quote)
        }
        ContactFormat.JSON -> codec.encodeToString(rows.map { it.copy(avatar = null) })
        ContactFormat.VCARD -> rows.joinToString("") { p ->
            val values = mapOf("FN" to p.name,"N" to p.name,"TEL" to p.phone,"ORG" to p.company,
                "NOTE" to p.notes,"X-WECHAT" to p.accountText(Messenger.WECHAT),"X-QQ" to p.accountText(Messenger.QQ),"X-CITY" to p.city)
            "BEGIN:VCARD\r\nVERSION:3.0\r\n" + values.filterValues { it.isNotBlank() }.map { (k,v) ->
                "$k:${escape(v)}" + (if (k == "N") ";;;;" else "") + "\r\n"
            }.joinToString("") + "END:VCARD\r\n"
        }
    }
}
