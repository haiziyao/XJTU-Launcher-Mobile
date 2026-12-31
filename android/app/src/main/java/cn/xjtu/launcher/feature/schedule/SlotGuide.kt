package cn.xjtu.launcher.feature.schedule

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.guides.guideTarget
import java.time.LocalDate

internal data class SlotGuide(val id: String, val day: LocalDate, val period: Int)

internal fun Modifier.slotGuide(guide: SlotGuide?, day: LocalDate, period: Int): Modifier =
    if (guide != null && guide.day == day && guide.period == period) guideTarget(guide.id) else this

private fun ScrollState.containsCell(start: Int, size: Int) =
    start >= value && start + size <= value + viewportSize

// Select one real click target in row-major order. Scroll offsets are read only
// at rest; GuideHost measures the cell itself, never a reconstructed screen rect.
@Composable
internal fun rememberSlotGuide(
    id: String?, monday: LocalDate, days: Int, rows: List<IntRange>,
    courses: Map<LocalDate, List<Course>>, chosen: Set<Pair<LocalDate, Int>>,
    vertical: ScrollState?, horizontal: ScrollState?, header: Dp, height: Dp, width: Dp
): SlotGuide? {
    if (id == null || vertical == null) return null
    val density = LocalDensity.current
    val top = with(density) { header.roundToPx() }
    val h = with(density) { height.roundToPx() }
    val w = with(density) { width.roundToPx() }
    return remember(id, monday, days, rows, courses, chosen, vertical, horizontal, top, h, w) {
        derivedStateOf {
            if (vertical.isScrollInProgress || horizontal?.isScrollInProgress == true) return@derivedStateOf null
            for ((row, periods) in rows.withIndex()) {
                if (!vertical.containsCell(top + row * h, h)) continue
                for (column in 0 until days) {
                    if (horizontal != null && !horizontal.containsCell(column * w, w)) continue
                    val day = monday.plusDays(column.toLong())
                    if (courses[day].orEmpty().any { it.start <= periods.last && it.end >= periods.first }) continue
                    if (periods.any { (day to it) in chosen }) continue
                    return@derivedStateOf SlotGuide(id, day, periods.first)
                }
            }
            null
        }
    }.value
}
