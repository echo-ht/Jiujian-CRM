package app.jiujian

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request

private const val repo = "echo-ht/jiujian-android"
private val stable = Regex("""v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""")
private fun parts(tag: String): List<Int> = requireNotNull(stable.matchEntire(tag)).groupValues.drop(1).map { it.toInt() }

internal fun newer(tag: String,installed: String): Boolean {
    val offered = parts(tag)
    val current = parts("v$installed")
    return offered.indices.firstOrNull { offered[it] != current[it] }?.let { offered[it] > current[it] } ?: false
}

internal fun latestRelease(transport: OkHttpClient = OkHttpClient()): String? {
    val client = transport.newBuilder().followRedirects(false).followSslRedirects(false).callTimeout(15,TimeUnit.SECONDS).build()
    val request = Request.Builder().url("https://api.github.com/repos/$repo/releases/latest")
        .header("Accept","application/vnd.github+json").build()
    return client.newCall(request).execute().use { response ->
        if (response.code == 404) return null
        require(response.code == 200)
        val json = Json.parseToJsonElement(response.body!!.byteStream().limited(512*1024).decodeToString()).jsonObject
        require(!json.getValue("draft").jsonPrimitive.boolean && !json.getValue("prerelease").jsonPrimitive.boolean)
        require(json.getValue("assets").jsonArray.any { asset ->
            val item = asset.jsonObject
            item["name"]?.jsonPrimitive?.content == "jiujian.apk" && item["state"]?.jsonPrimitive?.content == "uploaded" &&
                item.getValue("size").jsonPrimitive.long > 0
        })
        json.getValue("tag_name").jsonPrimitive.content.also { parts(it) }
    }
}

@Composable
internal fun Updates(model: Journal,back: () -> Unit) {
    val context = LocalContext.current
    Header("版本更新",back)
    Form {
        Section("久见  v${BuildConfig.VERSION_NAME}")
        model.release?.let { Text(if (newer(it,BuildConfig.VERSION_NAME)) "发现新版本 $it" else "当前已是最新版本",color = Pine) }
        Text("仅检查公开发布的正式版。调试版与正式版独立安装，资料互不相通。",color = Muted)
        Primary("查看 GitHub 发布页") {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/$repo/releases")))
            }.onFailure { Toast.makeText(context,"没有可用的浏览器",Toast.LENGTH_SHORT).show() }
        }
        HorizontalDivider()
        Section("应用内检查")
        Text("向 GitHub 查询版本信息，无需账号，不发送人脉资料。不会自动下载或安装。",color = Muted)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("每天首次启动时检查",Modifier.weight(1f))
            Switch(model.autoCheck,{ model.setAutomaticUpdates(it) })
        }
        Primary(if (model.checking) "正在检查…" else "立即检查",!model.checking) {
            model.checkUpdate()
        }
        Spacer(Modifier.height(12.dp))
    }
}
