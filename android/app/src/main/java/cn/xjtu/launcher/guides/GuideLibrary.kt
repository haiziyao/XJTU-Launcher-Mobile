package cn.xjtu.launcher.guides

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.components.LauncherFilterChip
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton

private enum class GuideSection(val title: String, val hint: String) {
    Home("首页与课表", "日历、快捷入口、选周与加课"),
    Academic("校园与教务", "找服务、选课、成绩、考试与考勤"),
    Learning("思源学堂", "课程、作业、网盘与教材"),
    Life("校园生活", "校园卡、校车、公告与通讯录"),
    Study("教室与图书馆", "找自习室、选座与查看预约"),
    Venue("场馆与订单", "找场地、查余量与管理订单"),
    Fitness("体测与免测", "预约场次、查成绩与申请免测"),
    Sports("体育课与运动", "体育作业、校园跑与赛事报名"),
    Office("办事与请假", "待办、消息、办事大厅与请假记录"),
    Community("社区", "聊天、阅读、收藏与写作"),
    Profile("我的与设置", "外观、头像、反馈与更新"),
    Other("其他功能", "更多操作提示")
}

// Use the published IDs for grouping and aliases. Display copy can change independently.
private val GuideTip.operation get() = id.substringBeforeLast('.').substringAfterLast('.')

private fun GuideTip.section() = when (id.substringBefore('.')) {
    "home", "schedule" -> GuideSection.Home
    "life" -> GuideSection.Life
    "spaces" -> GuideSection.Study
    "profile", "settings" -> GuideSection.Profile
    "community" -> GuideSection.Community
    else -> when (operation) {
        "courses", "courseWork", "activities", "activity", "attachment", "replay", "submissions",
        "saveWork", "submitWork", "storage", "textbooks", "homework", "resources", "course",
        "drive", "usage", "folder" -> GuideSection.Learning
        "teachers", "departments", "balance", "transactions", "coupons" -> GuideSection.Life
        "venueProjects", "venueAvailability", "venueOrders", "facilities", "venueRestrictions",
        "scanPermission", "orderDetails", "bookVenue", "cancelVenue", "sportsOrder" -> GuideSection.Venue
        "fitnessPlans", "fitnessNotices", "fitnessDates", "fitnessSlots", "fitnessClass", "fitnessBooking",
        "fitnessTips", "fitnessYears", "fitnessReport", "fitnessItem", "vision", "exemptionYears",
        "bookFitness", "cancelFitness", "fitnessExemption" -> GuideSection.Fitness
        "runningTerms", "runningRecords", "runningScore", "runningRules", "runningExemption",
        "sportsStudent", "sportsGrades", "sportsWork", "sportsEvents", "myEvents", "event",
        "registerEvent", "withdrawEvent" -> GuideSection.Sports
        "tasks", "agenda", "taskCounts", "overdue", "messages", "history", "unread", "openMessage",
        "myServices", "reservations", "leavePreview", "leaveHistory", "leaveWindow",
        "uploadLeave", "applyLeave", "withdrawLeave", "cancelLeave" -> GuideSection.Office
        "categories" -> if (id.startsWith("services.")) GuideSection.Office else GuideSection.Academic
        "selection", "search", "query", "enrollment", "mobileGrades", "termExams", "credits",
        "evaluations", "grades", "exams", "services", "mobile", "attendance", "records", "punches" -> GuideSection.Academic
        else -> GuideSection.Other
    }
}

private fun GuideTip.aliases() = when (operation) {
    "courses", "courseWork", "activities", "homework", "selection", "sportsWork" ->
        "课程查询 查课 搜课 课程编号 课程号 课号 课程名"
    "grades", "mobileGrades", "termExams", "evaluations" -> "学期代码 学期查询"
    "credits" -> "GPA"
    "teachers", "departments" -> "老师 联系方式 黄页"
    "wallet", "transactions", "balance" -> "一卡通 饭卡 账单 消费记录"
    "bus", "bookings" -> "班车 巴士"
    "drive", "folder" -> "云盘 文件夹"
    "leaveHistory" -> "请假记录 审批进度"
    else -> ""
}

// Both actions always apply to a complete page, even when just one tip matches.
private class GuideEntry(val tips: List<GuideTip>) {
    val page = tips.first().page
    val section = tips.first().section()
    val keywords = tips.joinToString("\n", prefix = "${section.title}\n$page\n") {
        "${it.title}\n${it.text}\n${it.aliases()}"
    }
}

@Composable
internal fun GuideLibrary() {
    val context = LocalContext.current.applicationContext
    val history = remember(context) { GuideHistory.open(context) }
    val pages = remember { guideCatalog.groupBy { it.page }.values.map(::GuideEntry) }
    var seen by remember(history) { mutableStateOf(guideCatalog.map { it.id }.filter(history::seen).toSet()) }
    var section by rememberSaveable { mutableStateOf<GuideSection?>(null) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var onlyUnread by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var replay by remember { mutableStateOf(emptySet<String>()) }
    val focus = LocalFocusManager.current
    fun closeSearch() {
        focus.clearFocus()
        searching = false
        query = ""
    }
    BackHandler(enabled = searching) { closeSearch() }
    val filterUnread = !searching && onlyUnread
    val results = remember(query, filterUnread, seen) {
        val terms = query.trim().split(Regex("\\s+"))
        pages.filter { entry ->
            (!filterUnread || entry.tips.any { it.id !in seen }) &&
                terms.all { entry.keywords.contains(it, ignoreCase = true) }
        }.groupBy { it.section }.toSortedMap()
    }
    Column(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
        if (searching) {
            val requester = remember { FocusRequester() }
            OutlinedTextField(query, { query = it },
                Modifier.fillMaxWidth().skinPanel(rowShape, strong = true).focusRequester(requester),
                singleLine = true, shape = rowShape, placeholder = { Text("搜索功能或教程内容") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = {
                    if (query.isEmpty()) {
                        LauncherIconButton({ closeSearch() }) { Icon(Icons.Rounded.Close, "关闭搜索") }
                    } else LauncherIconButton({ query = "" }) { Icon(Icons.Rounded.Clear, "清空搜索") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
            LaunchedEffect(requester) { requester.requestFocus() }
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
            LauncherFilterChip(!onlyUnread, { onlyUnread = false }, { Text("全部") })
            LauncherFilterChip(onlyUnread, { onlyUnread = true }, { Text("未读") })
            Spacer(Modifier.weight(1f))
            LauncherIconButton({ searching = true }, Modifier.skinPill()) {
                Icon(Icons.Rounded.Search, "搜索教程", tint = profileInk)
            }
        }
        key(filterUnread, query.trim()) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.related),
                contentPadding = PaddingValues(bottom = 12.dp)) {
                if (results.isEmpty()) item {
                    LauncherCard {
                        Column(Modifier.padding(Spacing.page)) {
                            Text(if (filterUnread) "所有教程都已读" else "没有找到相关教程", color = profileMuted)
                            LauncherTextButton({ onlyUnread = false; closeSearch() }) { Text("查看全部教程") }
                        }
                    }
                }
                results.forEach { (group, entries) ->
                    val open = section == group
                    if (query.isBlank()) item(key = "group.${group.name}") {
                        val unread = entries.sumOf { entry -> entry.tips.count { it.id !in seen } }
                        GuideHeading(group, unread, open) {
                            focus.clearFocus()
                            section = if (open) null else group
                            expanded = null
                        }
                    }
                    if (query.isNotBlank() || open) items(entries, key = { it.page }) { entry ->
                        val page = entry.page
                        val ids = entry.tips.map { it.id }
                        Box(Modifier.padding(start = if (query.isBlank()) Spacing.content else 0.dp)) {
                            GuidePage(page, entry.tips, seen, page == expanded, page in replay, toggle = {
                                focus.clearFocus()
                                expanded = if (expanded == page) null else page
                            }, mark = {
                                history.markSeen(ids)
                                seen = seen + ids
                                replay = replay - page
                            }, reset = {
                                history.reset(ids)
                                seen = seen - ids
                                replay = replay + page
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideHeading(section: GuideSection, unread: Int, open: Boolean, toggle: () -> Unit) {
    LauncherCard {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = toggle)
            .semantics { stateDescription = if (open) "已展开" else "已收起" }
            .padding(horizontal = Spacing.page, vertical = Spacing.content),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.caption)) {
                Text(section.title, fontWeight = FontWeight.SemiBold)
                Text(section.hint, fontSize = 13.sp, color = profileMuted)
            }
            Text(if (unread == 0) "已读" else "未读 $unread 条", fontSize = 13.sp,
                color = if (unread == 0) profileMuted else LocalLook.current.accent)
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = profileMuted)
        }
    }
}

@Composable
private fun GuidePage(
    page: String, tips: List<GuideTip>, seen: Set<String>, expanded: Boolean, replay: Boolean,
    toggle: () -> Unit, mark: () -> Unit, reset: () -> Unit
) {
    val unread = tips.count { it.id !in seen }
    val accent = LocalLook.current.accent
    LauncherCard {
        Column {
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button,
                onClickLabel = if (expanded) "收起教程" else "展开教程", onClick = toggle).padding(15.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(page, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(if (unread == 0) "已读" else "未读 $unread 条",
                    fontSize = 13.sp, color = if (unread == 0) profileMuted else accent)
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = profileMuted)
            }
            if (expanded) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = profileMuted.copy(.16f))
                    for (tip in tips) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tip.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            if (tips.size > 1) Text(if (tip.id in seen) "已读" else "未读",
                                fontSize = 12.sp, color = if (tip.id in seen) profileMuted else accent)
                        }
                        Text(tip.text, color = profileMuted, fontSize = 14.sp, lineHeight = 21.sp)
                    }
                    if (replay) Text("已安排重看，下次进入「$page」时显示提示。", color = accent, fontSize = 13.sp)
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp)) {
                    LauncherTextButton(mark, Modifier.weight(1f), enabled = unread > 0) { Text("标为已读") }
                    LauncherTextButton(reset, Modifier.weight(1.55f), enabled = !replay) { Text("下次打开时重看") }
                }
            }
        }
    }
}
