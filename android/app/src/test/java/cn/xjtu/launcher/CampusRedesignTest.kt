package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.feature.campus.normalizeAttendanceStatus
import cn.xjtu.launcher.feature.campus.sanitizeRunningRulesText
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CampusRedesignTest {

    @Test
    fun splitsBathWaterFromDormElectricityAndClassifiesFiveCategories() {
        assertEquals(SpendingCategory.DINING, classifyCampusExpense("康桥苑二楼快餐", "二维码支付"))
        assertEquals(SpendingCategory.MARKET_DRINK, classifyCampusExpense("梧桐苑一楼水吧", "消费"))
        assertEquals(SpendingCategory.BATH_WATER, classifyCampusExpense("东区浴室", "淋浴扣费"))
        assertEquals(SpendingCategory.BATH_WATER, classifyCampusExpense("西13舍淋浴控水", "消费"))
        assertEquals(SpendingCategory.UTILITY_NET, classifyCampusExpense("学生宿舍控电", "购电"))
        assertEquals(SpendingCategory.UTILITY_NET, classifyCampusExpense("网信中心", "网费缴纳"))
        assertEquals(SpendingCategory.OTHER, classifyCampusExpense("校医院门诊", "消费"))
    }

    @Test
    fun categorySharesHideZeroBucketsAndExcludeRecharges() {
        val rows = walletRows(
            JSONArray(
                """[
                  {"time":"2026-12-30 12:05:00","merchant":"康桥苑二楼快餐","kind":"二维码支付","cents":-1460},
                  {"time":"2026-12-29 21:30:00","merchant":"东区浴室","kind":"淋浴","cents":-1000},
                  {"time":"2026-12-28 19:00:00","merchant":"宿舍购电平台","kind":"购电","cents":-5000},
                  {"time":"2026-12-27 09:00:00","merchant":"支付宝圈存","kind":"充值","cents":10000,"income":true}
                ]"""
            )
        )
        val shares = computeCategoryShares(rows)
        assertEquals(
            listOf(SpendingCategory.DINING, SpendingCategory.BATH_WATER, SpendingCategory.UTILITY_NET),
            shares.map { it.category }
        )
        assertEquals(100, shares.sumOf { it.percent })
        assertEquals(5000L, shares.first { it.category == SpendingCategory.UTILITY_NET }.spentCents)
    }

    @Test
    fun unmatchedSpendingJoinsDiningInsteadOfASeparateOtherBucket() {
        val rows = walletRows(
            JSONArray(
                """[
                  {"time":"2026-12-30 12:05:00","merchant":"菜组","kind":"二维码支付","cents":-1320},
                  {"time":"2026-12-30 12:06:00","merchant":"校医院门诊","kind":"消费","cents":-500}
                ]"""
            )
        )
        val shares = computeCategoryShares(rows)
        assertEquals(listOf(SpendingCategory.DINING), shares.map { it.category })
        assertEquals(1820L, shares.single().spentCents)
        assertEquals(SpendingCategory.OTHER, classifyCampusExpense("校医院门诊", "消费"))
    }

    @Test
    fun studyPlanStoreOrdersPriorityAndCarriesOverUnfinishedPlans() {
        val store = StudyPlanStore(prefs = null, accountKey = "stu43")
        val yesterday = LocalDate.of(2026, 12, 30)
        val today = LocalDate.of(2026, 12, 31)

        val unfinishedYesterday = requireNotNull(store.add("整理线代错题本", yesterday, nowMillis = 10L))
        val normalToday = requireNotNull(store.add("下午钱图自习 2h", today, priority = false, nowMillis = 20L))
        val priorityToday = requireNotNull(store.add("背六级单词 50 个", today, priority = true, nowMillis = 30L))

        assertEquals(listOf(priorityToday.id, normalToday.id), store.todayItems(today).map { it.id })
        store.toggleDone(priorityToday.id)
        assertEquals(listOf(normalToday.id, priorityToday.id), store.todayItems(today).map { it.id })
        assertEquals(listOf(unfinishedYesterday.id), store.carryOverCandidates(today).map { it.id })
        assertEquals(1, store.carryOverToToday(today))
        assertTrue(store.carryOverCandidates(today).isEmpty())
    }

    @Test
    fun gpaSimulatorConvertsXjtuScoresAndCalculatesDelta() {
        assertEquals(4.3, scoreToXjtuGpa(96.0), 1e-6)
        assertEquals(4.0, scoreToXjtuGpa(91.0), 1e-6)
        val rows = listOf(
            Record("高等数学", "5.0 学分", "92", listOf("学分" to "5.0", "成绩" to "92", "绩点" to "4.0", "结果" to "通过"), "2026-1"),
            Record("大学物理", "5.0 学分", "79", listOf("学分" to "5.0", "成绩" to "79", "绩点" to "3.0", "结果" to "通过"), "2026-1")
        )
        val base = calculateGradeStats(rows)
        assertEquals(3.5, requireNotNull(base.gpa), 1e-6)
        val withSim = calculateGradeStats(rows, simulated = listOf(SimulatedCourse("s1", "网络", 10.0, 96.0, 4.3)))
        assertEquals("+0.40", formatGpaDelta(base.gpa, withSim.gpa))
    }

    @Test
    fun normalizesKnownEnglishAttendanceStatuses() {
        assertEquals("正常", normalizeAttendanceStatus("NORMAL"))
        assertEquals("缺勤", normalizeAttendanceStatus("absent"))
        assertEquals("迟到", normalizeAttendanceStatus("LATE"))
        assertEquals("早退", normalizeAttendanceStatus("early_leave"))
        assertEquals("请假", normalizeAttendanceStatus("EXCUSED"))
        assertEquals("NEW", normalizeAttendanceStatus("NEW"))
        assertNull(normalizeAttendanceStatus(" "))
    }

    @Test
    fun noticePageCarriesDateCategoryAndOpaqueNextPage() {
        val page = toolPage(
            "notices",
            JSONObject(
                """{"status":"ok","data":{"items":[{"title":"关于选课的通知","url":"https://dean.xjtu.edu.cn/info/1/2.htm","date":"2026-12-01","category":"教学通知"}],"nextPage":624}}"""
            )
        )
        assertEquals(624, page.nextPage)
        assertEquals("2026-12-01 · 教学通知", page.rows.single().detail)
        assertEquals("关于选课的通知", page.rows.single().title)
    }

    @Test
    fun runningRulesNeverLeakVueTemplateCode() {
        val rules = sanitizeRunningRulesText("{{title}}\n{{data.total_score_num}}次")
        assertTrue(rules.isNotEmpty())
        assertTrue(rules.none { "{{" in it || "}}" in it })
        assertTrue(rules.any { "20" in it })
    }
}
