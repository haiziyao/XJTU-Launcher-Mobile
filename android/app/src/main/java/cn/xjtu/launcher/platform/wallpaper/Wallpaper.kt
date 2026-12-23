package cn.xjtu.launcher.platform.wallpaper

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun decodeWallpaper(context: Context, uri: Uri, limit: Int = 2560): Bitmap {
    val resolver = context.contentResolver
    fun sample(width: Int, height: Int): Int {
        require(width > 0 && height > 0)
        var factor = 1
        while (maxOf(width, height) / factor > limit) factor *= 2
        return factor
    }
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(sample(info.size.width, info.size.height))
        }
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
    options.inSampleSize = sample(options.outWidth, options.outHeight)
    options.inJustDecodeBounds = false
    return requireNotNull(resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) })
}

internal class Wallpaper(val image: ImageBitmap?, val choose: () -> Unit, val clear: () -> Unit)

@Composable
internal fun rememberWallpaper(): Wallpaper {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("preview", Context.MODE_PRIVATE) }
    var source by remember { mutableStateOf(prefs.getString("imageUri", null)) }
    val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
    val file = java.io.File(ctx.noBackupFilesDir, "wall-crop.png")
    var current by remember { mutableStateOf<ImageBitmap?>(null) }
    fun change(uri: Uri?) {
        val old = source
        if (old == uri?.toString()) return
        source = uri?.toString()
        prefs.edit().putString("imageUri", source).remove("wall").apply()
        if (old != null && old.startsWith("content:")) runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(old), read) }
    }

    LaunchedEffect(source) {
        val stored = source ?: return@LaunchedEffect
        if (stored == "local" && current != null) return@LaunchedEffect
        val image = withContext(Dispatchers.IO) {
            runCatching {
                if (stored == "local") BitmapFactory.decodeFile(file.path)?.asImageBitmap()
                else decodeWallpaper(ctx, Uri.parse(stored)).asImageBitmap()
            }.getOrNull()
        }
        if (source == stored && current == null) {
            current = image
            if (image == null) {
                change(null)
                Toast.makeText(ctx, "无法读取壁纸，已恢复纯色背景", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val choose = rememberCropPicker(false) { bitmap ->
        withContext(Dispatchers.IO) {
            val temp = java.io.File.createTempFile("crop-", ".png", ctx.noBackupFilesDir)
            try {
                temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                check(temp.renameTo(file))
            } finally { temp.delete() }
        }
        current = bitmap.asImageBitmap()
        change(Uri.parse("local"))
    }
    return Wallpaper(current, choose) {
        change(null)
        current = null
        file.delete()
    }
}
