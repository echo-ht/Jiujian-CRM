package app.jiujian

import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

class SyncError(message: String) : IOException(message)

@Serializable
data class Cloud(
    val s3: Boolean = false,
    val url: String = "",
    val bucket: String = "",
    val region: String = "us-east-1",
    val user: String = "",
    val secret: String = "",
    val password: String = "",
    val auto: Boolean = false
) {
    // Do not carry an existing account, key or encryption password to a
    // different origin while editing a saved connection.
    fun withEndpoint(value: String): Cloud {
        val old = url.trim().toHttpUrlOrNull()
        val next = value.trim().toHttpUrlOrNull()
        val sameOrigin = old != null && next != null && old.scheme == next.scheme &&
            old.host == next.host && old.port == next.port
        return if (value == url || sameOrigin || url.isBlank()) copy(url = value)
        else copy(url = value,user = "",secret = "",password = "",auto = false)
    }

    fun target(): HttpUrl {
        val base = url.trim().toHttpUrlOrNull()
        if (base == null || !base.isHttps || base.username != "" || base.password != "" ||
            base.query != null || base.fragment != null) throw SyncError("请填写不含账号、查询参数的 HTTPS 地址")
        if (user.isBlank() || secret.isBlank()) throw SyncError("请填写账号和访问密钥")
        if (password.length < 10 || password.isBlank()) throw SyncError("同步口令至少需要 10 个字符")
        if (password == secret) throw SyncError("请为加密设置独立的同步口令")
        if (s3 && (!bucket.matches(Regex("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]")) ||
                !region.matches(Regex("[a-z0-9-]+")) || base.encodedPath != "/"))
            throw SyncError("请检查桶名、区域和不带路径的 S3 端点")
        if (!s3 && ':' in user) throw SyncError("WebDAV 用户名不能含冒号")
        return base.newBuilder().apply { if (s3) addPathSegment(bucket) }
            .addPathSegment("jiujian-v1.enc").build()
    }
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(Locale.ROOT, it) }
internal fun ByteArray.sha() = MessageDigest.getInstance("SHA-256").digest(this).hex()
private fun ByteArray.sign(value: String) = Mac.getInstance("HmacSHA256").run {
    init(SecretKeySpec(this@sign, "HmacSHA256"))
    doFinal(value.toByteArray())
}

internal fun signS3(request: Request, payload: ByteArray, config: Cloud, now: Instant): Request {
    val time = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT)
        .withZone(ZoneOffset.UTC).format(now)
    val day = time.take(8)
    val scope = "$day/${config.region}/s3/aws4_request"
    val hash = payload.sha()
    val headers = sortedMapOf(
        "host" to request.url.toUri().rawAuthority,
        "x-amz-content-sha256" to hash,
        "x-amz-date" to time
    )
    for (name in listOf("if-match", "if-none-match")) request.header(name)?.let { headers[name] = it }
    val signed = headers.keys.joinToString(";")
    val canonical = listOf(request.method, request.url.encodedPath, "",
        headers.entries.joinToString("") { (k, v) -> "$k:$v\n" }, signed, hash).joinToString("\n")
    val toSign = "AWS4-HMAC-SHA256\n$time\n$scope\n${canonical.toByteArray().sha()}"
    val signature = "AWS4${config.secret}".toByteArray().sign(day).sign(config.region)
        .sign("s3").sign("aws4_request").sign(toSign).hex()
    return request.newBuilder().apply {
        headers.forEach { (k, v) -> header(k, v) }
        header("Authorization", "AWS4-HMAC-SHA256 Credential=${config.user}/$scope, SignedHeaders=$signed, Signature=$signature")
    }.build()
}

class SyncEngine(transport: OkHttpClient = OkHttpClient(), private val store: MediaStore? = null) {
    private val client = transport.newBuilder().followRedirects(false).followSslRedirects(false)
        .callTimeout(45, TimeUnit.SECONDS).build()
    private val limit = BOOK_LIMIT.toLong()

    private fun execute(config: Cloud, bytes: ByteArray? = null, tag: String? = null, ref: MediaRef? = null, memory: Boolean = false): Response {
        val target = config.target()
        val name = if (memory) MEMORY_FILE else ref?.objectName
        val url = if (name == null) target else target.newBuilder()
            .setPathSegment(target.pathSize - 1,name).build()
        val request = Request.Builder().url(url).apply {
            if (bytes != null) {
                put(bytes.toRequestBody())
                if (tag == null) header("If-None-Match", "*") else header("If-Match", tag)
            }
            if (!config.s3) header("Authorization", Credentials.basic(config.user, config.secret, Charsets.UTF_8))
        }.build()
        return client.newCall(if (config.s3) signS3(request, bytes ?: byteArrayOf(), config, Instant.now()) else request).execute()
    }

    private fun fail(code: Int): Nothing = throw SyncError(when (code) {
        401, 403 -> "访问被拒绝，请核对密钥、权限、区域和设备时间 ($code)"
        301, 302, 307, 308 -> "服务端要求跳转，请直接填写最终地址 ($code)"
        404, 409 -> "找不到目录或存储桶，请先创建 ($code)"
        else -> "同步失败，服务端返回 HTTP $code"
    })

    internal fun previewMemory(data: DeviceData): MemoryPreview {
        val config = data.config
        val base = data.memoryBase?.takeIf { it.location == config.memoryLocation() }
        repeat(2) { attempt ->
            execute(config,memory = true).use { res ->
                if (res.code == 404) {
                    if (base != null || attempt > 0) throw SyncError("云端记忆文件已移除，请核对位置或恢复原文件")
                    return MemoryPreview(data,null,null,null)
                }
                if (res.code != 200) fail(res.code)
                val tag = res.header("ETag")
                if (!config.s3 && attempt == 0 && tag?.startsWith("W/") == true) {
                    Thread.sleep(1200)
                    return@repeat
                }
                val remote = try {
                    readMemory(res.body!!.byteStream().limited(BOOK_LIMIT),config.password)
                } catch (_: Exception) {
                    throw SyncError("无法读取谋士记忆，请检查口令、文件大小和版本")
                }
                return MemoryPreview(data,remote,tag,base)
            }
        }
        throw SyncError("请稍后重新预览")
    }

    internal fun publishMemory(review: MemoryPreview,choices: Map<String,Boolean>): DeviceData {
        val result = review.resolve(choices)
        val config = result.config
        val merged = result.strategy.shared()
        if (merged == review.remote) {
            // A download can also replace a local edit or apply a tombstone. Verify
            // the reviewed snapshot is still current even when there is no PUT.
            if (merged != review.source.strategy.shared() && previewMemory(review.source).remote != review.remote)
                throw SyncError("云端记忆已变化，请重新预览")
        } else {
            val tag = review.tag
            if (review.remote != null && tag?.matches(Regex("\"[^\"]+\"")) != true)
                throw SyncError("服务端未提供强 ETag，请稍后重新预览")
            val bytes = merged.encrypt(config.password)
            if (bytes.size > limit) throw SyncError("记忆超过 16 MiB，已停止上传")
            val code = execute(config,bytes,tag,memory = true).use { it.code }
            when (code) {
                200,201,204 -> Unit
                409,412 -> throw SyncError("云端记忆已变化，请重新预览")
                else -> fail(code)
            }
        }
        return result
    }

    private fun fetch(config: Cloud, ref: MediaRef, disk: MediaStore) {
        execute(config,ref = ref).use { res ->
            if (res.code == 404) throw SyncError("云端缺少附件，已停止同步。请从完整备份恢复")
            if (res.code != 200) fail(res.code)
            try {
                val bytes = res.body!!.byteStream().limited(ref.wireSize)
                disk.install(ref,bytes)
            } catch (_: Exception) {
                throw SyncError("附件校验或保存失败，未替换本机资料")
            }
        }
    }

    // Only publish references once every new object is durable on the other side.
    private fun transfer(merged: Book, remote: Book?, config: Cloud) {
        val known = remote?.media()?.associateBy { it.id }.orEmpty()
        for (ref in merged.media()) {
            val disk = store ?: throw SyncError("附件目录不可用")
            if (known[ref.id] == ref) {
                if (!disk.exists(ref)) fetch(config,ref,disk)
            } else {
                val bytes = try { disk.ciphertext(ref) } catch (_: Exception) {
                    throw SyncError("本机附件缺失或损坏，请先合并完整备份")
                }
                val code = execute(config,bytes,ref = ref).use { it.code }
                when (code) {
                    200,201,204 -> Unit
                    412 -> fetch(config,ref,disk)
                    else -> fail(code)
                }
            }
        }
    }

    // Read-only diagnostics. Never install an attachment, reconcile data or publish a manifest.
    internal fun inspect(data: DeviceData,verifyMedia: Boolean): String {
        require(data.synced != 0L)
        val config = data.config
        val remote = execute(config).use { res ->
            if (res.code == 404) throw SyncError("云端主文件不存在，请核对位置或恢复云端备份")
            if (res.code != 200) fail(res.code)
            try { CloudFile.decrypt(res.body!!.byteStream().limited(BOOK_LIMIT),config.password) }
            catch (_: Exception) { throw SyncError("云端主文件读取或解密失败，请检查口令和文件版本") }
        }
        val report = compareCopies(data.book,remote,data.baseline)
        val refs = remote.media()
        if (!verifyMedia) return "$report\n云端引用 ${refs.size} 个附件，尚未检查内容。"
        val failures = mutableListOf<String>()
        for (ref in refs) {
            if (Thread.interrupted()) throw InterruptedException()
            execute(config,ref = ref).use { res ->
                when (res.code) {
                    404 -> failures.add(ref.name)
                    200 -> try { ref.decode(res.body!!.byteStream().limited(ref.wireSize)) }
                        catch (_: Exception) { failures.add(ref.name) }
                    else -> fail(res.code)
                }
            }
        }
        return "$report\n" + mediaResult(refs.size,failures)
    }

    fun sync(local: Book, config: Cloud, requireExisting: Boolean = false, reconcile: (Book) -> Book = local::merge): Book {
        repeat(3) { attempt ->
            var tag: String? = null
            val remote = execute(config).use { res ->
                when (res.code) {
                    404 -> when {
                        requireExisting -> throw SyncError("云端文件已移除，已停止写入。请核对地址或恢复云端备份")
                        attempt > 0 -> throw SyncError("重试时云端文件已移除，已停止写入")
                        else -> null
                    }
                    200 -> {
                        tag = res.header("ETag")
                        val source = res.body!!.source()
                        if (source.request(limit + 1)) throw SyncError("云端文件超过 16 MiB，已停止同步")
                        val bytes = source.readByteArray()
                        try { CloudFile.decrypt(bytes, config.password) }
                        catch (_: Exception) { throw SyncError("无法解密，请检查同步口令或文件版本。未覆盖云端") }
                    }
                    else -> fail(res.code)
                }
            }
            val merged = if (remote == null) local else reconcile(remote).checkData()
            if (remote == merged) {
                transfer(merged,remote,config)
                return merged
            }
            // Apache DAV can return weak validators immediately after a PUT.
            // Re-read and merge once more, never upgrade the validator ourselves.
            if (attempt == 0 && !config.s3 && tag?.startsWith("W/") == true) {
                Thread.sleep(1200)
                return@repeat
            }
            if (remote != null && tag?.matches(Regex("\"[^\"]+\"")) != true)
                throw SyncError("服务端未提供强 ETag，已停止写入以防覆盖")
            if (CloudFile.size(merged) > limit)
                throw SyncError("合并后的主文件超过 16 MiB，未上传。请先导出完整加密备份，再精简资料。")
            val bytes = CloudFile.encrypt(merged, config.password)
            transfer(merged,remote,config)
            execute(config, bytes, tag).use { res ->
                when (res.code) {
                    200, 201, 204 -> return merged
                    412 -> Unit
                    409 -> if (!config.s3) fail(409)
                    else -> fail(res.code)
                }
            }
        }
        throw SyncError("云端正在变化，请稍后重试")
    }
}
