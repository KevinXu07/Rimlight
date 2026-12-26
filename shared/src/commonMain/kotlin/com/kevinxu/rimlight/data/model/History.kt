package com.kevinxu.rimlight.data.model

import androidx.compose.runtime.Immutable
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** The part of a [Record] that a player can improve. There are thousands of them in a file, hence the short names. */
@Immutable
@Serializable
data class Score(
    @SerialName("s") val songId: Int,
    @SerialName("l") val levelIndex: Int,
    @SerialName("a") val achievements: Double,
    val fc: String = "",
    val fs: String = "",
    @SerialName("dx") val dxScore: Int = 0,
) {
    constructor(record: Record) : this(record.songId, record.levelIndex, record.achievements, record.fc, record.fs, record.dxScore)

    val chart: Pair<Int, Int> get() = songId to levelIndex

    fun toRecord(ds: Double): Record =
        Record(achievements = achievements, ds = ds, dxScore = dxScore, fc = fc, fs = fs, levelIndex = levelIndex, songId = songId)
}

/** From the least to the best. What is not in here counts as nothing, such as having played with somebody at all. */
private val Combos = listOf("fc", "fcp", "ap", "app")
private val Syncs = listOf("fs", "fsp", "fsd", "fsdp")

/** A chart that went better than ever. [before] is null if it was the first time, and [gain] is what the total got out of it. */
@Immutable
@Serializable
data class Improvement(val after: Score, val before: Score? = null, val gain: Int = 0) {
    val achievements: Double get() = after.achievements - (before?.achievements ?: 0.0)
    val dxScore: Int get() = after.dxScore - (before?.dxScore ?: 0)
    val isRankNew: Boolean get() = before == null || Rank.of(after.achievements) < Rank.of(before.achievements)
    val isComboNew: Boolean get() = Combos.indexOf(after.fc) > Combos.indexOf(before?.fc)
    val isSyncNew: Boolean get() = Syncs.indexOf(after.fs) > Syncs.indexOf(before?.fs)

    /** False where nothing got better after all. */
    val isReal: Boolean get() = before == null || achievements > 0 || dxScore > 0 || isComboNew || isSyncNew
}

/** What a sync brought. [total] is the B50 after it. */
@Immutable
@Serializable
data class Gains(val at: Long, val total: Int, val improvements: List<Improvement>) {
    val gain: Int get() = improvements.sumOf { it.gain }
}

/** The same for everything that was synced on a day, with each chart only once. */
@Immutable
data class DayOfGains(val date: LocalDate, val total: Int, val improvements: List<Improvement>) {
    val gain: Int get() = improvements.sumOf { it.gain }
}

/** How the scores of an account have come about [since] it was first looked at. [scores] are what the next ones are compared with. */
@Immutable
@Serializable
data class History(val since: Long, val scores: List<Score>, val gains: List<Gains> = emptyList()) {
    constructor(first: PlayerData) : this(first.syncedAt, first.records.map(::Score))

    /** With what is better in [records] than before. Whether songs are new decides what counts towards the total, as in [Best50.from]. */
    fun with(records: List<Record>, at: Long, isNewSong: (Int) -> Boolean?): History {
        val before = scores.associateBy { it.chart }
        // Charts that are missing keep what they had, or they would seem to be played for the first time when they are back.
        val after = copy(scores = (before + records.map(::Score).associateBy { it.chart }).values.toList())

        // Only what the scores did. Constants change with the songs, so the old scores are taken at the new ones.
        var best = Best50.from(
            records.mapNotNull { new ->
                before[new.songId to new.levelIndex]?.let { new.copy(achievements = it.achievements, fc = it.fc) }
            },
            isNewSong,
        )
        val improvements = records.sortedByDescending { it.rating }.mapNotNull { record ->
            val improvement = Improvement(Score(record), before[record.songId to record.levelIndex])
            if (!improvement.isReal) return@mapNotNull null
            val earlier = best.total
            best = best.with(record, isNewSong)
            improvement.copy(gain = best.total - earlier)
        }
        if (improvements.isEmpty()) return after
        return after.copy(gains = gains + Gains(at, Best50.from(records, isNewSong).total, improvements))
    }

    /** The latest first, and in each of them first what counted most. */
    fun days(zone: TimeZone = TimeZone.currentSystemDefault()): List<DayOfGains> =
        gains.groupBy { Instant.fromEpochMilliseconds(it.at).toLocalDateTime(zone).date }
            .map { (date, syncs) ->
                val charts = syncs.flatMap { it.improvements }.groupBy { it.after.chart }.values
                val improvements = charts.map { Improvement(it.last().after, it.first().before, it.sumOf(Improvement::gain)) }
                DayOfGains(
                    date = date,
                    total = syncs.last().total,
                    improvements = improvements.sortedWith(compareByDescending(Improvement::gain).thenByDescending { it.after.achievements }),
                )
            }
            .sortedByDescending { it.date }
}

private fun Best50.with(record: Record, isNewSong: (Int) -> Boolean?): Best50 =
    Best50.from((old + new).filterNot { it.songId == record.songId && it.levelIndex == record.levelIndex } + record, isNewSong)
