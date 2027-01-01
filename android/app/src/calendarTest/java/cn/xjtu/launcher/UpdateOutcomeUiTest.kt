package cn.xjtu.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.settings.Updates
import cn.xjtu.launcher.platform.update.INSTALL_NOTICE
import cn.xjtu.launcher.platform.update.INSTALL_SESSION
import cn.xjtu.launcher.platform.update.InstallNotice
import cn.xjtu.launcher.platform.update.updates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-mdpi")
class UpdateOutcomeUiTest {
    @get:Rule val ui = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    private fun status(id: Int, result: Int) {
        UpdateReceiver().onReceive(context, Intent()
            .putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
            .putExtra(PackageInstaller.EXTRA_STATUS, result)
            .putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, "private system diagnostic"))
    }

    @Test fun cancellationUpdatesOpenPageAndIgnoresAnOlderSession() {
        val prefs = context.updates
        prefs.edit().clear().putInt("target", 50).putInt(INSTALL_SESSION, 7).commit()
        ui.setContent { LauncherTheme { Updates {} } }
        ui.runOnIdle {
            status(6, PackageInstaller.STATUS_FAILURE_ABORTED)
            assertEquals(50, prefs.getInt("target", 0))
            assertFalse(prefs.contains(INSTALL_NOTICE))
            status(7, PackageInstaller.STATUS_FAILURE_ABORTED)
        }
        ui.onNodeWithText(InstallNotice.Cancelled.message).assertExists()
        ui.onNodeWithText("重新检查").assertIsEnabled()
        ui.runOnIdle {
            assertFalse(prefs.contains("target"))
            assertFalse(prefs.contains(INSTALL_NOTICE))
        }
    }

    @Test fun failedInstallAfterLeavingPageUsesLocalTextAndCanBeCheckedAgain() {
        val prefs = context.updates
        prefs.edit().clear().putInt("target", 51).putInt(INSTALL_SESSION, 8).commit()
        status(8, PackageInstaller.STATUS_FAILURE_INVALID)
        assertEquals(InstallNotice.Failed.name, prefs.getString(INSTALL_NOTICE, null))
        ui.setContent { LauncherTheme { Updates {} } }
        ui.onNodeWithText(InstallNotice.Failed.message).assertExists()
        ui.onNodeWithText("private system diagnostic").assertDoesNotExist()
        ui.onNodeWithText("重新检查").assertIsEnabled()
        ui.runOnIdle { assertFalse(prefs.contains(INSTALL_NOTICE)) }
    }

    @Test fun successStillNeedsTheNextLaunchToVerifyTheInstalledVersion() {
        val prefs = context.updates
        prefs.edit().clear().putInt("target", 52).putInt(INSTALL_SESSION, 9).commit()
        status(9, PackageInstaller.STATUS_SUCCESS)
        assertEquals(52, prefs.getInt("target", 0))
        assertFalse(prefs.contains(INSTALL_NOTICE))
    }
}
