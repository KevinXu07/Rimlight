package com.kevinxu.rimlight.data.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** How far a chart has been taken, from not at all to the highest rank. */
enum class Reached(val label: String) {
    Nothing("没玩过"),
    BelowS("S 以下"),
    S("S"),
    SP("S+"),
    SS("SS"),
    SSP("SS+"),
    SSS("SSS"),
    SSSP("SSS+"),
    ;

    companion object {
        fun of(record: Record?): Reached = when (record?.rank) {
            null -> Nothing
            Rank.S -> S
            Rank.SP -> SP
            Rank.SS -> SS
            Rank.SSP -> SSP
            Rank.SSS -> SSS
            Rank.SSSP -> SSSP
            else -> BelowS
        }
    }
}

/** What is left of a plate or a level, to draw from that instead of by rules. */
@Serializable
sealed interface PickSource {
    val goal: Goal

    @Serializable data class OfPlate(val set: PlateSet, override val goal: Goal, val difficulty: Difficulty) : PickSource
    @Serializable data class OfLevel(val level: String, override val goal: Goal) : PickSource
}

/** What a random pick is made from. An empty set, or a level that is null, leaves that side open. */
@Immutable
@Serializable
data class PickRules(
    val difficulties: Set<Difficulty> = setOf(Difficulty.MASTER),
    val genres: Set<Genre> = emptySet(),
    val lowest: String? = null,
    val highest: String? = null,
    /** From how far to how far the charts have been taken. */
    val least: Reached = Reached.Nothing,
    val most: Reached = Reached.SSSP,
    /** What the charts still have to lack: a full combo or an all perfect. */
    val lacking: Goal? = null,
) {
    /** Positions in [LevelLabels] from [lowest] to [highest]. */
    val levels: IntRange
        get() = LevelLabels.indexOf(lowest).coerceAtLeast(0)..(LevelLabels.indexOf(highest).takeIf { it >= 0 } ?: LevelLabels.lastIndex)

    val anyLevel: Boolean get() = levels == LevelLabels.indices

    fun withLevels(range: IntRange): PickRules = copy(
        lowest = LevelLabels[range.first].takeIf { range.first > 0 },
        highest = LevelLabels[range.last].takeIf { range.last < LevelLabels.lastIndex },
    )

    /** [least] and [most] in words; null if they leave nothing out. */
    val reachedLabel: String?
        get() {
            val anyLeast = least == Reached.entries.first()
            val anyMost = most == Reached.entries.last()
            return when {
                anyLeast && anyMost -> null
                least == most -> least.label
                anyMost -> if (least == Reached.BelowS) "玩过" else "${least.label} 以上"
                anyLeast -> "没到 ${Reached.entries[most.ordinal + 1].label}"
                least == Reached.BelowS -> "玩过，没到 ${Reached.entries[most.ordinal + 1].label}"
                else -> "${least.label} – ${most.label}"
            }
        }

    val anyResult: Boolean get() = reachedLabel == null && lacking == null

    private fun allows(record: Record?): Boolean = Reached.of(record) in least..most && lacking?.isMetBy(record) != true

    /**
     * Every chart that may come up. Utage charts never do; they are played under rules of their own. Without [scores],
     * which tells the record of a chart, nothing depends on those.
     */
    fun pool(songs: List<Song>, scores: ((songId: Int, chart: Int) -> Record?)? = null): List<SongHit> {
        val levels = LevelLabels.slice(levels).toSet()
        return songs.filter { !it.isUtage && (genres.isEmpty() || it.genre in genres) }.flatMap { song ->
            song.charts
                .filter { it.level in levels && (difficulties.isEmpty() || it.difficulty in difficulties) }
                .filter { scores == null || anyResult || allows(scores(song.id, it.index)) }
                .map { SongHit(song, it) }
        }
    }
}

/** Draws one, passing over the songs drawn just before ([recent], latest last) as long as there are others. */
fun List<SongHit>.pick(recent: List<Int>, random: Random = Random): SongHit? {
    val songs = distinctBy { it.song.id }.size
    val skipped = recent.takeLast(songs / 2).toSet()
    return filter { it.song.id !in skipped }.randomOrNull(random)
}
