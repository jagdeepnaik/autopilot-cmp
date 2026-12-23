package com.amc.ui.util

/** Time left as "1:05:09", "29:58" or "0:00" for [millis] left, rounded up to the next whole second. */
fun countdownText(millis: Long): String {
    val total = (millis.coerceAtLeast(0) + 999) / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
}
