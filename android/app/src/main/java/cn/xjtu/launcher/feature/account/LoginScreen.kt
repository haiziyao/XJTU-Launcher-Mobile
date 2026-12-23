package cn.xjtu.launcher.feature.account

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.*

@Composable
internal fun LoginPanel(busy: Boolean, error: String?, submit: (String, String, String, Boolean) -> Unit, initialPolicy: String = "auto") {
    // Never put credentials in instance state, preferences or navigation arguments.
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var graduate by rememberSaveable { mutableStateOf(false) }
    var policy by rememberSaveable(initialPolicy) { mutableStateOf(initialPolicy) }
    val focus = LocalFocusManager.current
    val look = LocalLook.current

    LauncherCard {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                username, { username = it }, Modifier.fillMaxWidth(),
                leadingIcon = { Icon(Icons.Rounded.PersonOutline, null, tint = look.accent) },
                shape = rowShape,
                label = { Text("统一身份认证账号") }, singleLine = true, enabled = !busy,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false)
            )
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth(),
                leadingIcon = { Icon(Icons.Rounded.Lock, null, tint = look.accent) },
                shape = rowShape,
                label = { Text("密码") }, singleLine = true, enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
            )
            Text("教务身份", color = profileMuted, fontSize = 13.sp)
            LoginOptions(listOf("本科生", "研究生"), if (graduate) 1 else 0, !busy) {
                graduate = it == 1
            }
            Text("访问通道", color = profileMuted, fontSize = 13.sp)
            val channels = listOf("auto", "direct", "webvpn")
            LoginOptions(listOf("自动", "直连", "WebVPN"), channels.indexOf(policy), !busy) {
                policy = channels[it]
            }
            if (!busy && error != null) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }
    LauncherButton(
        onClick = {
            focus.clearFocus()
            submit(username.trim(), password, policy, graduate)
            password = ""
        },
        enabled = !busy && username.isNotBlank() && password.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
    ) { Text(if (busy) "正在验证…" else "登录并同步课表") }
}

@Composable
private fun LoginOptions(labels: List<String>, selected: Int, enabled: Boolean, choose: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(rowShape)
                    .skinPill(shape = rowShape, active = active)
                    .selectable(active, enabled, Role.RadioButton) { choose(index) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (active) Color.White else profileInk, fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}
