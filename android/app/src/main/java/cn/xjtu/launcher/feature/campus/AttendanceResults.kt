package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.design.*
import org.json.JSONObject

internal data class AttendancePreview(
    val title: String, val status: String? = null, val whenLabel: String = "", val place: String = ""
) {
    // The school may return an opaque status code. Never infer absence from a missing punch.
    val flagged get() = status in setOf("缺勤", "旷课", "缺课", "迟到", "早退", "异常", "无效")
}

// The school API mixes Chinese and English status labels. Normalize only
// unambiguous codes; unknown values stay visible instead of being guessed.
internal fun normalizeAttendanceStatus(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when (value.uppercase().replace('-', '_').replace(' ', '_')) {
        "NORMAL", "PRESENT", "ATTEND", "ATTENDANCE" -> "正常"
        "ABSENT", "ABSENCE", "ABSENTEEISM", "TRUANCY" -> "缺勤"
        "LATE" -> "迟到"
        "EARLY_LEAVE", "EARLYLEAVE" -> "早退"
        "LEAVE", "EXCUSED" -> "请假"
        "INVALID" -> "无效"
        "ABNORMAL" -> "异常"
        else -> value
    }
}

private val pageFields = mapOf("page" to "页码", "page_size" to "每页条数", "total" to "总数")
private val courseFields = mapOf(
    "id" to "编号", "date" to "日期", "course" to "课程", "start" to "开始", "end" to "结束",
    "week" to "周次", "place" to "地点", "teacher" to "教师", "status" to "状态"
)
private val punchFields = mapOf("id" to "编号", "time" to "时间", "place" to "地点", "valid" to "有效")

private fun JSONObject.field(key: String) = (opt(key) as? String)?.takeIf { it.isNotBlank() }

// Each card must belong to its typed row. Titles alone are
// ambiguous when the same course meets twice, so verify each card's fields too.
private fun JSONObject.matchesCard(card: JSONObject, labels: Map<String, String>, titleKey: String? = null): Boolean {
    if (card.opt("title") != titleKey?.let { field(it) }.orEmpty() || card.optJSONArray("links") == null) return false
    val lines = mutableListOf<String>()
    for (key in keys()) {
        if (key == "rows" && titleKey == null) continue
        val label = labels[key] ?: return false
        if (isNull(key) || key == titleKey) continue
        val value = opt(key)
        val text = when {
            titleKey == null && value is Number -> value.toString()
            key == "valid" && value is Boolean -> if (value) "是" else "否"
            key != "valid" && titleKey != null && value is String -> value
            else -> return false
        }
        if (text.isNotEmpty()) lines.add("$label  $text")
    }
    val presented = (card.optString("text").lines() + card.optString("reference").lines()).filter { it.isNotEmpty() }
    return lines.sorted() == presented.sorted()
}

// Older previews supplied one extra page summary. Strip it only after an
// exact match. Never shift a date, punch or status onto the following record.
internal fun attendanceCards(data: JSONObject?, cards: List<JSONObject>): List<JSONObject> {
    val rows = data?.optJSONArray("rows") ?: return cards
    return if (cards.size == rows.length() + 1 && data.matchesCard(cards.first(), pageFields)
        && cards.first().getJSONArray("links").length() == 0) cards.drop(1) else cards
}

internal fun attendancePreviews(kind: String, data: JSONObject?, cards: List<JSONObject>): List<AttendancePreview>? {
    if (data == null || kind !in setOf("attendance", "punches")) return null
    val rows = data.optJSONArray("rows") ?: return null
    if (cards.size != rows.length() || data.optInt("page") < 1 || data.optInt("page_size") < 1) return null
    val results = mutableListOf<AttendancePreview>()
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: return null
        val card = cards[index]
        val place = row.field("place") ?: "地点未提供"
        if (kind == "punches") {
            val time = row.field("time") ?: return null
            if (!row.matchesCard(card, punchFields, "time")) return null
            val status = when (row.opt("valid")) {
                true -> "有效"
                false -> "无效"
                else -> "有效性未知"
            }
            results.add(AttendancePreview(time, status, place = place))
        } else {
            val date = row.field("date") ?: return null
            val course = row.field("course")
            if (!row.matchesCard(card, courseFields, if (course == null) "date" else "course")) return null
            val start = row.field("start")
            val end = row.field("end")
            val period = when {
                start == null && end == null -> "节次未提供"
                start == null -> "至第 $end 节"
                end == null -> "从第 $start 节起"
                start == end -> "第 $start 节"
                else -> "第 $start–$end 节"
            }
            val timing = listOfNotNull(date, row.field("week")?.let { "第 $it 周" }, period).joinToString(" · ")
            val location = listOfNotNull(place, row.field("teacher")).joinToString(" · ")
            results.add(
                AttendancePreview(
                    course ?: "课程名未提供",
                    normalizeAttendanceStatus(row.field("status")) ?: "状态未提供",
                    timing,
                    location
                )
            )
        }
    }
    return results
}

@Composable
internal fun AttendanceResult(row: AttendancePreview, original: @Composable () -> Unit) {
    val look = LocalLook.current
    var expanded by remember(row) { mutableStateOf(false) }
    Column {
        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
            .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.caption)) {
            Row(Modifier.heightIn(min = 26.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(row.title, Modifier.weight(1f), color = profileInk,
                    fontSize = 16.sp, fontWeight = FontWeight.Bold)
                row.status?.let { status ->
                    val tone = when {
                        status == "出勤" || status == "正常" || status == "有效" -> if (look.dark) Color(0xff65e3bd) else Color(0xff006854)
                        row.flagged -> if (look.dark) Color(0xffffc16f) else Color(0xff924305)
                        else -> profileMuted
                    }
                    Text(status, Modifier.widthIn(max = 110.dp).background(lerp(look.surface, tone, .12f), cellShape)
                        .padding(horizontal = 9.dp, vertical = 3.dp), color = tone, fontSize = 13.sp,
                        lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                }
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    if (expanded) "收起原始记录" else "展开原始记录", Modifier.size(20.dp), tint = profileMuted)
            }
            if (row.whenLabel.isNotEmpty()) Text(row.whenLabel, color = look.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (row.place.isNotEmpty()) Text(row.place, color = profileMuted, fontSize = 14.sp)
        }
        if (expanded) {
            HorizontalDivider(color = profileMuted.copy(alpha = .14f))
            original()
        }
    }
}
