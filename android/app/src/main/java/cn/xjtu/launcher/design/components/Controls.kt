package cn.xjtu.launcher.design.components

import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.design.PressFeedback
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.skinPanel

// Material uses its own ripple internally. Share its interaction source with the
// outer indication instead of adding another clickable or observing raw touches.
@Composable
internal fun LauncherButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape, colors: ButtonColors = ButtonDefaults.buttonColors(),
    content: @Composable RowScope.() -> Unit
) {
    val source = remember { MutableInteractionSource() }
    Button(onClick, modifier.indication(source, PressFeedback(colors.contentColor, .97f, shape, 40.dp)),
        enabled = enabled, shape = shape, colors = colors, interactionSource = source, content = content)
}

@Composable
internal fun LauncherTextButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    waveColor: Color = LocalLook.current.accent,
    content: @Composable RowScope.() -> Unit
) {
    val source = remember { MutableInteractionSource() }
    TextButton(onClick, modifier.indication(source, PressFeedback(waveColor, shape = ButtonDefaults.textShape, visualHeight = 40.dp)),
        enabled = enabled, interactionSource = source, content = content)
}

@Composable
internal fun LauncherIconButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    waveColor: Color = LocalLook.current.accent, content: @Composable () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    IconButton(onClick, modifier.indication(source, PressFeedback(waveColor, .92f, CircleShape, 40.dp, 40.dp)),
        enabled = enabled, interactionSource = source, content = content)
}

@Composable
internal fun LauncherOutlinedButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val source = remember { MutableInteractionSource() }
    OutlinedButton(onClick, modifier.indication(source, PressFeedback(LocalLook.current.accent, shape = ButtonDefaults.outlinedShape, visualHeight = 40.dp)),
        enabled = enabled, interactionSource = source, content = content)
}

@Composable
internal fun LauncherFilterChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, enabled: Boolean = true
) {
    val source = remember { MutableInteractionSource() }
    val look = LocalLook.current
    val base = if (look.glass) Modifier.skinPanel(FilterChipDefaults.shape, strong = selected, print = false) else Modifier
    FilterChip(selected, onClick, label, enabled = enabled, interactionSource = source,
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = if (look.glass) look.mist.copy(.5f) else look.mist,
            selectedLabelColor = LocalLook.current.accent),
        modifier = base.indication(source, PressFeedback(LocalLook.current.accent, shape = FilterChipDefaults.shape, visualHeight = 32.dp)))
}
