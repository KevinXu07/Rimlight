package com.kevinxu.rimlight.ui.contest

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RateTextTest {
    @Test
    fun whatIsTypedIsWhatCounts() {
        for (units in listOf(0, 5, 1_006_626, 1_010_000, 2_988_702)) assertEquals(units, rateUnits(rateText(units)))
        assertEquals(1_005_000, rateUnits("100.5"))
        assertEquals(1_000_000, rateUnits("100"))
        assertEquals(1_000_000, rateUnits("100."))
        listOf("", ".5", "12345").forEach { assertNull(rateUnits(it), it) }
    }

    @Test
    fun onlyRatesCanBeTyped() {
        assertEquals("100.6626", "a100.66.269".onlyRate())
        assertEquals("99", "99%".onlyRate())
    }
}
