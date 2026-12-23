package cn.xjtu.launcher.platform.wallpaper

import android.graphics.Bitmap
import android.graphics.Rect
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import kotlin.math.roundToInt

// Keep the focus in source pixels. The viewport and the saved bitmap use the same rectangle.
internal fun cropSize(w: Int, h: Int, ratio: Float, zoom: Float): IntSize {
    val width = minOf(w.toFloat(), h * ratio) / zoom
    return IntSize(width.roundToInt().coerceIn(1,w), (width / ratio).roundToInt().coerceIn(1,h))
}

@Composable
internal fun rememberCropPicker(avatar: Boolean, commit: suspend (Bitmap) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun runJob(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { Toast.makeText(ctx, "图片处理失败，请重试", Toast.LENGTH_SHORT).show() }
            finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri?.scheme == "content") runJob {
            draft = withContext(Dispatchers.IO) { decodeWallpaper(ctx, uri) }
        }
    }
    draft?.let { bitmap ->
        val ratio = if (avatar) 1f else view.width.coerceAtLeast(1).toFloat() / view.height.coerceAtLeast(1)
        Dialog({ if (!busy) draft = null }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            CropPage(bitmap, avatar, ratio, busy, { draft = null }) { rect ->
                runJob {
                    val result = withContext(Dispatchers.Default) {
                        val part = Bitmap.createBitmap(bitmap, rect.left, rect.top, rect.width(), rect.height())
                        if (avatar && part.width > 1024) Bitmap.createScaledBitmap(part, 1024, 1024, true) else part
                    }
                    commit(result)
                    draft = null
                }
            }
        }
    }
    return { if (!busy && draft == null) picker.launch("image/*") }
}

@Composable
private fun CropPage(bitmap: Bitmap, avatar: Boolean, ratio: Float, busy: Boolean, cancel: () -> Unit, done: (Rect) -> Unit) {
    val photo = remember(bitmap) { bitmap.asImageBitmap() }
    val center = Offset(photo.width / 2f, photo.height / 2f)
    var focus by remember(ratio) { mutableStateOf(center) }
    var zoom by remember(ratio) { mutableFloatStateOf(1f) }
    var frame by remember { mutableStateOf(IntSize.Zero) }
    fun sizeAt(z: Float) = cropSize(photo.width, photo.height, ratio, z)
    fun update(z: Float, anchor: Offset = Offset.Zero, pan: Offset = Offset.Zero) {
        val old = sizeAt(zoom)
        zoom = z.coerceIn(1f, 5f)
        val next = sizeAt(zoom)
        fun axis(mid: Float, point: Float, delta: Float, before: Int, after: Int, total: Int, length: Int) =
            (mid + (point * (before-after) - delta*after) / length.coerceAtLeast(1))
                .coerceIn(after / 2f, total - after / 2f)
        focus = Offset(axis(focus.x, anchor.x, pan.x, old.width, next.width, photo.width, frame.width),
            axis(focus.y, anchor.y, pan.y, old.height, next.height, photo.height, frame.height))
    }
    val crop = sizeAt(zoom)
    val left = (focus.x - crop.width / 2f).roundToInt().coerceIn(0, photo.width-crop.width)
    val top = (focus.y - crop.height / 2f).roundToInt().coerceIn(0, photo.height-crop.height)
    val shape = if (avatar) CircleShape else RectangleShape
    val ink = Color(0xff18263a)
    val blue = Color(0xff196be9)
    Column(Modifier.fillMaxSize().background(Color(0xfff3f6fb)).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            TextButton(cancel, enabled = !busy) { Text("取消", color = ink) }
            Text(if (avatar) "裁剪头像" else "裁剪壁纸", color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            TextButton({ done(Rect(left,top,left+crop.width,top+crop.height)) }, enabled = !busy) { Text(if (busy) "保存中" else "完成", color = blue) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xff132237)).padding(16.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.aspectRatio(ratio).onSizeChanged { frame = it }.border(2.dp,Color.White,shape).clip(shape)
                .pointerInput(bitmap,ratio,busy) {
                    if (!busy) detectTransformGestures { centroid, pan, scale, _ ->
                        update(zoom * scale, centroid - Offset(size.width/2f,size.height/2f), pan)
                    }
                }) {
                drawImage(photo, srcOffset = IntOffset(left,top), srcSize = crop, dstSize = IntSize(size.width.roundToInt(),size.height.roundToInt()), filterQuality = FilterQuality.Medium)
            }
        }
        Text("拖动调整位置，双指缩放", Modifier.padding(top=12.dp), color=ink, fontSize=13.sp)
        Row(Modifier.padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("缩放",color=ink)
            Slider(zoom,{update(it)},Modifier.weight(1f).padding(horizontal=12.dp),enabled=!busy,valueRange=1f..5f,
                colors=SliderDefaults.colors(thumbColor=blue,activeTrackColor=blue))
            TextButton({zoom=1f;focus=center},enabled=!busy){Text("重置",color=blue)}
        }
    }
}
