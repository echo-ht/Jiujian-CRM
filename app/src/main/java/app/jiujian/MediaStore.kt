package app.jiujian

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable

const val FILE_LIMIT = 8 * 1024 * 1024
const val BOOK_LIMIT = 16 * 1024 * 1024
internal const val BACKUP_LIMIT = 32 * 1024 * 1024
internal const val BACKUP_TOO_LARGE = "备份主文件超过 32 MiB，请先精简资料。附件单独计算。"
internal class BackupTooLarge : IOException(BACKUP_TOO_LARGE)

internal fun checkBackupSize(size: Long) {
    if (size > BACKUP_LIMIT) throw BackupTooLarge()
}

const val FILE_COUNT = 9

// The AES key and original filename live exclusively in the encrypted book.
// Each immutable object is named by the digest of its ciphertext.
@Serializable
data class MediaRef(val id: String, val key: String, val name: String, val size: Int, val photo: Boolean) {
    val wireSize get() = size + 28
    val objectName get() = "jj-media-$id.enc"
    fun check() {
        require(id.matches(Regex("[a-f0-9]{64}")) && size in 1..FILE_LIMIT)
        require(key.length == 44 && Base64.getDecoder().decode(key).size == 32)
        require(name.length in 1..160 && name.none { it == '/' || it == '\\' || it.isISOControl() })
    }
    fun decode(bytes: ByteArray): ByteArray {
        check()
        require(bytes.size == wireSize && bytes.sha() == id)
        return open(SecretKeySpec(Base64.getDecoder().decode(key),"AES"),bytes)
    }
}

fun Book.media(): List<MediaRef> =
    (people.values.mapNotNull { it.avatar } + events.values.flatMap { it.files }).distinctBy { it.id }.sortedBy { it.id }

class MediaStore(private val dir: File) {
    private fun file(ref: MediaRef): File {
        ref.check()
        return File(dir,ref.objectName)
    }

    fun add(input: ByteArray, label: String, photo: Boolean): MediaRef {
        require(input.size in 1..FILE_LIMIT)
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val cipher = seal(SecretKeySpec(key, "AES"),input)
        val name = label.filterNot { it == '/' || it == '\\' || it.isISOControl() }.trim().take(160).ifBlank { "附件" }
        val ref = MediaRef(cipher.sha(),Base64.getEncoder().encodeToString(key),name,input.size,photo)
        write(ref,cipher)
        return ref
    }

    private fun write(ref: MediaRef, bytes: ByteArray) {
        val path = file(ref)
        dir.mkdirs()
        val tmp = File.createTempFile("jj-", ".partial",dir)
        try {
            tmp.outputStream().use { it.write(bytes); it.fd.sync() }
            Files.move(tmp.toPath(),path.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    fun install(ref: MediaRef, bytes: ByteArray) {
        ref.decode(bytes)
        write(ref,bytes)
    }

    fun ciphertext(ref: MediaRef): ByteArray {
        val path = file(ref)
        require(path.length() == ref.wireSize.toLong())
        return path.readBytes().also { require(it.sha() == ref.id) }
    }

    fun read(ref: MediaRef) = ref.decode(ciphertext(ref))
    fun exists(ref: MediaRef) = runCatching { ciphertext(ref) }.isSuccess

    data class Usage(val bytes: Long, val unused: Long, val count: Int)
    fun usage(book: Book, retained: List<MediaRef> = emptyList()): Usage {
        val active = (book.media() + retained).mapTo(mutableSetOf()) { it.objectName }
        val files = dir.listFiles().orEmpty().filter { it.name.startsWith("jj-") && it.name.endsWith(".enc") }
        return Usage(files.sumOf { it.length() },files.filter { it.name !in active }.sumOf { it.length() },files.size)
    }

    // Run only at startup or while the storage screen holds the write lock, without open drafts.
    fun clean(book: Book, retained: List<MediaRef> = emptyList()) {
        val active = (book.media() + retained).mapTo(mutableSetOf()) { it.objectName }
        dir.listFiles()?.filter { it.name !in active && it.name.startsWith("jj-") && it.name.endsWith(".enc") }?.forEach { it.delete() }
    }
}

fun InputStream.limited(max: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val n = read(chunk)
        if (n == -1) break
        require(out.size() + n <= max)
        out.write(chunk,0,n)
    }
    return out.toByteArray()
}

object PortableBackup {
    private val header = "JJPACK01".toByteArray()

    fun write(out: OutputStream, book: Book, pass: String, store: MediaStore) {
        checkBackupSize(CloudFile.size(book))
        writePrepared(out,book,pass,store)
    }

    internal fun writePrepared(out: OutputStream, book: Book, pass: String, store: MediaStore) {
        val encoded = CloudFile.encrypt(book,pass)
        checkBackupSize(encoded.size.toLong())
        val stream = DataOutputStream(out)
        stream.write(header)
        stream.writeInt(encoded.size)
        stream.write(encoded)
        for (ref in book.media()) stream.write(store.ciphertext(ref))
        stream.flush()
    }

    fun read(input: InputStream, pass: String, store: MediaStore): Book =
        unpack(input,pass,store::install)

    // Exercise exactly the restore decoder without installing any objects.
    fun verify(input: InputStream, pass: String): Book =
        unpack(input,pass) { ref,bytes -> ref.decode(bytes) }

    private fun unpack(input: InputStream, pass: String, accept: (MediaRef,ByteArray) -> Unit): Book {
        val stream = DataInputStream(BufferedInputStream(input))
        stream.mark(header.size)
        val prefix = ByteArray(header.size).also { stream.readFully(it) }
        if (!prefix.contentEquals(header)) {
            stream.reset()
            return CloudFile.decrypt(stream.limited(BOOK_LIMIT), pass).also {
                require(it.media().isEmpty()) { "需要包含附件的完整备份" }
            }
        }
        val len = stream.readInt()
        require(len in 52..BACKUP_LIMIT)
        val book = CloudFile.decrypt(ByteArray(len).also { stream.readFully(it) },pass)
        for (ref in book.media()) {
            if (Thread.interrupted()) throw InterruptedException()
            accept(ref,ByteArray(ref.wireSize).also { stream.readFully(it) })
        }
        require(stream.read() == -1)
        return book
    }
}
