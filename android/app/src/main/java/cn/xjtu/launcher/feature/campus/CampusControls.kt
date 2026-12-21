package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherIconButton

@Composable
internal fun CampusHeader(
    service: Service,
    ink: Color,
    back: () -> Unit,
    enabled: Boolean = true,
    refresh: () -> Unit
) {
    val look = LocalLook.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LauncherIconButton(back, Modifier.skinPill(), waveColor = look.accent) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回校园", tint = profileInk)
        }
        Column(Modifier.weight(1f)) {
            Text(service.label, color = ink, style = look.title)
            Text(service.scope, color = ink.copy(alpha = .82f), fontSize = 13.sp)
        }
        LauncherIconButton(refresh, Modifier.skinPill(), enabled = enabled, waveColor = look.accent) {
            Icon(Icons.Rounded.Refresh, "刷新${service.label}", tint = look.accent.copy(alpha = if (enabled) 1f else .45f))
        }
    }
}

@Composable
internal fun CampusFilter(label: String, selected: Boolean, choose: () -> Unit) {
    val accent = LocalLook.current.accent
    Box(Modifier.heightIn(min = 48.dp).clip(CircleShape)
        .selectable(selected, role = Role.RadioButton, onClick = choose).padding(vertical = 5.dp),
        contentAlignment = Alignment.Center) {
        val fill = if (selected) Modifier.skinPill() else Modifier
        Text(label, fill.padding(horizontal = 14.dp, vertical = 8.dp),
            color = if (selected) accent else profileMuted,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp)
    }
}
