package cn.xjtu.launcher.feature.profile

import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.selection.selectable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.guides.guideTarget
import cn.xjtu.launcher.platform.wallpaper.Wallpaper
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@Composable
internal fun Adjust(label: String, value: Int, range: IntRange, unit: String = "%", step: Int = 1, set: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row {
            Text(label, Modifier.weight(1f))
            Text("$value$unit", color = LocalLook.current.accent)
        }
        Slider(value.toFloat(), { set((it / step).roundToInt() * step) },
            valueRange = range.first.toFloat()..range.last.toFloat())
    }
}

@Composable
private fun Choices(items: List<String>, selected: Int, modifier: Modifier = Modifier, select: (Int) -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    val look = LocalLook.current
    val rail = if (look.glass) Modifier.skinPanel(shape, strong = true, print = false)
        else Modifier.background(look.mist, shape)
    Row(modifier.fillMaxWidth().then(rail).padding(4.dp)) {
        items.forEachIndexed { i, label ->
            val selection = if (look.dark) look.bloom else Color.White
            Box(Modifier.weight(1f).clip(shape).background(if (selected == i) selection else Color.Transparent)
                .selectable(selected == i, role = Role.RadioButton) { select(i) }.heightIn(min = 42.dp), Alignment.Center) {
                Text(label, color = if (selected == i) LocalLook.current.accent else profileMuted, fontSize = 14.sp)
            }
        }
    }
}

@Composable
internal fun WallLayer(image: ImageBitmap) {
    val look = LocalLook.current
    SoftImage(image, Modifier.fillMaxSize())
    val shadeColor = if (look.dark) Color.Black else Color(0xff0e1a30)
    Box(Modifier.fillMaxSize().background(shadeColor.copy(alpha = look.wallShade)))
}

@Composable
internal fun WallpaperPage(wall: Wallpaper) {
    val look = LocalLook.current
    val selected = if (wall.image == null) look.mode else NO_SEASON
    val names = listOf("春", "夏", "秋", "冬")
    var pendingMode by remember(wall.image) { mutableStateOf<Int?>(null) }
    fun applyMode(mode: Int) {
        look.mode = mode
        look.saveWall()
    }
    fun choose(mode: Int) {
        if (mode != NO_SEASON && wall.image != null) pendingMode = mode else applyMode(mode)
    }
    pendingMode?.let { mode ->
        val target = when (mode) {
            NO_SEASON -> "纯色背景"
            AUTO_SEASON -> "跟随节气"
            else -> names[mode] + "季背景"
        }
        AlertDialog(
            onDismissRequest = { pendingMode = null },
            title = { Text("切换到$target？") },
            text = {
                Text("切换会移除本机裁剪的壁纸，相册原图会保留。" +
                    if (look.dark && mode != NO_SEASON) "季节背景在浅色模式下显示。" else "")
            },
            confirmButton = { LauncherTextButton({
                pendingMode = null
                wall.clear()
                applyMode(mode)
            }) { Text("移除并切换", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { LauncherTextButton({ pendingMode = null }) { Text("取消") } }
        )
    }
    LauncherCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("显示模式", fontWeight = FontWeight.SemiBold)
            Choices(listOf("跟随系统", "浅色", "深色"), look.colorMode,
                Modifier.guideTarget("profile.appearance.1"), look::chooseColorMode)
            if (wall.image != null || look.season >= 0) {
                Box(Modifier.fillMaxWidth().height(110.dp).clip(rowShape)) {
                    if (wall.image != null) WallLayer(wall.image)
                    else SeasonScene(Modifier.matchParentSize())
                }
            }
            Text("界面材质", fontWeight = FontWeight.SemiBold)
            Choices(listOf("默认", "玻璃镜面"), if (look.glass) 1 else 0) {
                look.glass = it == 1
                look.saveWall()
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("四季交大", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(if (look.dark) "切回浅色后显示" else names.getOrNull(look.solar)?.let { "当前 · ${it}季" } ?: "节气表范围外",
                    color = profileMuted, fontSize = 12.sp)
            }
            Choices(listOf("关闭", "跟随节气"), when (selected) {
                NO_SEASON -> 0
                AUTO_SEASON -> 1
                else -> -1
            }) { choose(if (it == 0) NO_SEASON else AUTO_SEASON) }
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                names.forEachIndexed { i, name ->
                    val ring = if (selected == i) Modifier.border(2.dp, look.accent, rowShape) else Modifier
                    Box(Modifier.weight(1f).height(88.dp).then(ring).padding(3.dp).clip(rowShape)
                        .selectable(selected == i, role = Role.RadioButton) { choose(i) }) {
                        Image(painterResource(samples[i]), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                            0.32f to Color.Transparent, 1f to Color(0xbb081626))))
                        Text(name, Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp),
                            color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("壁纸", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text("自选壁纸优先显示", color = profileMuted, fontSize = 12.sp)
            }
            Row {
                LauncherTextButton(wall.choose, Modifier.weight(1f)) { Text(if (wall.image == null) "从相册选择" else "更换壁纸") }
                LauncherTextButton({ pendingMode = look.mode }, Modifier.weight(1f), enabled = wall.image != null) { Text("恢复主题背景") }
            }
            AccentPicker(look)
            if (wall.image != null || look.season >= 0) {
                Row {
                    Text("背景模糊", Modifier.weight(1f))
                    Text(if (look.blur == 0f) "清晰" else "${look.blur} dp", color = look.accent)
                }
                Slider(look.blur, { look.blur = (it * 10).roundToInt() / 10f; look.saveWall() },
                    valueRange = 0f..3f, steps = 29)
            }
        }
    }
    if (wall.image != null) LauncherCard {
        Column(Modifier.padding(vertical = 12.dp)) {
            Adjust("背景遮罩", look.shade, 0..70) { look.shade = it; look.saveWall() }
            Adjust("面板不透明度", look.opacity, 35..100) { look.opacity = it; look.saveWall() }
            Text("背景上的文字", Modifier.padding(16.dp))
            Box(Modifier.padding(horizontal = 16.dp)) {
                Choices(listOf("自动", "深色字", "浅色字"), look.ink) { look.ink = it; look.saveWall() }
            }
        }
    }
}

@Composable
private fun AccentPicker(look: Appearance) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val choice = look.accentChoice
    val selected = accentPresets.find { it.second == choice }?.first
    val custom = choice != 0 && selected == null
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("主题色", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        Text(selected ?: if (custom) "自定义" else "跟随主题", color = look.accent, fontSize = 13.sp)
        if (choice != 0) LauncherTextButton({ look.chooseAccent(0) }) { Text("跟随主题") }
    }
    Row(Modifier.fillMaxWidth()) {
        accentPresets.forEach { (name, color) ->
            Box(Modifier.weight(1f).height(48.dp).selectable(choice == color, role = Role.RadioButton) {
                look.chooseAccent(color)
            }, Alignment.Center) {
                Box(Modifier.size(30.dp).background(Color(color), CircleShape), Alignment.Center) {
                    Icon(Icons.Rounded.Check, name, Modifier.size(18.dp),
                        tint = if (choice == color) Color.White else Color.Transparent)
                }
            }
        }
        Box(Modifier.weight(1f).height(48.dp).clickable { editing = true }, Alignment.Center) {
            val brush = if (custom) SolidColor(Color(choice)) else Brush.sweepGradient(
                listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red))
            Box(Modifier.size(30.dp).background(brush, CircleShape), Alignment.Center) {
                Icon(if (custom) Icons.Rounded.Check else Icons.Rounded.Add, "自定义主题色",
                    Modifier.size(20.dp).background(Color.Black.copy(.35f), CircleShape), tint = Color.White)
            }
        }
    }
    if (editing) {
        var rgb by rememberSaveable { mutableIntStateOf(if (choice == 0) look.accent.toArgb() else choice) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text("自定义主题色") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val raw = Color(rgb)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp).background(raw, CircleShape))
                        Text("#%06X".format(rgb and 0xffffff), Modifier.padding(start = 12.dp))
                    }
                    listOf("红", "绿", "蓝").forEachIndexed { index, label ->
                        val shift = (2 - index) * 8
                        Adjust(label, (rgb ushr shift) and 255, 0..255, "") {
                            rgb = (rgb and (255 shl shift).inv()) or (it shl shift)
                        }
                    }
                    if (raw != (if (look.dark) darkAccent(raw) else readableAccent(raw))) Text(
                        if (look.dark) "为保证文字清晰，界面会使用稍浅的颜色。" else "为保证文字清晰，界面会使用稍深的颜色。",
                        color = profileMuted, fontSize = 12.sp)
                }
            },
            confirmButton = { LauncherTextButton({ look.chooseAccent(rgb); editing = false }) { Text("确定") } },
            dismissButton = { LauncherTextButton({ editing = false }) { Text("取消") } })
    }
}

@Composable
internal fun FontPage() {
    val look = LocalLook.current
    var zone by rememberSaveable { mutableIntStateOf(0) }
    var target by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = target
        if (uri?.scheme == "content") scope.launch { look.importFont(id, uri) }
    }
    val f = look.faces[zone]
    LauncherCard {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("日程预览　·　周三", color = profileMuted, fontSize = 13.sp)
            Text("今天的课程", style = look.title)
            Text("数据结构　10:10 – 11:50\n东三 302 · 第 3–4 节", style = look.body)
        }
    }
    Choices(listOf("标题", "正文"), zone, Modifier.guideTarget("profile.fonts.1")) { zone = it }
    Text("字体")
    Choices(listOf("系统", "衬线", "手写") + if (look.custom[zone] != null) listOf("本地") else emptyList(),
        f.family) { look.setFace(zone, f.copy(family = it)) }
    LauncherCard {
        ProfileEntry(Icons.Rounded.Upload, "导入本地字体", "TTF、OTF · 最大 32 MB", {
            target = zone
            picker.launch(arrayOf("*/*"))
        })
    }
    LauncherCard {
        Column {
            Adjust("字号", f.size, if (zone == 0) 22..32 else 13..20, " sp") { look.setFace(zone, f.copy(size = it)) }
            Adjust("字重", f.weight, 300..800, "", 50) { look.setFace(zone, f.copy(weight = it)) }
        }
    }
    LauncherCard {
        LauncherTextButton(onClick = {
            look.setFace(0, Face(27, 700))
            look.setFace(1, Face(15, 400))
        }, modifier = Modifier.fillMaxWidth()) { Text("恢复系统字体") }
    }
    Text("中文效果取决于设备和字体文件。", color = profileMuted, fontSize = 13.sp)
}
