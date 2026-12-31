package cn.xjtu.launcher.diagnostics

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.profileInk

@Composable
internal fun FeedbackSetting(gate: FeedbackGate) {
    val enabled by gate.enabled.collectAsState()
    Row(Modifier.fillMaxWidth().toggleable(enabled == true, role = Role.Switch) {
        if (it) gate.requestEnable() else gate.decide(false)
    }.padding(horizontal = 19.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("自动上报技术问题", Modifier.weight(1f), color = profileInk,
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Switch(checked = enabled == true, onCheckedChange = null)
    }
}

@Composable
internal fun FeedbackPrompt(gate: FeedbackGate) {
    val show by gate.prompt.collectAsState()
    if (!show) return
    val look = LocalLook.current
    Dialog(onDismissRequest = { gate.decide(false) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(20.dp).widthIn(max = 345.dp).fillMaxWidth()
            .background(look.dialogSurface, RoundedCornerShape(27.dp))
            .verticalScroll(rememberScrollState()).padding(22.dp)) {
            Text("允许自动上报技术问题？", color = look.inkColor, fontSize = 20.sp,
                fontWeight = FontWeight.Bold, lineHeight = 28.sp)
            listOf(
                "本次及今后遇到技术问题时，向 Launcher 官网发送错误码、应用版本、访问模式和状态码，帮助我们定位问题。",
                "不发送账号、密码、验证码或页面内容。反馈保留 12 个月，可随时在「我的 → 关于与反馈」关闭自动上报。"
            ).forEach { Text(it, Modifier.padding(top = 14.dp), color = look.mutedColor,
                fontSize = 15.sp, lineHeight = 23.sp) }
            Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (allow in listOf(false, true)) {
                    Button(onClick = { gate.decide(allow) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(6.dp), colors = ButtonDefaults.buttonColors(
                            containerColor = if (allow) look.accent else look.mist,
                            contentColor = if (allow) look.onAccent else look.accent)) {
                        Text(if (allow) "允许" else "不允许", fontSize = 15.sp)
                    }
                }
            }
        }
    }
}
