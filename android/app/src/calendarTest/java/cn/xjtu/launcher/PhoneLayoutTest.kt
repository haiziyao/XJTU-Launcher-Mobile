package cn.xjtu.launcher

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.app.labels
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.design.components.BottomBar
import cn.xjtu.launcher.feature.home.Today
import java.time.LocalDate
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w480dp-h1040dp-mdpi")
class PhoneLayoutTest {
    @get:Rule val ui = createComposeRule()

    @Test fun homeWidthsAndFontScales() {
        // Approximate 1216:2640 at 3.5 px/dp, plus common Android window sizes.
        val cases = listOf(320 to 568, 347 to 754, 360 to 720, 375 to 812,
            393 to 873, 412 to 915, 432 to 960)
        var size by mutableStateOf(cases.first())
        var scale by mutableFloatStateOf(1f)
        val today = LocalDate.of(2026, 12, 22)
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                LauncherTheme {
                    Column(Modifier.size(size.first.dp, size.second.dp).padding(top = 40.dp, bottom = 24.dp)) {
                        Box(Modifier.weight(1f)) {
                            Today(today, {}, emptyList(), today = today, termStart = today.minusWeeks(14),
                                refresh = {}, changeWallpaper = {}, shortcut = {}) {}
                        }
                        BottomBar(0) {}
                    }
                }
            }
        }
        for (device in cases) for (font in listOf(1f, 1.2f, 1.5f)) {
            ui.runOnIdle { size = device; scale = font }
            val spec = "$device @ $font"
            fun text(label: String) = ui.onNodeWithText(label).getUnclippedBoundsInRoot()
            fun icon(label: String) = ui.onNodeWithContentDescription(label).getUnclippedBoundsInRoot()
            val search = icon("搜索")
            val last = if (font > 1.25f) "成绩" else if (device.first >= 400) "空闲教室" else "思源学堂"
            assertTrue("$spec $last ${text(last)} search $search", text(last).right <= search.left + 2.dp)
            assertTrue(spec, text("第 15 周").right <= icon("刷新日程").left)
            labels.forEach { ui.onNodeWithText(it).assertIsDisplayed() }
            assertTrue(spec, search.bottom < text("首页").top && text("首页").bottom <= device.second.dp - 24.dp)
            val before = text("日历").top
            ui.onNodeWithText("微课表").performClick()
            ui.onNodeWithText("完整课表 ›").assertIsDisplayed()
            assertTrue(spec, before == text("日历").top && search == icon("搜索"))
            ui.onNodeWithText("日历").performClick()
        }
    }

    @Test fun sixWeekMonthAndWeekendSchedule() {
        val sunday = LocalDate.of(2026, 3, 29)
        var full by mutableStateOf(false)
        var width by mutableIntStateOf(320)
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                LauncherTheme {
                    Box(Modifier.size(width.dp, 680.dp)) {
                        if (!full) Today(sunday, {}, emptyList(), today = sunday, shortcut = {}) {}
                        else cn.xjtu.launcher.feature.schedule.Week(
                            sunday, {}, listOf(cn.xjtu.launcher.data.Course("测试课", "东二", sunday, 1, 2)),
                            today = sunday, termStart = sunday.minusWeeks(15), refresh = {},
                            edits = cn.xjtu.launcher.data.rememberCourseEdits("synthetic"))
                    }
                }
            }
        }
        ui.onNodeWithContentDescription("4月5日 星期日").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("日历").performScrollTo()
        ui.onNodeWithText("微课表").performClick()
        ui.onNodeWithText("完整课表 ›").assertIsDisplayed()
        ui.runOnIdle { full = true }
        val addAction = SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions) and hasText("课表")
        ui.waitUntil(5000) { ui.onAllNodes(addAction).fetchSemanticsNodes().isNotEmpty() }
        for (w in listOf(320, 347, 360, 393, 412, 432)) {
            ui.runOnIdle { width = w }
            val arrow = ui.onNodeWithContentDescription("下一周").assertIsDisplayed().getUnclippedBoundsInRoot()
            val title = ui.onNodeWithText("课表").assertIsDisplayed().getUnclippedBoundsInRoot()
            val prev = ui.onNodeWithContentDescription("上一周").getUnclippedBoundsInRoot()
            assertTrue("$w $title $prev $arrow", title.right <= prev.left && arrow.right <= w.dp)
            // At 150% the seven columns scroll independently of the period labels.
            val period = ui.onNodeWithText("1").assertIsDisplayed()
            val left = period.getUnclippedBoundsInRoot().left
            for (d in 23..29) {
                val date = ui.onNodeWithText(d.toString()).performScrollTo().assertIsDisplayed()
                val bounds = date.getUnclippedBoundsInRoot()
                assertTrue("$w day $d: $bounds", bounds.left > left && bounds.right <= w.dp)
            }
            assertTrue("$w period moved", period.assertIsDisplayed().getUnclippedBoundsInRoot().left == left)
            ui.onNodeWithText("23").performScrollTo().assertIsDisplayed()
            ui.onNodeWithContentDescription("添加课程").assertDoesNotExist()
            val actions = ui.onNode(addAction).assertIsDisplayed().fetchSemanticsNode().config[SemanticsActions.CustomActions]
            assertTrue(actions.any { it.label == "添加课程" })
        }
    }

    @Test fun remainingDestinationsKeepActionsReachable() {
        val data = cn.xjtu.launcher.data.CampusData { _, _, _ -> error("offline") }
        val feed = cn.xjtu.launcher.feature.community.CommunityFeed(0L)
        var destination by mutableIntStateOf(2)
        var size by mutableStateOf(320 to 568)
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                LauncherTheme {
                    Box(Modifier.size(size.first.dp, (size.second - 146).dp)) {
                        when (destination) {
                            2 -> cn.xjtu.launcher.feature.community.CommunityHome(feed,
                                androidx.compose.foundation.rememberScrollState(), {}, {}, {})
                            3 -> cn.xjtu.launcher.feature.campus.Campus(false, data) {}
                            else -> cn.xjtu.launcher.feature.profile.Profile(
                                cn.xjtu.launcher.data.AuthState(), { _,_,_,_ -> }, {}, {}, {}, {},
                                cn.xjtu.launcher.platform.wallpaper.Wallpaper(null, {}, {}),
                                "", false, {}, false, {})
                        }
                    }
                }
            }
        }
        val actions = listOf(listOf("聊天室", "OpenLife"), listOf("成绩与考试", "图书馆"),
            listOf("外观与壁纸", "账号管理"))
        for (device in listOf(320 to 568, 347 to 754, 360 to 720, 412 to 915)) {
            actions.forEachIndexed { index, names ->
                ui.runOnIdle { size = device; destination = index + 2 }
                for (name in names) {
                    val bounds = ui.onNodeWithText(name).performScrollTo().assertIsDisplayed().getUnclippedBoundsInRoot()
                    assertTrue("$device $name $bounds", bounds.left >= 0.dp && bounds.right <= device.first.dp)
                }
            }
        }
    }
}
