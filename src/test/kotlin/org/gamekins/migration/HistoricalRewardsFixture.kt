package org.gamekins.migration

import org.gamekins.GameUserProperty

/** Test-only access to frozen XML fields. Never grant points using the retired API. */
@Suppress("UNCHECKED_CAST")
private fun GameUserProperty.historicalScores(): MutableMap<String, Int> =
    GameUserProperty::class.java.getDeclaredField("score").also { it.isAccessible = true }
        .get(this) as MutableMap<String, Int>

fun GameUserProperty.historicalLocalScore(project: String): Int = historicalScores()[project] ?: 0
fun GameUserProperty.seedHistoricalLocalScore(project: String, amount: Int) {
    historicalScores()[project] = historicalLocalScore(project) + amount
}
