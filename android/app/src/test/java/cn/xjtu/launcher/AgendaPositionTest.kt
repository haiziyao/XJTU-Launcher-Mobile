package cn.xjtu.launcher

import androidx.compose.ui.unit.*
import cn.xjtu.launcher.feature.home.placeAgenda
import org.junit.Assert.*
import org.junit.Test

class AgendaPositionTest {
    @Test fun flipsNearTabsAndKeepsTipOnDayAcrossScreenWidths() {
        for (width in listOf(320, 340, 360, 390, 430)) {
            for (scale in listOf(1, 3)) {
                val screen = IntSize(width * scale, 740 * scale)
                val bubble = IntSize(252 * scale, 148 * scale)
                for (col in 0..6) for (row in 0..5) {
                    val x = (24 + (width - 48) * col / 7) * scale
                    val y = (244 + row * 44) * scale
                    val day = IntRect(x, y, x + (width - 48) * scale / 7, y + 44 * scale)
                    val pos = placeAgenda(day, screen, bubble, Density(scale.toFloat()), 165 * scale)
                    assertEquals(day.center.x, pos.offset.x + pos.tip)
                    assertTrue(pos.offset.x >= 14 * scale)
                    assertTrue(pos.offset.x + bubble.width <= screen.width - 14 * scale)
                    if (row == 0) assertTrue(pos.below)
                    if (row == 5) assertFalse(pos.below)
                    assertTrue(pos.offset.y >= day.bottom || pos.offset.y + bubble.height <= day.top)
                }
            }
        }
    }
}
