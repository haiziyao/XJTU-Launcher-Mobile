package cn.xjtu.launcher.feature.campus

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherTextButton
import kotlinx.coroutines.launch
import org.json.JSONObject

private data class Review(val title: String, val description: String, val next: JSONObject? = null, val button: String = "关闭")

private fun review(reply: JSONObject): Review {
    if (reply.optString("status") != "ok") {
        val reason = when (val code = reply.optString("code")) {
            "LibraryUnknown" -> "未能核实学校记录，请先查询我的预约，避免重复提交。"
            "LibraryTaken" -> "该座位已不可用，请刷新后重新选择。"
            "LibraryArea" -> "分区信息已变化，请重新选择。"
            "LibraryExisting" -> "已有预约，请先查看我的预约。"
            "LibraryNoCancel", "LibraryChanged" -> "当前记录已变化或不允许取消。"
            "LibraryExpired" -> "确认已失效，请重新查看。"
            "Parse" -> "学校返回的座位信息暂时无法识别。"
            "Rejected" -> "该座位暂不支持即时预约。"
            "LibraryBusy" -> "正在处理上一次请求。"
            else -> messageFor(code)
        }
        return Review("图书馆", reason)
    }
    val data = reply.getJSONObject("data")
    if (data.has("token")) {
        val cancel = data.getBoolean("cancel")
        return Review(if (cancel) "确认取消预约？" else "现在预约这个座位？",
            data.getString("area") + " · " + data.getString("seat"),
            JSONObject().put("action", "confirm").put("confirmed", true).put("token", data.getLong("token")),
            if (cancel) "确认取消" else "确认预约")
    }
    if (data.optString("result") == "cancelled") return Review("已取消预约", "学校系统已无当前预约。")
    val ticket = data.optJSONObject("ticket") ?: return Review("我的预约", "暂无预约")
    val desc = ticket.getString("area") + " · " + ticket.getString("seat") + "\n" + ticket.optString("state")
    return if (ticket.optBoolean("canCancel")) Review(
        if (data.optString("result") == "booked") "预约成功" else "我的预约",
        desc, JSONObject().put("action", "prepareCancel"), "取消预约"
    ) else Review(if (data.optString("result") == "booked") "预约成功" else "我的预约", desc)
}

@Composable
internal fun SeatLookup(tools: CampusTools, reload: Int, ink: Color, back: () -> Unit, refresh: () -> Unit) = key(tools) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val installed = remember { context.assets.list("seat-plugin")?.contains("index.html") == true }
    var map by remember { mutableStateOf(installed) }
    var busy by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<Review?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    fun request(params: JSONObject) {
        if (busy) return
        busy = true
        dialog = null
        scope.launch {
            try {
                dialog = review(tools.booking(params))
                if (params.optString("action") == "confirm") generation++
            } finally { busy = false }
        }
    }
    val choose: (String, String, String) -> Unit = { floor, area, seat ->
        request(JSONObject().put("action", "prepare").put("floor", floor).put("area", area).put("seat", seat))
    }
    Column(Modifier.fillMaxSize().padding(if (map) 0.dp else 12.dp)) {
    if (!map) CampusHeader(Service.Library, ink, back, enabled = !busy, refresh = refresh)
    Row(Modifier.fillMaxWidth().skinPanel(strong = true, print = false), horizontalArrangement = Arrangement.SpaceEvenly) {
        LauncherTextButton({ request(JSONObject().put("action", "current")) }, enabled = !busy) { Text("我的预约") }
        if (installed) LauncherTextButton({ map = !map }, enabled = !busy) { Text(if (map) "座位列表" else "座位地图") }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    key(generation) {
        if (map) key(reload) { SeatPlugin(tools, choose, back) }
        else SeatList(tools, reload, choose)
    }
    }
    dialog?.let { review ->
        AlertDialog(onDismissRequest = { dialog = null },
            containerColor = LocalLook.current.milk, titleContentColor = profileInk, textContentColor = profileInk,
            title = { Text(review.title, style = LocalLook.current.title) },
            text = { Text(review.description) },
            dismissButton = { if (review.next != null) LauncherTextButton({ dialog = null }) { Text("返回") } },
            confirmButton = { LauncherTextButton({
                if (review.next == null) dialog = null else request(review.next)
            }) { Text(review.button) } })
    }
}
