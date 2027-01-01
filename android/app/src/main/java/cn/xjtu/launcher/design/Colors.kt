package cn.xjtu.launcher.design

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

internal val launcherBlue = Color(0xff1466da)
internal val lightInk = Color(0xff172338)
internal val profileInk: Color @Composable get() = LocalLook.current.inkColor
internal val profileBlue = Color(0xff176bed)
internal val profileMuted: Color @Composable get() = LocalLook.current.mutedColor
internal val weekBlue = Color(0xFF1969EB)
internal val weekInk: Color @Composable get() = LocalLook.current.run {
    if (dark) inkColor else Color(0xFF222D43)
}
internal val weekMuted: Color @Composable get() = LocalLook.current.run {
    if (dark) mutedColor else Color(0xFF515F72)
}

// The stored swatch remains unchanged when the display mode changes.
internal fun darkAccent(raw: Color): Color {
    var tone = raw
    while (tone.luminance() < .42f) tone = lerp(tone, Color.White, .12f)
    return tone
}
