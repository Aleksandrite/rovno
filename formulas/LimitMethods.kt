// v1 dailyLimit keeperLimit balancedLimit freeLimit
package ru.rovno.limits

import kotlin.math.*

fun dailyLimit(limit: Double, spent: Double, remainingLimit: Double, periodDays: Int, daysLeft: Int, reserves: Double, balance: Double, averageSpend: Double, hasLimit: Boolean, standard: Double, ceiling: Double): Double {
if (!hasLimit) return ceiling
val daily = if (remainingLimit > 0.0) {
    remainingLimit / daysLeft
} else {
    limit / periodDays
}
return minOf(daily, ceiling)
}

fun keeperLimit(limit: Double, spent: Double, remainingLimit: Double, periodDays: Int, daysLeft: Int, reserves: Double, balance: Double, averageSpend: Double, hasLimit: Boolean, standard: Double, ceiling: Double): Double {
return standard
}

fun balancedLimit(limit: Double, spent: Double, remainingLimit: Double, periodDays: Int, daysLeft: Int, reserves: Double, balance: Double, averageSpend: Double, hasLimit: Boolean, standard: Double, ceiling: Double): Double {
return standard
}

fun freeLimit(limit: Double, spent: Double, remainingLimit: Double, periodDays: Int, daysLeft: Int, reserves: Double, balance: Double, averageSpend: Double, hasLimit: Boolean, standard: Double, ceiling: Double): Double {
return standard
}

