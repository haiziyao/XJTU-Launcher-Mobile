package cn.xjtu.launcher

import androidx.compose.ui.test.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.AuthState
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.feature.profile.*
import cn.xjtu.launcher.platform.wallpaper.Wallpaper
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
class AppearanceTest {
    @get:Rule val ui = createComposeRule()

    private fun assertAccountLabelsFit() {
        for (label in listOf("登录校园账号", "登录后同步课表")) {
            val layout = mutableListOf<TextLayoutResult>()
            ui.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { Assert.assertTrue(it(layout)) }
            val text = layout.single()
            Assert.assertEquals(label, 1, text.lineCount)
            Assert.assertEquals(label, label.length, text.getLineEnd(0, visibleEnd = true))
            Assert.assertFalse(label, text.isLineEllipsized(0))
            Assert.assertTrue(label, text.getLineRight(0) <= text.size.width)
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun compactPortraitKeepsAccountAndAvatarActionsSeparate() {
        ui.setContent {
            LauncherTheme {
                Box(Modifier.width(320.dp)) {
                    Profile(AuthState(), { _,_,_,_ -> }, {}, {}, {}, {}, Wallpaper(null, {}, {}),
                        "", false, {}, false, {})
                }
            }
        }
        assertAccountLabelsFit()
        ui.onNodeWithText("更换头像").assertIsDisplayed().performClick()
        ui.onNodeWithText("恢复默认配色").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("登录校园账号").performClick()
        ui.onNodeWithText("登录并同步课表").performScrollTo().assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w800dp-h360dp-land-mdpi")
    fun compactLandscapeUsesTheFullColumnForAccountText() {
        ui.setContent {
            LauncherTheme {
                // Leave room for navigation, cutouts and system bars on a small phone.
                Box(Modifier.width(612.dp)) {
                    Profile(AuthState(), { _,_,_,_ -> }, {}, {}, {}, {}, Wallpaper(null, {}, {}),
                        "", false, {}, false, {})
                }
            }
        }
        assertAccountLabelsFit()
        ui.onNodeWithText("更换头像").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("恢复默认配色").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("返回").assertIsDisplayed().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("账号管理").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("尚未登录").assertIsDisplayed()
        ui.onNodeWithContentDescription("返回").assertIsDisplayed().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("校园登录").assertIsDisplayed().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("登录并同步课表").performScrollTo().assertIsDisplayed()
    }

    @Test fun profileOpensIndependentPages() {
        var picked = false
        ui.setContent {
            LauncherTheme {
                Profile(AuthState(), { _,_,_,_ -> }, {}, {}, {}, {},
                    Wallpaper(null, { picked = true }, { error("unexpected clear") }),
                    "", false, {}, false, {})
            }
        }
        fun tap(label: String) {
            ui.onNodeWithText(label).performScrollTo().performClick()
            ui.waitForIdle()
        }
        fun back() {
            // The portrait header scrolls with the settings. The display mode row can
            // move Back off-screen after scrolling to the theme color controls.
            ui.onNodeWithContentDescription("返回").performScrollTo().assertIsDisplayed().performClick()
            ui.waitForIdle()
            ui.onNodeWithContentDescription("返回").assertDoesNotExist()
        }
        tap("账号管理")
        ui.onNodeWithText("尚未登录").assertExists()
        back()
        tap("更换头像")
        ui.onNodeWithText("恢复默认配色").assertExists()
        back()
        tap("外观与壁纸")
        tap("玻璃镜面")
        tap("秋")
        val saved = Appearance(RuntimeEnvironment.getApplication())
        Assert.assertTrue(saved.glass)
        Assert.assertEquals(2, saved.season)
        Assert.assertEquals(1.5f, saved.blur, 0f)
        tap("关闭")
        Assert.assertEquals(NO_SEASON, Appearance(RuntimeEnvironment.getApplication()).season)
        tap("跟随节气")
        tap("默认")
        Assert.assertEquals(AUTO_SEASON, Appearance(RuntimeEnvironment.getApplication()).mode)
        ui.onNodeWithContentDescription("松绿").performScrollTo().performClick()
        Assert.assertEquals(0xff2c8653.toInt(), Appearance(RuntimeEnvironment.getApplication()).accentChoice)
        ui.onNodeWithContentDescription("自定义主题色").performScrollTo().performClick()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithContentDescription("自定义主题色").performScrollTo().performClick()
        ui.onAllNodes(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo(44f, 0f..255f)))
            .onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(200f) }
        ui.onNodeWithText("确定").performClick()
        Assert.assertEquals(0xffc88653.toInt(), Appearance(RuntimeEnvironment.getApplication()).accentChoice)
        tap("跟随主题")
        Assert.assertEquals(0, Appearance(RuntimeEnvironment.getApplication()).accentChoice)
        tap("从相册选择")
        Assert.assertTrue(picked)
        back()
        tap("字体美化")
        tap("正文")
        tap("衬线")
        Assert.assertEquals(1, Appearance(RuntimeEnvironment.getApplication()).faces[1].family)
        tap("恢复系统字体")
        back()
        tap("个人头像")
        ui.onNodeWithText("恢复默认配色").assertExists()
    }

    @Test fun customPhotoDoesNotInheritSeasonalStampsOrLoseTheme() {
        val ctx = RuntimeEnvironment.getApplication()
        Appearance(ctx).apply {
            mode = 3
            hasImage = true
            Assert.assertEquals(NO_SEASON, season)
            chooseAccent(0xffffffff.toInt())
            Assert.assertTrue(accent.luminance() <= .183f)
            hasImage = false
            Assert.assertEquals(3, season)
            chooseAccent(0)
            Assert.assertEquals(palettes[4].accent, accent)
        }
    }

    @Test fun preferencesAndCropBounds() {
        val ctx = RuntimeEnvironment.getApplication()
        Appearance(ctx).apply { shade = 26; opacity = 74; blur = 7f; saveWall() }
        Appearance(ctx).apply {
            Assert.assertEquals(listOf(26, 74, 3f), listOf(shade, opacity, blur))
        }
        Portrait(ctx, "student:graduate").apply { color = 3; save() }
        Assert.assertEquals(0, Portrait(ctx, "student:undergrad").color)
        Assert.assertEquals(3, Portrait(ctx, "student:graduate").color)
        Assert.assertEquals(0f, cropOffset(1f, 1f, 1f), 0f)
        Assert.assertEquals(-1.5f, cropOffset(-2f, 2f, 2f), 0f)
    }
}
