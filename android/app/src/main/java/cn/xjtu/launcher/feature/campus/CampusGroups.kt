package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton

private fun serviceSymbol(kind: String) = when (kind) {
    "courses" -> Icons.Rounded.School
    "drive" -> Icons.Rounded.Cloud
    "balance" -> Icons.Rounded.AccountBalanceWallet
    "busLines" -> Icons.Rounded.DirectionsBus
    "teachers" -> Icons.Rounded.Contacts
    "venueProjects" -> Icons.Rounded.Stadium
    "fitnessPlans" -> Icons.Rounded.FitnessCenter
    "runningTerms" -> Icons.AutoMirrored.Rounded.DirectionsRun
    "sportsStudent" -> Icons.Rounded.SportsBasketball
    "sportsEvents" -> Icons.Rounded.EmojiEvents
    "tasks" -> Icons.AutoMirrored.Rounded.EventNote
    "messages" -> Icons.Rounded.Mail
    "myServices" -> Icons.Rounded.Apartment
    else -> Icons.Rounded.Description
}

// Frequent follow-ups must not require a record ID or initiate a write.
private val shortcuts = mapOf(
    "venueProjects" to "venueOrders", "fitnessPlans" to "fitnessYears",
    "runningTerms" to "runningRules", "sportsStudent" to "sportsGrades",
    "sportsEvents" to "myEvents", "busLines" to "busBookings",
    "tasks" to "agenda", "messages" to "history",
    "myServices" to "reservations", "leavePreview" to "leaveHistory"
)

@Composable
internal fun CampusGroups(menu: List<Operation>, category: String, ink: Color, open: (Operation) -> Unit) {
    val (groups, other) = remember(menu, category) {
        val remaining = menu.filter { it.group == category }.groupBy { it.kind }.toMutableMap()
        val matched = serviceGroups.mapNotNull { group ->
            val items = group.kinds.flatMap { remaining.remove(it).orEmpty() }
            if (items.isEmpty()) null else group to items
        }
        matched to remaining.values.flatten()
    }
    if (groups.isEmpty() && other.isEmpty()) return
    val heading = when (category) {
        "学堂" -> "课程与资源"
        "生活" -> "生活查询"
        "体育" -> "运动与场馆"
        "办事" -> "办事与记录"
        else -> category
    }
    Text(heading, Modifier.padding(top = Spacing.page, bottom = Spacing.related),
        color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    var expanded by rememberSaveable(category) { mutableStateOf<String?>(null) }
    LauncherCard {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth
            Column {
                groups.forEachIndexed { index, (group, items) ->
                    if (index > 0) GroupDivider()
                    val id = group.kinds.first()
                    val visible = expanded == id
                    GroupRow(group, items, width, visible, { expanded = if (visible) null else id }, open)
                }
                // Keep services introduced by a newer catalog reachable even before they have a group.
                other.forEachIndexed { index, item ->
                    if (index > 0 || groups.isNotEmpty()) GroupDivider()
                    OperationRow(item) { open(item) }
                }
            }
        }
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = .15f))
}

@Composable
private fun GroupRow(
    group: ServiceGroup, items: List<Operation>, width: Dp, expanded: Boolean,
    toggle: () -> Unit, open: (Operation) -> Unit
) {
    val look = LocalLook.current
    // A partial catalog must never turn the primary query shortcut into a write action.
    val primary = items.firstOrNull { !it.write }
    val shortcutKind = primary?.kind?.let(shortcuts::get)
    val shortcut = items.firstOrNull { it != primary && !it.write && it.kind == shortcutKind }
    val details = items.filterNot { it == primary || it == shortcut ||
        // The directory already switches between both views in place.
        (primary?.kind == "teachers" && it.kind == "departments" && !it.write)
    }
    val more = details.isNotEmpty()
    val action = (if (expanded) "收起" else "展开") + group.title
    // Reserve a full title, at least seven Chinese characters for the subtitle,
    // and a separate expansion target. On small screens the shortcut gets its own row.
    val sideBySide = shortcut != null && with(LocalDensity.current) {
        // Android 14 scales body text and large display text differently.
        val title = maxOf(16.sp.toDp() * group.title.length, 13.sp.toDp() * 7)
        val link = 13.sp.toDp() * shortcut.title.length + Spacing.action
        val trailing = if (more) 52.dp else Spacing.content
        width >= 64.dp + title + link + trailing
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(rowShape).clickable(
            role = Role.Button, onClickLabel = primary?.title ?: action
        ) { if (primary != null) open(primary) else toggle() }
            .padding(start = Spacing.page, top = Spacing.content, bottom = Spacing.content),
            horizontalArrangement = Arrangement.spacedBy(Spacing.content),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).then(if (look.glass) Modifier.skinPill(cellShape)
                else Modifier.background(look.mist, cellShape)), contentAlignment = Alignment.Center) {
                Icon(serviceSymbol(group.kinds.first()), null, Modifier.size(21.dp), tint = look.accent)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.caption)) {
                Text(group.title, fontWeight = FontWeight.SemiBold)
                Text(group.hint, fontSize = 13.sp, color = look.mutedColor)
            }
            if (!more && !sideBySide) Icon(Icons.Rounded.ChevronRight, null, Modifier.padding(end = Spacing.page),
                tint = look.mutedColor)
        }
        if (sideBySide) {
            LauncherTextButton({ open(shortcut) }, Modifier.padding(end = if (more) 0.dp else Spacing.content)) {
                Text(shortcut.title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (more) LauncherIconButton(toggle, Modifier.padding(end = Spacing.caption)) {
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                action, tint = if (expanded) look.accent else look.mutedColor)
        }
    }
    if (shortcut != null && !sideBySide) {
        LauncherTextButton({ open(shortcut) }, Modifier.padding(start = 54.dp, end = Spacing.page)) {
            Text(shortcut.title)
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(17.dp))
        }
    }
    if (expanded && more) {
        Column(Modifier.fillMaxWidth().padding(start = Spacing.page, end = Spacing.page, bottom = Spacing.page)
            .background(look.mist.copy(alpha = .65f), rowShape)) {
            details.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = Spacing.page),
                    color = look.mutedColor.copy(alpha = .12f))
                Row(Modifier.fillMaxWidth().clip(rowShape).clickable(role = Role.Button) { open(item) }
                    .heightIn(min = 48.dp).padding(horizontal = Spacing.page, vertical = Spacing.related),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.related),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, fontWeight = FontWeight.Medium)
                        if (item.write && item.hint.isNotBlank()) Text(item.hint,
                            fontSize = 12.sp, color = look.mutedColor)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = look.mutedColor)
                }
            }
        }
    }
}
