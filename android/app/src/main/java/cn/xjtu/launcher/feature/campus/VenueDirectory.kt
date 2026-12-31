package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

internal data class VenueChoice(val id: Long, val name: String, val address: String, val area: String) {
    val caption get() = listOf(name, address).filter { it.isNotBlank() }.joinToString(" · ")
}

internal data class VenueList(val projects: List<VenueChoice> = emptyList(), val page: Int = 0, val more: Boolean = true) {
    fun append(next: Int, rows: List<JSONObject>): VenueList {
        require(next == 1 || next == page + 1)
        val previous = if (next == 1) emptyList() else projects
        val received = rows.map { row ->
            VenueChoice(
                requireNotNull(row.learningId()), requireNotNull(row.learningText("name")),
                row.learningText("address").orEmpty(), row.learningText("area").orEmpty()
            )
        }
        val merged = (previous + received).distinctBy { it.id }
        val more = merged.size > previous.size && hasNextSportsPage("venueProjects", next, rows.size)
        return VenueList(merged, next, more)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VenueDirectory(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit,
    open: (String, JSONObject) -> Unit
) {
    val service = LocalServiceMenu.current.firstOrNull { it.kind == "venueProjects" } ?: target.item
    var list by remember(target) { mutableStateOf(target.venues ?: VenueList()) }
    var loading by remember(target) { mutableStateOf(target.venues == null) }
    var requested by remember { mutableIntStateOf(1) }
    var revision by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    var area by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberLazyListState()
    val look = LocalLook.current
    val focus = LocalFocusManager.current
    fun load(page: Int) {
        if (loading) return
        requested = page
        loading = true
        revision++
    }
    LaunchedEffect(target, revision) {
        if (!loading) return@LaunchedEffect
        problem = null
        try {
            val reply = data.operation("venueProjects", JSONObject().put("page", requested))
            ensureActive()
            if (reply.optString("status") != "ok") {
                problem = operationProblem(reply)
            } else {
                list = list.append(requested, reply.getJSONArray("data").objects())
                target.venues = list
                if (requested == 1) {
                    if (list.projects.none { it.area == area }) area = ""
                    scroll.scrollToItem(0)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            problem = Fault.CampusParse.report()
        } finally { loading = false }
    }

    val areas = remember(list) { list.projects.map { it.area }.distinct() }
    val keyword = search.orEmpty().trim()
    val groups = remember(list, area, keyword) {
        list.projects.filter { project ->
            (area.isEmpty() || area == project.area) &&
                (keyword.isEmpty() || project.name.contains(keyword, true) || project.address.contains(keyword, true))
        }.groupBy { it.area }
    }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = Spacing.page)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LauncherIconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = ink) }
            if (search != null) {
                val requester = remember { FocusRequester() }
                TextField(search.orEmpty(), { search = it.take(100) },
                    Modifier.weight(1f).skinPanel(print = false).focusRequester(requester),
                    placeholder = { Text("运动或场馆") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                    ))
                LaunchedEffect(requester) { requester.requestFocus() }
                LauncherIconButton({ search = null }) { Icon(Icons.Rounded.Close, "关闭搜索", tint = ink) }
            } else {
                Text("场馆项目", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = ink)
                LauncherIconButton({ search = "" }) { Icon(Icons.Rounded.Search, "搜索运动或场馆", tint = ink) }
                LauncherIconButton({ load(1) }, enabled = !loading) { Icon(Icons.Rounded.Refresh, "刷新", tint = ink) }
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = look.accent, trackColor = look.mist)
        LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (areas.size > 1 && areas.any { it.isNotBlank() }) item {
                FlowRow(Modifier.fillMaxWidth().skinPanel(print = false), horizontalArrangement = Arrangement.SpaceEvenly) {
                    CampusFilter("全部", area.isEmpty(), compact = true) { area = "" }
                    areas.filter { it.isNotBlank() }.forEach { place ->
                        CampusFilter(place, area == place, compact = true) { area = place }
                    }
                }
            }
            item {
                Text("选择项目查看可用时段", Modifier.guideTarget("services.venueProjects.1").padding(10.dp),
                    color = ink, fontSize = 14.sp)
            }
            if (groups.isEmpty() && !loading && problem == null) item {
                LauncherCard {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        if (list.projects.isEmpty()) Text("暂无场馆项目")
                        else {
                            Text(if (list.more) "已加载的项目中没有匹配项" else "没有符合条件的项目")
                            LauncherTextButton({ area = ""; search = null }) { Text("清除筛选") }
                        }
                    }
                }
            }
            groups.forEach { (place, rows) ->
                item {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val section = place.ifBlank { if (areas.size == 1) "运动项目" else "其他地点" }
                        Text(section, Modifier.weight(1f), color = ink, fontWeight = FontWeight.Bold)
                        Text("${rows.size} 项", color = ink, fontSize = 13.sp)
                    }
                }
                itemsIndexed(rows, key = { _, row -> row.id }) { index, row ->
                    Row(Modifier.fillMaxWidth().skinPanel(groupedShape(index, rows.size), strong = true, print = false)
                        .clickable(role = Role.Button, onClickLabel = "查看余量") {
                            open("venueAvailability", JSONObject().put("project", row.id).put("_sportsTitle", row.caption))
                        }.padding(Spacing.content), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.name, color = profileInk, fontWeight = FontWeight.SemiBold)
                            if (row.address.isNotBlank()) Text(row.address, color = profileMuted, fontSize = 13.sp)
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted)
                    }
                }
            }
            problem?.let { message -> item {
                LauncherCard {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(message)
                        if (list.projects.isNotEmpty()) Text("已保留先前加载的项目", color = profileMuted, fontSize = 13.sp)
                        LauncherTextButton({ load(requested) }, enabled = !loading) { Text("重试") }
                    }
                }
            } }
            if (list.more && problem == null && list.page > 0) item {
                LauncherTextButton({ load(list.page + 1) }, Modifier.fillMaxWidth(), enabled = !loading) {
                    Text("加载更多项目 · 已加载 ${list.projects.size} 项", color = ink)
                }
            }
            item { Spacer(Modifier.height(Spacing.related)); RelatedServices(service, emptyMap(), open) }
        }
    }
}
