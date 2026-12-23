package cn.xjtu.launcher.design

import androidx.compose.ui.graphics.Color
import java.time.LocalDate

internal const val AUTO_SEASON = -2
internal const val NO_SEASON = -1

// Beijing civil dates for 立春、立夏、立秋、立冬 from review-17-hd.
internal fun seasonAt(date: LocalDate): Int {
    val starts = when (date.year) {
        2025, 2029 -> intArrayOf(203, 505, 807, 1107)
        2026, 2028, 2030, 2032 -> intArrayOf(204, 505, 807, 1107)
        2027, 2031 -> intArrayOf(204, 506, 808, 1107)
        else -> return NO_SEASON
    }
    val today = date.monthValue * 100 + date.dayOfMonth
    return (starts.count { it <= today } + 3) % 4
}

internal data class Palette(val accent: Color, val sky: Color, val petal: Color)

internal val palettes = listOf(
    Palette(launcherBlue, Color(0xffeff3f8), Color(0xffbedaff)),
    Palette(Color(0xffad3e64), Color(0xffffe1e9), Color(0xffff95b6)),
    Palette(Color(0xff09735d), Color(0xffd6f4e6), Color(0xff6fd4b4)),
    Palette(Color(0xffb64425), Color(0xffffe5cd), Color(0xffffa269)),
    Palette(Color(0xff206899), Color(0xffdbeefe), Color(0xff8fc8fb))
)
