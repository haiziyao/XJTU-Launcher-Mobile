package cn.xjtu.launcher.data

import kotlin.math.abs

internal data class SimulatedCourse(
    val id: String,
    val name: String,
    val credits: Double,
    val score: Double?,
    val gpa: Double
)

internal data class GradeStats(
    val gpa: Double?,
    val mean: Double?,
    val earnedCredits: Double,
    val gpaCredits: Double,
    val courseCount: Int
)

internal fun scoreToXjtuGpa(score: Double): Double = when {
    score >= 95.0 -> 4.3
    score >= 90.0 -> 4.0
    score >= 85.0 -> 3.7
    score >= 81.0 -> 3.3
    score >= 78.0 -> 3.0
    score >= 75.0 -> 2.7
    score >= 72.0 -> 2.3
    score >= 68.0 -> 2.0
    score >= 64.0 -> 1.7
    score >= 60.0 -> 1.3
    else -> 0.0
}

internal fun gradeRecordKey(row: Record, index: Int): String =
    "${row.term.orEmpty()}|${row.title}|$index"

internal fun calculateGradeStats(
    rows: List<Record>,
    excludedKeys: Set<String> = emptySet(),
    simulated: List<SimulatedCourse> = emptyList()
): GradeStats {
    var gpaPoints = 0.0
    var gpaCredits = 0.0
    var scoreWeighted = 0.0
    var scoreCredits = 0.0
    var earned = 0.0
    var count = 0

    rows.forEachIndexed { index, row ->
        if (gradeRecordKey(row, index) in excludedKeys) return@forEachIndexed
        count++
        val map = row.fields.toMap()
        val credit = map["学分"]?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: return@forEachIndexed
        val passed = map["结果"] != "未通过"
        if (passed) earned += credit
        val gpa = map["绩点"]?.toDoubleOrNull()?.takeIf { it >= 0.0 }
        if (gpa != null) {
            gpaPoints += credit * gpa
            gpaCredits += credit
        }
        val score = map["成绩"]?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }
        if (score != null) {
            scoreWeighted += credit * score
            scoreCredits += credit
        }
    }

    for (sim in simulated) {
        if (sim.credits <= 0.0) continue
        count++
        if (sim.gpa > 0.0 || (sim.score ?: 60.0) >= 60.0) {
            earned += sim.credits
        }
        gpaPoints += sim.credits * sim.gpa.coerceAtLeast(0.0)
        gpaCredits += sim.credits
        val s = sim.score?.takeIf { it in 0.0..100.0 }
        if (s != null) {
            scoreWeighted += sim.credits * s
            scoreCredits += sim.credits
        }
    }

    return GradeStats(
        gpa = if (gpaCredits > 0.0) gpaPoints / gpaCredits else null,
        mean = if (scoreCredits > 0.0) scoreWeighted / scoreCredits else null,
        earnedCredits = earned,
        gpaCredits = gpaCredits,
        courseCount = count
    )
}

internal fun formatGpaDelta(baseline: Double?, current: Double?): String? {
    if (baseline == null || current == null) return null
    val diff = current - baseline
    if (abs(diff) < 0.005) return null
    val sign = if (diff > 0) "+" else ""
    return String.format(java.util.Locale.US, "%s%.2f", sign, diff)
}
