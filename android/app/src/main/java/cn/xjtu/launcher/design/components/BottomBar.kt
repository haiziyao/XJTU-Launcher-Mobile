package cn.xjtu.launcher.design.components

import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.app.labels
import cn.xjtu.launcher.design.*

private val glyphs = with(Icons.Outlined) {
    listOf(WbSunny, CalendarMonth, Forum, GridView, Person)
}

@Composable
internal fun BottomBar(tab: Int, go: (Int) -> Unit) {
    val look = LocalLook.current
    val inactive = if (look.dark) look.mutedColor else Color(0xff18202c)
    Surface(Modifier.padding(horizontal = 15.dp, vertical = 8.dp).skinPanel(CircleShape, print = false), shape = CircleShape,
        color = Color.Transparent) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(5.dp)) {
            val cell = maxWidth / labels.size
            val x by androidx.compose.animation.core.animateDpAsState(cell * tab, spring(.82f, 550f), label = "pill")
            Box(Modifier.offset(x).width(cell).height(56.dp).skinPill())
            Row {
                labels.forEachIndexed { i, title ->
                    val tint by animateColorAsState(if (tab == i) MaterialTheme.colorScheme.primary
                        else inactive, label = "label")
                    Column(Modifier.weight(1f).height(56.dp).clip(CircleShape)
                        .selectable(tab == i, interactionSource = null,
                            indication = PressFeedback(look.accent, scale = .95f, shape = CircleShape), role = Role.Tab) { go(i) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(glyphs[i], null, Modifier.size(if (i == 2) 27.dp else 23.dp), tint)
                        Text(title, color = tint, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SideBar(tab: Int, go: (Int) -> Unit) {
    val look = LocalLook.current
    val expanded = wideTablet
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.padding(start = 10.dp, top = 6.dp, bottom = 6.dp)
        .width(if (expanded) 136.dp else 56.dp)
        .then(if (expanded) Modifier.fillMaxHeight() else Modifier)
        .skinPanel(shape, print = false)) {
        val inset = if (expanded) 10.dp else 4.dp
        val target = if (expanded) 54.dp else ((maxHeight - inset * 2) / labels.size).coerceIn(44.dp, 48.dp)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(inset),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (expanded) 8.dp else 0.dp)) {
            if (expanded) Text("Launcher", Modifier.padding(vertical = 18.dp),
                color = weekInk, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            labels.forEachIndexed { i, label ->
                val title = if (i == 0) "今天" else label
                val selected = i == tab
                val tint = if (selected) look.accent else if (look.dark) look.mutedColor else weekInk
                val surface = if (selected) Modifier.background(look.mist) else Modifier
                val cell = Modifier.fillMaxWidth().heightIn(min = target).clip(shape).then(surface)
                    .selectable(selected = selected, role = Role.Tab) { go(i) }
                if (expanded) {
                    Row(cell.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(glyphs[i], null, Modifier.size(22.dp), tint)
                        Text(title, color = tint, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else Column(cell, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(glyphs[i], if (scale > 1.4f) title else null, Modifier.size(21.dp), tint)
                    if (scale <= 1.4f) Text(title, color = tint, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
