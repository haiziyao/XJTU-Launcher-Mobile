package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.design.Spacing
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.profileMuted
import java.time.LocalDate
import org.json.JSONObject

internal val LocalServiceMenu = staticCompositionLocalOf<List<Operation>> { emptyList() }

// Detail links that depend on a particular record belong to that record's result card.
private fun ServiceGroup.nextQueries(current: String): List<String> = when (kinds.first()) {
    "courses" -> listOf("courses")
    "drive" -> listOf("drive", "storage", "textbooks")
    "balance" -> listOf("transactions", "balance", "coupons")
    "busLines", "teachers" -> kinds
    "venueProjects" -> listOf("venueProjects", "venueOrders", "venueRestrictions")
    "fitnessPlans" -> when (current) {
        "fitnessReport", "fitnessItem", "vision" -> listOf("fitnessReport", "vision", "fitnessYears")
        "fitnessDates", "fitnessSlots", "fitnessBooking", "fitnessClass" -> listOf("fitnessTips", "fitnessPlans")
        else -> listOf("fitnessPlans", "fitnessYears", "fitnessNotices")
    }
    "runningTerms" -> when (current) {
        "runningScore", "runningRecords" -> listOf("runningRecords", "runningScore", "runningRules")
        else -> listOf("runningTerms", "runningRules")
    }
    "sportsStudent" -> listOf("sportsGrades", "sportsStudent")
    "sportsEvents" -> listOf("sportsEvents", "myEvents")
    "tasks" -> listOf("tasks", "agenda", "taskCounts")
    "messages" -> listOf("messages", "history", "unread")
    "myServices" -> listOf("myServices", "reservations", "categories")
    "leavePreview" -> listOf("leavePreview", "leaveHistory", "leaveWindow")
    else -> emptyList()
}

private val runTermQueries = setOf("runningScore", "runningRecords")
private val fitnessYearQueries = setOf("fitnessReport", "fitnessItem", "vision")
private val busQueries = setOf("busLines", "busBookings")

// Whitelist the shared time filters. Pages, record IDs and all write fields start fresh.
private fun relatedFilters(from: Operation, to: Operation, values: Map<String, String>): JSONObject {
    val params = JSONObject()
    if (from.write || to.write || from.group != to.group) return params
    val key = when {
        from.kind in runTermQueries && to.kind in runTermQueries -> "term"
        from.kind in fitnessYearQueries && to.kind in fitnessYearQueries -> "year"
        from.kind in busQueries && to.kind in busQueries -> "date"
        else -> return params
    }
    // The current booking history accepts a page only, never a date.
    if (from.fields.none { it.optString("key") == key } || to.fields.none { it.optString("key") == key }) return params
    val value = values[key]?.trim()?.takeIf { it.isNotEmpty() } ?: return params
    if (key == "date" && runCatching { LocalDate.parse(value) }.isFailure) return params
    return params.put(key, value)
}

@Composable
internal fun RelatedServices(
    item: Operation,
    values: Map<String, String>,
    open: (String, JSONObject) -> Unit,
    runningTermLabel: String = ""
) {
    if (item.write) return
    val group = serviceGroups.firstOrNull { item.kind in it.kinds } ?: return
    val menu = LocalServiceMenu.current
    val (next, more) = remember(menu, item.kind) {
        val entries = group.kinds.filterNot { it == item.kind }.mapNotNull { kind ->
            menu.firstOrNull { it.kind == kind && it.group == item.group }
        }.associateBy { it.kind }
        // Drive reports its own usage. Keep a standalone shortcut only for partial catalogs.
        val others = if (item.kind == "drive" || "drive" in entries) entries - "driveUsage" else entries
        val primary = group.nextQueries(item.kind).mapNotNull { others[it] }.filterNot { it.write }.take(2)
        primary to (others.values - primary)
    }
    if (next.isEmpty() && more.isEmpty()) return

    var expanded by rememberSaveable(item.kind) { mutableStateOf(false) }
    @Composable fun RelatedLink(other: Operation) {
        val params = relatedFilters(item, other, values)
        // Carry only the local caption of a term already shared by these two reads.
        // Actions such as the term-independent exemption never receive either field.
        val hint = if (params.has("term") && runningTermLabel.isNotBlank()) {
            params.put("_sportsTitle", runningTermLabel)
            runningTermLabel
        } else other.hint
        OperationRow(other, hint) { open(other.kind, JSONObject(params.toString())) }
    }
    LauncherCard {
        Column {
            next.forEachIndexed { index, other ->
                if (index > 0) RelatedDivider()
                RelatedLink(other)
            }
            if (more.isEmpty()) return@Column
            if (next.isNotEmpty()) RelatedDivider()
            Row(
                Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                    .heightIn(min = 52.dp).padding(horizontal = Spacing.page, vertical = Spacing.related),
                horizontalArrangement = Arrangement.spacedBy(Spacing.related),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (next.isEmpty()) group.title + " · 相关服务" else "更多相关服务",
                    Modifier.weight(1f), fontWeight = FontWeight.Medium)
                Text("${more.size} 项", color = profileMuted, fontSize = 13.sp)
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null, tint = profileMuted)
            }
            if (expanded) more.forEach { other ->
                RelatedDivider()
                RelatedLink(other)
            }
        }
    }
}

@Composable
private fun RelatedDivider() {
    HorizontalDivider(Modifier.padding(horizontal = Spacing.page), color = profileMuted.copy(alpha = .12f))
}
