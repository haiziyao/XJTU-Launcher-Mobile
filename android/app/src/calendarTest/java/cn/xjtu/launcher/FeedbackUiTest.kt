package cn.xjtu.launcher

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.diagnostics.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h568dp-mdpi")
class FeedbackUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun firstErrorAndSettingsRespectChoice() {
        val sent = mutableListOf<Incident>()
        val event = Incident(Fault.Redirect, RouteMode.Auto, 401)
        val gate = FeedbackGate(null, {}, { sent.add(it) })
        ui.setContent { LauncherTheme { FeedbackSetting(gate); FeedbackPrompt(gate) } }
        val setting = ui.onNodeWithText("自动上报技术问题")
        setting.assertIsOff()
        ui.runOnIdle { gate.record(event) }
        ui.onNodeWithText("不允许").performScrollTo().performClick()
        ui.runOnIdle { gate.record(event) }
        ui.onNodeWithText("允许").assertDoesNotExist()
        setting.performClick()
        ui.onNodeWithText("允许").performScrollTo().performClick()
        setting.assertIsOn()
        Assert.assertTrue(sent.isEmpty())
        ui.runOnIdle { gate.record(event) }
        setting.performClick()
        setting.assertIsOff()
        ui.runOnIdle { gate.record(event) }
        Assert.assertEquals(listOf(event), sent)
    }
}
