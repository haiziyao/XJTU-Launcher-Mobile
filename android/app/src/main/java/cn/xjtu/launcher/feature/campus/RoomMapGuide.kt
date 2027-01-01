package cn.xjtu.launcher.feature.campus

import android.webkit.WebView
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import cn.xjtu.launcher.guides.GuideHistory
import cn.xjtu.launcher.guides.LocalGuideActive
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import kotlin.coroutines.resume

private const val GUIDE_ID = "spaces.rooms.map.1"

// Read only the normalized bounds of a visible, tappable pin on the packaged map.
// No native interface, HTML, room data or generated click crosses this boundary.
private const val PIN_BOUNDS = """
    (allowFallback => {
        if (location.href !== '$ROOM_ORIGIN' || document.hidden || document.querySelector('dialog[open]')) return false;
        const map = document.querySelector('#app[data-mode="campus"][data-list="campus"] #map:not([hidden])');
        if (!map || !innerWidth || !innerHeight) return null;
        const clip = map.getBoundingClientRect();
        let main = null, other = null;
        for (const pin of map.querySelectorAll('#pins > button.pin.building[data-status="available"]:not([hidden]):enabled')) {
            const op = pin.dataset.op;
            if (!op || !op.startsWith('pick:') || (!allowFallback && op !== 'pick:W06')) continue;
            const count = pin.querySelector('b');
            if (!count || !/^\s*[1-9]\d*\s*间\s*$/.test(count.textContent)) continue;
            const r = pin.getBoundingClientRect();
            if (!r.width || !r.height || r.left < Math.max(0,clip.left) || r.top < Math.max(0,clip.top) ||
                r.right > Math.min(innerWidth,clip.right) || r.bottom > Math.min(innerHeight,clip.bottom)) continue;
            const hit = document.elementFromPoint(r.left + r.width/2, r.top + r.height/2);
            if (!hit || !pin.contains(hit)) continue;
            const bounds = [r.left/innerWidth, r.top/innerHeight, r.right/innerWidth, r.bottom/innerHeight];
            if (op === 'pick:W06') return bounds;
            if (op.startsWith('pick:M0') && !main) main = bounds;
            if (!other) other = bounds;
        }
        return main || other;
    })
"""

private fun pinRect(value: String?): Rect? = runCatching {
    val a = JSONArray(value ?: return null)
    if (a.length() != 4) return null
    val p = FloatArray(4) { a.getDouble(it).toFloat() }
    if (p.any { it !in 0f..1f }) return null
    Rect(p[0], p[1], p[2], p[3]).takeUnless { it.isEmpty }
}.getOrNull()

@Composable
internal fun roomMapGuide(view: WebView?): Modifier {
    if (view == null) return Modifier
    val history = remember(view) { GuideHistory.open(view.context.applicationContext) }
    var stopped by remember(view) { mutableStateOf(false) }
    if (stopped || (!LocalGuideActive.current && history.seen(GUIDE_ID))) return Modifier
    var bounds by remember(view) { mutableStateOf<Rect?>(null) }
    LaunchedEffect(view) {
        // Prefer the west building while the first batch arrives. Keep rechecking
        // during the guide's opening delay, without polling for the page lifetime.
        withTimeoutOrNull(4200L) {
            repeat(20) { attempt ->
                if (!view.isAttachedToWindow || view.url != ROOM_ORIGIN) {
                    stopped = true
                    return@withTimeoutOrNull
                }
                val value = suspendCancellableCoroutine<String?> { reply ->
                    view.evaluateJavascript("$PIN_BOUNDS(${attempt >= 6})") { result ->
                        if (reply.isActive) reply.resume(result)
                    }
                }
                if (!view.isAttachedToWindow || view.url != ROOM_ORIGIN || value == "false") {
                    stopped = true
                    return@withTimeoutOrNull
                }
                bounds = pinRect(value)
                delay(200L)
            }
        }
        if (bounds == null) stopped = true
    }
    // A tap can open a native WebView dialog and a drag can move every pin.
    // Retire the hint without consuming any event or repositioning the map.
    var size by remember(view) { mutableStateOf(IntSize.Zero) }
    val guard = Modifier.onSizeChanged {
        if (size != IntSize.Zero && it != size) stopped = true
        size = it
    }.pointerInput(view) {
        awaitPointerEventScope { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial) }
        stopped = true
    }
    return bounds?.let { guard.guideTarget(GUIDE_ID, it) } ?: guard
}
