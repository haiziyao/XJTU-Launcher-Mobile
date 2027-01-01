package cn.xjtu.launcher.feature.campus

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.launch
import org.json.JSONObject

internal fun libraryRequest(action: String) = JSONObject().put("action", action)

internal suspend fun prepareSeat(tools: CampusTools, floor: String, area: String, seat: String, change: Boolean): JSONObject {
    fun target(action: String) = libraryRequest(action).put("floor", floor).put("area", area).put("seat", seat)
    val reply = tools.booking(target(if (change) "prepareChange" else "prepare"))
    // If the initial status arrived late, still require a separate change confirmation.
    return if (!change && reply.optString("code") == "LibraryExisting") {
        tools.booking(target("prepareChange"))
    } else reply
}

@Composable
internal fun SeatLookup(
    tools: CampusTools, reload: Int, ink: Color, back: () -> Unit, backLabel: String,
    installed: Boolean, refresh: () -> Unit
) = key(tools) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("seat_preferences", 0) }
    var autoCheckin by remember { mutableStateOf(preferences.getBoolean("auto_checkin", false)) }
    var map by remember { mutableStateOf(installed) }
    var busy by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<LibraryReview?>(null) }
    var ticket by remember { mutableStateOf<JSONObject?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var scan by remember { mutableStateOf<SeatCode?>(null) }
    var revision by remember { mutableIntStateOf(0) }

    LaunchedEffect(tools) {
        val result = tools.booking(libraryRequest("current"))
        if (revision == 0) ticket = result.optJSONObject("data")?.optJSONObject("ticket")
    }
    fun request(params: JSONObject, scanned: Boolean = false, arrived: Boolean = false) {
        if (busy) return
        busy = true
        revision++
        dialog = null
        val action = params.getString("action")
        scope.launch {
            try {
                val result = if (action == "prepare") {
                    prepareSeat(tools, params.getString("floor"), params.getString("area"),
                        params.getString("seat"), ticket?.optBoolean("canChange") == true)
                } else tools.booking(params, arrivedForCheckin = arrived && autoCheckin)
                val data = result.optJSONObject("data")
                if (action == "confirm" || action == "current") {
                    ticket = data?.optJSONObject("ticket")
                }
                if (action == "confirm") generation++
                dialog = libraryReview(result, scanned, confirming = action == "confirm", selecting = action == "prepare")
            } finally { busy = false }
        }
    }
    fun choose(floor: String, area: String, seat: String, scanned: Boolean = false) {
        request(libraryRequest("prepare").put("floor", floor).put("area", area).put("seat", seat), scanned)
    }
    val contract = remember { SeatScanner() }
    val scanner = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        val code = contract.parseResult(result.resultCode, result.data)
        if (code != null) {
            map = true
            scan = code
        } else if (result.resultCode == android.app.Activity.RESULT_OK) {
            dialog = LibraryReview("无法识别座位", "请扫描图书馆的座位二维码，或在地图中输入座位号。")
        }
    }
    fun menu(item: String) {
        if (busy || dialog != null) return
        when (item) {
            "mine" -> request(libraryRequest("current"))
            "list" -> map = false
            "scan" -> try {
                scanner.launch(contract.createIntent(context, Unit))
            } catch (_: ActivityNotFoundException) {
                dialog = LibraryReview("无法启动扫码", "未找到兼容的扫码应用，请在地图中输入座位号。")
            } catch (_: SecurityException) {
                dialog = LibraryReview("无法启动扫码", "系统未允许打开扫码应用，请在地图中输入座位号。")
            }
        }
    }
    BackHandler(installed && !map) { if (!busy) map = true }
    Column(Modifier.fillMaxSize().padding(if (map) 0.dp else 12.dp)) {
        if (!map) {
            CampusHeader(Service.Library, ink, { if (installed) map = true else back() },
                if (installed) "返回地图" else backLabel, enabled = !busy, refresh = refresh)
            Row(Modifier.fillMaxWidth().skinPanel(strong = true, print = false), horizontalArrangement = Arrangement.SpaceEvenly) {
                LauncherTextButton({ menu("mine") }, Modifier.guideTarget("spaces.library.mine.1"), enabled = !busy) {
                    Text("我的预约")
                }
                if (installed) LauncherTextButton({ map = true }, enabled = !busy) { Text("座位地图") }
            }
        }
        Box(Modifier.fillMaxSize()) {
            if (map) key(generation, reload) {
                SeatPlugin(tools, ticket, scan, { code, floor ->
                    if (scan == code) {
                        scan = null
                        if (floor == null) dialog = LibraryReview("无法定位座位", "地图中没有对应的阅览室和座位号。")
                        else choose(floor, code.area, code.seat, true)
                    }
                }, { f, a, s -> choose(f, a, s) }, ::menu, back, autoCheckin) { enabled ->
                    autoCheckin = enabled
                    preferences.edit().putBoolean("auto_checkin", enabled).apply()
                }
            } else Column {
                // The list observes reload to bypass its cache. Recreating it here would reset the filters.
                SeatList(tools, reload, generation) { f, a, s -> choose(f, a, s) }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    dialog?.let { review ->
        LibraryReviewDialog(review, dismiss = { dialog = null }, act = { action ->
            dialog = null
            when (action) {
                "change" -> if (installed) map = true
                "checkin" -> request(libraryRequest("prepareCheckin"))
                "leave" -> request(libraryRequest("prepareLeave"))
                "return" -> request(libraryRequest("prepareReturn"))
                "confirm", "confirmArrived" -> request(libraryRequest("confirm").put("confirmed", true)
                    .put("token", review.token), arrived = action == "confirmArrived" && review.operation == "book")
                "scan" -> menu("scan")
                else -> request(libraryRequest(action))
            }
        }, installed, autoCheckin)
    }
}
