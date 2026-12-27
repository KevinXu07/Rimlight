package com.kevinxu.rimlight.scan

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReadingTest {
    private val titles = TitleIndex(listOf("電光石火", "Mjölnir", "PANDORA PARADOXXX", "BREaK! BREaK! BREaK!", "初音ミクの消失", "初音ミクの激唱", "Link", "≠彡\"/了→", "Link "))

    @Test
    fun ratesHaveToBeWhole() {
        assertEquals(1_006_626, rateOf("100.6626%", 1))
        assertEquals(2_013_321, rateOf("２０１.3321", 2))
        assertEquals(0, rateOf("0.0000", 1))
        // More than there is, a digit short, or something that no page would show.
        listOf("201.3321", "100.662", "100.66266", "010.6626", "1O0.6626", "").forEach { assertNull(rateOf(it, 1), it) }
    }

    @Test
    fun percentSignMayLookLikeDigits() {
        assertNull(rateOf("287.36723", 3))
        assertEquals(2_873_672, rateOf("287.36723", 3, forgiving = true))
        assertEquals(2_873_672, rateOf("287.3672 23", 3, forgiving = true))
        listOf("287.367", "387.36723", "28 7.3672%").forEach { assertNull(rateOf(it, 3, forgiving = true), it) }
    }

    @Test
    fun dxIsNothingButDigits() {
        assertEquals(2868, dxOf(" 2868 "))
        listOf("02868", "28 68", "2868分", "").forEach { assertNull(dxOf(it), it) }
    }

    @Test
    fun titlesAreFoundInSpiteOfSmallMistakes() {
        assertEquals("Mjölnir", titles.find(listOf("Mjolnir")))
        assertEquals("PANDORA PARADOXXX", titles.find(listOf("PAND0RA PARADOXX", "xx")))
        assertEquals("BREaK! BREaK! BREaK!", titles.find(listOf("BREaK!BREaK!BREaK!")))
        assertEquals("≠彡\"/了→", titles.find(listOf("≠彡\"/了→")))
    }

    @Test
    fun ratherNoTitleThanAWrongOne() {
        // Either could have been meant, and nobody would notice.
        assertNull(titles.find(listOf("初音ミクの")))
        assertNull(titles.find(listOf("電")))
        assertNull(titles.find(listOf("something else")))
        assertNull(titles.find(listOf("Link")))
    }

    @Test
    fun sumsOnlyCountWhenEverythingIsThere() {
        assertTrue(addUp(listOf(1, 2), 3))
        assertFalse(addUp(listOf(1, null), 1))
        assertFalse(addUp(listOf(1, 2), null))
        assertFalse(addUp(emptyList(), 0))
    }
}
