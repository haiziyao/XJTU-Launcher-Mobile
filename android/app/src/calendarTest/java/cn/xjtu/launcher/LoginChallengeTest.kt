package cn.xjtu.launcher

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.AuthState
import cn.xjtu.launcher.data.Challenge
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.profile.Profile
import cn.xjtu.launcher.platform.wallpaper.Wallpaper
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
class LoginChallengeTest {
    @get:Rule val ui = createComposeRule()

    @Test fun webVpnUndergraduateMovesFromLoginToConfirmationToCodeEntry() {
        val state = mutableStateOf(AuthState())
        val answers = mutableListOf<String>()
        fun challenge(kind: String) = AuthState(challenge = Challenge(kind, null, null, emptyList()))
        ui.setContent {
            LauncherTheme {
                Profile(state.value, { _, _, route, graduate ->
                    assertEquals("webvpn", route)
                    assertEquals(false, graduate)
                    state.value = challenge("confirmSms")
                }, {
                    answers += it
                    if (it == "send") state.value = challenge("sms")
                }, {}, {}, {}, Wallpaper(null, {}, {}), "", false, {}, true, {})
            }
        }
        ui.waitForIdle()
        val fields = ui.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("synthetic")
        fields[1].performTextInput("example")
        ui.onNodeWithText("WebVPN").performScrollTo().performClick()
        ui.onNodeWithText("登录并同步课表").performScrollTo().performClick()
        ui.onNodeWithText("发送验证码").assertIsDisplayed().performClick()
        ui.onNodeWithText("短信验证码").assertIsDisplayed()
        ui.onNode(hasSetTextAction()).performTextInput("123456")
        ui.onNodeWithText("继续验证").performClick()
        ui.runOnIdle { assertEquals(listOf("send", "123456"), answers) }
    }
}
