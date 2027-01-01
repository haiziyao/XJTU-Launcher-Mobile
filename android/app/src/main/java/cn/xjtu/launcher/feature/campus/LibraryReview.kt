package cn.xjtu.launcher.feature.campus

import cn.xjtu.launcher.diagnostics.Fault
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import cn.xjtu.launcher.data.messageFor
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import org.json.JSONObject

internal data class LibraryReview(
    val title: String, val note: String = "", val ticket: JSONObject? = null,
    val from: JSONObject? = null, val token: Long? = null, val operation: String = "",
    val actions: List<String> = emptyList()
)

private val operations = linkedMapOf(
    "book" to "预约", "change" to "换座", "checkin" to "入馆签到",
    "leave" to "中途离开", "return" to "中途返回", "cancel" to "取消预约"
)

internal fun libraryReview(
    reply: JSONObject, scanned: Boolean = false, confirming: Boolean = false, selecting: Boolean = false
): LibraryReview {
    fun readFailure() = when {
        confirming -> Fault.BookingResult.report() + "\n提交结果尚未确认，请先查询我的预约，避免重复提交。"
        selecting -> Fault.SeatData.report()
        else -> Fault.RecordRead.report()
    }
    val data = reply.optJSONObject("data")
    if (reply.optString("status") != "ok" || data == null) {
        val reason = when (val code = reply.optString("code")) {
            "LibraryRecordFormat" -> Fault.RecordFormat.report()
            "LibraryRecordPage" -> Fault.RecordPage.report()
            "LibraryUnknown" -> if (confirming) readFailure() else Fault.RecordRead.report()
            "Parse", "Unavailable", "Network", "Http", "Unexpected" -> readFailure()
            "LibraryTaken" -> "该座位已不可用，请重新选择。"
            "LibraryArea" -> "分区信息已变化，请重新选择。"
            "LibraryExisting" -> "该座位已是当前预约。"
            "LibraryNoCancel" -> "学校当前未开放取消预约。"
            "LibraryActionUnknown" -> Fault.Controls.report()
            "LibraryNoAction" -> "学校当前未开放这项操作。"
            "LibraryChanged" -> "原预约已变化，请重新查询。"
            "LibraryExpired" -> "确认已失效，请重新查看。"
            "Rejected" -> "该座位暂不支持即时预约。"
            "LibraryBusy" -> "正在处理上一次请求。"
            else -> if (reply.optString("status") == "ok") readFailure() else messageFor(code)
        }
        return LibraryReview("图书馆", reason, actions = listOf("current"))
    }
    if (data.optString("result") == "rejected") {
        val reason = (data.opt("reason") as? String)?.trim()
            ?.takeIf { it.length in 1..150 && it.none { c -> c.isISOControl() || c in "<>" } }
        return LibraryReview("图书馆", reason ?: Fault.BookingResult.report(),
            actions = listOf("current"))
    }
    if (data.has("token")) {
        val operation = data.optString("operation").ifBlank { if (data.optBoolean("cancel")) "cancel" else "book" }
        val label = operations[operation]
        val token = data.optLong("token", -1)
        val from = data.optJSONObject("from")
        if (label == null || token <= 0 || data.optString("area").isBlank() || data.optString("seat").isBlank()
            || (operation == "change" && from == null)) return LibraryReview("无法确认操作", Fault.Draft.report())
        return LibraryReview(if (scanned && operation == "book") "扫码确认" else "确认$label",
            when (operation) {
                "change" -> "直接申请换座，无需先取消。提交后将核对阅览室和座位号。"
                "cancel" -> "确认后将释放当前座位。"
                else -> ""
            }, data, from, token, operation)
    }
    val result = data.optString("result")
    if (result == "cancelled") return LibraryReview("已取消预约", "学校系统已无当前预约。")
    if (!confirming && !selecting && data.has("ticket") && data.isNull("ticket")) {
        return LibraryReview("我的预约", "当前没有预约。可以从地图选座，或扫描桌上的二维码。", actions = listOf("scan"))
    }
    val ticket = data.optJSONObject("ticket")
        ?: return LibraryReview("图书馆", readFailure(), actions = listOf("current"))
    val raw = ticket.optJSONArray("actions")
    val offered = List(raw?.length() ?: 0) { raw?.optString(it) }
    val actions = buildList {
        if (ticket.optBoolean("canChange")) add("change")
        for (name in listOf("checkin","leave","return")) if (name in offered) add(name)
        if (ticket.optBoolean("canCancel")) add("cancel")
    }
    val auto = data.optString("autoCheckin")
    val warning = when {
        auto == "unverified" -> "签到结果未确认，请先重新查询预约状态。"
        auto == "rejected" -> "签到未成功。" + data.optString("checkinReason").take(150)
        ticket.optBoolean("unrecognizedAction") -> Fault.Controls.report()
        auto == "unavailable" -> "学校未提供线上签到入口，请查看入馆要求。"
        auto == "verified" -> ""
        "cancel" !in actions -> "学校当前未提供取消入口。"
        else -> ""
    }
    return LibraryReview(when (result) {
        "booked" -> if (auto == "verified") "预约成功，已签到" else "预约成功"
        "changed" -> "已换座"
        "refreshed" -> "预约状态已更新"
        else -> "我的预约"
    }, warning, ticket, actions = if (auto == "unverified") listOf("current") else actions + "current")
}

@Composable
private fun SeatSummary(record: JSONObject, label: String) {
    val look = LocalLook.current
    val background = if (look.dark) look.bloom else Color.White.copy(alpha = .72f)
    Column(Modifier.fillMaxWidth().background(background, RoundedCornerShape(18.dp)).padding(16.dp)) {
        Row {
            Text(record.optString("area"), Modifier.weight(1f), color = profileMuted, fontSize = 14.sp)
            Text(label, color = if (look.dark) Color(0xff65e3bd) else Color(0xff087561), fontSize = 13.sp)
        }
        Text(record.optString("seat"), color = profileInk, fontWeight = FontWeight.Bold, fontSize = 29.sp)
    }
}

@Composable
internal fun LibraryReviewDialog(review: LibraryReview, dismiss: () -> Unit, act: (String) -> Unit, installed: Boolean, autoCheckin: Boolean = false) {
    Dialog(onDismissRequest = dismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        val largeText = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.2f
        val shape = RoundedCornerShape(28.dp)
        val look = LocalLook.current
        Column(Modifier.padding(Spacing.page).widthIn(max = 320.dp).fillMaxWidth().background(look.milk.copy(alpha = if (look.glass) .84f else 1f), shape)
            .skinPanel(shape, strong = true, print = false).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
            Text(review.title, Modifier.padding(bottom = Spacing.caption), color = profileInk, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            review.from?.let { SeatSummary(it, "原座位") }
            review.ticket?.let { SeatSummary(it, when (review.operation) {
                "change" -> "目标座位"
                "book" -> "空闲"
                else -> it.optString("state")
            }) }
            if (review.note.isNotEmpty()) Text(review.note, color = profileMuted, fontSize = 14.sp)
            if (review.token != null) {
                val offer = autoCheckin && review.operation == "book"
                var arrived by remember(review.token, offer) { mutableStateOf(false) }
                if (offer) {
                    Row(Modifier.fillMaxWidth().toggleable(arrived, role = Role.Checkbox) { arrived = it }
                        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
                        Checkbox(checked = arrived, onCheckedChange = null)
                        Text("我已到馆，预约后自动签到", color = profileInk, fontSize = 15.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
                    LauncherTextButton(dismiss, Modifier.weight(1f)) { Text("返回") }
                    val cancel = review.operation == "cancel"
                    LauncherButton({ act(if (arrived) "confirmArrived" else "confirm") }, Modifier.weight(1.6f),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = if (cancel) Color(0xffb23642) else look.accentFill, contentColor = Color.White)
                    ) { Text(if (arrived) "预约并签到" else if (cancel) "确认取消" else review.title.let { if (it == "扫码确认") "确认预约" else it }) }
                }
            } else {
                val offered = review.actions.filter { it !in listOf("cancel","current") && (installed || it != "scan") }
                offered.chunked(if (largeText) 1 else 2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (item in row) {
                            val label = operations[item] ?: "扫码选座"
                            if (item == "change") LauncherTextButton({ act(item) }, Modifier.weight(1f)) { Text(label) }
                            else LauncherButton({ act(item) }, Modifier.weight(1f)) { Text(label) }
                        }
                    }
                }
                if ("cancel" in review.actions) LauncherTextButton({ act("prepareCancel") }, Modifier.fillMaxWidth()) {
                    Text("取消预约", color = if (look.dark) MaterialTheme.colorScheme.error else Color(0xffb23642))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
                    LauncherTextButton(dismiss, Modifier.weight(1f)) { Text("返回") }
                    if ("current" in review.actions) LauncherTextButton({ act("current") }, Modifier.weight(1f)) { Text("重新查询") }
                }
            }
        }
    }
}
