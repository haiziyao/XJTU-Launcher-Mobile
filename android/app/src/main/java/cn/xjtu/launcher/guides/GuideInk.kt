package cn.xjtu.launcher.guides

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

private inline fun DrawScope.ink(color: Color, width: Float, opacity: Float, trace: Path.() -> Unit) {
    drawPath(
        Path().apply(trace), color, alpha = opacity,
        style = Stroke(width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

internal fun DrawScope.drawGuideInk(target: Rect, card: Rect, color: Color) {
    val d = density
    val ring = target.inflate(4f * d).intersect(Rect(2f * d, 2f * d, size.width - 2f * d, size.height - 2f * d))
    if (target.isEmpty || min(ring.width, ring.height) < 10f * d) return

    // A lighter return stroke crosses the first one. Fixed offsets keep both still on redraw.
    for (pass in 0..1) {
        val shift = pass * d
        val l = ring.left + shift
        val t = ring.top - shift
        val r = ring.right - .6f * shift
        val b = ring.bottom + .8f * shift
        val radius = min(15f * d, min(r - l, b - t) * .34f)
        val k = .44f * radius
        val x = ring.center.x
        val y = ring.center.y
        val drift = d - 2f * shift
        ink(color, if (pass == 0) 1.65f else 1f, if (pass == 0) .94f else .48f) {
            moveTo(x - .3f * radius, t + drift)
            cubicTo(x, t - drift, r - radius, t, r - radius, t)
            cubicTo(r - k, t, r + drift, t + k, r, t + radius)
            cubicTo(r - drift, y, r + drift, y, r, b - radius)
            cubicTo(r, b - k, r - k, b, r - radius, b)
            cubicTo(x, b + drift, x, b - drift, l + radius, b)
            cubicTo(l + k, b, l - drift, b - k, l, b - radius)
            cubicTo(l + drift, y, l - drift, y, l, t + radius)
            cubicTo(l, t + k, l + k, t, l + radius, t)
            cubicTo(l + radius, t, x, t + drift, x + .65f * radius, t - drift)
        }
    }
    if (card.isEmpty) return

    // Work along the widest clear strip between the two rectangles. The entire curve
    // stays in this strip, including when the card is beside the target in landscape.
    val gapX = max(ring.left - card.right, card.left - ring.right)
    val gapY = max(ring.top - card.bottom, card.top - ring.bottom)
    val vertical = gapY >= gapX
    val length = max(gapX, gapY) - 10f * d
    if (length < 17f * d) return
    val forward = if (vertical) ring.top > card.bottom else ring.left > card.right
    val sign = if (forward) 1f else -1f
    val edge = if (vertical) {
        if (forward) card.bottom else card.top
    } else {
        if (forward) card.right else card.left
    }
    val middle = if (vertical) card.center.x else card.center.y
    val extent = if (vertical) card.width else card.height
    val aim = if (vertical) ring.center.x else ring.center.y
    val reach = if (vertical) ring.width else ring.height
    val end = middle.coerceIn(aim - reach * .2f, aim + reach * .2f)
    val side = if (end >= middle) -1f else 1f
    val limit = max(0f, extent * .5f - 24f * d)
    val start = (end + side * min(38f * d, length * .6f))
        .coerceIn(middle - limit, middle + limit)
    fun point(along: Float, across: Float): Offset {
        val axis = edge + sign * (4f * d + along)
        return if (vertical) Offset(across, axis) else Offset(axis, across)
    }
    val tail = point(0f, start)
    val tip = point(length, end)
    val a = point(length * .52f, start)
    val b = point(length * .28f, end)
    val head = min(9f * d, length * .35f)
    val left = point(length - head, end - head * .56f)
    val right = point(length - head * .85f, end + head * .61f)
    ink(color, 1.7f, .96f) {
        moveTo(tail.x, tail.y)
        cubicTo(a.x, a.y, b.x, b.y, tip.x, tip.y)
        moveTo(left.x, left.y)
        lineTo(tip.x, tip.y)
        lineTo(right.x, right.y)
    }
}

internal fun DrawScope.drawGuideUnderline(color: Color) {
    val d = density
    val w = size.width
    val y = size.height * .5f
    val h = min(2.5f * d, y)
    if (w < 6f * d || h < d) return
    ink(color, 1.65f, .92f) {
        moveTo(d, y + h * .46f)
        cubicTo(w * .28f, y - h * .8f, w * .67f, y - h * .38f, w - d, y + h * .12f)
    }
    ink(color, 1f, .46f) {
        moveTo(w * .23f, y + h * .54f)
        cubicTo(w * .47f, y + h * .08f, w * .72f, y, w * .91f, y + h * .52f)
    }
}
