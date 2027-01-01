package cn.xjtu.launcher.design

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import cn.xjtu.launcher.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val scenes = listOf(R.drawable.scene_0, R.drawable.scene_1, R.drawable.scene_2, R.drawable.scene_3)
internal val samples = listOf(R.drawable.sample_0, R.drawable.sample_1, R.drawable.sample_2, R.drawable.sample_3)
internal val etchings = listOf(R.drawable.etched_0, R.drawable.etched_1, R.drawable.etched_2, R.drawable.etched_3)
internal val LocalEtching = compositionLocalOf<ImageBitmap?> { null }

@Composable
internal fun Modifier.skinPanel(
    shape: Shape = panelShape, strong: Boolean = false, print: Boolean = true
): Modifier = skin(shape, strong, print, pill = false, active = false)

// The home widgets and dock share a single large pane of glass. Keep the same
// material as other panels, but leave room for the reflection even at 100%.
@Composable
internal fun Modifier.homePanel(shape: Shape, strong: Boolean = true, print: Boolean = true): Modifier =
    skin(shape, strong, print, pill = false, active = false, home = true)

internal fun Appearance.homeLabel(tone: Color): Color =
    if (!glass || !hasImage) tone else lerp(tone, inkColor, if (dark) .35f else .52f)

@Composable
internal fun Modifier.skinPill(shape: Shape = CircleShape, active: Boolean = false): Modifier =
    skin(shape, strong = false, print = true, pill = true, active = active)

@Composable
private fun Modifier.skin(shape: Shape, strong: Boolean, print: Boolean, pill: Boolean, active: Boolean, home: Boolean = false): Modifier {
    val look = LocalLook.current
    val homeGlass = home && look.glass
    // Maintain a readable floor over photos while preserving the full slider range.
    val strength = if (homeGlass && look.hasImage) (look.opacity.coerceIn(35, 100) - 35) / 65f else 0f
    if (look.dark) {
        val base = when {
            active -> look.accent
            homeGlass && look.hasImage -> look.surface.copy(alpha = .68f + .14f * strength)
            else -> look.panel
        }
        if (!look.glass) return clip(shape).background(base).border(1.dp, Color.White.copy(.09f), shape)
        val lift = if (strong || pill) .075f else .045f
        val sheen = Brush.linearGradient(
            0f to lerp(base, Color.White, lift), .44f to base, 1f to lerp(base, Color.White, .02f)
        )
        val rim = Brush.linearGradient(
            0f to Color.White.copy(.23f), .46f to Color.White.copy(.06f), 1f to Color.White.copy(.12f)
        )
        return clip(shape).background(sheen).border(1.dp, rim, shape)
    }
    val seasonal = look.season >= 0
    val etch = if (print) LocalEtching.current else null
    val opacity = if (look.hasImage) look.opacity / 100f else 1f
    val white = Color.White
    val glass = look.glass
    // Keep the rim separate from the fill so even plain, unprinted surfaces read as glass.
    val colors = when {
        glass && active -> arrayOf(0f to look.accent, 1f to lerp(look.accent, look.petal, .18f))
        glass -> {
            val tint = if (strong || pill) look.bloom else look.milk
            val frost = when {
                homeGlass && look.hasImage -> .60f + .12f * strength
                look.hasImage -> opacity
                else -> .72f
            }
            if (look.hasImage) arrayOf(0f to white.copy(frost), 1f to look.milk.copy(frost))
            else arrayOf(0f to white.copy(frost), .32f to look.milk.copy(frost * .82f),
                .61f to white.copy(frost * .72f), 1f to tint.copy(frost))
        }
        active -> arrayOf(0f to look.accent, 1f to lerp(look.accent, look.petal, .20f))
        pill -> arrayOf(0f to white.copy(.9f), 1f to if (seasonal) look.bloom else look.mist)
        strong && seasonal -> arrayOf(0f to look.milk.copy(opacity), .42f to white.copy(.82f),
            .65f to look.milk.copy(opacity), 1f to look.bloom)
        !seasonal -> return clip(shape).background(look.panel)
        else -> arrayOf(0f to white.copy(opacity), .68f to white.copy(opacity),
            .94f to (if (seasonal) look.milk else white).copy(opacity), 1f to lerp(white, look.petal, .46f).copy(opacity))
    }
    val panel = clip(shape).background(Brush.linearGradient(*colors))
    val edged = if (glass) {
        val edge = Brush.linearGradient(0f to white.copy(.96f), .36f to white.copy(.64f),
            .69f to look.accent.copy(.18f), 1f to white.copy(.94f))
        panel.border(1.dp, edge, shape)
    } else panel.border(1.dp, white.copy(if (active) .2f else .74f), shape)
    return edged
        .drawWithCache {
            val shine = if (glass) Brush.linearGradient(
                0f to white.copy(.52f), .25f to Color.Transparent,
                .54f to white.copy(.06f), .58f to white.copy(.38f), .81f to Color.Transparent
            ) else null
            onDrawBehind {
                if (shine != null) drawRect(shine, alpha = when {
                    active -> .32f
                    homeGlass -> .42f
                    else -> 1f
                })
                if (etch != null) {
                    fun stamp(side: Int, right: Float, top: Float) {
                        drawImage(etch, dstOffset = IntOffset((size.width - side - right).toInt(), top.toInt()),
                            dstSize = IntSize(side, side), filterQuality = FilterQuality.Medium)
                    }
                    val side = minOf(size.height * 1.2f, if (pill) 34.dp.toPx() else 80.dp.toPx()).toInt()
                    if (side > 0) {
                        stamp(side, -side * .3f, if (strong) -side * .24f else size.height - side * .68f)
                        if (strong) stamp(38.dp.roundToPx(), 43.dp.toPx(), size.height - 27.dp.toPx())
                    }
                }
            }
        }
}

@Composable
internal fun ThemeBackground() {
    val look = LocalLook.current
    if (look.dark) {
        Box(Modifier.fillMaxSize().background(look.background))
        return
    }
    val backdrop = if (look.glass) Brush.linearGradient(
        0f to look.sky, .32f to look.bloom, .68f to look.mist, 1f to look.sky
    ) else Brush.linearGradient(0f to look.sky, .52f to Color.White, .9f to look.sky)
    Box(Modifier.fillMaxSize().background(backdrop))
    if (look.glass) {
        Box(Modifier.fillMaxSize().drawWithCache {
            val glow = Brush.radialGradient(listOf(Color.White.copy(.94f), Color.Transparent),
                center = androidx.compose.ui.geometry.Offset(0f, size.height * .32f), radius = size.width)
            val reflection = Brush.linearGradient(0f to Color.White.copy(.38f),
                .53f to Color.Transparent, .59f to Color.White.copy(.48f), .87f to Color.Transparent)
            onDrawBehind { drawRect(glow); drawRect(reflection) }
        })
    }
}

@Composable
internal fun SoftImage(image: ImageBitmap, modifier: Modifier = Modifier, alignment: androidx.compose.ui.Alignment = androidx.compose.ui.Alignment.Center) {
    val blur = LocalLook.current.blur
    if (Build.VERSION.SDK_INT >= 31 || blur == 0f) {
        Image(image, null, modifier.blur(blur.dp), alignment, ContentScale.Crop)
    } else {
        val small by produceState(image, image, blur) {
            value = withContext(Dispatchers.Default) {
                val factor = 1 + blur * 2
                Bitmap.createScaledBitmap(image.asAndroidBitmap(), (image.width / factor).toInt().coerceAtLeast(1),
                    (image.height / factor).toInt().coerceAtLeast(1), true).asImageBitmap()
            }
        }
        Image(small, null, modifier, alignment, ContentScale.Crop)
    }
}

@Composable
internal fun SeasonScene(modifier: Modifier = Modifier, home: Boolean = false) {
    val look = LocalLook.current
    val index = look.season
    if (look.hasImage || index < 0) return
    val res = LocalContext.current.resources
    val image by produceState<ImageBitmap?>(null, index) {
        value = withContext(Dispatchers.Default) { BitmapFactory.decodeResource(res, scenes[index])?.asImageBitmap() }
    }
    Box(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val mask = if (home) Brush.verticalGradient(0f to Color.Transparent, .16f to Color.Black.copy(.12f), .40f to Color.Black, .59f to Color.Black, .83f to Color.Black.copy(.32f), 1f to Color.Transparent)
        else Brush.verticalGradient(0f to Color.Transparent, .2f to Color.Black, .72f to Color.Black, 1f to Color.Transparent)
        onDrawWithContent {
            drawContent()
            drawRect(mask, blendMode = BlendMode.DstIn)
        }
    }) {
        image?.let { SoftImage(it, Modifier.fillMaxSize(), when (index) {
            1 -> androidx.compose.ui.BiasAlignment(.30f, .40f)
            2 -> androidx.compose.ui.BiasAlignment(-.70f, .20f)
            else -> androidx.compose.ui.BiasAlignment(0f, -.04f)
        }) }
    }
}
