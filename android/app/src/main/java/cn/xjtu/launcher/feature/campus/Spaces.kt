package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.components.LauncherCard

@Composable
internal fun RoomLookup(tools: CampusTools, reload: Int) {
    ToolLoad(tools, ToolQuery("roomOptions"), reload) { options ->
        if (options.choices.isEmpty() || options.buildings.isEmpty()) {
            LauncherCard { Text("暂无教室选项", Modifier.padding(16.dp)) }
            return@ToolLoad
        }
        val today = campusToday()
        val dates = List(7) { index ->
            val day = today.plusDays(index.toLong())
            Choice(day.toString(), if (index == 0) "今天" else "${day.monthValue}月${day.dayOfMonth}日")
        }
        val day = FilterBar(dates)
        // The server returns independent dictionaries, not compatible pairs.
        val initial = remember(tools, options) {
            tools.roomLocation?.takeIf { (campus, building) ->
                options.choices.any { it.id == campus } && options.buildings.any { it.id == building }
            } ?: run {
                val campus = options.choices.find { it.name == "兴庆校区" || it.name == "兴庆" }
                val building = options.buildings.find { it.name == "主楼A" }
                if (campus != null && building != null) campus.id to building.id else null
            }
        }
        val campus = FilterBar(options.choices, initial?.first)
        val building = FilterBar(options.buildings, initial?.second)
        SideEffect { tools.roomLocation = campus to building }
        val start = FilterBar((1..9 step 2).map { Choice(it.toString(), "第 $it–${it + 1} 节") })
        val query = ToolQuery("rooms", mapOf("date" to day, "campus" to campus, "building" to building, "start" to start))
        ToolResults(tools, query, reload, "教室")
    }
}

@Composable
internal fun SeatList(tools: CampusTools, reload: Int, choose: (String, String, String) -> Unit) {
    val campus = FilterBar(listOf(Choice("xingqing", "兴庆"), Choice("inno", "创新港"), Choice("yanta", "雁塔")))
    val floors = when (campus) {
        "xingqing" -> 2..4
        "inno" -> 1..2
        else -> 1..4
    }
    val floor = FilterBar(floors.map { Choice("$campus${it}floor", "$it 层") })
    ToolLoad(tools, ToolQuery("areas", mapOf("floor" to floor)), reload) { options ->
        if (options.choices.isEmpty()) {
            LauncherCard { Text("该层暂无可查询区域", Modifier.padding(16.dp)) }
        } else {
            val area = FilterBar(options.choices)
            ToolResults(tools, ToolQuery("seats", mapOf("area" to area, "floor" to floor)), reload, "空座编号") { seat ->
                choose(floor, area, seat)
            }
        }
    }
}
