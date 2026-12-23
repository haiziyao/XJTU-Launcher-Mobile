package cn.xjtu.launcher.feature.campus

import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.design.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import cn.xjtu.launcher.design.components.LauncherIconButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.Record
import cn.xjtu.launcher.data.messageFor
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.components.LauncherTextButton

internal enum class Service(val label: String, val icon: ImageVector, val kind: String, val scope: String) {
    Grades("成绩", Icons.Rounded.School, "grades", "各学期课程成绩"),
    Exams("考试", Icons.Rounded.Event, "exams", "本学期考试安排"),
    Homework("作业", Icons.AutoMirrored.Rounded.Assignment, "homework", "思源学堂待办"),
    Classes("课表", Icons.Rounded.CalendarMonth, "", "查看周课表"),
    Wallet("校园卡", Icons.Rounded.AccountBalanceWallet, "wallet", "余额与本月流水"),
    Rooms("空闲教室", Icons.Rounded.Apartment, "rooms", "按校区、楼宇和节次筛选"),
    Library("图书馆", Icons.Rounded.LocalLibrary, "seats", "查询各分区空座"),
    Notices("校园公告", Icons.Rounded.Campaign, "notices", "校内通知与原文")
}

private val academicServices = listOf(Service.Grades, Service.Exams, Service.Homework, Service.Classes)
private val tools = listOf(Service.Wallet, Service.Rooms, Service.Library, Service.Notices)

@Composable
internal fun Campus(wallpaper: Boolean, data: CampusData, shortcut: String? = null, closeShortcut: () -> Unit = {}, openWeek: () -> Unit) {
    var service by rememberSaveable(shortcut) {
        mutableStateOf(when (shortcut) {
            "思源学堂" -> Service.Homework
            else -> Service.entries.firstOrNull { it.label == shortcut && it != Service.Classes }
        })
    }
    var searching by rememberSaveable(shortcut) { mutableStateOf(shortcut == "搜索") }
    var query by remember { mutableStateOf("") }
    val look = LocalLook.current
    val ink = if (wallpaper) look.foreground else profileInk
    fun dismissService() {
        if (shortcut != null && !searching) closeShortcut() else service = null
    }
    BackHandler(service != null || searching) {
        if (shortcut != null && (service == null || !searching)) return@BackHandler closeShortcut()
        if (service != null) service = null else searching = false
    }
    fun open(item: Service) {
        if (item == Service.Classes) openWeek() else service = item
    }
    Crossfade(service, label = "campusPage") { page ->
        if (page == null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                if (searching) {
                    val focus = remember { FocusRequester() }
                    TextField(
                        query, { query = it },
                        Modifier.fillMaxWidth().skinPanel(print = false).focusRequester(focus),
                        singleLine = true, placeholder = { Text("搜索成绩、教室、思源学堂…") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        trailingIcon = {
                            LauncherIconButton({ searching = false }) { Icon(Icons.Rounded.Close, "关闭搜索") }
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                        )
                    )
                    LaunchedEffect(focus) { focus.requestFocus() }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("校园", color = ink, style = look.title)
                            Text("学习与生活服务", color = ink.copy(alpha = .85f), fontSize = 14.sp)
                        }
                        LauncherIconButton({ query = ""; searching = true }, Modifier.skinPill(), waveColor = look.accent) {
                            Icon(Icons.Rounded.Search, "搜索服务", tint = profileInk)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                if (!searching) CompositionLocalProvider(LocalContentColor provides profileInk) {
                    Row(Modifier.fillMaxWidth().skinPanel(strong = true).padding(5.dp, 10.dp)) {
                        academicServices.forEach { item ->
                            val iconShape = RoundedCornerShape(15.dp)
                            val feedback = PressFeedback(color = look.accent, scale = .96f, shape = iconShape,
                                visualWidth = 46.dp, visualHeight = 46.dp, top = 6.dp)
                            Column(Modifier.weight(1f).clickable(interactionSource = null, indication = feedback) {
                                open(item)
                            }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(46.dp).then(if (look.glass) Modifier.skinPill(iconShape) else Modifier.background(look.mist, iconShape)),
                                    contentAlignment = Alignment.Center) {
                                    Icon(item.icon, null, tint = LocalLook.current.accent)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(item.label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
                val matches = if (!searching) tools else Service.entries.filter {
                    it.label.contains(query.trim()) || it.scope.contains(query.trim())
                }
                if (!searching) Text("常用工具", Modifier.padding(vertical = 14.dp), color = ink, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                LauncherCard {
                    Column {
                        if (matches.isEmpty()) Text("没有匹配的服务", Modifier.padding(20.dp), color = profileMuted)
                        matches.forEachIndexed { index, item ->
                            if (index > 0) HorizontalDivider(Modifier.padding(start = 66.dp), color = profileMuted.copy(alpha = .12f))
                            Row(Modifier.fillMaxWidth().clip(rowShape).clickable { open(item) }.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Box(Modifier.size(36.dp).then(if (look.glass) Modifier.skinPill(cellShape) else Modifier.background(look.mist, cellShape)), contentAlignment = Alignment.Center) {
                                    Icon(item.icon, null, tint = look.accent, modifier = Modifier.size(21.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(item.label, fontWeight = FontWeight.SemiBold)
                                    Text(item.scope, color = profileMuted, fontSize = 13.sp)
                                }
                                Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted.copy(alpha = .65f))
                            }
                        }
                    }
                }
            }
        } else if (page in tools) {
            CampusTool(page, ink, data.tools, ::dismissService)
        } else {
            Records(page, ink, data, ::dismissService)
        }
    }
}

@Composable
private fun Records(service: Service, ink: Color, data: CampusData, back: () -> Unit) {
    val rows = data.rows(service.kind)
    var term by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Record?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(service, reload) {
        loading = true
        problem = null
        val code = data.load(service.kind, interactive = true, force = reload > 0)
        problem = when (code) {
            null -> null
            "Unsupported" -> "该身份暂不支持查询${service.label}"
            "UnsupportedRoute" -> "当前访问通道不支持该服务，请切换登录线路"
            "Parse" -> Fault.CampusParse.report()
            "Superseded", "CredentialsRequired", "SessionExpired" -> "请前往「我的」登录后重试"
            "Network", "Unavailable", "Http", "Unexpected" -> Fault.Campus.report()
            else -> messageFor(code)
        }
        if (data.rows(service.kind).none { it.term == term }) term = null
        loading = false
    }

    val terms = remember(rows) { rows.mapNotNull { it.term }.filter { it.isNotBlank() }.distinct().sortedDescending() }
    val visible = remember(rows, term) { if (term == null) rows else rows.filter { it.term == term } }
    Column(Modifier.fillMaxSize().padding(16.dp, 10.dp)) {
        CampusHeader(service, ink, back, enabled = !loading) { reload++ }
        Spacer(Modifier.height(12.dp))
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 8.dp), color = LocalLook.current.accent, trackColor = LocalLook.current.mist)
        if (problem != null) {
            LauncherCard {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(problem.orEmpty() + if (rows.isEmpty()) "" else "，仍显示上次结果", Modifier.weight(1f))
                    LauncherTextButton({ reload++ }) { Text("重试") }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (terms.isNotEmpty()) {
            LazyRow(Modifier.fillMaxWidth().skinPanel(print = false), contentPadding = PaddingValues(horizontal = 5.dp)) {
                item { CampusFilter("全部", term == null) { term = null } }
                items(terms) { name -> CampusFilter(name, term == name) { term = name } }
            }
            Spacer(Modifier.height(10.dp))
        }
        LauncherCard {
            LazyColumn(Modifier.fillMaxWidth()) {
                if (visible.isEmpty() && !loading && problem == null) {
                    item { Text("暂无${service.scope}", Modifier.padding(20.dp)) }
                }
                itemsIndexed(visible) { index, row ->
                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = profileMuted.copy(alpha = .12f))
                    Row(Modifier.fillMaxWidth().clip(rowShape).clickable { selected = row }.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (row.subtitle.isNotBlank()) {
                                Text(row.subtitle, color = profileMuted, fontSize = 13.sp)
                            }
                        }
                        row.value?.let { Text(it, color = LocalLook.current.accent, fontWeight = FontWeight.Bold) }
                        Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted.copy(alpha = .65f))
                    }
                }
            }
        }
    }
    selected?.let { row ->
        AlertDialog(onDismissRequest = { selected = null },
            containerColor = if (LocalLook.current.glass) LocalLook.current.dialogSurface else LocalLook.current.milk,
            titleContentColor = profileInk,
            textContentColor = profileInk,
            title = { Text("${service.label}详情", style = LocalLook.current.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(row.title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    row.fields.forEach { (label, value) ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(label, Modifier.width(80.dp), color = profileMuted)
                            Text(value, Modifier.weight(1f))
                        }
                    }
                }
            },
            confirmButton = { LauncherTextButton({ selected = null }) { Text("关闭") } })
    }
}
