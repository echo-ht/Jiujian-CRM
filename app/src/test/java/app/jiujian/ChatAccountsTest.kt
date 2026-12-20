package app.jiujian

import org.junit.Assert.*
import org.junit.Test

class ChatAccountsTest {
    private val person = Person(name = "顾言",wechat = "demo_invalid_test_account",extra = mapOf(
        "qq 号" to "１２３４５６７８，23456789","QQ" to "12345678","微信群" to "顾家","QQ邮箱" to "chat@example.org"))

    @Test fun legacyAccountsStaySeparateAndSearchable() {
        assertEquals(listOf("demo_invalid_test_account","12345678","23456789"),person.accounts().map { it.id })
        assertTrue(person.find("QQ:123456 微信：demo_invalid"))
        assertTrue(person.find("12345678"))
        assertFalse(person.find("微信:123456"))
        assertTrue(personPhones(person).isEmpty())
        assertTrue(person.copy(wechat = "",extra = emptyMap()).accounts().isEmpty())
    }

    @Test fun neverGuessAnIdFromNotesOrSchemeParameters() {
        for (value in listOf("0","0123456","12 345","1234","1234567890123","12345&uin=23456",
            "mqq://im/chat?uin=12345","12345，朋友","123456@example.org")) {
            assertFalse(chatAccounts(Messenger.QQ,value).single().canRequestChat)
        }
        assertFalse(chatAccounts(Messenger.WECHAT,"name&username=other").single().canRequestChat)
        assertEquals(2,chatAccounts(Messenger.WECHAT,"alex_01、alex_02").size)
    }

    @Test fun allExportFormatsRetainTheAccountsAndOldFilesStillOpen() {
        for (format in ContactFormat.entries) {
            val parsed = readContacts(writeContacts(listOf(person),format)).single()
            assertEquals(person.accounts(),parsed.accounts())
        }
        assertEquals("123456",readContacts("姓名,QQ号\n顾言,123456").single().extra[QQ_FIELD])
        assertTrue(readContacts("姓名,微信,公司\n顾言,gu_yan,示例").single().extra.isEmpty())
    }

    @Test fun duplicateDetectionAndMergeRetainOtherAccount() {
        val other = Person(name = "小顾",extra = qqFields("23456789"))
        val book = Book().addAll(listOf(person,other))
        val match = book.duplicates().single()
        assertEquals("QQ",match.reason)
        assertEquals(1,Book().save(person).planImport(listOf(other)).conflicts.size)
        val merged = book.combine(book.people.getValue(person.id),book.people.getValue(other.id))
        val kept = merged.profiles().single().person
        assertEquals(person.accounts(),kept.accounts())
        assertTrue("23456789" in kept.notes)
    }

    @Test fun cardRecognizesLabeledQqAndDoesNotDialIt() {
        val fields = readCard("林溪\nQQ号码：１３８１２３４５６７８\n电话：010-12345678\n微信号：lin_xi")
        assertEquals("13812345678",fields.qq)
        assertEquals("01012345678",fields.phone)
        assertEquals("lin_xi",fields.wechat)
        assertEquals("",readCard("邮箱：123456@example.org").qq)
    }
}
