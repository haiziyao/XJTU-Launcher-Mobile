package cn.xjtu.launcher

import android.graphics.Bitmap
import android.util.Base64
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.data.AuthState
import cn.xjtu.launcher.data.Challenge
import cn.xjtu.launcher.data.accountId
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.account.ChallengePanel
import cn.xjtu.launcher.feature.profile.Profile
import cn.xjtu.launcher.platform.wallpaper.Wallpaper
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w640dp-h360dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LoginRecoveryUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun captchaStaysBesideFocusedFieldWhenKeyboardOpens() {
        val image = ByteArrayOutputStream().use { stream ->
            val bitmap = Bitmap.createBitmap(120, 48, Bitmap.Config.ARGB_8888)
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        }
        val prompt = Challenge("captcha", null, image, emptyList())
        val answers = mutableListOf<String>()
        val inline = mutableStateOf(false)
        ui.setContent {
            LauncherTheme {
                Box(Modifier.size(400.dp, if (inline.value) 86.dp else 350.dp)) {
                    ChallengePanel(prompt, false, { answers.add(it) }, inline = inline.value)
                }
            }
        }
        ui.onNodeWithContentDescription("图形验证码").assertIsDisplayed()
        ui.onNode(hasSetTextAction()).performTextInput("A2")
        ui.runOnIdle { inline.value = true }
        ui.onNodeWithContentDescription("图形验证码").assertIsDisplayed()
        ui.onNode(hasSetTextAction()).assertIsFocused().assertTextContains("A2")
        ui.onNodeWithText("继续验证").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(listOf("A2"), answers) }
    }

    @Test fun malformedCaptchaOffersNoSubmitEvenInCompactLayout() {
        val prompt = Challenge("captcha", null, "AQID", emptyList())
        ui.setContent {
            LauncherTheme {
                ChallengePanel(prompt, false, { error("不可提交损坏的验证码") }, inline = true)
            }
        }
        ui.onNodeWithText("无法显示图形验证码，请返回后重试。").assertIsDisplayed()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithText("继续验证").assertDoesNotExist()
    }

    @Test fun offlineLoginUsesTheRestoredIdentityAndRoute() {
        val auth = AuthState(account = "fixture", offline = true, policy = "webvpn")
        ui.setContent {
            LauncherTheme {
                Profile(auth, { _, _, _, _ -> }, {}, {}, {}, {}, Wallpaper(null, {}, {}),
                    accountId("fixture", true), false, {}, false, {}, initialPage = "账号管理")
            }
        }
        ui.onNodeWithText("重新登录").performScrollTo().performClick()
        ui.onNodeWithText("研究生").assertIsSelected()
        ui.onNodeWithText("WebVPN").assertIsSelected()
        ui.onNodeWithText("本科生").performClick().assertIsSelected()
    }
}
