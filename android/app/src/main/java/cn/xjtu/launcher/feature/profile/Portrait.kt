package cn.xjtu.launcher.feature.profile

import cn.xjtu.launcher.guides.guideTarget

import cn.xjtu.launcher.diagnostics.Fault
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.platform.wallpaper.rememberCropPicker
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*

private val colors = listOf(0xffd6e8ff, 0xffd6f2ea, 0xffe9dfff, 0xffffe0e6, 0xffffebcd).map { Color(it) }

internal fun cropOffset(offset: Float, ratio: Float, zoom: Float): Float {
    val limit = (ratio * zoom - 1f).coerceAtLeast(0f) / 2
    return offset.coerceIn(-limit, limit)
}

internal class Portrait(private val ctx: Context, key: String) {
    private val id = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
    private val file = File(ctx.noBackupFilesDir, "avatar-$id")
    private val prefs = ctx.getSharedPreferences("portrait-$id", Context.MODE_PRIVATE)
    val letter = key.firstOrNull()?.uppercase().orEmpty()
    var image by mutableStateOf<ImageBitmap?>(null)
    var color by mutableIntStateOf(prefs.getInt("color", 0))
    var zoom by mutableFloatStateOf(prefs.getFloat("scale", 1f))
    var x by mutableFloatStateOf(prefs.getFloat("x", 0f))
    var y by mutableFloatStateOf(prefs.getFloat("y", 0f))
    var busy by mutableStateOf(true)

    fun adjust(dx: Float = 0f, dy: Float = 0f) {
        val pic = image ?: return
        val side = minOf(pic.width, pic.height).toFloat()
        x = cropOffset(x + dx, pic.width / side, zoom)
        y = cropOffset(y + dy, pic.height / side, zoom)
    }

    fun save() {
        prefs.edit().putInt("color", color).putFloat("scale", zoom)
            .putFloat("x", x).putFloat("y", y).apply()
    }

    suspend fun load() {
        image = withContext(Dispatchers.IO) {
            if (file.exists()) BitmapFactory.decodeFile(file.path)?.asImageBitmap() else null
        }
        adjust()
        busy = false
    }

    suspend fun replace(bitmap: Bitmap?) {
        if (busy) return
        busy = true
        try {
            image = withContext(Dispatchers.IO) {
                if (bitmap == null) {
                    check(!file.exists() || file.delete())
                    return@withContext null
                }
                val temp = File.createTempFile("avatar", ".tmp", ctx.noBackupFilesDir)
                try {
                    temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    check(temp.renameTo(file))
                    bitmap.asImageBitmap()
                } finally { temp.delete() }
            }
            zoom = 1f
            x = 0f
            y = 0f
            if (bitmap == null) color = 0
            save()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Toast.makeText(ctx, Fault.Portrait.report(), Toast.LENGTH_SHORT).show()
        } finally { busy = false }
    }
}

@Composable
internal fun Avatar(a: Portrait, large: Boolean = false) {
    val pic = a.image
    val drag = if (!large || pic == null) Modifier else Modifier.pointerInput(a, pic) {
        detectDragGestures(onDragEnd = a::save, onDragCancel = a::save) { change, delta ->
            change.consume()
            a.adjust(delta.x / size.width, delta.y / size.height)
        }
    }
    Box(Modifier.size(if (large) 144.dp else 54.dp).clip(CircleShape).background(colors[a.color]).then(drag),
        contentAlignment = Alignment.Center) {
        if (pic != null) {
            Canvas(Modifier.fillMaxSize()) {
                val factor = size.width / minOf(pic.width, pic.height) * a.zoom
                val w = (pic.width * factor).roundToInt()
                val h = (pic.height * factor).roundToInt()
                drawImage(pic, dstSize = IntSize(w, h), dstOffset = IntOffset(
                    ((size.width - w) / 2 + a.x * size.width).roundToInt(),
                    ((size.height - h) / 2 + a.y * size.height).roundToInt()))
            }
        } else if (a.letter.isEmpty()) Icon(Icons.Rounded.PersonOutline, null, tint = LocalLook.current.accentFill)
        else Text(a.letter, color = lightInk, fontSize = if (large) 56.sp else 22.sp,
            lineHeight = if (large) 68.sp else 28.sp)
    }
}

@Composable
internal fun PortraitPage(a: Portrait, name: String) {
    val scope = rememberCoroutineScope()
    val picker = rememberCropPicker(true, a::replace)
    LauncherCard {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.skinPill().padding(5.dp)) { Avatar(a, true) }
            Text(name)
            Text(if (a.image == null) "默认使用账号首字符" else "拖动头像调整位置", color = profileMuted)
        }
    }
    LauncherCard {
        ProfileEntry(Icons.Rounded.PhotoCamera, if (a.image == null) "从相册选择" else "更换照片",
            "圆形裁剪 · 仅在本机保存", { if (!a.busy) picker() }, modifier = Modifier.guideTarget("profile.avatar.1"))
    }
    LauncherCard {
        if (a.image == null) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                colors.forEachIndexed { i, color ->
                    Box(Modifier.size(42.dp).clip(CircleShape).background(color)
                        .clickable(onClickLabel = "底色 ${i+1}") { a.color = i; a.save() }, Alignment.Center) {
                        if (a.color == i) Icon(Icons.Rounded.Check, "已选", tint = LocalLook.current.accentFill)
                    }
                }
            }
        } else Adjust("缩放", (100*a.zoom).toInt(), 100..300) {
            a.zoom = it / 100f
            a.adjust()
            a.save()
        }
    }
    LauncherCard {
        LauncherTextButton(onClick = { scope.launch { a.replace(null) } }, modifier = Modifier.fillMaxWidth()) {
            Text(if (a.image == null) "恢复默认配色" else "恢复文字头像")
        }
    }
}
