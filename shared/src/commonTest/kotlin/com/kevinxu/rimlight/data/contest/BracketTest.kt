package com.kevinxu.rimlight.data.contest

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BracketTest {
    private val single = Format(seeding = Seeding.Entry, mainSize = 0)
    private val double = single.copy(stage = Stage.Double)

    private fun Match.pair() = a.player to b.player

    private fun Match.wonBy(player: Int, scoreA: Int = 0, scoreB: Int = 0) = id to Result(a.player!!, b.player!!, player, scoreA, scoreB)

    /** Plays until the end. Whoever [decide] names wins. */
    private fun play(format: Format, players: Int, decide: (Match) -> Int): Pair<Bracket, Map<String, Result>> {
        val seeds = (1..players).toList()
        var results = emptyMap<String, Result>()
        while (true) {
            val bracket = Bracket(format, seeds, results)
            assertTrue(bracket.isConsistent)
            val next = bracket.matches.firstOrNull { it.isReady } ?: return bracket to results
            results = results + next.wonBy(decide(next), Random(results.size).nextInt(100), 50)
        }
    }

    private val stronger = { match: Match -> minOf(match.a.player!!, match.b.player!!) }

    @Test
    fun theBestOnlyMeetInTheEnd() {
        val (bracket) = play(single, 8, stronger)
        assertEquals(listOf<Pair<Int?, Int?>>(1 to 8, 4 to 5, 2 to 7, 3 to 6), bracket.matches.filter { it.round == 1 }.map { it.pair() })
        assertEquals(1 to 2, bracket.matches.first { it.label == "决赛" }.pair())
        assertEquals(4 to 3, bracket.matches.first { it.section == Section.Third }.pair())
        assertEquals(listOf("冠军" to 1, "亚军" to 2, "季军" to 3), bracket.places)
    }

    @Test
    fun freeSeatsGoToTheBest() {
        val bracket = Bracket(single, listOf(1, 2, 3, 4, 5), emptyMap())
        assertEquals(listOf<Int?>(1, 2, 3), bracket.matches.filter { it.isBye && it.round == 1 }.map { it.winner }.sortedBy { it })
        assertEquals(listOf<Pair<Int?, Int?>>(4 to 5, 2 to 3), bracket.matches.filter { it.isReady }.map { it.pair() })
    }

    @Test
    fun everyFormatComesToAnEnd() {
        val formats = listOf(
            single, single.copy(thirdPlace = false), double, double.copy(finalReset = true),
            single.copy(mainSize = 8, junior = true), double.copy(mainSize = 6, junior = true),
            single.copy(stage = Stage.Groups, groups = 2), single.copy(stage = Stage.Groups, groups = 3, perGroup = 1, knockout = Stage.Double),
            single.copy(stage = Stage.Groups, groups = 4), single.copy(stage = Stage.Swiss, swissRounds = 3, swissCut = 0),
            single.copy(stage = Stage.Swiss, swissRounds = 5, swissCut = 8), single.copy(stage = Stage.Swiss, swissRounds = 4, swissCut = 4, knockout = Stage.Double),
        )
        var played = 0
        for (format in formats) for (players in 4..33) {
            if (format.problem(players) != null) continue
            val random = Random(players)
            val (bracket) = play(format, players) { if (random.nextBoolean()) it.a.player!! else it.b.player!! }
            val name = "${format.summary} with $players"
            assertTrue(bracket.isOver, name)
            assertEquals(bracket.places.size, bracket.places.distinctBy { it.second }.size, name)
            val hasThird = players > 2 && (format.knockoutKind == Stage.Double || format.thirdPlace || !format.hasKnockout)
            if (hasThird) assertEquals(listOf("冠军", "亚军", "季军"), bracket.places.take(3).map { it.first }, name)
            assertEquals(bracket.matches.size, bracket.matches.distinctBy { it.id }.size)
            assertTrue(bracket.matches.all { it.result == null || it.a != it.b }, name)
            played++
        }
        assertTrue(played > 250)
    }

    @Test
    fun oneHasToLoseTwice() {
        for (players in 4..20) for (seed in 1..5) for (reset in listOf(false, true)) {
            val random = Random(seed)
            val (bracket) = play(double.copy(finalReset = reset), players) { if (random.nextBoolean()) it.a.player!! else it.b.player!! }
            val losses = (1..players).associateWith { player -> bracket.matches.count { it.loser == player } }
            val champion = bracket.places.first().second
            for ((player, count) in losses) {
                if (player == champion) assertTrue(count <= 1)
                else if (reset || player != bracket.places[1].second) assertEquals(2, count, "$player of $players")
            }
        }
    }

    @Test
    fun whoeverComesFromBelowHasToWinTwice() {
        val format = double.copy(finalReset = true)
        // The best one loses once, right in the final.
        val (bracket) = play(format, 4) { if (it.label == "总决赛") it.b.player!! else stronger(it) }
        assertEquals(listOf("总决赛", "总决赛 · 加赛"), bracket.matches.filter { it.section == Section.Final }.map { it.label })
        assertEquals(1, bracket.places.first().second)
        assertEquals(1, play(format, 4, stronger).first.matches.count { it.section == Section.Final })
    }

    @Test
    fun groupsMeetEveryoneAndThenOthers() {
        val format = single.copy(stage = Stage.Groups, groups = 4)
        val (bracket) = play(format, 16, stronger)
        val games = bracket.matches.filter { it.section == Section.Groups }
        assertEquals(24, games.size)
        // 1 8 9 16 in the first one.
        assertEquals(listOf(1, 8, 9, 16), bracket.groupTables.first().map { it.player })
        assertEquals(listOf(3, 2, 1, 0), bracket.groupTables.first().map { it.points })
        val groupOf = bracket.groupTables.flatMapIndexed { group, table -> table.map { it.player to group } }.toMap()
        val first = bracket.matches.filter { it.section == Section.Winners && it.round == 1 }
        assertEquals(4, first.size)
        first.forEach { assertFalse(groupOf[it.a.player] == groupOf[it.b.player]) }
    }

    @Test
    fun swissRoundsAvoidMeetingAgain() {
        for (players in 6..24) {
            val rounds = 4
            val random = Random(players)
            val (bracket) = play(single.copy(stage = Stage.Swiss, swissRounds = rounds, swissCut = 0), players) { if (random.nextBoolean()) it.a.player!! else it.b.player!! }
            val pairs = bracket.matches.filter { it.result != null }.map { setOf(it.a.player, it.b.player) }
            assertEquals(pairs.size, pairs.distinct().size)
            val byes = bracket.matches.filter { it.isBye }.map { it.winner }
            assertEquals(if (players % 2 == 0) 0 else rounds, byes.size)
            assertEquals(byes.size, byes.distinct().size)
            bracket.swissTable().forEach { assertEquals(rounds, it.wins + it.losses + it.byes) }
        }
    }

    @Test
    fun aResultOnlyHoldsForThoseWhoPlayed() {
        val (_, results) = play(single, 8, stronger)
        val first = Bracket(single, (1..8).toList(), emptyMap()).matches.first()
        val changed = Bracket(single, (1..8).toList(), results + first.wonBy(8))
        assertFalse(changed.isConsistent)
        assertNotNull(changed.matches.first { it.label == "半决赛 · 第 1 场" }.takeIf { it.isReady && it.a.player == 8 })
    }
}
