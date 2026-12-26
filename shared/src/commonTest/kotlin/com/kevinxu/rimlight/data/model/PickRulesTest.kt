package com.kevinxu.rimlight.data.model

import com.kevinxu.rimlight.data.remote.AppJson
import com.kevinxu.rimlight.data.song
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PickRulesTest {
    private fun songWith(id: Int, vararg levels: String, genre: Genre = Genre.MAIMAI): Song {
        val plain = song(id, *DoubleArray(levels.size) { 1.0 }, genre = genre)
        return plain.copy(charts = plain.charts.mapIndexed { i, chart -> chart.copy(level = levels[i]) })
    }

    private val songs = listOf(
        songWith(1, "3", "6", "9+", "12+"),
        songWith(2, "4", "7+", "11", "13+", "14", genre = Genre.TOUHOU),
        songWith(3, "5", "8", "12", "14+", genre = Genre.POPS),
        songWith(100_001, "13+", genre = Genre.UTAGE),
    )

    private fun PickRules.found() = pool(songs).map { it.song.id to it.chart.level }

    @Test
    fun startsWithEveryMasterChart() {
        assertEquals(listOf(1 to "12+", 2 to "13+", 3 to "14+"), PickRules().found())
    }

    @Test
    fun emptySetsLeaveEverythingButUtageIn() {
        assertEquals(13, PickRules(difficulties = emptySet()).found().size)
    }

    @Test
    fun combinesDifficultyLevelAndGenre() {
        val rules = PickRules(difficulties = emptySet(), lowest = "11", highest = "14")
        assertEquals(listOf(1 to "12+", 2 to "11", 2 to "13+", 2 to "14", 3 to "12"), rules.found())
        assertEquals(listOf(2 to "13+", 2 to "14"), rules.copy(difficulties = setOf(Difficulty.MASTER, Difficulty.REMASTER), genres = setOf(Genre.TOUHOU)).found())
        assertEquals(emptyList(), rules.copy(genres = setOf(Genre.VARIETY)).found())
    }

    private fun record(achievements: Double, fc: String = "") = Record(achievements = achievements, ds = 1.0, fc = fc, levelIndex = 3, songId = 0)

    /** Song 1 has not been played, 2 lacks a little for SSS, and 3 is all perfect. */
    private fun PickRules.foundWith(vararg scores: Pair<Int, Record>): List<Int> {
        val known = scores.toMap()
        return pool(songs) { song, _ -> known[song] }.map { it.song.id }
    }

    @Test
    fun drawsByWhatHasBeenReached() {
        val scores = arrayOf(2 to record(99.9), 3 to record(100.8, "ap"))
        assertEquals(listOf(1, 2, 3), PickRules().foundWith(*scores))
        assertEquals(listOf(1), PickRules(most = Reached.Nothing).foundWith(*scores))
        assertEquals(listOf(1, 2), PickRules(most = Reached.SSP).foundWith(*scores))
        assertEquals(listOf(2), PickRules(least = Reached.BelowS, most = Reached.SSP).foundWith(*scores))
        assertEquals(listOf(3), PickRules(least = Reached.SSSP).foundWith(*scores))
    }

    @Test
    fun drawsWhatLacksAComboOrAnAllPerfect() {
        val scores = arrayOf(1 to record(98.0), 2 to record(99.0, "fcp"), 3 to record(100.8, "ap"))
        assertEquals(listOf(1), PickRules(lacking = Goal.FullCombo).foundWith(*scores))
        assertEquals(listOf(1, 2), PickRules(lacking = Goal.AllPerfect).foundWith(*scores))
        assertEquals(listOf(2), PickRules(lacking = Goal.AllPerfect, least = Reached.SS).foundWith(*scores))
    }

    @Test
    fun resultsDoNotMatterWithoutScores() {
        assertEquals(3, PickRules(least = Reached.SSSP, lacking = Goal.AllPerfect).found().size)
    }

    @Test
    fun resultsAreToldInWords() {
        fun label(least: Reached, most: Reached) = PickRules(least = least, most = most).reachedLabel
        assertNull(label(Reached.Nothing, Reached.SSSP))
        assertEquals("没玩过", label(Reached.Nothing, Reached.Nothing))
        assertEquals("没到 SSS", label(Reached.Nothing, Reached.SSP))
        assertEquals("没到 S", label(Reached.Nothing, Reached.BelowS))
        assertEquals("玩过", label(Reached.BelowS, Reached.SSSP))
        assertEquals("玩过，没到 SSS", label(Reached.BelowS, Reached.SSP))
        assertEquals("SS 以上", label(Reached.SS, Reached.SSSP))
        assertEquals("S – SS", label(Reached.S, Reached.SS))
        assertEquals("SSS+", label(Reached.SSSP, Reached.SSSP))
    }

    @Test
    fun everyRankIsAStep() {
        assertEquals(Reached.Nothing, Reached.of(null))
        assertEquals(Reached.BelowS, Reached.of(record(96.9999)))
        assertEquals(listOf(97.0, 98.0, 99.0, 99.5, 100.0, 100.5).map { Reached.of(record(it)) }, Reached.entries.drop(2))
        Rank.entries.filter { it <= Rank.S }.forEach { assertEquals(it.label, Reached.of(record(it.minAchievement)).label) }
    }

    @Test
    fun outermostLevelsMeanNoLimit() {
        assertTrue(PickRules().anyLevel)
        val high = PickRules().withLevels(LevelLabels.indexOf("13")..LevelLabels.lastIndex)
        assertEquals("13" to null, high.lowest to high.highest)
        assertEquals(PickRules(), high.withLevels(LevelLabels.indices))
    }

    @Test
    fun survivesBeingSaved() {
        val rules = PickRules(setOf(Difficulty.EXPERT), setOf(Genre.ONGEKI_CHUNI), "12", "13+", Reached.BelowS, Reached.SSP, Goal.FullCombo)
        assertEquals(rules, AppJson.decodeFromString(PickRules.serializer(), AppJson.encodeToString(PickRules.serializer(), rules)))
    }

    @Test
    fun passesOverRecentSongsWhileThereAreOthers() {
        val pool = PickRules().pool(songs)
        repeat(50) { seed -> assertTrue(pool.pick(listOf(1, 2), Random(seed))!!.song.id != 2) }
        assertEquals(2, pool.filter { it.song.id == 2 }.pick(listOf(2))?.song?.id)
        assertNull(emptyList<SongHit>().pick(emptyList()))
    }
}
