package com.kevinxu.rimlight.ui.contest

import com.kevinxu.rimlight.data.model.SongHit
import com.kevinxu.rimlight.data.song
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DrawShowTest {
    private fun hit(id: Int, ds: Double) = song(id, ds).let { SongHit(it, it.charts.last()) }

    private fun DrawCast.ids(places: Collection<Int>) = places.map { cells[it].song.id }

    @Test
    fun theLastOneToGoIsClosestInConstant() {
        val pool = listOf(hit(1, 14.8), hit(2, 13.0), hit(3, 14.5), hit(4, 14.8), hit(5, 14.0))
        repeat(20) { seed ->
            val cast = castOf(pool.first(), pool, listOf(5, 4, 3, 2, 1), Random(seed))
            assertEquals(1, cast.hit.song.id)
            assertEquals(4, cast.cells[cast.rival!!].song.id)
            assertEquals(setOf(2, 3, 5), cast.ids(cast.out).toSet())
            assertEquals(5, cast.cells.size)
        }
    }

    @Test
    fun onlyWhatCanBeDrawnIsOnTheWall() {
        val pool = (1..40).map { hit(it, 14.0 + it % 10 / 10.0) }
        // 99 has a jacket, but is not in the pool, and the one drawn may have none yet.
        val cast = castOf(pool[6], pool, listOf(99, 99) + (8..40), Random(1))
        assertEquals(WALL, cast.cells.size)
        assertEquals(WALL, cast.ids(cast.cells.indices.toList()).toSet().size)
        assertTrue(99 !in cast.ids(cast.cells.indices.toList()))
        assertEquals(7, cast.hit.song.id)
        assertEquals(WALL - 2, cast.out.size)
    }

    @Test
    fun aPoolOfOneNeedsNoRival() {
        val only = hit(1, 14.0)
        val cast = castOf(only, listOf(only), listOf(1))
        assertNull(cast.rival)
        assertEquals(only, cast.hit)
        assertTrue(cast.out.isEmpty() && cast.script.turns.isEmpty())
        assertTrue(cast.script.strike > cast.script.dark && cast.script.dark > cast.script.tell)
    }

    @Test
    fun oneThingHappensAfterTheOther() {
        for (outs in 0..WALL - 2) {
            val script = DrawScript(outs, isDuel = true)
            assertEquals(outs, script.off.size)
            val all = script.off + script.meet + script.tell + script.turns + script.dark + script.strike
            assertEquals(all.sorted(), all)
            // Nobody waits longer than this, however large the pool is.
            assertTrue(script.strike < 9f)
        }
    }
}
