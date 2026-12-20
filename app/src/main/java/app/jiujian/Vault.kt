@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package app.jiujian

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.decodeFromStream

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val codec = Json { encodeDefaults = true }

internal fun seal(key: SecretKey, bytes: ByteArray): ByteArray {
    val aes = Cipher.getInstance("AES/GCM/NoPadding")
    aes.init(Cipher.ENCRYPT_MODE, key)
    check(aes.iv.size == 12)
    return aes.iv + aes.doFinal(bytes)
}

internal fun open(key: SecretKey, bytes: ByteArray): ByteArray {
    require(bytes.size >= 28)
    val aes = Cipher.getInstance("AES/GCM/NoPadding")
    aes.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
    return aes.doFinal(bytes, 12, bytes.size - 12)
}

object CloudFile {
    private val header = "JIUJIAN1".toByteArray()
    private fun key(pass: String, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(pass.toCharArray(), salt, 600000, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec)
        return SecretKeySpec(raw.encoded, "AES")
    }

    // Only the portable Book uses compact JSON. Time-dependent and random
    // defaults are always written, so a later import reproduces every token.
    private val portable = Json(codec) { encodeDefaults = false }
    private const val OVERHEAD = 8 + 16 + 12 + 16 // header, salt, IV, authentication tag

    fun size(book: Book): Long {
        val counter = object : OutputStream() {
            var bytes = OVERHEAD.toLong()
            override fun write(b: Int) { bytes++ }
            override fun write(b: ByteArray, off: Int, len: Int) { bytes += len }
        }
        portable.encodeToStream(book,counter)
        return counter.bytes
    }

    fun encrypt(book: Book, pass: String): ByteArray {
        val out = ByteArrayOutputStream()
        portable.encodeToStream(book,out)
        return encryptBytes(out.toByteArray(),pass,header)
    }

    internal fun encryptBytes(raw: ByteArray, pass: String, prefix: ByteArray): ByteArray {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return prefix + salt + seal(key(pass, salt), raw)
    }

    internal fun decryptBytes(bytes: ByteArray, pass: String, prefix: ByteArray): ByteArray {
        require(bytes.size >= 52 && bytes.copyOfRange(0, 8).contentEquals(prefix))
        return open(key(pass, bytes.copyOfRange(8, 24)), bytes.copyOfRange(24, bytes.size))
    }

    fun decrypt(bytes: ByteArray, pass: String) =
        codec.decodeFromStream<Book>(decryptBytes(bytes,pass,header).inputStream()).checkData()
}

@Serializable
data class DeviceData(val book: Book = Book(), val config: Cloud = Cloud(), val synced: Long = 0, val dirty: Boolean = false,
                      val groups: List<SmartGroup> = emptyList(),
                      val automatic: BackupPlan? = null, val logs: List<Operation> = emptyList(),
                      val templates: List<RecordTemplate> = emptyList(), val assistant: AssistantConfig = AssistantConfig(),
                      val baseline: Map<String,String> = emptyMap(),val versions: List<Revision> = emptyList(),
                      val updateToken: String = "",val strategy: StrategyDesk = StrategyDesk(),
                      val memoryBase: MemoryBase? = null)

// Decode the legacy field for compatibility, but never use or persist the old credential again.
internal fun decodeDeviceData(bytes: ByteArray): DeviceData {
    val data = codec.decodeFromStream<DeviceData>(bytes.inputStream())
    return data.copy(book = data.book.checkData(),updateToken = "").pruneFacts()
}

class Vault(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "private.bin"))
    private val key by lazy {
        val alias = "jiujian_device_v1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    fun read(): DeviceData = synchronized(Vault::class.java) { readLocked() }

    private fun readLocked(): DeviceData {
        val bytes = try { file.readFully() } catch (e: java.io.FileNotFoundException) {
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw e
            return DeviceData()
        }
        return decodeDeviceData(open(key, bytes))
    }

    fun write(data: DeviceData, checkCapacity: Boolean = false) = synchronized(Vault::class.java) {
        val raw = ByteArrayOutputStream().also { codec.encodeToStream(data,it) }
        // The entire vault includes history and settings, so it is only an
        // upper bound. Count the portable book separately near the limit.
        if (checkCapacity && raw.size() >= BACKUP_LIMIT - 52) checkBackupSize(CloudFile.size(data.book))
        val bytes = seal(key,raw.toByteArray())
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }
}
