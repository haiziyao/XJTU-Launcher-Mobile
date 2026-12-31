package cn.xjtu.launcher.design

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.*

internal data class Face(val size: Int, val weight: Int, val family: Int = 0) {
    fun style(custom: Typeface?): TextStyle {
        val font = when (family) {
            1 -> FontFamily.Serif
            2 -> FontFamily.Cursive
            3 -> custom?.let { FontFamily(it) } ?: FontFamily.Default
            else -> FontFamily.Default
        }
        return TextStyle(fontFamily = font, fontSize = size.sp, fontWeight = FontWeight(weight),
            lineHeight = (size * 1.35).sp)
    }
}

internal val accentPresets = listOf(
    "经典蓝" to 0xff1f6fe5.toInt(), "青碧" to 0xff0f8f86.toInt(),
    "松绿" to 0xff2c8653.toInt(), "紫罗兰" to 0xff7a5af8.toInt(),
    "琥珀" to 0xffc2740b.toInt(), "玫红" to 0xffc93a6b.toInt()
)

// Keep the original swatch, but darken bright picks for white-on-accent labels.
internal fun readableAccent(raw: Color): Color {
    var tone = raw
    while (tone.luminance() > .183f) tone = lerp(tone, Color.Black, .06f)
    return tone
}

private fun Context.systemDark() =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

private const val FOLLOW_SYSTEM = 0
private const val ALWAYS_LIGHT = 1
private const val ALWAYS_DARK = 2

private fun resolveDark(mode: Int, systemDark: Boolean) = when (mode) {
    ALWAYS_LIGHT -> false
    ALWAYS_DARK -> true
    else -> systemDark
}

internal fun isDarkAppearance(context: Context): Boolean = resolveDark(
    context.getSharedPreferences("appearance", Context.MODE_PRIVATE).getInt("colorMode", FOLLOW_SYSTEM),
    context.systemDark()
)

internal class Appearance(private val ctx: Context, private val systemDark: () -> Boolean = { ctx.systemDark() }) {
    private val prefs = ctx.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private fun int(key: String, default: Int) = prefs.getInt(key, default)
    private fun load(id: Int, size: Int, weight: Int) =
        Face(int("size$id", size), int("weight$id", weight), int("family$id", 0))
    val faces = mutableStateListOf(load(0, 27, 700), load(1, 15, 400))
    val custom = mutableStateListOf<Typeface?>(null, null)
    var shade by mutableIntStateOf(int("shade", 40))
    var blur by mutableFloatStateOf(prefs.getFloat("softness",
        if (prefs.contains("blur")) int("blur", 0).toFloat() else 1.5f).coerceIn(0f, 3f))
    var glass by mutableStateOf(prefs.getBoolean("glass", false))
    var colorMode by mutableIntStateOf(int("colorMode", FOLLOW_SYSTEM).coerceIn(FOLLOW_SYSTEM, ALWAYS_DARK))
        private set
    fun chooseColorMode(value: Int) {
        colorMode = value.coerceIn(FOLLOW_SYSTEM, ALWAYS_DARK)
        prefs.edit().putInt("colorMode", colorMode).apply()
    }
    val dark get() = resolveDark(colorMode, systemDark())
    var mode by mutableIntStateOf(int("season", AUTO_SEASON).coerceIn(AUTO_SEASON, 3))
    var solar by mutableIntStateOf(seasonAt(LocalDate.now(ZoneId.of("Asia/Shanghai"))))
    val season get() = when {
        dark || hasImage -> NO_SEASON
        mode == AUTO_SEASON -> solar
        else -> mode
    }
    private val palette get() = palettes[season + 1]
    // Zero means automatic. Explicit selections are opaque ARGB values.
    var accentChoice by mutableIntStateOf(int("accent", 0))
        private set
    fun chooseAccent(value: Int) {
        accentChoice = value
        prefs.edit().putInt("accent", value).apply()
    }
    val accentFill get() = if (accentChoice == 0) palette.accent else readableAccent(Color(accentChoice))
    val accent get() = when {
        !dark -> accentFill
        accentChoice == 0 -> Color(0xff8bc2ff)
        else -> darkAccent(Color(accentChoice))
    }
    val onAccent get() = if (dark) Color(0xff070707) else Color.White
    val background get() = if (dark) Color.Black else palettes.first().sky
    val surface get() = if (dark) Color(0xff1b1b1b) else Color.White
    val inkColor get() = if (dark) Color(0xfff5f5f5) else lightInk
    val mutedColor get() = if (dark) Color(0xffb5b5b5) else Color(0xff545f73)
    val petal get() = when {
        dark -> Color(0xff383838)
        accentChoice == 0 -> palette.petal
        else -> lerp(Color.White, accent, .38f)
    }
    val sky get() = if (dark) background else palette.sky
    val mist get() = if (dark) Color(0xff262626) else lerp(Color.White, accent, .10f)
    val milk get() = if (dark) surface else lerp(Color.White, petal, .21f)
    val bloom get() = if (dark) Color(0xff303030) else lerp(Color.White, petal, .78f)
    val themeLabel get() = listOfNotNull(if (dark) "深色" else null, if (glass) "玻璃镜面" else "默认",
        if (season >= 0) "${"春夏秋冬"[season]}季" else null, if (hasImage) "自选壁纸" else null).joinToString(" · ")
    var opacity by mutableIntStateOf(int("opacity", 80))
    var ink by mutableIntStateOf(int("ink", 0))
    var hasImage by mutableStateOf(false)
    var brightness by mutableFloatStateOf(0f)
    val wallShade get() = if (dark && ink != 1) .55f + .45f * (shade / 100f) else shade / 100f
    val lightText get() = ink == 2 || ink == 0 && brightness * (1f - wallShade) < .58f
    val foreground get() = if (lightText) Color.White else lightInk
    val panel get() = surface.copy(alpha = when {
        hasImage && dark -> (opacity / 100f).coerceAtLeast(.72f)
        hasImage -> opacity / 100f
        glass -> if (dark) .84f else .64f
        else -> 1f
    })
    val dialogSurface get() = when {
        dark -> surface.copy(alpha = if (glass) .98f else 1f)
        glass -> milk.copy(.94f)
        else -> mist
    }
    val title get() = faces[0].style(custom[0])
    val body get() = faces[1].style(custom[1])

    fun saveWall() {
        prefs.edit().putInt("shade", shade).putFloat("softness", blur)
            .putBoolean("glass", glass).putInt("season", mode)
            .putInt("opacity", opacity).putInt("ink", ink).apply()
    }
    fun setFace(id: Int, face: Face) {
        faces[id] = face
        prefs.edit().putInt("size$id", face.size).putInt("weight$id", face.weight)
            .putInt("family$id", face.family).apply()
    }
    private fun font(id: Int) = File(ctx.noBackupFilesDir, "type-$id")
    suspend fun loadFonts() {
        for (id in faces.indices) {
            val type = withContext(Dispatchers.IO) {
                runCatching { Typeface.Builder(font(id)).build() }.getOrNull()
            }
            if (type != null && custom[id] == null) custom[id] = type
        }
    }
    suspend fun importFont(id: Int, uri: Uri) {
        try {
            custom[id] = withContext(Dispatchers.IO) {
                val temp = File.createTempFile("font", ".tmp", ctx.noBackupFilesDir)
                try {
                    requireNotNull(ctx.contentResolver.openInputStream(uri)).use { input ->
                        temp.outputStream().use { output ->
                            val bytes = ByteArray(65536)
                            var count = 0
                            while (true) {
                                val n = input.read(bytes)
                                if (n < 0) break
                                count += n
                                require(count <= 32 * 1024 * 1024)
                                output.write(bytes, 0, n)
                            }
                        }
                    }
                    val type = requireNotNull(Typeface.Builder(temp).build())
                    check(temp.renameTo(font(id)))
                    type
                } finally { temp.delete() }
            }
            setFace(id, faces[id].copy(family = 3))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Toast.makeText(ctx, "请选择有效的 TTF 或 OTF 字体（不超过 32 MB）", Toast.LENGTH_LONG).show()
        }
    }
}

internal val LocalLook = compositionLocalOf<Appearance> { error("Missing appearance") }

@Composable
internal fun rememberLook(): Appearance {
    val ctx = LocalContext.current.applicationContext
    val systemDark = rememberUpdatedState(isSystemInDarkTheme())
    val look = remember(ctx) { Appearance(ctx) { systemDark.value } }
    LaunchedEffect(look) { look.loadFonts() }
    LaunchedEffect(look) {
        val zone = ZoneId.of("Asia/Shanghai")
        while (isActive) {
            look.solar = seasonAt(LocalDate.now(zone))
            delay(30_000)
        }
    }
    return look
}
