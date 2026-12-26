package com.kevinxu.rimlight.data.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RatingTest {
    @Test
    fun constantIsRecoveredFromAnUnroundedRating() {
        for (ds in listOf(1.0, 7.8, 12.7, 13.9, 14.6, 15.0)) {
            for ((achievement, multiplier) in listOf(101.0 to 22.4, 100.5 to 22.4, 100.0 to 21.6, 99.2345 to 20.8, 97.0 to 20.0, 80.0 to 13.6)) {
                val rating = ds * minOf(achievement, 100.5) / 100 * multiplier
                assertEquals(ds, Rating.constant(rating, achievement), "$ds at $achievement")
                // Whether or not the bonus for an all perfect is included.
                if (achievement >= 100.0) assertEquals(ds, Rating.constant(rating + 1, achievement))
            }
        }
        assertNull(Rating.constant(0.0, 0.0))
    }

    @Test
    fun waysToATotalReachIt() {
        for (total in listOf(5000, 12345, 15000, 16200, 16850)) {
            val ways = Rating.targets(total)
            assertTrue(ways.isNotEmpty(), "$total")
            for (way in ways) {
                assertEquals(way.rating, Rating.single(way.ds, way.achievement))
                assertTrue(way.totalIfAll >= total, "$total with $way")
            }
        }
        // Not even with 50 of the hardest charts.
        assertTrue(Rating.targets(16851).isEmpty())
    }

    @Test
    fun aBestOfOnlyWhatIsAllPerfect() {
        fun record(id: Int, fc: String) = Record(achievements = 100.9, ds = 13.0 + id / 10.0, fc = fc, levelIndex = 3, songId = id)
        val records = listOf(record(1, "ap"), record(2, "fcp"), record(3, "app"), record(4, ""), record(5, "ap"))
        val best = Best50.from(records.filter(BestOf.AllPerfect::takes)) { it == 5 }
        assertEquals(listOf(3, 1), best.old.map { it.songId })
        assertEquals(listOf(5), best.new.map { it.songId })
        assertEquals(records, records.filter(BestOf.All::takes))
    }
}
