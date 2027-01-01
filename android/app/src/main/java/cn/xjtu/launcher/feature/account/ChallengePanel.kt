package cn.xjtu.launcher.feature.account

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.data.Challenge
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.components.LauncherOutlinedButton
import cn.xjtu.launcher.design.*

@Composable
internal fun ChallengePanel(
    challenge: Challenge, busy: Boolean, answer: (String) -> Unit, inline: Boolean = false,
    input: MutableState<String> = remember(challenge) { mutableStateOf("") }
) {
    val focus = LocalFocusManager.current
    LauncherCard {
        Column(Modifier.fillMaxWidth().padding(if (inline) 4.dp else 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val symbol = when (challenge.kind) {
                "identity" -> Icons.Rounded.ManageAccounts
                "captcha" -> Icons.Rounded.Image
                else -> Icons.Rounded.Sms
            }
            if (!inline) Box(Modifier.size(54.dp).skinPill(), contentAlignment = Alignment.Center) {
                Icon(symbol, null, Modifier.size(28.dp), tint = LocalLook.current.accent)
            }
            when (challenge.kind) {
                "confirmSms" -> {
                    Text("需要短信验证", fontWeight = FontWeight.SemiBold)
                    val suffix = challenge.hint?.trim()?.takeLast(4)
                    Text(if (suffix?.length == 4 && suffix.all { it in '0'..'9' }) "向尾号为 $suffix 的手机发送验证码？" else "向绑定的手机发送验证码？")
                    LauncherButton({ answer("send") }, Modifier.fillMaxWidth(), enabled = !busy) { Text("发送验证码") }
                }
                "identity" -> {
                    Text("请选择本次登录的身份", fontWeight = FontWeight.SemiBold)
                    challenge.choices.forEachIndexed { index, label ->
                        LauncherOutlinedButton({ answer(index.toString()) }, Modifier.fillMaxWidth(), enabled = !busy) {
                            Text(label.ifBlank { "身份 ${index + 1}" })
                        }
                    }
                }
                "captcha", "sms" -> {
                    var code by input
                    val sms = challenge.kind == "sms"
                    val bitmap = if (sms) null else remember(challenge.image) {
                        challenge.image?.let { encoded ->
                            runCatching {
                                require(encoded.length in 1..4_194_304)
                                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                                require(bounds.outWidth in 1..2048 && bounds.outHeight in 1..1024)
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                            }.getOrNull()
                        }
                    }
                    if (!sms && bitmap == null) {
                        Text("无法显示图形验证码，请返回后重试。")
                        return@Column
                    }
                    if (!inline && bitmap != null) {
                        Image(bitmap, "图形验证码", Modifier.fillMaxWidth().height(84.dp))
                    }
                    fun verify() {
                        if (!busy && code.isNotBlank()) {
                            focus.clearFocus()
                            val value = code.trim()
                            code = ""
                            answer(value)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (inline && bitmap != null) {
                            Image(bitmap, "图形验证码", Modifier.weight(.6f).height(56.dp))
                        }
                        OutlinedTextField(
                            code, { raw -> code = if (sms) raw.filter { it in '0'..'9' }.take(16) else raw },
                            Modifier.weight(1f), shape = rowShape, label = { Text(if (sms) "短信验证码" else "图形验证码") },
                            enabled = !busy, singleLine = true, keyboardOptions = KeyboardOptions(
                                keyboardType = if (sms) KeyboardType.NumberPassword else KeyboardType.Ascii,
                                autoCorrectEnabled = false, imeAction = ImeAction.Done
                            ), keyboardActions = KeyboardActions(onDone = { verify() })
                        )
                        if (inline) LauncherButton(::verify, enabled = !busy && code.isNotBlank()) { Text("继续验证") }
                    }
                    if (!inline) LauncherButton(::verify, Modifier.fillMaxWidth(), enabled = !busy && code.isNotBlank()) { Text("继续验证") }
                }
                else -> Text("暂不支持该验证方式，请返回后重试。")
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}
