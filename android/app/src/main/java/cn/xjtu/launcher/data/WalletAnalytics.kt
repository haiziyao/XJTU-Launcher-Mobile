package cn.xjtu.launcher.data

import java.math.BigDecimal
import kotlin.math.roundToInt

internal enum class SpendingCategory(val label: String) {
    DINING("餐饮及其他"),
    MARKET_DRINK("超市水吧"),
    BATH_WATER("洗浴饮水"),
    UTILITY_NET("电费网费"),
    OTHER("其他支出")
}

internal data class CategoryShare(
    val category: SpendingCategory,
    val spentCents: Long,
    val percent: Int,
    val rows: List<ToolRow>
)

private val bathWaterKeywords = listOf(
    "浴室", "淋浴", "洗浴", "澡", "控水", "开水", "直饮", "饮水", "热水", "吹风", "洗衣"
)

private val utilityNetKeywords = listOf(
    "购电", "电费", "控电", "电控", "供电", "水电", "网费", "网络", "宽带"
)

private val marketDrinkKeywords = listOf(
    "超市", "便利", "水吧", "饮品", "奶茶", "咖啡", "瑞幸", "库迪", "蜜雪",
    "烘焙", "面包", "蛋糕", "水果", "商贸", "天猫", "罗森", "7-11", "零售", "甜品", "茶饮", "果汁"
)

private val diningKeywords = listOf(
    "康桥", "梧桐", "涵英", "小康桥", "食堂", "餐厅", "餐饮", "快餐", "美食",
    "面", "粉", "粥", "饭", "食府", "清真", "朗清", "惠风", "和鸣", "同和",
    "思源", "饺", "包", "饼", "烧烤", "麻辣", "卤", "风味", "教工", "西迁"
)

internal fun classifyCampusExpense(merchant: String, kind: String): SpendingCategory {
    val combined = (merchant + " " + kind).lowercase()
    // Check personal bath/water BEFORE utility so "淋浴控水" stays in personal BATH_WATER.
    if (bathWaterKeywords.any { combined.contains(it) }) return SpendingCategory.BATH_WATER
    if (utilityNetKeywords.any { combined.contains(it) }) return SpendingCategory.UTILITY_NET
    if (marketDrinkKeywords.any { combined.contains(it) }) return SpendingCategory.MARKET_DRINK
    if (diningKeywords.any { combined.contains(it) }) return SpendingCategory.DINING
    return SpendingCategory.OTHER
}

internal fun formatYuan(cents: Long): String = BigDecimal.valueOf(cents, 2).let {
    (if (it.signum() < 0) "−¥" else "¥") + it.abs().setScale(2).toPlainString()
}

internal fun computeCategoryShares(rows: List<ToolRow>): List<CategoryShare> {
    val amountMap = SpendingCategory.entries.associateWith { 0L }.toMutableMap()
    val rowMap = SpendingCategory.entries.associateWith { mutableListOf<ToolRow>() }
    var totalExpense = 0L

    for (row in rows) {
        val tx = row.transaction ?: continue
        if (tx.date == null || tx.unknown || tx.cents >= 0L) continue
        val absCents = -tx.cents
        totalExpense += absCents
        // Keep the school's ambiguous "other" bucket inside dining so a
        // canteen charge can never reappear as a separate "other" category.
        val cat = classifyCampusExpense(row.title, tx.kind).let {
            if (it == SpendingCategory.OTHER) SpendingCategory.DINING else it
        }
        amountMap[cat] = (amountMap[cat] ?: 0L) + absCents
        rowMap.getValue(cat).add(row)
    }

    if (totalExpense <= 0L) return emptyList()

    val nonZero = SpendingCategory.entries.mapNotNull { cat ->
        val amt = amountMap[cat] ?: 0L
        if (amt <= 0L) null else cat to amt
    }
    if (nonZero.isEmpty()) return emptyList()

    val rawPercents = nonZero.map { (cat, amt) ->
        Triple(cat, amt, ((amt.toDouble() * 100.0) / totalExpense.toDouble()).roundToInt().coerceIn(1, 100))
    }
    val diff = 100 - rawPercents.sumOf { it.third }
    val maxIdx = rawPercents.indices.maxByOrNull { rawPercents[it].second } ?: 0
    return rawPercents.mapIndexed { idx, (cat, amt, pct) ->
        val adjusted = if (idx == maxIdx) (pct + diff).coerceIn(1, 100) else pct
        CategoryShare(
            category = cat,
            spentCents = amt,
            percent = adjusted,
            rows = rowMap.getValue(cat)
        )
    }
}
