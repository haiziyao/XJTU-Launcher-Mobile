package cn.xjtu.launcher.design

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LauncherTheme(content: @Composable () -> Unit) {
    val look = rememberLook()
    val motif = etchings.getOrNull(look.season)?.let { ImageBitmap.imageResource(it) }
    MaterialTheme(colorScheme = lightColorScheme(primary = look.accent, secondary = look.accent,
        primaryContainer = look.milk, secondaryContainer = look.mist, onSecondaryContainer = look.accent)) {
        CompositionLocalProvider(
            LocalLook provides look,
            LocalEtching provides motif,
            LocalRippleConfiguration provides null,
            LocalIndication provides PressFeedback(look.accent),
            content = { ProvideTextStyle(look.body, content) }
        )
    }
}
