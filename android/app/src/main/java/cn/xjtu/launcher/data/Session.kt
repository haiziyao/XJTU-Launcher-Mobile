package cn.xjtu.launcher.data

import cn.xjtu.launcher.diagnostics.Fault
import java.time.*
import java.time.format.DateTimeFormatter

data class Challenge(val kind: String, val hint: String?, val image: String?, val choices: List<String>)
data class AuthState(
    val account: String? = null, val busy: Boolean = false,
    val error: String? = null, val challenge: Challenge? = null,
    val offline: Boolean = false, val policy: String = "auto"
)

internal fun syncLabel(millis: Long): String = Instant.ofEpochMilli(millis)
    .atZone(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

internal fun campusToday(): LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai"))
internal fun LocalDate.monday(): LocalDate = minusDays(dayOfWeek.value - 1L)
internal fun LocalDate.weekRange(): String {
    val from = monday()
    val to = from.plusDays(6)
    return "${from.monthValue} 月 ${from.dayOfMonth} 日至 ${to.monthValue} 月 ${to.dayOfMonth} 日"
}
internal fun messageFor(code: String) = when (code) {
    "OutcomeUnknown" -> "结果尚未确认，请先查询业务记录，避免重复提交"
    "DraftExpired" -> "预览已失效，请重新核对"
    "Business" -> "学校服务未受理，请检查开放时间和办理条件"
    "Unsupported" -> "当前身份暂不支持此项查询"
    "UnsupportedRoute" -> "请切换登录线路后重试"
    "WalletDate" -> "账单日期与今天不符，请刷新后再试"
    "NoSemester" -> "所选日期不在已知学期内"
    "Rejected" -> "认证未通过，请核对账号、密码或验证码"
    "SessionExpired", "CredentialsRequired" -> "会话已失效，请重新登录"
    "IdentityRequired", "IdentityConflict", "Unauthorized" -> "请确认本研身份及教务访问权限"
    "AttachmentSize" -> "附件超过 6 MB，请在思源学堂下载"
    "CaptchaRequired", "MfaRequired" -> "需要再次验证，请重新登录"
    "LibraryLogin" -> "图书馆要求单独认证，请重新登录"
    "LibraryDenied" -> "图书馆座位系统暂未允许本次访问"
    "Superseded" -> "当前请求已被替换，请重新查询"
    "Network" -> Fault.Network.message()
    "Parse" -> Fault.CampusParse.message()
    else -> Fault.Campus.message()
}

internal fun loginMessage(code: String, challenge: Challenge?, stage: String = "", detail: String = "",
                          http: Int = 0, policy: String? = null): String {
    when (code) {
        "Rejected" -> return when (challenge?.kind) {
            "confirmSms" -> "学校未能发送验证码，请稍后重新登录"
            "sms" -> "短信验证未通过，请核对验证码后重新登录"
            "captcha" -> "图形验证未通过，请核对验证码和登录信息"
            "identity" -> "所选身份验证未通过，请重新选择"
            else -> "登录未通过，请检查账号和密码"
        }
        "UnsupportedRoute", "SessionExpired", "CredentialsRequired", "IdentityRequired",
        "IdentityConflict", "Unauthorized", "CaptchaRequired", "MfaRequired", "Superseded" -> return messageFor(code)
    }
    val fault = when (code) {
        "EntryUnavailable" -> Fault.Route
        "Network" -> Fault.Network
        "Http", "Unexpected" -> when {
            detail == "认证跳转" || detail.contains("回调") || detail.contains("跳转") -> Fault.Redirect
            detail.contains("二次验证") || detail.contains("验证码") || detail == "短信验证" -> Fault.Verification
            detail.contains("表单") -> Fault.LoginForm
            else -> Fault.AuthProtocol
        }
        "IdentityMissing" -> Fault.Identity
        "ContextInit", "AccountInit", "InvalidRequest" -> Fault.Client
        "Bridge" -> Fault.Bridge
        "BridgeResponse" -> Fault.BridgeResponse
        "Parse" -> if (stage == "timetable") Fault.ScheduleParse else Fault.LoginParse
        else -> Fault.LoginUnknown
    }
    val reported = fault.report(policy, http)
    return when {
        code == "Network" -> "连接失败，请检查网络或切换通道后重试。（${fault.id}）"
        fault == Fault.Route -> when (policy) {
            "direct" -> "直连入口暂时不可用。请检查校园网，校外可试「自动」或 WebVPN。"
            "webvpn" -> "WebVPN 入口暂时不可用。请检查网络，校内可试「自动」或「直连」。"
            else -> "暂时无法连接登录入口，请检查网络或切换登录通道后重试。"
        } + "（${fault.id}）"
        fault == Fault.Verification && code == "Http" && http in 500..599 -> {
            // Only a fixed stage and the last user action can distinguish an uncertain
            // SMS send from a failed image load. Neither goes into the report.
            val advice = when {
                detail == "图形验证码" -> "验证图片暂时无法加载，请稍后重新登录。"
                detail == "短信验证" && challenge?.kind == "confirmSms" ->
                    "无法确认短信是否发出。请勿连续获取，稍后重新登录。"
                detail == "提交二次验证" || (detail == "短信验证" && challenge?.kind == "sms") ->
                    "验证结果尚未确认，请稍后重新登录。如需验证码，请使用新收到的验证码。"
                else -> "学校验证服务暂时不可用，请稍后重新登录。"
            }
            "$advice（${fault.id}）"
        }
        else -> reported
    }
}
