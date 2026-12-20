package app.jiujian

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable

@Serializable
data class BackupPlan(val tree: String,val password: String,val last: Long = 0,val pending: Boolean = true) {
    fun due(today: LocalDate, zone: ZoneId = ZoneId.systemDefault()) =
        pending && (last == 0L || Instant.ofEpochMilli(last).atZone(zone).toLocalDate() != today)
}

@Serializable
data class Operation(val action: String, val ok: Boolean, val detail: String, val time: Long = System.currentTimeMillis())

fun DeviceData.logged(action: String,ok: Boolean,detail: String) =
    copy(logs = listOf(Operation(action,ok,detail)) + logs.take(29))

fun stamp(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

internal const val TREE_ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

fun exportAutomatic(resolver: ContentResolver,plan: BackupPlan,book: Book,media: MediaStore) {
    val root = Uri.parse(plan.tree)
    require(root.scheme == "content" && DocumentsContract.isTreeUri(root))
    val folder = DocumentsContract.buildDocumentUriUsingTree(root,DocumentsContract.getTreeDocumentId(root))
    val name = "久见-${LocalDate.now()}-${uid().take(8)}.enc"
    checkBackupSize(CloudFile.size(book))
    // Only create a fresh document. Never overwrite or delete an existing backup.
    val document = requireNotNull(DocumentsContract.createDocument(resolver,folder,"application/octet-stream",name))
    requireNotNull(resolver.openOutputStream(document,"w")).use {
        PortableBackup.writePrepared(it,book,plan.password,media)
    }
}
