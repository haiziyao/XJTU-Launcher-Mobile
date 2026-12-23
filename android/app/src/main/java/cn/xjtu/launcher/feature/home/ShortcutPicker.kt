package cn.xjtu.launcher.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherTextButton
import kotlin.math.roundToInt

private val trayWidth = 76.dp
private val addTint = Color(0xff098c59)
private val removeTint = Color(0xffdb405c)

@Composable
internal fun ShortcutPicker(
    all: List<Shortcut>, selected: List<String>,
    change: (List<String>) -> Unit, done: () -> Unit,
) {
    val look = LocalLook.current
    val color = if (look.hasImage) look.foreground else profileInk
    var query by rememberSaveable { mutableStateOf("") }
    val byId = remember(all) { all.associateBy { it.id } }
    val pins = selected.distinct().mapNotNull { byId[it] }
    val ids = pins.map { it.id }
    fun matches(item: Shortcut) = listOf(item.id, item.name, item.keywords)
        .any { it.contains(query.trim(), ignoreCase = true) }
    val available = all.filter { it.id !in ids && matches(it) }
    val catalog = rememberScrollState()
    val tray = rememberScrollState()
    val density = LocalDensity.current
    val width = with(density) { trayWidth.roundToPx() }
    val edge = with(density) { 32.dp.toPx() }
    var root by remember { mutableStateOf(Offset.Zero) }
    var upper by remember { mutableStateOf(Rect.Zero) }
    var lower by remember { mutableStateOf(Rect.Zero) }
    var dragged by remember { mutableStateOf<Shortcut?>(null) }
    var point by remember { mutableStateOf(Offset.Zero) }
    var reveal by remember { mutableStateOf<String?>(null) }

    // Use the original row indices until drop, even when moving an existing pin.
    fun target(): Int? = when {
        dragged == null -> null
        lower.contains(point) -> ((point.x - lower.left + tray.value) / width).roundToInt().coerceIn(0, ids.size)
        upper.contains(point) && dragged?.id in ids -> -1
        else -> null
    }
    fun move(id: String, slot: Int) {
        val old = ids.indexOf(id)
        val next = (ids - id).toMutableList()
        if (slot >= 0) {
            next.add(if (old in 0 until slot) slot - 1 else slot, id)
            reveal = id
        }
        if (next != ids) change(next)
    }
    BackHandler { if (dragged != null) dragged = null else done() }
    LaunchedEffect(query) {
        catalog.scrollTo(0)
        if (query.isNotBlank()) reveal = pins.firstOrNull(::matches)?.id
    }
    LaunchedEffect(reveal, ids) {
        val index = ids.indexOf(reveal)
        if (index >= 0) {
            withFrameNanos { }
            tray.animateScrollTo((index * width).coerceAtMost(tray.maxValue))
            reveal = null
        }
    }
    LaunchedEffect(dragged) {
        while (dragged != null) {
            withFrameNanos { }
            if (lower.contains(point)) {
                val distance = when {
                    point.x > lower.right - edge -> edge / 6
                    point.x < lower.left + edge -> -edge / 6
                    else -> 0f
                }
                if (distance != 0f) tray.scrollBy(distance)
            }
        }
    }
    val slot = target()
    @Composable
    fun tile(item: Shortcut, added: Boolean, modifier: Modifier) = key(item.id) {
        var origin by remember { mutableStateOf(Offset.Zero) }
        val end by rememberUpdatedState {
            if (dragged?.id == item.id) target()?.let { move(item.id, it) }
            dragged = null
        }
        val scale = remember { Animatable(.87f) }
        LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = .68f)) }
        val label = (if (added) "移除" else "添加") + item.name
        ShortcutTile(item, added, if (added) profileInk else color, modifier
            .onGloballyPositioned { origin = it.positionInRoot() }
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                alpha = when {
                    dragged == item -> .28f
                    added && !matches(item) -> .45f
                    else -> 1f
                }
            }
            .clip(rowShape)
            .semantics { contentDescription = label }
            .pointerInput(item.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { point = origin + it; dragged = item },
                    onDragCancel = { dragged = null },
                    onDragEnd = { end() },
                    onDrag = { event, delta -> event.consume(); point += delta }
                )
            }
            .clickable(onClickLabel = label) { move(item.id, if (added) -1 else ids.size) })
    }

    Box(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 12.dp)
        .onGloballyPositioned { root = it.positionInRoot() }) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("快捷入口", Modifier.weight(1f), style = look.title, color = color)
                LauncherTextButton(done, Modifier.skinPanel(CircleShape, print = false)) {
                    Text("完成", fontWeight = FontWeight.Bold, color = look.accent)
                }
            }
            Row(Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 44.dp)
                .skinPanel(rowShape, strong = true, print = false).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = profileMuted)
                BasicTextField(query, { query = it }, Modifier.weight(1f).padding(10.dp)
                    .semantics { contentDescription = "搜索功能或站点" },
                    textStyle = look.body.copy(color = profileInk), singleLine = true,
                    cursorBrush = SolidColor(look.accent),
                    decorationBox = { input ->
                        Box {
                            if (query.isEmpty()) Text("搜索功能或站点", color = profileMuted, style = look.body)
                            input()
                        }
                    })
                if (query.isNotEmpty()) Icon(Icons.Rounded.Close, "清除搜索",
                    Modifier.clip(CircleShape).clickable { query = "" }.padding(9.dp).size(18.dp), tint = profileMuted)
            }
            Column(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { upper = it.boundsInRoot() }
                .background(if (slot == -1) removeTint.copy(.12f) else Color.Transparent, panelShape)) {
                PickerHeading("可添加", available.size)
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val columns = (maxWidth / 80.dp).toInt().coerceAtLeast(3)
                    if (available.isEmpty()) {
                        Text(if (pins.any(::matches)) "匹配的入口已在下方" else "没有匹配的功能",
                            Modifier.align(Alignment.Center), color = color)
                    }
                    Column(Modifier.fillMaxWidth().verticalScroll(catalog)) {
                        available.chunked(columns).forEach { group ->
                            Row(Modifier.fillMaxWidth()) {
                                group.forEach { tile(it, false, Modifier.weight(1f)) }
                                if (columns > group.size) Spacer(Modifier.weight((columns - group.size).toFloat()))
                            }
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().onGloballyPositioned { lower = it.boundsInRoot() }) {
                PickerHeading("已添加", pins.size, "长按拖动移入、移出或排序")
                Box(Modifier.fillMaxWidth().heightIn(min = 100.dp).skinPanel()
                    .background(if (slot != null && slot >= 0) look.accent.copy(.10f) else Color.Transparent),
                    contentAlignment = Alignment.CenterStart) {
                    if (pins.isEmpty()) Text("拖到这里，添加到首页", Modifier.align(Alignment.Center), color = profileMuted)
                    Row(Modifier.horizontalScroll(tray)) {
                        pins.forEach { tile(it, true, Modifier.width(trayWidth)) }
                    }
                    if (slot != null && slot >= 0) {
                        Spacer(Modifier.offset { IntOffset(slot * width - tray.value - if (slot == pins.size && slot > 0) 6 else 0, 0) }
                            .size(2.dp, 58.dp).background(look.accent, CircleShape))
                    }
                }
            }
        }
        dragged?.let {
            ShortcutTile(it, null, profileInk, Modifier.offset {
                val delta = point - root
                IntOffset(delta.x.roundToInt() - width / 2, delta.y.roundToInt() - 42.dp.roundToPx())
            }.width(trayWidth).skinPanel(rowShape, strong = true, print = false))
        }
    }
}

@Composable
private fun PickerHeading(label: String, count: Int, hint: String? = null) {
    val color = if (LocalLook.current.hasImage) LocalLook.current.foreground else profileInk
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = color, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text("  $count", color = color.copy(.8f), fontSize = 13.sp)
        if (hint != null) Text(hint, Modifier.weight(1f), color = color.copy(.8f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End, fontSize = 12.sp)
    }
}

@Composable
private fun ShortcutTile(item: Shortcut, added: Boolean?, color: Color, modifier: Modifier) {
    val look = LocalLook.current
    Column(modifier.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(66.dp, 55.dp), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.size(48.dp).skinPanel(rowShape, print = false), contentAlignment = Alignment.Center) {
                Icon(item.icon, null, Modifier.size(24.dp), tint = look.accent)
            }
            if (added != null) Icon(if (added) Icons.Rounded.Remove else Icons.Rounded.Add, null,
                Modifier.align(Alignment.TopEnd).size(22.dp)
                    .background(if (added) removeTint else addTint, CircleShape)
                    .border(2.dp, Color.White, CircleShape).padding(3.dp), tint = Color.White)
        }
        Text(item.name, Modifier.padding(top = 5.dp), fontSize = 12.sp, lineHeight = 16.sp, color = color,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
