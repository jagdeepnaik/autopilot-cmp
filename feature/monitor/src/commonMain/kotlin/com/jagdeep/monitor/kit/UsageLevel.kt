package com.jagdeep.monitor.kit

/** How full something is: high above 85 %, critical above 95 % (the thresholds the Cosmos website uses). */
enum class UsageLevel { Normal, High, Critical }

/** The level of a percentage; a figure that wasn't read is [UsageLevel.Normal]. */
fun usageLevel(percent: Double?): UsageLevel = when {
    percent == null -> UsageLevel.Normal
    percent > 95 -> UsageLevel.Critical
    percent > 85 -> UsageLevel.High
    else -> UsageLevel.Normal
}
