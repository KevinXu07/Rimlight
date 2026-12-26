package com.kevinxu.rimlight.data.model

import com.kevinxu.rimlight.data.remote.AppJson
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HistoryTest {
    private fun record(id: Int, achievements: Double, ds: Double = 13.0, fc: String = "", fs: String = "", dx: Int = 0) =
        Record(achievements = achievements, ds = ds, dxScore = dx, fc = fc, fs = fs, levelIndex = 3, songId = id)

    private fun history(vararg records: Record) = History(PlayerData(PlayerProfile(), records.toList(), syncedAt = 0))

    private fun History.sync(vararg records: Record, at: Long = 1) = with(records.toList(), at) { it >= 1000 }

    @Test
    fun onlyWhatGotBetterIsRecorded() {
        val before = history(record(1, 99.0), record(2, 100.0, fc = "fc"), record(3, 98.0, dx = 1000), record(4, 97.0), record(5, 97.0))
        val after = before.sync(
            record(1, 100.5),
            record(2, 100.0, fc = "ap"),
            record(3, 98.0, dx = 1012),
            record(4, 96.0),
            record(5, 97.0, fs = "sync"),
            record(6, 80.0),
        )

        val gains = after.gains.single()
        assertEquals(setOf(1, 2, 3, 6), gains.improvements.map { it.after.songId }.toSet())
        val by = gains.improvements.associateBy { it.after.songId }
        assertTrue(by.getValue(1).run { isRankNew && !isComboNew && gain > 0 })
        assertTrue(by.getValue(2).run { !isRankNew && isComboNew && gain == 1 })
        assertEquals(12, by.getValue(3).dxScore)
        assertNull(by.getValue(6).before)
        // What a chart has got worse to is what it gets better from.
        assertEquals(96.0, after.scores.first { it.songId == 4 }.achievements)
    }

    @Test
    fun nothingNewLeavesNoTrace() {
        val before = history(record(1, 99.0))
        assertEquals(before, before.sync(record(1, 99.0)))
        // An answer without scores says nothing about them.
        assertEquals(before, before.sync())
        assertEquals(before, before.sync().sync(record(1, 99.0)))
    }

    @Test
    fun gainsAddUpToWhatTheTotalRoseBy() {
        val random = Random(7)
        val old = (1..60).map { record(it, 97.0 + random.nextDouble(3.0), ds = 12.0 + random.nextInt(20) / 10.0) } +
            (1000..1020).map { record(it, 97.0 + random.nextDouble(3.0), ds = 12.0 + random.nextInt(20) / 10.0) }
        val new = old.map { if (random.nextBoolean()) it.copy(achievements = (it.achievements + random.nextDouble(2.0)).coerceAtMost(101.0)) else it } + record(61, 100.5, ds = 14.0)
        fun total(records: List<Record>) = Best50.from(records) { it >= 1000 }.total

        val gains = history(*old.toTypedArray()).sync(*new.toTypedArray()).gains.single()
        assertEquals(total(new) - total(old), gains.gain)
        assertEquals(total(new), gains.total)
        assertTrue(gains.improvements.all { it.gain >= 0 })
    }

    @Test
    fun newConstantsAreNotTheDoingOfThePlayer() {
        val before = history(record(1, 100.5, ds = 13.0))
        assertTrue(before.sync(record(1, 100.5, ds = 13.4)).gains.isEmpty())
        val both = before.sync(record(1, 100.5, ds = 13.4), record(2, 100.0, ds = 13.0)).gains.single()
        assertEquals(Rating.single(13.0, 100.0), both.gain)
    }

    @Test
    fun aDayShowsEachChartOnce() {
        val hour = 3_600_000L
        val history = history(record(1, 98.0), record(2, 98.0))
            .sync(record(1, 99.0), record(2, 98.0), at = 10 * hour)
            .sync(record(1, 100.0), record(2, 99.0), at = 12 * hour)
            .sync(record(1, 100.0), record(2, 99.5), at = 30 * hour)

        val (second, first) = history.days(TimeZone.UTC)
        assertEquals(listOf(LocalDate(1970, 1, 2), LocalDate(1970, 1, 1)), listOf(second.date, first.date))
        assertEquals(listOf(2), second.improvements.map { it.after.songId })
        val merged = first.improvements.first { it.after.songId == 1 }
        assertEquals(listOf(98.0, 100.0), listOf(merged.before?.achievements, merged.after.achievements))
        assertEquals(history.gains[0].gain + history.gains[1].gain, first.gain)
        assertEquals(history.gains[1].total, first.total)
    }

    @Test
    fun itReadsWhatItWrote() {
        val history = history(record(1, 98.0, fc = "fc")).sync(record(1, 99.1234, fc = "fcp", fs = "fsd", dx = 5))
        assertEquals(history, AppJson.decodeFromString<History>(AppJson.encodeToString(history)))
        assertFalse(history.gains.isEmpty())
    }
}
