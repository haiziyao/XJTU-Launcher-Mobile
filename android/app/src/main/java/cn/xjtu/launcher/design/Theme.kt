package cn.xjtu.launcher.design

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LauncherTheme(content: @Composable () -> Unit) {
    val look = rememberLook()
    val motif = etchings.getOrNull(look.season)?.let { ImageBitmap.imageResource(it) }
    val scheme = if (look.dark) darkColorScheme(
        primary = look.accent, onPrimary = look.onAccent, secondary = look.accent, onSecondary = look.onAccent,
        primaryContainer = look.mist, onPrimaryContainer = look.accent,
        secondaryContainer = look.mist, onSecondaryContainer = look.accent,
        background = look.background, onBackground = look.inkColor,
        surface = look.surface, onSurface = look.inkColor, surfaceTint = Color.Transparent,
        surfaceVariant = look.mist, onSurfaceVariant = look.mutedColor,
        surfaceDim = Color(0xff131313), surfaceBright = look.bloom,
        surfaceContainerLowest = look.background, surfaceContainerLow = Color(0xff131313),
        surfaceContainer = look.surface, surfaceContainerHigh = look.mist, surfaceContainerHighest = look.bloom,
        outline = Color(0xff858585), outlineVariant = Color(0xff404040), error = Color(0xffff9da6)
    ) else lightColorScheme(primary = look.accent, secondary = look.accent,
        primaryContainer = look.milk, secondaryContainer = look.mist, onSecondaryContainer = look.accent)
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalLook provides look,
            LocalContentColor provides if (look.dark) look.inkColor else LocalContentColor.current,
            LocalEtching provides motif,
            LocalRippleConfiguration provides null,
            LocalIndication provides PressFeedback(look.accent),
            content = { ProvideTextStyle(look.body, content) }
        )
    }
}
