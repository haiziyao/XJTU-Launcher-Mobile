package cn.xjtu.launcher.feature.account

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.xjtu.launcher.design.components.LauncherIconButton
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

// Lifetime is one login flow. Never use rememberSaveable, a Bundle or a data class for this input.
internal class LoginDraft(initialPolicy: String, private val initialGraduate: Boolean = false) {
    var username by mutableStateOf("")
        private set
    var password by mutableStateOf("")
    var revealed by mutableStateOf(false)
    var graduate by mutableStateOf(initialGraduate)
    var policy by mutableStateOf(initialPolicy)
    var lastAttempt by mutableStateOf<String?>(null)

    fun changeAccount(value: String) {
        if (username == value) return
        username = value
        password = ""
        revealed = false
        lastAttempt = null
    }
    fun clear() {
        username = ""
        password = ""
        graduate = initialGraduate
        lastAttempt = null
        revealed = false
    }
}

@Composable
internal fun LoginPanel(
    draft: LoginDraft, busy: Boolean, error: String?, submit: (String, String, String, Boolean) -> Unit
) {
    val focus = LocalFocusManager.current
    val look = LocalLook.current
    val passwordFocus = remember { FocusRequester() }
    var onPassword by remember { mutableStateOf(false) }
    val wide = landscape
    val keyboard = wide && WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val ready = !busy && draft.username.isNotBlank() && draft.password.isNotEmpty()
    val channels = listOf("auto", "direct", "webvpn")
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, draft) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) draft.revealed = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun attempt() {
        if (!ready) return
        focus.clearFocus()
        draft.revealed = false
        draft.lastAttempt = draft.policy
        submit(draft.username.trim(), draft.password, draft.policy, draft.graduate)
    }
    @Composable fun Fields() {
        val width = LocalConfiguration.current.screenWidthDp
        val compact = (if (wide) width / 2 else width) < 250 * LocalDensity.current.fontScale
        OutlinedTextField(
            draft.username, draft::changeAccount,
            Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onPassword = false }
                .then(if (keyboard && onPassword) Modifier.height(0.dp).clipToBounds() else Modifier),
            leadingIcon = { Icon(Icons.Rounded.PersonOutline, null, tint = look.accent) },
            trailingIcon = if (draft.username.isEmpty()) null else ({
                IconButton({ draft.changeAccount("") }, enabled = !busy) {
                    Icon(Icons.Rounded.Close, "清除账号并更换", tint = profileMuted)
                }
            }),
            shape = rowShape, label = { Text(if (compact) "校园账号" else "统一身份认证账号", maxLines = 1) },
            singleLine = true, enabled = !busy,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { passwordFocus.requestFocus() })
        )
        OutlinedTextField(
            draft.password, { draft.password = it },
            Modifier.fillMaxWidth().focusRequester(passwordFocus).onFocusChanged { if (it.isFocused) onPassword = true }
                .then(if (keyboard && !onPassword) Modifier.height(0.dp).clipToBounds() else Modifier),
            leadingIcon = { Icon(Icons.Rounded.Lock, null, tint = look.accent) },
            trailingIcon = {
                IconButton({ draft.revealed = !draft.revealed }, enabled = !busy) {
                    Icon(if (draft.revealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        if (draft.revealed) "隐藏密码" else "显示密码", tint = look.accent)
                }
            },
            shape = rowShape, label = { Text("密码") }, singleLine = true, enabled = !busy,
            visualTransformation = if (draft.revealed) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false,
                imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { attempt() })
        )
    }
    @Composable fun Choices() {
        Text("教务身份", color = profileMuted, fontSize = 13.sp)
        LoginOptions(listOf("本科生", "研究生"), if (draft.graduate) 1 else 0, !busy) { draft.graduate = it == 1 }
        Text("访问通道", color = profileMuted, fontSize = 13.sp)
        LoginOptions(listOf("自动", "直连", "WebVPN"), channels.indexOf(draft.policy), !busy) {
            draft.policy = channels[it]
        }
        Text(when (draft.policy) {
            "direct" -> "通过校园网直接访问校内服务。"
            "webvpn" -> "通过学校 WebVPN 访问校内服务，可能需要短信验证。"
            else -> "根据当前网络自动选择通道。"
        }, color = profileMuted, fontSize = 12.sp, lineHeight = 17.sp)
    }
    @Composable fun Message() {
        if (!busy && error != null) {
            val changed = draft.lastAttempt != null && draft.policy != draft.lastAttempt
            if (changed) Text("已切换通道。", color = look.accent, fontSize = 13.sp)
            Text(if (changed) "上次登录提示　$error" else error,
                color = if (changed) profileMuted else MaterialTheme.colorScheme.error,
                fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
    @Composable fun Submit(modifier: Modifier) {
        LauncherButton({ attempt() }, enabled = ready, modifier = modifier.heightIn(min = 48.dp)) {
            Text(when {
                busy -> "正在验证…"
                error != null && draft.lastAttempt != null -> "重试登录"
                keyboard -> "登录"
                else -> "登录并同步课表"
            })
        }
    }
    if (!wide) {
        LauncherCard {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Fields()
                Choices()
                Message()
            }
        }
        Submit(Modifier.fillMaxWidth())
        Text("临时输入只在当前登录页保留。", color = if (look.hasImage) look.foreground else profileMuted,
            fontSize = 12.sp)
    } else {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (keyboard) LauncherIconButton({ focus.clearFocus() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "收起键盘", tint = profileInk)
            } else Column(Modifier.weight(.43f).fillMaxHeight().skinPanel(strong = true)
                .verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                Choices()
            }
            Column(Modifier.weight(.57f).fillMaxHeight().skinPanel(strong = true)
                .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = if (keyboard) 1.dp else 9.dp),
                verticalArrangement = Arrangement.spacedBy(if (keyboard) 0.dp else 7.dp, Alignment.CenterVertically)) {
                Fields()
                if (!keyboard) {
                    Message()
                    Submit(Modifier.fillMaxWidth())
                }
            }
            if (keyboard) {
                if (!onPassword) LauncherButton({ passwordFocus.requestFocus() }, enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("下一步") }
                else Submit(Modifier)
            }
        }
    }
}

@Composable
private fun LoginOptions(labels: List<String>, selected: Int, enabled: Boolean, choose: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    val density = LocalDensity.current
    val widths = labels.map { label ->
        with(density) { (measurer.measure(label, style, maxLines = 1).size.width.toDp() + 8.dp).coerceAtLeast(48.dp) }
    }
    @Composable fun Option(index: Int, modifier: Modifier) {
        val active = index == selected
        Box(
            modifier.heightIn(min = 48.dp).clip(rowShape)
                .skinPill(shape = rowShape, active = active)
                .selectable(active, enabled, Role.RadioButton) { choose(index) }
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(labels[index], color = if (active) LocalLook.current.onAccent else profileInk, fontSize = 14.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val gap = 6.dp
        val available = maxWidth - gap * (labels.size - 1)
        val required = widths.reduce { a, b -> a + b }
        if (available < required) {
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                labels.indices.forEach { Option(it, Modifier.fillMaxWidth()) }
            }
        } else {
            val equal = available / labels.size >= widths.max()
            val extra = (available - required) / labels.size
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                labels.indices.forEach { index ->
                    Option(index, if (equal) Modifier.weight(1f) else Modifier.width(widths[index] + extra))
                }
            }
        }
    }
}
