package cn.xjtu.launcher

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.*
import org.json.JSONObject
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h568dp-mdpi")
class CheckinUiTest {
    @get:Rule val ui = createComposeRule()
    @Test fun pendingWebVpnRecordShowsBothManagementActions() {
        val review = libraryReview(JSONObject("""{"status":"ok","data":{"ticket":{
            "area":"西区","seat":"001","state":"待入馆","actions":["cancel","checkin"],
            "canChange":true,"canCancel":true,"unrecognizedAction":false}}}"""))
        val actions = mutableListOf<String>()
        ui.setContent { LauncherTheme { LibraryReviewDialog(review, {}, { actions.add(it) }, true) } }
        ui.onNodeWithText("L06", substring = true).assertDoesNotExist()
        ui.onNodeWithText("入馆签到").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithText("取消预约").performScrollTo().assertIsDisplayed().performClick()
        Assert.assertEquals(listOf("checkin","prepareCancel"), actions)
    }

    @Test fun arrivalDoesNotCarryAcrossDrafts() {
        val enabled = mutableStateOf(false)
        val draft = mutableStateOf(LibraryReview("确认预约",token=1,operation="book"))
        var action = ""
        ui.setContent { LauncherTheme { LibraryReviewDialog(draft.value, {}, { action = it }, true, enabled.value) } }
        val row = ui.onNodeWithText("我已到馆，预约后自动签到")
        row.assertDoesNotExist()
        ui.runOnIdle { enabled.value = true }
        row.assertIsOff().performClick()
        ui.onNodeWithText("预约并签到").performClick()
        Assert.assertEquals("confirmArrived",action)
        ui.runOnIdle { draft.value = draft.value.copy(token=2) }
        row.assertIsOff()
        ui.runOnIdle { draft.value = draft.value.copy(operation="change") }
        row.assertDoesNotExist()
    }
}
