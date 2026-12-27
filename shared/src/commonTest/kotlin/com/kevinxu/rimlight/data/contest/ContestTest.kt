package com.kevinxu.rimlight.data.contest

import com.kevinxu.rimlight.data.remote.AppJson
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

class ContestTest {
    private val now = Instant.fromEpochSeconds(1_800_000_000)
    private val names = listOf("甲", "乙", "丙", "丁", "戊", "己")
    private val contest = names.fold(Contest()) { contest, name -> contest.withPlayer(name, "") }
    private val songs = listOf(Designated("12", 101, "Twelve", false), Designated("13", 102, "Thirteen", true))
    private val qualifier = Format(qualifierLevels = listOf("12", "13"), qualifyBy = QualifyBy.BestCredit, mainSize = 4)

    private fun entry(song: Int, rate: Int, dx: Int = 1000) = Entry(song, "Song $song", rate, dx)
    private fun Contest.messages(player: Int, target: Target, vararg entries: Entry) = flaws(player, target, entries.toList(), now).map { it.message }

    @Test
    fun playersAreToldApartByName() {
        assertEquals(names, contest.players.map { it.name })
        assertEquals(6, contest.players.distinctBy { it.id }.size)
        assertFailsWith<Refusal> { contest.withPlayer(" 甲 ", "") }
        assertFailsWith<Refusal> { contest.withPlayer(" ", "") }
    }

    @Test
    fun aRoundIsRankedByRateThenDx() {
        val after = contest
            .withScores(1, Target.Round(1), listOf(entry(1, 1_000_000, 10), entry(2, 990_000, 10)), now)
            .withScores(2, Target.Round(1), listOf(entry(1, 990_000, 15), entry(2, 1_000_000, 10)), now)
            .withScores(3, Target.Round(1), listOf(entry(1, 1_000_000, 5), entry(2, 990_000, 15)), now)
            .withScores(4, Target.Round(2), listOf(entry(1, 1_005_000)), now)
        assertEquals(listOf(2 to 1, 1 to 2, 3 to 2), after.ranking(1).map { it.player to it.place })
        assertEquals(listOf(4), after.ranking(2).map { it.player })
        assertEquals(listOf("这首已经录入过了"), after.messages(1, Target.Round(1), entry(1, 1_000_000)))
        assertEquals(emptyList(), after.messages(1, Target.Round(2), entry(1, 1_000_000)))
    }

    @Test
    fun aPageIsCountedAsAWholeOrNotAtAll() {
        assertEquals(
            listOf(Flaw("达成率要在 0 到 101% 之间", 0), Flaw("请填写 DX 分数", 1), Flaw("请选择曲目", 1), Flaw("和前面的曲目重复", 2)),
            contest.flaws(1, Target.Round(1), listOf(entry(1, 1_010_001), Entry(null, "?", 0, null), entry(1, 5)), now),
        )
        assertFailsWith<Refusal> { contest.withScores(1, Target.Round(1), listOf(entry(1, 5), Entry(2, "", null, 1)), now) }
    }

    @Test
    fun onlyWholeCreditsCount() {
        val open = contest.withQualifier(qualifier, songs, now, now + 3.days)
        assertTrue("不是指定曲" in open.messages(1, Target.Qualifier, entry(101, 5), entry(7, 5)))
        assertEquals(listOf("要正好是同一局里的全部 2 首指定曲"), open.messages(1, Target.Qualifier, entry(101, 5)))
        assertEquals("不在刷分赛的时间里", open.flaws(1, Target.Qualifier, listOf(entry(101, 5), entry(102, 5)), now + 4.days).single().message)
        val after = open
            .withScores(1, Target.Qualifier, listOf(entry(101, 1_000_000), entry(102, 900_000)), now)
            .withScores(1, Target.Qualifier, listOf(entry(102, 990_000), entry(101, 930_000)), now)
        val best = after.qualifierRanking().first()
        assertEquals(1_920_000, best.rate)
        assertEquals(listOf(101, 102), best.songs.map { it.songId })
        // The other credit takes its place once this one is gone, and all of it goes.
        assertEquals(1_900_000, after.withoutScore(best.songs[0].id).qualifierRanking().first().rate)
        assertEquals(2, after.withoutScore(best.songs[0].id).event!!.played.size)
        // Each on its own would be more.
        val each = contest.withQualifier(qualifier.copy(qualifyBy = QualifyBy.BestEach), songs, now, now + 3.days)
            .withScores(1, Target.Qualifier, listOf(entry(101, 1_000_000)), now)
        assertFalse(each.qualifierRanking().first().isComplete)
        assertTrue(each.withScores(1, Target.Qualifier, listOf(entry(102, 990_000)), now).qualifierRanking().first().run { isComplete && rate == 1_990_000 })
    }

    @Test
    fun theQualifierDecidesTheSeeds() {
        var event = contest.withQualifier(qualifier, songs, now, now + 3.days)
        assertFailsWith<Refusal> { event.withMainStage() }
        for ((i, player) in listOf(5, 3, 1, 2, 4).withIndex()) {
            event = event.withScores(player, Target.Qualifier, listOf(entry(101, 1_000_000 - i), entry(102, 900_000)), now)
        }
        val main = event.withMainStage()
        assertEquals(listOf(5, 3, 1, 2, 4), main.event!!.seeds)
        assertFailsWith<Refusal> { main.withMainStage() }
        assertEquals(listOf("现在没有进行中的刷分赛"), main.messages(1, Target.Qualifier, entry(101, 5)))
    }

    private val event = contest.withoutPlayer(5).withoutPlayer(6).withEvent(Format(seeding = Seeding.Entry, mainSize = 0, rules = mapOf(RoundKind.Semifinal to SongRule("13", 2, SongSource.Pool))))

    private fun Contest.match(id: String) = event!!.bracket!!.matches.first { it.id == id }

    @Test
    fun aMatchOnlyTakesItsOwnSongs() {
        val first = event.match("W1-1")
        val song = SongPick(1, "One", false, 3, "13", 13.2)
        val chosen = event.withSong(first, 0, song)
        assertFailsWith<Refusal> { chosen.withSong(first, 1, song.copy(by = 4)) }
        val target = Target.InMatch(first.id)
        // One place is still open.
        assertEquals(emptyList(), chosen.messages(1, target, entry(1, 5), entry(9, 5)))
        assertEquals(listOf("不是这场选定的曲目", "不是这场选定的曲目"), chosen.messages(1, target, entry(8, 5), entry(9, 5)))
        assertEquals(listOf("这场只打 2 首"), event.messages(1, target, entry(1, 5), entry(2, 5), entry(3, 5)))
        assertEquals(listOf("这位选手不在这场对局里"), chosen.messages(2, target, entry(1, 5)))
        val played = chosen.withScores(1, target, listOf(entry(1, 1_000_000), entry(9, 900_000)), now)
        assertNull(played.outcome(first))
        val both = played.withScores(4, target, listOf(entry(1, 990_000), entry(9, 1_000_000)), now)
        assertEquals(Result(1, 4, 4, 1_900_000, 1_990_000), both.outcome(first))
    }

    @Test
    fun resultsCanBeTakenBackFromTheEnd() {
        val first = event.withResult(event.match("W1-1"), 4, 1, 2)
        val second = first.withResult(first.match("W1-2"), 2, 2, 1)
        val final = second.match("W2-1")
        assertEquals(4 to 2, final.a.player to final.b.player)
        val prepared = second.withSong(final, 0, SongPick(1, "One", false, 3, "14", 14.0))
        assertTrue(prepared.canUndo(prepared.match("W1-1")))
        // Someone else will be in the final, and its song goes with it.
        assertEquals(emptyMap(), prepared.withoutResult(prepared.match("W1-1")).event!!.songs)
        val over = prepared.withResult(prepared.match("W2-1"), 2, 1, 2)
        assertFalse(over.canUndo(over.match("W1-1")))
        assertFailsWith<Refusal> { over.withoutResult(over.match("W1-1")) }
        assertEquals(prepared.event!!.results, over.withoutResult(over.match("W2-1")).event!!.results)
        // Whoever still looks at the match as it was before cannot decide it again.
        assertFailsWith<Refusal> { over.withResult(prepared.match("W2-1"), 4, 2, 1) }
    }

    @Test
    fun drawingLotsIsFairAndStays() {
        val drawn = contest.withEvent(Format(seeding = Seeding.Random, mainSize = 0), Random(3))
        assertEquals((1..6).toList(), drawn.event!!.seeds.sorted())
        assertTrue(drawn.event.seeds != (1..6).toList())
        assertFailsWith<Refusal> { drawn.withEvent(Format(seeding = Seeding.Random)) }
        assertFailsWith<Refusal> { drawn.withoutPlayer(1) }
        val saved = AppJson.decodeFromString<Contest>(AppJson.encodeToString(drawn))
        assertEquals(drawn, saved)
        assertEquals(drawn.event.bracket!!.matches, saved.event!!.bracket!!.matches)
    }
}
