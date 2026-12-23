package cn.xjtu.launcher.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.max
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Draw only. The original control retains its full hit area, semantics and gestures.
internal data class PressFeedback(
    val color: Color = launcherBlue,
    val scale: Float = .98f,
    val shape: Shape? = null,
    val visualHeight: Dp? = null,
    val visualWidth: Dp? = null,
    val top: Dp? = null
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        FeedbackNode(interactionSource, this)
}

private class FeedbackNode(
    private val source: InteractionSource,
    private val style: PressFeedback
) : Modifier.Node(), DrawModifierNode {
    private var zoom = Animatable(1f)
    private var opacity = Animatable(0f)
    private val spread = Animatable(0f)
    private var origin by mutableStateOf(Offset.Unspecified)
    private var focused by mutableStateOf(false)
    private var hovered by mutableStateOf(false)
    private var active: PressInteraction.Press? = null
    private var wave: Job? = null
    private var fade: Job? = null

    override fun onDetach() {
        // A lazy list may reuse the node for a different item after a cancelled press.
        active = null
        focused = false
        hovered = false
        zoom = Animatable(1f)
        opacity = Animatable(0f)
    }

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> {
                        active = event
                        origin = event.pressPosition
                        fade?.cancel()
                        wave?.cancel()
                        wave = launch {
                            spread.snapTo(0f)
                            spread.animateTo(1f, tween(spreadMillis))
                        }
                        fade = launch {
                            opacity.snapTo(1f)
                            zoom.animateTo(style.scale, tween(pressMillis))
                        }
                    }
                    is PressInteraction.Release -> release(event.press, false)
                    is PressInteraction.Cancel -> release(event.press, true)
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                    is HoverInteraction.Enter -> hovered = true
                    is HoverInteraction.Exit -> hovered = false
                }
            }
        }
    }

    private fun release(press: PressInteraction.Press, cancel: Boolean) {
        if (active !== press) return
        active = null
        fade?.cancel()
        if (cancel) wave?.cancel()
        fade = coroutineScope.launch {
            launch { zoom.animateTo(1f, spring(.78f, 550f)) }
            if (!cancel) opacity.snapTo(1f)
            opacity.animateTo(0f, tween(if (cancel) cancelMillis else releaseMillis))
        }
    }

    override fun ContentDrawScope.draw() {
        if (zoom.value == 1f && opacity.value == 0f && !focused && !hovered) {
            drawContent()
            return
        }
        scale(zoom.value) {
            this@draw.drawContent()
            val strength = opacity.value
            if (strength == 0f && !focused && !hovered) return@scale
            // Material controls reserve 48dp for accessibility even with a smaller surface.
            val compact = size.height <= 48.dp.toPx() || style.visualWidth != null
            val h = if (compact) minOf(style.visualHeight?.toPx() ?: size.height, size.height) else size.height
            val w = minOf(size.width, style.visualWidth?.toPx() ?: size.width)
            val bounds = Size(w, h)
            val inset = Offset((size.width - w) / 2, style.top?.toPx() ?: (size.height - h) / 2)
            translate(inset.x, inset.y) {
                val outline = style.shape?.createOutline(bounds, layoutDirection, this)
                    ?: Outline.Rectangle(androidx.compose.ui.geometry.Rect(Offset.Zero, bounds))
                if (focused || hovered) drawOutline(outline, style.color.copy(alpha = if (focused) .14f else .07f))
                if (strength > 0f) {
                    val local = if (origin.isSpecified) origin - inset else Offset(w / 2, h / 2)
                    val point = Offset(local.x.coerceIn(0f, w), local.y.coerceIn(0f, h))
                    val reach = hypot(max(point.x, w - point.x), max(point.y, h - point.y))
                    val brush = Brush.radialGradient(
                        listOf(style.color.copy(alpha = .22f), style.color.copy(alpha = .10f), style.color.copy(alpha = 0f)),
                        center = point, radius = max(1f, reach * (.12f + spread.value * 1.12f))
                    )
                    drawOutline(outline, brush, alpha = strength)
                }
            }
        }
    }
}
