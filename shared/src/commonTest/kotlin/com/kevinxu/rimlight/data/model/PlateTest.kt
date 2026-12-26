package com.kevinxu.rimlight.data.model

import com.kevinxu.rimlight.data.song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlateTest {
    private fun counted(set: PlateSet, song: Song) = song.charts.filter { set.isCounted(song, it) }.map { it.difficulty }

    private fun record(achievements: Double, fc: String = "", fs: String = "") =
        Record(achievements = achievements, ds = 13.0, fc = fc, fs = fs, levelIndex = 3, songId = 1)

    private val basicToMaster = listOf(Difficulty.BASIC, Difficulty.ADVANCED, Difficulty.EXPERT, Difficulty.MASTER)

    @Test
    fun aPlateAsksForEveryChartUpToMaster() {
        assertEquals(basicToMaster, counted(PlateSet.Dx2024, song(11600, 3.0, 7.0, 10.0, 13.0, 14.0)))
        // The same song with everything up to FiNALE: only some of the Re:MASTER charts.
        assertEquals(basicToMaster, counted(PlateSet.UpToFinale, song(47, 3.0, 7.0, 10.0, 13.0, 14.0)))
        assertEquals(basicToMaster + Difficulty.REMASTER, counted(PlateSet.UpToFinale, song(17, 3.0, 7.0, 10.0, 13.0, 14.0)))
    }

    @Test
    fun someSongsAreNotAskedFor() {
        assertFalse(PlateSet.Green.isSongCounted(song(185, 3.0)))
        assertFalse(PlateSet.First.isSongCounted(song(70, 3.0)))
        assertTrue(PlateSet.UpToFinale.isSongCounted(song(70, 3.0)))
        assertFalse(PlateSet.Dx2024.isSongCounted(song(100_100, 3.0, genre = Genre.UTAGE)))
    }

    @Test
    fun everyVersionHasItsPlates() {
        GameVersion.entries.forEach { version -> assertEquals(listOf(version) - PlateSet.of(version).versions, emptyList()) }
        // Settings of earlier releases have the title of a version.
        assertEquals(PlateSet.First, PlateSet.of("maimai PLUS"))
        assertEquals(PlateSet.First, PlateSet.of("maimai"))
        assertEquals(PlateSet.Dx2024, PlateSet.of("舞萌DX 2024"))
        assertNull(PlateSet.of(""))
        PlateSet.entries.forEach { assertEquals(it, PlateSet.of(it.key)) }
    }

    @Test
    fun namesAndPicturesGoTogether() {
        assertEquals(listOf("双将", "宴将"), PlateSet.Dx2024.titles(Goal.Sss))
        assertEquals(listOf(459102, 509102), PlateSet.Dx2024.pictures(Goal.Sss))
        assertEquals(listOf("真神"), PlateSet.First.titles(Goal.AllPerfect))
        assertEquals(listOf(6102), PlateSet.First.pictures(Goal.AllPerfect))
        assertEquals(listOf("霸者"), PlateSet.UpToFinale.titles(Goal.Clear))
        assertEquals(listOf(6152), PlateSet.UpToFinale.pictures(Goal.FullSyncDx))
        assertEquals(listOf("2027 极"), PlateSet.Dx2027.titles(Goal.FullCombo))
        assertEquals(emptyList(), PlateSet.Dx2027.pictures(Goal.FullCombo))
    }

    @Test
    fun goalsAreMetByResults() {
        assertFalse(Goal.Played.isMetBy(null))
        assertTrue(Goal.Played.isMetBy(record(12.0)))
        assertFalse(Goal.Clear.isMetBy(record(79.9999)))
        assertTrue(Goal.Clear.isMetBy(record(80.0)))
        assertFalse(Goal.Sss.isMetBy(record(99.9999)))
        assertTrue(Goal.Sss.isMetBy(record(100.0)))
        assertTrue(Goal.FullCombo.isMetBy(record(99.0, fc = "fc")))
        assertTrue(Goal.FullCombo.isMetBy(record(101.0, fc = "app")))
        assertFalse(Goal.AllPerfect.isMetBy(record(100.9, fc = "fcp")))
        assertTrue(Goal.AllPerfect.isMetBy(record(100.9, fc = "ap")))
        assertFalse(Goal.FullSyncDx.isMetBy(record(100.0, fs = "fsp")))
        assertTrue(Goal.FullSyncDx.isMetBy(record(100.0, fs = "fsd")))
    }
}
