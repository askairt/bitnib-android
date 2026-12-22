package com.bitnib.studio.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class TokenUsageFormatterTest {

    @Test
    fun smallCountsStayPlainDigits() {
        assertEquals("0", TokenUsageFormatter.compact(0))
        assertEquals("640", TokenUsageFormatter.compact(640))
        assertEquals("9999", TokenUsageFormatter.compact(9999))
    }

    @Test
    fun fiveAndSixDigitCountsShrinkToTrimmedK() {
        assertEquals("10k", TokenUsageFormatter.compact(10_000))
        assertEquals("10k", TokenUsageFormatter.compact(10_049))
        assertEquals("10.1k", TokenUsageFormatter.compact(10_050))
        assertEquals("152.7k", TokenUsageFormatter.compact(152_679))
        assertEquals("218.7k", TokenUsageFormatter.compact(218_705))
        assertEquals("999.9k", TokenUsageFormatter.compact(999_900))
        assertEquals("1000k", TokenUsageFormatter.compact(1_000_000))
    }

    @Test
    fun usageLineUsesCompactCounts() {
        val usage = TokenUsage(promptTokens = 152_679, completionTokens = 66_026, totalTokens = 218_705)
        assertEquals("in 152.7k / out 66k / total 218.7k tok", TokenUsageFormatter.format(usage))
    }
}
