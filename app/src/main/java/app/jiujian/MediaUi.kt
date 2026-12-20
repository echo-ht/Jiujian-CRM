package app.jiujian

import android.content.ContentResolver
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*

private val imageWork = Dispatchers.IO.limitedParallelism(2)

private fun decodePhoto(input: ByteArray, side: Int): Bitmap {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(input,0,input.size,opts)
    val longest = maxOf(opts.outWidth, opts.outHeight)
    require(opts.outWidth > 0 && opts.outHeight > 0 && longest <= 32768)
    opts.inSampleSize = 1
    while (longest / opts.inSampleSize > side * 1.5) opts.inSampleSize *= 2
    opts.inJustDecodeBounds = false
    return requireNotNull(BitmapFactory.decodeByteArray(input,0,input.size,opts))
}

internal fun compactPhoto(input: ByteArray, avatar: Boolean, side: Int = if (avatar) 512 else 1600): ByteArray {
    val src = decodePhoto(input,side)
    val exif = runCatching { ExifInterface(input.inputStream()) }.getOrNull()
    val scale = minOf(1f,side.toFloat() / maxOf(src.width,src.height))
    val matrix = Matrix().apply {
        setScale(if (exif?.isFlipped == true) -scale else scale, scale)
        postRotate((exif?.rotationDegrees ?: 0).toFloat())
    }
    val bitmap = Bitmap.createBitmap(src,0,0,src.width,src.height,matrix,true)
    val out = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.JPEG,86,out))
    bitmap.recycle()
    if (bitmap !== src) src.recycle()
    return out.toByteArray()
}

private fun importFile(resolver: ContentResolver, uri: Uri, store: MediaStore, photo: Boolean, avatar: Boolean): MediaRef {
    require(uri.scheme == "content")
    val name = resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: "附件"
    val raw = requireNotNull(resolver.openInputStream(uri)).use { it.limited(if (photo) 24*1024*1024 else FILE_LIMIT) }
    return if (photo) store.add(compactPhoto(raw,avatar),name.substringBeforeLast('.') + ".jpg",true)
    else store.add(raw,name,false)
}

@Composable
private fun journal() = (LocalActivity.current as MainActivity).journal

class MediaDraft(private val model: Journal, private val id: String, original: List<MediaRef>) {
    var files by mutableStateOf(model.drafts[id] ?: original)
        private set
    var loading by mutableStateOf(false)
    fun replace(value: List<MediaRef>) {
        files = value
        model.drafts[id] = value
    }
}

@Composable
fun rememberDraft(original: List<MediaRef>): MediaDraft {
    val id = rememberSaveable { uid() }
    val model = journal()
    return remember(id) { MediaDraft(model,id,original) }
}

@Composable
fun MediaPicker(draft: MediaDraft, avatar: Boolean = false) {
    val activity = LocalActivity.current as MainActivity
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf("") }
    fun load(uris: List<Uri>, photo: Boolean) {
        if (uris.isEmpty()) return
        if (!avatar && draft.files.size + uris.size > FILE_COUNT) { error = "每条记录最多 9 个文件"; return }
        draft.loading = true
        error = ""
        scope.launch {
            try {
                val added = withContext(imageWork) {
                    uris.map { importFile(activity.contentResolver,it,activity.journal.media,photo,avatar) }
                }
                draft.replace(if (avatar) added else draft.files + added)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                error = if (photo) "无法读取图片，请选择 24 MiB 以内的常用图片格式" else "无法读取文件，请选择 8 MiB 以内的附件"
            } finally { draft.loading = false }
        }
    }
    val one = rememberLauncherForActivityResult(OpenDocument()) { it?.let { uri -> load(listOf(uri),true) } }
    val photos = rememberLauncherForActivityResult(OpenMultipleDocuments()) { load(it,true) }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { load(it,false) }
    if (avatar) {
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val ref = draft.files.firstOrNull()
            if (ref == null) Icon(Icons.Outlined.Person,null,Modifier.size(52.dp).background(Mint,RoundedCornerShape(50)).padding(10.dp),tint = Pine)
            else Picture(ref, Modifier.size(60.dp).clip(RoundedCornerShape(50)))
            TextButton({ one.launch(arrayOf("image/*")) }, enabled = !draft.loading) { Text(if (ref == null) "选择头像" else "更换头像") }
            if (ref != null) TextButton({ draft.replace(emptyList()) },enabled = !draft.loading) { Text("移除",color = Rust) }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val enabled = !draft.loading && draft.files.size < FILE_COUNT
            OutlinedButton({ photos.launch(arrayOf("image/*")) }, enabled = enabled) {
                Icon(Icons.Outlined.Photo,null); Text("  添加照片")
            }
            OutlinedButton({ files.launch(arrayOf("*/*")) }, enabled = enabled) {
                Icon(Icons.Outlined.AttachFile,null); Text("  附件")
            }
        }
        Text("照片将压缩为 JPEG。附件保留原文件，每个最多 8 MiB。共 ${draft.files.size}/9 个。",fontSize = 13.sp,color = Muted)
        draft.files.forEach { ref ->
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                if (ref.photo) Picture(ref,Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)))
                Text(ref.name,Modifier.padding(horizontal = 8.dp).weight(1f).clickable { activity.journal.preview = ref },maxLines = 2)
                IconButton({ draft.replace(draft.files - ref) },enabled = !draft.loading) { Icon(Icons.Outlined.Close,"移除附件") }
            }
        }
    }
    if (draft.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotBlank()) Text(error,color = Rust)
}

@Composable
fun Picture(ref: MediaRef, modifier: Modifier, full: Boolean = false, interactive: Boolean = true) {
    val model = journal()
    val image by produceState<Bitmap?>(null,ref.id,full) {
        value = withContext(imageWork) {
            runCatching { decodePhoto(model.media.read(ref),if (full) 1600 else 320) }.getOrNull()
        }
    }
    Box(modifier.background(Mint).then(if (!full && interactive) Modifier.clickable { model.preview = ref } else Modifier),
        contentAlignment = Alignment.Center) {
        val bitmap = image
        if (bitmap == null) Icon(Icons.Outlined.Image,ref.name,tint = Pine)
        else Image(bitmap.asImageBitmap(),ref.name,Modifier.fillMaxSize(),contentScale = if (full) ContentScale.Fit else ContentScale.Crop)
    }
}

@Composable
fun MediaStrip(files: List<MediaRef>) {
    val model = journal()
    val pictures = files.filter { it.photo }
    if (pictures.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        pictures.forEach { Picture(it,Modifier.size(if (pictures.size == 1) 220.dp else 122.dp,140.dp).clip(RoundedCornerShape(14.dp))) }
    }
    for (ref in files.filterNot { it.photo }) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Mint)
            .clickable { model.preview = ref }.padding(12.dp),verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.AttachFile,null,tint = Pine)
            Text(ref.name,Modifier.weight(1f),maxLines = 1,overflow = TextOverflow.Ellipsis)
            Text("${(ref.size+1023)/1024} KB",fontSize = 12.sp,color = Muted)
        }
    }
}

@Composable
fun MediaPreview(model: Journal, ref: MediaRef) {
    val activity = LocalActivity.current as MainActivity
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    var writing by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (uri != null && uri.scheme == "content" && result.resultCode == android.app.Activity.RESULT_OK) {
            writing = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = model.media.read(ref)
                        requireNotNull(activity.contentResolver.openOutputStream(uri,"wt")).use { it.write(bytes) }
                    }.isSuccess
                }
                writing = false
                Toast.makeText(activity,if (ok) "已另存" else "保存失败，请检查文件与可用空间",Toast.LENGTH_SHORT).show()
            }
        }
    }
    Dialog(onDismissRequest = { if (!writing) model.preview = null },properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(16.dp),shape = CardShape) {
            Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(ref.name,maxLines = 2,overflow = TextOverflow.Ellipsis)
                if (ref.photo) Box(Modifier.fillMaxWidth().fillMaxHeight(0.55f).clip(CardShape)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, factor, _ ->
                            zoom = (zoom * factor).coerceIn(1f,5f)
                            val limitX = size.width * (zoom - 1f) / 2
                            val limitY = size.height * (zoom - 1f) / 2
                            offset = Offset((offset.x + pan.x).coerceIn(-limitX,limitX),(offset.y + pan.y).coerceIn(-limitY,limitY))
                        }
                    }) {
                    Picture(ref,Modifier.fillMaxSize().graphicsLayer {
                        scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y
                    },full = true)
                }
                Text("另存的文件不再受久见加密保护。",fontSize = 13.sp,color = Muted)
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ model.preview = null },enabled = !writing) { Text("关闭") }
                    Button({
                        export.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(if (ref.photo) "image/jpeg" else "application/octet-stream").putExtra(Intent.EXTRA_TITLE,ref.name))
                    },enabled = !writing) { Text("另存到设备") }
                }
            }
        }
    }
}
