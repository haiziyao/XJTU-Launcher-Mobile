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
    Surface(Modifier.padding(horizontal = 15.dp, vertical = 8.dp).skinPanel(CircleShape, print = false), shape = CircleShape,
        color = Color.Transparent) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(5.dp)) {
            val cell = maxWidth / labels.size
            val x by androidx.compose.animation.core.animateDpAsState(cell * tab, spring(.82f, 550f), label = "pill")
            Box(Modifier.offset(x).width(cell).height(56.dp).skinPill())
            Row {
                labels.forEachIndexed { i, title ->
                    val tint by animateColorAsState(if (tab == i) MaterialTheme.colorScheme.primary
                        else Color(0xff18202c), label = "label")
                    Column(Modifier.weight(1f).height(56.dp).clip(CircleShape)
                        .selectable(tab == i, interactionSource = null,
                            indication = PressFeedback(LocalLook.current.accent, scale = .95f, shape = CircleShape), role = Role.Tab) { go(i) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(glyphs[i], null, Modifier.size(if (i == 2) 27.dp else 23.dp), tint)
                        Text(title, color = tint, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}
