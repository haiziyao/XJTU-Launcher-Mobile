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
internal fun messageFor(code: String) = when (code) {
    "Unsupported" -> "研究生教务暂不支持成绩和考试查询"
    "UnsupportedRoute" -> "请切换登录线路后重试"
    "NoSemester" -> "所选日期不在已知学期内"
    "Rejected" -> "认证未通过，请核对账号、密码或验证码"
    "SessionExpired", "CredentialsRequired" -> "会话已失效，请重新登录"
    "IdentityRequired", "IdentityConflict", "Unauthorized" -> "请确认本研身份及教务访问权限"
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
            detail.contains("二次验证") || detail.contains("验证码") -> Fault.Verification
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
    return fault.report(policy, http)
}
