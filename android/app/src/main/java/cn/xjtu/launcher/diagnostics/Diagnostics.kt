package cn.xjtu.launcher.diagnostics

/** Codes are stable across releases. Never pass an exception, URL or account to the reporter. */
internal enum class Fault(val id: String) {
    Route("A01"), Network("A02"), Redirect("A03"), LoginForm("A04"), Verification("A05"),
    AuthProtocol("A06"), Identity("A07"), Client("A08"), LoginUnknown("A09"),
    LoginParse("A10"), Bridge("A11"), BridgeResponse("A12"),
    Schedule("T01"), ScheduleParse("T02"), Campus("C01"), CampusParse("C02"),
    RecordPage("L01"), RecordFormat("L02"), RecordRead("L03"), SeatData("L04"),
    BookingResult("L05"), Controls("L06"), Draft("L07"), Map("L08"),
    Feed("S01"), Site("S02"), Page("S03"), Resource("S04"), Renderer("S05"), Cookie("S06"),
    UpdateCheck("U01"), Download("U02"), Installer("U03"), Storage("D01"), ReadProfile("D02"),
    Portrait("D03"), Export("D04");

    fun message(): String {
        val hint = when (this) {
            Network -> "连接失败，请检查网络。"
            Schedule -> "课表未能刷新，请稍后重试。"
            ScheduleParse -> "无法识别课表内容，请稍后刷新。"
            Feed -> "社区刷新未完成。"
            Download -> "未能下载或校验安装包，请重新检查更新。"
            else -> "应用遇到了技术问题，请稍后重试或向管理员反映。"
        }
        return "$hint（$id）"
    }
    fun report(route: String? = null, status: Int = 0): String {
        Diagnostics.record(Incident(this, RouteMode.from(route), status.takeIf { it in 100..599 }))
        return message()
    }
}

internal enum class RouteMode {
    Auto, Direct, WebVPN;
    companion object {
        fun from(raw: String?) = when (raw) {
            "auto" -> Auto
            "direct" -> Direct
            "webvpn" -> WebVPN
            else -> null
        }
    }
}

internal data class Incident(val fault: Fault, val route: RouteMode?, val http: Int?)

internal object Diagnostics {
    @Volatile var sink: ((Incident) -> Unit)? = null
    fun record(event: Incident) { sink?.invoke(event) }
}
