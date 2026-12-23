package cn.xjtu.launcher.feature.home

import androidx.compose.runtime.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.PopupPositionProvider

internal data class AgendaPlacement(val offset: IntOffset, val below: Boolean, val tip: Int)

internal fun placeAgenda(
    anchor: IntRect, window: IntSize, popup: IntSize, density: Density, avoidTop: Int
): AgendaPlacement = with(density) {
    val margin = 14.dp.roundToPx()
    val gap = 4.dp.roundToPx() // plus the 8 dp arrow inside the popup
    val mid = anchor.center.x
    val edge = minOf(margin, ((window.width - popup.width) / 2).coerceAtLeast(0))
    val left = (mid - popup.width / 2).coerceIn(edge, (window.width - popup.width - edge).coerceAtLeast(edge))
    val up = anchor.top - gap
    val down = window.height - anchor.bottom - gap
    val below = up - popup.height < maxOf(margin, avoidTop) && down > up
    val y = if (below) anchor.bottom + gap else up - popup.height
    val radius = minOf(21.dp.roundToPx(), popup.width / 2)
    AgendaPlacement(IntOffset(left, y.coerceIn(0, (window.height - popup.height).coerceAtLeast(0))),
        below, (mid - left).coerceIn(radius, popup.width - radius))
}

internal class AgendaPosition(private val density: Density, private val avoidTop: Int) : PopupPositionProvider {
    var placement by mutableStateOf(AgendaPlacement(IntOffset.Zero, false, 0))
        private set

    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize
    ): IntOffset {
        placement = placeAgenda(anchorBounds, windowSize, popupContentSize, density, avoidTop)
        return placement.offset
    }
}
