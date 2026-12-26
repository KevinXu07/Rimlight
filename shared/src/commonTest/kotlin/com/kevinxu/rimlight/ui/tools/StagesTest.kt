package com.kevinxu.rimlight.ui.tools

import com.kevinxu.rimlight.data.model.Goal
import com.kevinxu.rimlight.data.model.Record
import com.kevinxu.rimlight.data.song
import kotlin.test.Test
import kotlin.test.assertEquals

class StagesTest {
    private fun entry(id: Int, achievements: Double? = null, fc: String = "", fs: String = "", ds: Double = 13.0): ProgressEntry {
        val song = song(id, ds)
        return ProgressEntry(song, song.charts.first(), achievements?.let { Record(it, ds, fc = fc, fs = fs, levelIndex = 0, songId = id) })
    }

    private fun shown(goal: Goal, vararg entries: ProgressEntry) =
        stages(entries.toList(), goal).map { stage -> stage.label to stage.entries.map { it.song.id } }

    @Test
    fun theClosestComeFirst() {
        assertEquals(
            listOf("SS+" to listOf(2, 1), "S+" to listOf(3), "S 以下" to listOf(5, 4), "没玩过" to listOf(7, 6)),
            shown(
                Goal.Sss,
                entry(1, 99.5), entry(2, 99.99), entry(3, 98.0), entry(4, 60.0), entry(5, 96.0),
                entry(6, ds = 14.0), entry(7, ds = 12.0),
            ),
        )
    }

    @Test
    fun combosAndSyncsHaveStepsOfTheirOwn() {
        assertEquals(
            listOf("FC+" to listOf(3), "FC" to listOf(1), "没有 FC" to listOf(2)),
            shown(Goal.AllPerfect, entry(1, 99.0, fc = "fc"), entry(2, 100.9), entry(3, 98.0, fc = "fcp")),
        )
        assertEquals(
            listOf("FS+" to listOf(2), "FS" to listOf(1), "没有 FS" to listOf(4, 3)),
            shown(Goal.FullSyncDx, entry(1, 99.0, fs = "fs"), entry(2, 98.0, fs = "fsp"), entry(3, 97.0, fs = "sync"), entry(4, 101.0)),
        )
    }

    @Test
    fun nothingLeftNothingShown() = assertEquals(emptyList(), shown(Goal.Clear))
}
