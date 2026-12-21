package cn.xjtu.launcher

import androidx.compose.ui.test.*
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
class AppearanceTest {
    @get:Rule val ui = createComposeRule()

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
            ui.onNodeWithContentDescription("返回").performClick()
            ui.waitForIdle()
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
