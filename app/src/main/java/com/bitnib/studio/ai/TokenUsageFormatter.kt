package com.bitnib.studio.ai

import java.util.Locale
import kotlin.math.roundToLong

/**
 * Compact formatting for AI token counters so the chat header row stays readable on narrow
 * portrait sidebars when usage reaches five or six digits (e.g. `152679` -> `152.7k`).
 */
object TokenUsageFormatter {

    /** Formats [count] as plain digits below 10 000, otherwise as a trimmed `k` value. */
    fun compact(count: Int): String {
        val n = count.coerceAtLeast(0)
        if (n < 10_000) return n.toString()
        val tenths = (n / 100.0).roundToLong() / 10.0
        return String.format(Locale.US, "%.1fk", tenths).replace(".0k", "k")
    }

    /** `in 1.2k / out 640 / total 1.8k tok` style single-line label. */
    fun format(usage: TokenUsage): String =
        "in ${compact(usage.promptTokens)} / out ${compact(usage.completionTokens)} / total ${compact(usage.totalTokens)} tok"
}
