package com.kevinxu.rimlight.data.contest

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline

/** One side of a match: a player, or that nobody is there yet, or that nobody will be. */
@JvmInline
value class Seat(private val id: Int) {
    val player: Int? get() = id.takeIf { it > 0 }

    companion object {
        val Open = Seat(0)
        val Empty = Seat(-1)
    }
}

/** What the organizer has decided. Only holds for these two players, whoever else might get into the match later. */
@Immutable
@Serializable
data class Result(
    val a: Int,
    val b: Int,
    val winner: Int,
    /** Rates in ten thousandths of a percent, or songs won. */
    val scoreA: Int,
    val scoreB: Int,
)

/** The parts of an event, in the order they are played. */
enum class Section(val label: String) {
    Groups("小组赛"),
    Swiss("瑞士轮"),
    Winners("淘汰赛"),
    Losers("败者组"),
    Third("季军赛"),
    Final("总决赛"),
    Junior("初级组"),
}

@Immutable
data class Match(
    val id: String,
    val section: Section,
    val round: Int,
    val label: String,
    val kind: RoundKind,
    val a: Seat = Seat.Open,
    val b: Seat = Seat.Open,
    val group: Int? = null,
    /** Where the two go afterwards: the match, and whether to its second seat. */
    val winnerTo: Pair<String, Boolean>? = null,
    val loserTo: Pair<String, Boolean>? = null,
    val isOver: Boolean = false,
    /** Null as long as it is not over, and for good if one side stayed empty. */
    val result: Result? = null,
) {
    val isReady: Boolean get() = !isOver && a.player != null && b.player != null

    /** Over without having been played. */
    val isBye: Boolean get() = isOver && result == null

    val winner: Int? get() = if (result != null) result.winner else if (isOver) a.player ?: b.player else null

    val loser: Int? get() = result?.run { if (winner == a) b else a }

    fun has(player: Int): Boolean = a.player == player || b.player == player
}

/** A place in a table. A bye counts as a win. */
@Immutable
data class Standing(
    val player: Int,
    val wins: Int,
    val losses: Int,
    val byes: Int,
    /** All of the player's own scores together. */
    val total: Int,
    /** The points of everyone they have played against. */
    val opponents: Int,
) {
    val points: Int get() = wins + byes
}

/**
 * All matches of an event. They follow from the [seeds] and the [results] alone, so nothing of this is ever saved, and
 * to take a result back only means to work it out without that one.
 */
@Immutable
class Bracket(private val format: Format, private val seeds: List<Int>, private val results: Map<String, Result>) {
    private val byId = LinkedHashMap<String, Match>()

    val matches: List<Match>

    init {
        val main = seeds.take(format.mainCount(seeds.size))
        val rest = seeds.drop(main.size)
        when (format.stage) {
            Stage.Groups -> addGroups(main)
            Stage.Swiss -> addSwissRound(1, main)
            else -> addKnockout(format.stage, main)
        }
        if (format.junior && rest.size >= 2) addSingle("J", Section.Junior, rest)
        do {
            var hasMoved = false
            for (id in byId.keys.toList()) hasMoved = settle(byId.getValue(id)) || hasMoved
            hasMoved = addNext(main) || hasMoved
        } while (hasMoved)
        matches = byId.values.toList()
    }

    private fun settle(match: Match): Boolean {
        if (match.isOver || match.a == Seat.Open || match.b == Seat.Open) return false
        val result = if (!match.isReady) null else results[match.id]?.takeIf { it.a == match.a.player && it.b == match.b.player } ?: return false
        val over = match.copy(isOver = true, result = result)
        byId[match.id] = over
        for ((place, player) in listOf(match.winnerTo to over.winner, match.loserTo to over.loser)) {
            val (id, isSecond) = place ?: continue
            val seat = player?.let(::Seat) ?: Seat.Empty
            byId[id] = byId.getValue(id).let { if (isSecond) it.copy(b = seat) else it.copy(a = seat) }
        }
        return true
    }

    /** What can only be drawn once everything before it is over. */
    private fun addNext(main: List<Int>): Boolean {
        val isDecided = byId.values.any { it.section == Section.Winners }
        if (!format.stage.isKnockout && !isDecided && byId.values.none { it.isTable && !it.isOver }) {
            if (format.stage == Stage.Groups) {
                addKnockout(format.knockout, fromGroups())
                return true
            }
            val round = byId.values.maxOf { if (it.section == Section.Swiss) it.round else 0 }
            val order = swissTable().map { it.player }
            if (round < format.swissRounds) {
                addSwissRound(round + 1, order)
                return true
            }
            if (format.swissCut > 0) {
                addKnockout(format.knockout, order.take(format.swissCut))
                return true
            }
        }
        val final = byId[FINAL] ?: return false
        if (!format.finalReset || final.result == null || final.winner != final.b.player || RESET in byId) return false
        // Now both have lost once.
        byId[RESET] = final.copy(id = RESET, round = final.round + 1, label = "总决赛 · 加赛", isOver = false, result = null)
        return true
    }

    private val Match.isTable: Boolean get() = section == Section.Groups || section == Section.Swiss

    // Drawing

    private fun addKnockout(kind: Stage, seeds: List<Int>) {
        if (kind == Stage.Double) addDouble(seeds) else addSingle("W", Section.Winners, seeds)
    }

    /** Every match knows from the start where its winner goes. Seats that nobody has are given to the lowest seeds. */
    private fun addSingle(prefix: String, section: Section, seeds: List<Int>, isDouble: Boolean = false) {
        val size = powerAbove(maxOf(if (isDouble) 4 else 2, seeds.size))
        val order = seedOrder(size)
        val rounds = size.countTrailingZeroBits()
        val hasThird = section == Section.Winners && !isDouble && format.thirdPlace && rounds >= 2
        for (round in 1..rounds) {
            val count = size shr round
            val left = rounds - round
            val name = when (left) {
                0 -> "决赛"
                1 -> "半决赛"
                else -> "${size shr (round - 1)} 强"
            }
            for (k in 1..count) {
                fun seat(n: Int) = if (round > 1) Seat.Open else seeds.getOrNull(order[n] - 1)?.let(::Seat) ?: Seat.Empty
                add(
                    Match(
                        id = "$prefix$round-$k",
                        section = section,
                        round = round,
                        label = listOfNotNull(
                            when {
                                section == Section.Junior -> "初级组$name"
                                isDouble -> "胜者组$name"
                                else -> name
                            },
                            "第 $k 场".takeIf { count > 1 },
                        ).joinToString(" · "),
                        kind = when {
                            section == Section.Junior -> RoundKind.Junior
                            left == 0 -> if (isDouble) RoundKind.Semifinal else RoundKind.Final
                            left == 1 && !isDouble -> RoundKind.Semifinal
                            else -> RoundKind.Early
                        },
                        a = seat(2 * k - 2),
                        b = seat(2 * k - 1),
                        winnerTo = if (left > 0) "$prefix${round + 1}-${(k + 1) / 2}" to (k % 2 == 0) else if (isDouble) FINAL to false else null,
                        loserTo = when {
                            isDouble && round == 1 -> "L1-${(k + 1) / 2}" to (k % 2 == 0)
                            // Every other round from the far end, so that two rarely meet again right away.
                            isDouble -> "L${2 * round - 2}-${if (round % 2 == 0) count - k + 1 else k}" to true
                            hasThird && left == 1 -> THIRD to (k % 2 == 0)
                            else -> null
                        },
                    ),
                )
            }
        }
        if (hasThird) add(Match(THIRD, Section.Third, rounds, "季军赛", RoundKind.Semifinal))
    }

    /** Whoever loses goes on on the losers' side, whose rounds alternate between halving and taking in the next losers. */
    private fun addDouble(seeds: List<Int>) {
        val size = powerAbove(maxOf(4, seeds.size))
        val rounds = 2 * (size.countTrailingZeroBits() - 1)
        for (round in 1..rounds) {
            val count = size shr (round + 1) / 2 + 1
            val isLast = round == rounds
            for (k in 1..count) add(
                Match(
                    id = "L$round-$k",
                    section = Section.Losers,
                    round = round,
                    label = listOfNotNull(if (isLast) "败者组决赛" else "败者组第 $round 轮", "第 $k 场".takeIf { count > 1 }).joinToString(" · "),
                    kind = RoundKind.Losers,
                    winnerTo = if (isLast) FINAL to true else if (round % 2 == 1) "L${round + 1}-$k" to false else "L${round + 1}-${(k + 1) / 2}" to (k % 2 == 0),
                ),
            )
        }
        add(Match(FINAL, Section.Final, 1, "总决赛", RoundKind.Final))
        addSingle("W", Section.Winners, seeds, isDouble = true)
    }

    /** Everyone against everyone in their group. The seeds go through the groups back and forth, which keeps them even. */
    private fun addGroups(seeds: List<Int>) {
        val groups = List(format.groups) { group ->
            seeds.filterIndexed { i, _ -> (i % format.groups).let { if (i / format.groups % 2 == 0) it else format.groups - 1 - it } == group }
        }
        groups.forEachIndexed { group, members ->
            // The first one stays, all others move on by a seat each round.
            val seats = members.map<Int, Int?> { it }.toMutableList().apply { if (size % 2 == 1) add(null) }
            for (round in 1 until seats.size) {
                for (i in 0 until seats.size / 2) {
                    val a = seats[i] ?: continue
                    val b = seats[seats.size - 1 - i] ?: continue
                    add(Match("G$group-$round-${i + 1}", Section.Groups, round, "${nameOf(group)} 组 · 第 $round 轮", RoundKind.Table, Seat(a), Seat(b), group = group))
                }
                seats.add(1, seats.removeAt(seats.lastIndex))
            }
        }
    }

    /** Neighbours in the [order] meet, unless they already have. If that cannot be avoided, some do again. */
    private fun addSwissRound(round: Int, order: List<Int>) {
        val before = byId.values.filter { it.section == Section.Swiss }
        val hadBye = before.filter { it.isBye }.mapNotNull { it.winner }
        val free = if (order.size % 2 == 0) null else order.lastOrNull { it !in hadBye } ?: order.last()
        val met = before.mapNotNullTo(HashSet()) { match -> match.result?.run { setOf(a, b) } }
        val players = order.filter { it != free }
        var tries = 20_000
        fun pairs(left: List<Int>): List<Pair<Int, Int>>? {
            if (left.isEmpty()) return emptyList()
            if (tries-- <= 0) return null
            return left.drop(1).firstNotNullOfOrNull { other ->
                if (setOf(left[0], other) in met) null else pairs(left - left[0] - other)?.let { listOf(left[0] to other) + it }
            }
        }
        (pairs(players) ?: players.chunked(2) { it[0] to it[1] }).forEachIndexed { i, (a, b) ->
            add(Match("S$round-${i + 1}", Section.Swiss, round, "第 $round 轮 · 第 ${i + 1} 场", RoundKind.Table, Seat(a), Seat(b)))
        }
        if (free != null) add(Match("S$round-0", Section.Swiss, round, "第 $round 轮", RoundKind.Table, Seat(free), Seat.Empty))
    }

    private fun add(match: Match) {
        byId[match.id] = match
    }

    // Tables

    val groupTables: List<List<Standing>>
        get() = List(if (format.stage == Stage.Groups) format.groups else 0) { group -> table(byId.values.filter { it.group == group }, isSwiss = false) }

    fun swissTable(): List<Standing> = table(byId.values.filter { it.section == Section.Swiss }, isSwiss = true)

    private fun table(matches: List<Match>, isSwiss: Boolean): List<Standing> {
        val over = matches.filter { it.isOver }
        val players = matches.flatMap { listOfNotNull(it.a.player, it.b.player) }.distinct()
        val points = players.associateWith { player -> over.count { it.winner == player } }
        return players.map { player ->
            val own = over.filter { it.has(player) }
            val played = own.mapNotNull { it.result }
            Standing(
                player = player,
                wins = played.count { it.winner == player },
                losses = played.count { it.winner != player },
                byes = own.count { it.isBye },
                total = played.sumOf { if (it.a == player) it.scoreA else it.scoreB },
                opponents = played.sumOf { points.getValue(if (it.a == player) it.b else it.a) },
            )
        }.sortedWith(order(isSwiss))
    }

    private fun order(isSwiss: Boolean): Comparator<Standing> =
        compareByDescending<Standing> { it.points }
            .thenByDescending { if (isSwiss) it.opponents else 0 }
            .thenByDescending { it.total }
            .thenBy { seeds.indexOf(it.player) }

    /** The first of all groups, then the second ones, and so on, arranged so that a group's players do not meet right away. */
    private fun fromGroups(): List<Int> {
        val tables = groupTables
        val groupOf = tables.flatMapIndexed { group, table -> table.map { it.player to group } }.toMap()
        val tiers = List(format.perGroup) { place -> tables.mapNotNull { it.getOrNull(place) }.sortedWith(order(isSwiss = false)).map { it.player } }
        val order = tiers.flatten().toMutableList()
        val tierOf = tiers.flatMapIndexed { tier, players -> players.map { tier } }
        val pairs = seedOrder(powerAbove(maxOf(2, order.size))).chunked(2) { minOf(it[0], it[1]) - 1 to maxOf(it[0], it[1]) - 1 }.filter { it.second < order.size }
        fun clash(pair: Pair<Int, Int>) = groupOf[order[pair.first]] == groupOf[order[pair.second]]
        fun swap(i: Int, j: Int) {
            order[i] = order.set(j, order[i])
        }
        for (pair in pairs) {
            if (!clash(pair)) continue
            order.indices.firstOrNull { other ->
                if (other == pair.first || other == pair.second || tierOf[other] != tierOf[pair.second]) return@firstOrNull false
                swap(pair.second, other)
                val isBetter = !clash(pair) && pairs.none { (it.first == other || it.second == other) && clash(it) }
                if (!isBetter) swap(pair.second, other)
                isBetter
            }
        }
        return order
    }

    // Outcome

    private val last: Match?
        get() = when {
            byId[RESET] != null -> byId[RESET]
            byId[FINAL] != null -> byId[FINAL]
            else -> byId.values.lastOrNull { it.section == Section.Winners && it.winnerTo == null }
        }

    private val juniorFinal: Match? get() = byId.values.lastOrNull { it.section == Section.Junior && it.winnerTo == null }

    val isOver: Boolean = matches.all { it.isOver }

    /** The best players of the main stage and of the junior one, as far as they are known. */
    val places: List<Pair<String, Int>>
        get() = buildList {
            if (!format.hasKnockout) {
                if (byId.values.none { it.isTable && !it.isOver }) swissTable().take(3).zip(Medals) { standing, medal -> add(medal to standing.player) }
            } else last?.takeIf { it.isOver }?.let { final ->
                final.winner?.let { add(Medals[0] to it) }
                final.loser?.let { add(Medals[1] to it) }
                val third = byId[THIRD]?.winner ?: byId[FINAL]?.let { byId.values.last { it.section == Section.Losers }.loser }
                third?.let { add(Medals[2] to it) }
            }
            juniorFinal?.takeIf { it.isOver }?.let { final ->
                final.winner?.let { add("初级组冠军" to it) }
                final.loser?.let { add("初级组亚军" to it) }
            }
        }

    /** Whether every one of the results belongs to a match that exists. */
    internal val isConsistent: Boolean get() = matches.count { it.result != null } == results.size

    companion object {
        private const val FINAL = "F"
        private const val RESET = "F2"
        private const val THIRD = "T"
        private val Medals = listOf("冠军", "亚军", "季军")

        fun nameOf(group: Int): Char = 'A' + group

        private fun powerAbove(n: Int): Int {
            var size = 1
            while (size < n) size *= 2
            return size
        }

        /** Seeds in the order of their seats: 1 8 4 5 2 7 3 6 for eight. The first two can only meet at the end. */
        private fun seedOrder(size: Int): List<Int> {
            var order = listOf(1)
            while (order.size < size) order = order.flatMap { listOf(it, 2 * order.size + 1 - it) }
            return order
        }
    }
}
