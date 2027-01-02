package cn.xjtu.launcher

import cn.xjtu.launcher.feature.campus.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CampusNewScreensTest {

    @Test
    fun fitnessYearsSortNewestFirstWithFallRetestOnTop() {
        val raw = JSONObject().put(
            "data",
            JSONArray()
                .put(JSONObject().put("year", "2025").put("name", "2025学年"))
                .put(JSONObject().put("year", "2024").put("name", "2024学年"))
                .put(JSONObject().put("year", "2021").put("name", "2021学年"))
                .put(JSONObject().put("year", "20263").put("name", "2026年秋季补测").put("checked", true))
        )
        val sorted = parseFitnessYears(raw)
        assertEquals(listOf("20263", "2025", "2024", "2021"), sorted.map { it.year })
        assertEquals("2026年秋季补测", sorted.first().name)
    }

    @Test
    fun fitnessRadarBuildsFiveAxesFromSevenItems() {
        val items = listOf(
            FitnessItemUi(1, "BMI", "21.5", 100.0, "100", "优秀"),
            FitnessItemUi(2, "肺活量", "4200", 85.0, "85", "良好"),
            FitnessItemUi(3, "50米跑", "7.1", 80.0, "80", "良好"),
            FitnessItemUi(4, "立定跳远", "240", 90.0, "90", "优秀"),
            FitnessItemUi(5, "坐位体前屈", "16", 70.0, "70", "及格"),
            FitnessItemUi(6, "引体向上", "10", 80.0, "80", "良好"),
            FitnessItemUi(7, "1000米跑", "3'50", 78.0, "78", "及格")
        )
        val axes = buildFitnessRadarAxes(items)
        assertEquals(5, axes.size)
        assertEquals("身体形态", axes[0].label)
        assertEquals("100", axes[0].scoreText)
        assertEquals("速度爆发", axes[2].label)
        assertEquals("85", axes[2].scoreText)
        assertEquals("力量柔韧", axes[3].label)
        assertEquals("75", axes[3].scoreText)
        assertEquals("耐力", axes[4].label)
        assertEquals("78", axes[4].scoreText)
    }

    @Test
    fun electricityFeeItemsPutElectricityFirstAndParseBalance() {
        val itemsReply = JSONObject().put(
            "data",
            JSONArray()
                .put(JSONObject().put("id", "10").put("name", "校园网费").put("flag", "00000"))
                .put(JSONObject().put("id", "22").put("name", "兴庆校区宿舍电费").put("flag", "00004"))
        )
        val items = parseElectricityFeeItems(itemsReply)
        assertEquals("22", items.first().id)
        assertTrue(items.first().isElectricity)
        assertEquals(4, items.first().enterMode)

        val balMap = parseElectricityBalance(
            JSONObject()
                .put(
                    "showData",
                    JSONObject()
                        .put("房间", "东13舍-402")
                        .put("剩余电量", "8.50 度")
                )
                .put("tipinfo", "低于10度请及时购电")
        )
        assertEquals("8.50", balMap.headline)
        assertEquals("度", balMap.unit)
        assertTrue(balMap.isLow)
        assertEquals(2, balMap.details.size)
        assertEquals("低于10度请及时购电", balMap.tip)

        val balStr = parseElectricityBalance(
            JSONObject().put("showData", "房间：B区2号楼301\n剩余金额：42.60元")
        )
        assertEquals("¥42.60", balStr.headline)
        assertEquals("", balStr.unit)
        assertFalse(balStr.isLow)

        val wy = parseWenyuanElectricitySnapshot(
            "学生用电缴费\n缴费地址\n东区公寓/东3楼/3层/309寝室/空调\n剩余 77.47 元\n充值",
            nowMs = 123456L
        )
        assertNotNull(wy)
        assertEquals("东区公寓/东3楼/3层/309寝室/空调", wy!!.address)
        assertEquals("¥77.47", wy.balanceText)
        assertFalse(wy.isLow)

        val wyLow = parseWenyuanElectricitySnapshot("东区公寓/东3楼/3层/309寝室/照明\n剩余 8.50 元")
        assertNotNull(wyLow)
        assertTrue(wyLow!!.isLow)
    }

    @Test
    fun sportsCourseAndGradesParseCleanly() {
        val coursesReply = JSONObject().put(
            "data",
            JSONArray().put(
                JSONObject()
                    .put("course_id", "649")
                    .put("course_name", "")
                    .put("name", "乒乓球（1）")
                    .put("teacher", "张老师")
                    .put("term", "2026-2027-1")
                    .put("place", "文体中心")
            )
        )
        val courses = parseSportsCourses(coursesReply)
        assertEquals(1, courses.size)
        assertEquals("649", courses[0].courseId)
        assertEquals("乒乓球（1）", courses[0].name)

        val gradesReply = JSONObject().put(
            "data",
            JSONArray().put(
                JSONObject()
                    .put("course_id", "649")
                    .put("name", "乒乓球（1）")
                    .put("total_score", "88.5")
                    .put("grade", "良好")
                    .put(
                        "items",
                        JSONArray().put(
                            JSONObject()
                                .put("name", "课外锻炼")
                                .put("original_score", "95")
                                .put("weight", "20%")
                                .put("score", "19")
                        )
                    )
            )
        )
        val grades = parseSportsGrades(gradesReply)
        assertEquals(1, grades.size)
        assertEquals("88.5", grades[0].totalScore)
        assertEquals(1, grades[0].items.size)
        assertEquals("课外锻炼", grades[0].items[0].name)
    }
}
