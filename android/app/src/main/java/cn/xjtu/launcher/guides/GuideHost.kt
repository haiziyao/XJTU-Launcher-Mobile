package cn.xjtu.launcher.guides

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

// IDs belong to individual instructions, not app releases. Append a new ID for
// a new interaction. Keep IDs stable for wording, translation and layout changes.
internal data class GuideTip(val id: String, val page: String, val title: String, val text: String)
internal val guideCatalog = homeGuides + scheduleGuides + communityGuides + campusGuides +
    spaceGuides + academicGuides + lifeGuides + serviceGuides + profileGuides + updateGuides

private data class Anchor(val id: String, val bounds: Rect)
private class GuideTargets {
    val blockers = mutableStateMapOf<Any, Boolean>()
    val anchors = mutableStateMapOf<Any, Anchor>()
}
private val LocalTargets = staticCompositionLocalOf<GuideTargets?> { null }

internal val LocalGuideActive = compositionLocalOf { false }

// Keep overlays such as the calendar balloon readable, including pinned popups.
@Composable
internal fun PauseGuides() {
    val registry = LocalTargets.current ?: return
    DisposableEffect(registry) {
        val token = Any()
        registry.blockers[token] = true
        onDispose { registry.blockers.remove(token) }
    }
}

// A token per composition prevents an outgoing Crossfade from removing the new target.
// A native container may expose a smaller target measured inside its content.
// Fractions are relative to the container's full (unclipped) layout size.
internal fun Modifier.guideTarget(id: String, normalizedBounds: Rect? = null): Modifier = composed {
    val registry = LocalTargets.current ?: return@composed Modifier
    val token = remember(id, registry) { Any() }
    DisposableEffect(token) { onDispose { registry.anchors.remove(token) } }
    Modifier.onGloballyPositioned { layout ->
        val origin = layout.positionInRoot()
        val width = layout.size.width
        val height = layout.size.height
        val r = normalizedBounds ?: Rect(0f, 0f, 1f, 1f)
        val requested = Rect(r.left * width, r.top * height, r.right * width, r.bottom * height).translate(origin)
        val rect = requested.intersect(layout.boundsInRoot())
        if (rect.isEmpty || rect.width < requested.width * .55f || rect.height < requested.height * .55f)
            registry.anchors.remove(token)
        else registry.anchors[token] = Anchor(id, rect)
    }
}

@Composable
internal fun GuideHost(enabled: Boolean, content: @Composable () -> Unit) {
    val targets = remember { GuideTargets() }
    val context = LocalContext.current.applicationContext
    val history = remember(context) { GuideHistory.open(context) }
    val visible by remember { derivedStateOf { targets.anchors.values.map { it.id }.toSet() } }
    var steps by remember { mutableStateOf(emptyList<GuideTip>()) }
    var cursor by remember { mutableIntStateOf(0) }
    val allowed = enabled && targets.blockers.isEmpty()
    // Re-layout while the keyboard, window or grid moves must not restart the tour.
    LaunchedEffect(allowed, visible) {
        if (!allowed || steps.getOrNull(cursor)?.id !in visible) {
            steps = emptyList()
            cursor = 0
        }
        if (!allowed || steps.isNotEmpty() || visible.isEmpty()) return@LaunchedEffect
        val pending = guideCatalog.filter { it.id in visible && !history.seen(it.id) }
        val page = pending.firstOrNull()?.page ?: return@LaunchedEffect
        delay(680L)
        steps = pending.filter { it.page == page }
    }
    val tip = steps.getOrNull(cursor)?.takeIf { allowed && it.id in visible }
    val anchor = tip?.let { step -> targets.anchors.values.firstOrNull { it.id == step.id } }
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalTargets provides targets, LocalGuideActive provides (anchor != null)) {
            Box(if (anchor != null) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) {
                content()
            }
        }
        if (anchor != null) {
            val next = (cursor + 1 until steps.size).firstOrNull { steps[it].id in visible }
            fun advance(skip: Boolean) {
                val ids = if (skip) steps.drop(cursor).map { it.id }.filter { it in visible } else listOf(tip.id)
                history.markSeen(ids)
                if (skip || next == null) {
                    steps = emptyList()
                    cursor = 0
                } else cursor = next
            }
            BackHandler { advance(true) }
            GuideOverlay(tip, anchor.bounds, cursor, steps.size, next == null,
                onSkip = { advance(true) }, onNext = { advance(false) })
        }
    }
}

@Composable
private fun GuideOverlay(
    tip: GuideTip, bounds: Rect, index: Int, total: Int, last: Boolean,
    onSkip: () -> Unit, onNext: () -> Unit
) {
    val look = LocalLook.current
    val pen = Color(0xFFFFDB71)
    val density = LocalDensity.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        // Consume gestures on the scrim. A hint can never trigger an underlying booking.
        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
    })
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val margin = with(density) { 16.dp.toPx() }
        val safe = WindowInsets.safeDrawing
        val topMargin = margin + safe.getTop(density)
        val bottomMargin = margin + safe.getBottom(density)
        val gap = with(density) { 66.dp.toPx() }
        val target = bounds.translate(-origin).intersect(Rect(0f, 0f, w, h))
        val cw = cardSize.width.toFloat()
        val ch = cardSize.height.toFloat()
        val left = (w - cw) / 2
        val top = when {
            h - target.bottom >= ch + gap + bottomMargin -> target.bottom + gap
            target.top >= ch + gap + topMargin -> target.top - gap - ch
            target.center.y > h / 2 && target.height < h * .62f -> topMargin
            else -> h - ch - bottomMargin
        }.coerceIn(topMargin, (h - ch - bottomMargin).coerceAtLeast(topMargin))
        val card = Rect(left, top, left + cw, top + ch)
        Canvas(Modifier.fillMaxSize()) {
            val clip = Path().apply {
                addRoundRect(RoundRect(target.inflate(2.dp.toPx()), CornerRadius(14.dp.toPx())))
            }
            clipPath(clip, clipOp = ClipOp.Difference) { drawRect(Color.Black.copy(alpha = .65f)) }
            if (cw > 0 && ch > 0) drawGuideInk(target, card, pen)
        }
        Surface(
            modifier = Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                .width((maxWidth - 32.dp).coerceIn(1.dp, 356.dp))
                .heightIn(max = with(density) { (h - bottomMargin - topMargin).toDp().coerceAtLeast(1.dp) })
                .onSizeChanged { cardSize = it }
                .semantics { paneTitle = "使用教程"; liveRegion = LiveRegionMode.Polite },
            color = if (look.dark) Color(0xFF202020) else Color(0xFFFFFDF6),
            contentColor = look.inkColor, shape = RoundedCornerShape(23.dp), shadowElevation = 10.dp
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(key(tip.id) { rememberScrollState() })) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tip.page, color = look.accent, fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp, modifier = Modifier.weight(1f))
                        if (total > 1) Text("${index + 1} / $total", color = look.mutedColor, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(tip.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp)
                    Canvas(Modifier.width(70.dp).height(6.dp)) { drawGuideUnderline(if (look.dark) pen else Color(0xFFDF9624)) }
                    Spacer(Modifier.height(7.dp))
                    Text(tip.text, fontSize = 15.sp, lineHeight = 22.sp)
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    LauncherTextButton(onSkip) { Text("跳过", color = look.mutedColor) }
                    Spacer(Modifier.weight(1f))
                    LauncherButton(onNext) { Text(if (last) "知道了" else "下一步") }
                }
            }
        }
    }
}
