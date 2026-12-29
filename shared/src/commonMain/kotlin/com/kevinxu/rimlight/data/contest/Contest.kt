package com.kevinxu.rimlight.data.contest

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.random.Random
import kotlin.time.Instant

@Immutable
@Serializable
data class Contestant(val id: Int, val name: String, val number: String? = null)

/**
 * A song at one difficulty. Has everything that is shown of it, so that an update of the song data cannot change what a
 * contest has already been played with.
 */
@Immutable
@Serializable
data class SongPick(
    val songId: Int,
    val title: String,
    val isDx: Boolean,
    /** 0 Basic … 4 Re:Master. */
    val difficulty: Int,
    val level: String,
    val ds: Double,
    /** Whoever has chosen it, if it was one of the players. */
    val by: Int? = null,
) {
    fun isSameChart(other: SongPick): Boolean = songId == other.songId && difficulty == other.difficulty
}

/** Charts the host has chosen, for some part of an event. */
@Immutable
@Serializable
data class SongPool(val id: Int, val name: String, val songs: List<SongPick> = emptyList())

/** One song as played by someone. */
@Immutable
@Serializable
data class Played(
    val id: Int,
    val player: Int,
    val songId: Int,
    val title: String,
    /** In ten thousandths of a percent. */
    val rate: Int,
    val dx: Int,
    /** For the ordinary ranking. */
    val round: Int = 0,
    /** For the main stage. */
    val match: String? = null,
    /** For the qualifier. Songs from the same credit share its number. */
    val level: String? = null,
    val credit: Int = 0,
    val at: Instant? = null,
)

/** The song of the qualifier for a level. */
@Immutable
@Serializable
data class Designated(val level: String, val songId: Int, val title: String, val isDx: Boolean)

@Immutable
@Serializable
data class Event(
    val format: Format,
    val designated: List<Designated> = emptyList(),
    val start: Instant? = null,
    val end: Instant? = null,
    /** Everything played in this event. */
    val played: List<Played> = emptyList(),
    /** All players in the order of their strength. Empty as long as the qualifier is running. */
    val seeds: List<Int> = emptyList(),
    val results: Map<String, Result> = emptyMap(),
    /** What is played in each match, with gaps where that is still open. */
    val songs: Map<String, List<SongPick?>> = emptyMap(),
) {
    @Transient
    val bracket: Bracket? = if (seeds.isEmpty()) null else Bracket(format, seeds, results)

    fun songsOf(match: Match): List<SongPick?> = List(format.rule(match.kind).count) { songs[match.id]?.getOrNull(it) }

    fun playedIn(match: Match, player: Int): List<Played> = played.filter { it.match == match.id && it.player == player }
}

/** A line of a ranking. [isComplete] is false for those who still lack something to be counted. */
@Immutable
data class Position(val player: Int, val place: Int, val rate: Int, val dx: Int, val songs: List<Played>, val isComplete: Boolean = true)

/** Where new scores belong. */
@Immutable
sealed interface Target {
    data class Round(val round: Int) : Target
    data object Qualifier : Target
    data class InMatch(val id: String) : Target
}

/** One song of a page that someone has looked at. */
@Immutable
data class Entry(val songId: Int?, val title: String, val rate: Int?, val dx: Int?)

/** Something that is wrong with a page as a whole, or with one [line] of it. */
@Immutable
data class Flaw(val message: String, val line: Int? = null)

/** Why a change was not possible, in words for the user. */
class Refusal(message: String) : Exception(message)

private fun refuse(why: String): Nothing = throw Refusal(why)

/** Players, scores and the current event. Never changes itself: every operation returns a new one, or throws a [Refusal]. */
@Immutable
@Serializable
data class Contest(
    val players: List<Contestant> = emptyList(),
    /** What was played outside of events, round by round. */
    val played: List<Played> = emptyList(),
    val pools: List<SongPool> = emptyList(),
    val event: Event? = null,
    private val nextId: Int = 1,
    /** From when there was only one. */
    @SerialName("pool") private val onlyPool: List<SongPick> = emptyList(),
) {
    /** The same as it is kept today. */
    fun upgraded(): Contest = if (onlyPool.isEmpty()) this else copy(onlyPool = emptyList()).withNewPool("", onlyPool)

    fun player(id: Int?): Contestant? = players.firstOrNull { it.id == id }

    fun nameOf(id: Int?): String = player(id)?.name ?: "未知选手"

    // Players

    fun withPlayer(name: String, number: String): Contest {
        val clean = name.trim()
        if (clean.isEmpty()) refuse("请填写名字")
        if (players.any { it.name.equals(clean, ignoreCase = true) }) refuse("已经有一位 $clean 了")
        return copy(players = players + Contestant(nextId, clean, number.trim().ifEmpty { null }), nextId = nextId + 1)
    }

    fun withoutPlayer(id: Int): Contest {
        if (event != null && (id in event.seeds || event.played.any { it.player == id })) refuse("正在参加本场比赛，不能移除")
        return copy(players = players.filter { it.id != id }, played = played.filter { it.player != id })
    }

    // Scores

    /** What keeps [entries] from being counted for a [player]. */
    fun flaws(player: Int, target: Target, entries: List<Entry>, now: Instant): List<Flaw> = buildList {
        if (player(player) == null) add(Flaw("请选择选手"))
        if (entries.isEmpty()) add(Flaw("没有可以录入的成绩"))
        entries.forEachIndexed { i, entry ->
            if (entry.rate == null) add(Flaw("请填写达成率", i))
            else if (entry.rate !in 0..HIGHEST_RATE) add(Flaw("达成率要在 0 到 101% 之间", i))
            if (entry.dx == null || entry.dx < 0) add(Flaw("请填写 DX 分数", i))
            if (entry.songId == null) add(Flaw("请选择曲目", i))
            else if (entries.take(i).any { it.songId == entry.songId }) add(Flaw("和前面的曲目重复", i))
        }
        fun already(played: List<Played>) = entries.forEachIndexed { i, entry ->
            if (entry.songId != null && played.any { it.songId == entry.songId }) add(Flaw("这首已经录入过了", i))
        }
        when (target) {
            is Target.Round -> already(played.filter { it.player == player && it.round == target.round })
            Target.Qualifier -> {
                if (event == null || event.bracket != null) {
                    add(Flaw("现在没有进行中的刷分赛"))
                    return@buildList
                }
                if (event.start != null && now < event.start || event.end != null && now > event.end) add(Flaw("不在刷分赛的时间里"))
                entries.forEachIndexed { i, entry -> if (entry.songId != null && event.designated.none { it.songId == entry.songId }) add(Flaw("不是指定曲", i)) }
                if (event.format.qualifyBy == QualifyBy.BestCredit && entries.mapNotNull { it.songId }.toSet() != event.designated.map { it.songId }.toSet()) {
                    add(Flaw("要正好是同一局里的全部 ${event.designated.size} 首指定曲"))
                }
            }
            is Target.InMatch -> {
                val match = event?.bracket?.matches?.firstOrNull { it.id == target.id }
                if (match == null || !match.isReady || !match.has(player)) {
                    add(Flaw("这位选手不在这场对局里"))
                    return@buildList
                }
                val before = event.playedIn(match, player)
                val songs = event.songsOf(match)
                already(before)
                if (before.size + entries.size > songs.size) add(Flaw("这场只打 ${songs.size} 首" + if (before.isEmpty()) "" else "，已经录入 ${before.size} 首"))
                // As long as not all songs have been settled, others can still fill the gaps.
                val settled = songs.mapNotNull { it?.songId }
                fun isOther(songId: Int?) = songId != null && songId !in settled
                if (settled.isNotEmpty() && before.count { isOther(it.songId) } + entries.count { isOther(it.songId) } > songs.size - settled.size) {
                    entries.forEachIndexed { i, entry -> if (isOther(entry.songId)) add(Flaw("不是这场选定的曲目", i)) }
                }
            }
        }
    }

    /** Counts all [entries], or none of them. */
    fun withScores(player: Int, target: Target, entries: List<Entry>, now: Instant): Contest {
        flaws(player, target, entries, now).firstOrNull()?.let { refuse(it.message) }
        val new = entries.mapIndexed { i, entry ->
            val one = Played(nextId + i, player, entry.songId!!, entry.title, entry.rate!!, entry.dx!!, at = now)
            when (target) {
                is Target.Round -> one.copy(round = target.round)
                Target.Qualifier -> one.copy(level = event!!.designated.first { it.songId == entry.songId }.level, credit = nextId)
                is Target.InMatch -> one.copy(match = target.id)
            }
        }
        val next = copy(nextId = nextId + new.size)
        return if (target is Target.Round) next.copy(played = played + new) else next.copy(event = event!!.copy(played = event.played + new))
    }

    fun withoutScore(id: Int): Contest = copy(
        played = played.filter { it.id != id },
        // A credit is only one as a whole.
        event = event?.run {
            val gone = played.firstOrNull { it.id == id }
            if (gone == null) this
            else copy(played = played.filter { if (format.qualifyBy == QualifyBy.BestCredit && gone.level != null) it.credit != gone.credit else it.id != id })
        },
    )

    /** The order after an ordinary [round]. */
    fun ranking(round: Int): List<Position> = ranked(
        players.mapNotNull { player ->
            played.filter { it.player == player.id && it.round == round }.takeIf { it.isNotEmpty() }?.let { rank(player.id, it) }
        },
    )

    /** The order in the qualifier. Those who have not played everything come last, and do not get any further. */
    fun qualifierRanking(): List<Position> {
        val event = event ?: return emptyList()
        val levels = event.designated.map { it.level }
        return ranked(
            players.map { player ->
                val own = event.played.filter { it.player == player.id && it.level != null }
                val best = if (event.format.qualifyBy == QualifyBy.BestCredit) {
                    own.groupBy { it.credit }.values.maxWithOrNull(compareBy({ songs -> songs.sumOf { it.rate } }, { songs -> songs.sumOf { it.dx } })).orEmpty()
                } else {
                    levels.mapNotNull { level -> own.filter { it.level == level }.maxWithOrNull(compareBy({ it.rate }, { it.dx })) }
                }
                rank(player.id, best.sortedBy { levels.indexOf(it.level) }).copy(isComplete = best.size == levels.size)
            },
        )
    }

    private fun rank(player: Int, songs: List<Played>) = Position(player, 0, songs.sumOf { it.rate }, songs.sumOf { it.dx }, songs)

    /** The same place for those who are equal in everything that counts. */
    private fun ranked(ranks: List<Position>): List<Position> {
        val order = compareByDescending<Position> { it.isComplete }.thenByDescending { it.rate }.thenByDescending { it.dx }
        val sorted = ranks.sortedWith(order)
        return sorted.map { rank -> rank.copy(place = sorted.indexOfFirst { order.compare(it, rank) == 0 } + 1) }
    }

    // Events

    /** Opens the qualifier. */
    fun withQualifier(format: Format, designated: List<Designated>, start: Instant, end: Instant): Contest {
        if (event != null) refuse("请先结束当前的比赛")
        if (format.qualifierLevels.any { level -> designated.none { it.level == level } }) refuse("请为每个等级选好指定曲")
        val songs = format.qualifierLevels.map { level -> designated.first { it.level == level } }
        if (songs.distinctBy { it.songId }.size < songs.size) refuse("指定曲不能重复")
        return copy(event = Event(format, songs, start, end))
    }

    /** Begins right with the main stage. */
    fun withEvent(format: Format, random: Random = Random): Contest {
        if (event != null) refuse("请先结束当前的比赛")
        val order = players.map { it.id }.let { if (format.seeding == Seeding.Random) it.shuffled(random) else it }
        format.problem(order.size)?.let { refuse(it) }
        return copy(event = Event(format, seeds = order))
    }

    /** Closes the qualifier and draws the main stage from it. */
    fun withMainStage(): Contest {
        val event = event?.takeIf { it.bracket == null } ?: refuse("现在没有进行中的刷分赛")
        val order = qualifierRanking().filter { it.isComplete }.map { it.player }
        event.format.problem(order.size)?.let { refuse(it) }
        return copy(event = event.copy(seeds = order))
    }

    fun withoutEvent(): Contest = copy(event = null)

    // Pools

    /** Adds a pool. One without a name gets a number. */
    fun withNewPool(name: String, songs: List<SongPick> = emptyList()): Contest =
        copy(pools = pools + SongPool(nextId, freePoolName(name, null), songs), nextId = nextId + 1)

    fun withPoolName(id: Int, name: String): Contest {
        val clean = freePoolName(name, id)
        return copy(pools = pools.map { if (it.id == id) it.copy(name = clean) else it })
    }

    fun withPoolSongs(id: Int, change: (List<SongPick>) -> List<SongPick>): Contest =
        copy(pools = pools.map { if (it.id == id) it.copy(songs = change(it.songs)) else it })

    /** Whether the event that is on takes songs from this pool. */
    fun needsPool(id: Int): Boolean =
        event != null && event.bracket?.isOver != true && event.format.usedKinds.any { poolOf(event.format.rule(it))?.id == id }

    fun withoutPool(id: Int): Contest {
        if (needsPool(id)) refuse("这场比赛要用这个曲池，不能删掉")
        return copy(pools = pools.filter { it.id != id })
    }

    /** What a new pool is called as long as nobody has a better idea. */
    val nextPoolName: String get() = generateSequence(1) { it + 1 }.map { "曲池 $it" }.first { name -> pools.none { it.name == name } }

    private fun freePoolName(name: String, of: Int?): String {
        val clean = name.trim().ifEmpty { pools.firstOrNull { it.id == of }?.name ?: nextPoolName }
        if (pools.any { it.id != of && it.name.equals(clean, ignoreCase = true) }) refuse("已经有一个叫 $clean 的曲池了")
        return clean
    }

    /** The pool that songs come from by this [rule], if any. */
    fun poolOf(rule: SongRule): SongPool? = if (!rule.source.usesPool) null else pools.firstOrNull { it.id == rule.pool } ?: pools.firstOrNull()

    /** What the host has prepared for this [rule]. */
    fun songsFor(rule: SongRule): List<SongPick> = poolOf(rule)?.songs.orEmpty().filter { rule.level == null || it.level == rule.level }

    /** The [rule] in words. Pools are only told apart if there are several. */
    fun describe(rule: SongRule): String {
        val pool = poolOf(rule)?.takeIf { pools.size > 1 }?.let { "「${it.name}」" }.orEmpty()
        return listOfNotNull(rule.level, "${rule.count} 首", rule.source.label + pool).joinToString(" · ")
    }

    /** What is missing to play by this [rule], or null if there is enough. */
    fun lackOf(rule: SongRule): String? {
        if (!rule.source.usesPool) return null
        val there = songsFor(rule).distinctBy { it.songId }.size
        val pool = if (pools.size > 1) "「${poolOf(rule)?.name}」" else "曲池"
        return when {
            there >= rule.count -> null
            there > 0 -> "${pool}里只有 $there 首"
            rule.level != null -> "${pool}里还没有 ${rule.level}"
            else -> "${pool}还是空的"
        }
    }

    // Matches

    /** Settles, or opens again, the song at the place [index]. */
    fun withSong(match: Match, index: Int, song: SongPick?): Contest = onReady(match) { event ->
        val songs = event.songsOf(match)
        if (song != null && songs.withIndex().any { (i, other) -> i != index && other?.isSameChart(song) == true }) refuse("这首已经在这场里了")
        event.copy(songs = event.songs + (match.id to songs.mapIndexed { i, old -> if (i == index) song else old }))
    }

    fun withResult(match: Match, winner: Int, scoreA: Int, scoreB: Int): Contest = onReady(match) { event ->
        if (!match.has(winner)) refuse("胜者不在这场对局里")
        if (scoreA < 0 || scoreB < 0) refuse("请填写双方的成绩")
        event.copy(results = event.results + (match.id to Result(match.a.player!!, match.b.player!!, winner, scoreA, scoreB)))
    }

    private fun onReady(match: Match, change: (Event) -> Event): Contest {
        val event = event ?: refuse("比赛已经结束")
        if (event.bracket?.matches?.contains(match) != true || !match.isReady) refuse("这场对局已经变了，请再看一眼")
        return copy(event = change(event))
    }

    /** Whether the result of this match can still be taken back: only as long as nothing that follows from it has been played. */
    fun canUndo(match: Match): Boolean = match.result != null && event?.without(match)?.bracket?.isConsistent == true

    fun withoutResult(match: Match): Contest {
        if (!canUndo(match)) refuse("后面的对局已经有结果了，请先撤销那些")
        val next = event!!.without(match)
        // Songs and scores of matches that others will play now do not mean anything any more.
        val same = next.bracket!!.matches.filter { new -> event.bracket!!.matches.any { it.id == new.id && it.a == new.a && it.b == new.b } }.map { it.id }.toSet()
        return copy(event = next.copy(songs = next.songs.filterKeys { it in same }, played = next.played.filter { it.match == null || it.match in same }))
    }

    private fun Event.without(match: Match): Event = copy(results = results - match.id)

    /** The scores that follow from what has been entered for this [match], and who is ahead by them. Null without scores. */
    fun outcome(match: Match): Result? {
        val event = event ?: return null
        val a = match.a.player ?: return null
        val b = match.b.player ?: return null
        val playedA = event.playedIn(match, a)
        val playedB = event.playedIn(match, b)
        if (playedA.isEmpty() || playedB.isEmpty()) return null
        val both = playedA.mapNotNull { one -> playedB.firstOrNull { it.songId == one.songId }?.let { one to it } }
        val (scoreA, scoreB) = when (event.format.decideBy) {
            DecideBy.Total -> playedA.sumOf { it.rate } to playedB.sumOf { it.rate }
            DecideBy.Songs -> both.count { (x, y) -> x.rate > y.rate } to both.count { (x, y) -> y.rate > x.rate }
        }
        val lead = (scoreA - scoreB).takeIf { it != 0 } ?: (playedA.sumOf { it.dx } - playedB.sumOf { it.dx })
        return Result(a, b, if (lead > 0) a else if (lead < 0) b else 0, scoreA, scoreB)
    }

    companion object {
        const val HIGHEST_RATE = 1_010_000
    }
}
