package com.kevinxu.rimlight.ui.navigation

import androidx.compose.runtime.staticCompositionLocalOf
import com.kevinxu.rimlight.data.model.BestOf
import com.kevinxu.rimlight.data.model.Goal
import com.kevinxu.rimlight.data.model.PickSource
import com.kevinxu.rimlight.data.model.PlateSet
import com.kevinxu.rimlight.data.model.Shortfall
import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavKey

@Serializable
sealed interface Route : NavKey {
    @Serializable data object Main : Route
    @Serializable data class SongDetail(val songId: Int, val chart: Int? = null) : Route
    @Serializable data class CoverViewer(val songId: Int) : Route
    @Serializable data object Login : Route
    @Serializable data object Scores : Route
    @Serializable data object Changes : Route
    @Serializable data object Suggestions : Route
    @Serializable data object Strengths : Route
    @Serializable data class Pattern(val id: Int) : Route
    @Serializable data class Short(val by: Shortfall) : Route
    @Serializable data class Best50Picture(val of: BestOf = BestOf.All) : Route
    @Serializable data object RatingCalculator : Route
    @Serializable data object FinaleConverter : Route
    @Serializable data object VersionProgress : Route
    @Serializable data object LevelProgress : Route
    @Serializable data class Plate(val set: PlateSet, val goal: Goal) : Route
    @Serializable data class Level(val level: String, val goal: Goal) : Route
    @Serializable data class RandomPick(val from: PickSource? = null) : Route
    @Serializable data object Align : Route
    @Serializable data object Contest : Route
    @Serializable data object ContestPlayers : Route
    @Serializable data object ContestSetup : Route
    @Serializable data object ContestPools : Route
    @Serializable data class ContestPool(val id: Int, val level: String? = null) : Route
    @Serializable data class ContestMatch(val id: String) : Route
    @Serializable data class ContestDraw(val match: String, val place: Int) : Route
    /** Scores for a [match], or for the ordinary [round] or the qualifier if there is none. */
    @Serializable data class ContestEntry(val round: Int = 1, val match: String? = null, val player: Int? = null) : Route
    @Serializable data object Looks : Route
    @Serializable data object About : Route
}

class Navigator(private val backStack: NavBackStack) {
    fun push(route: Route) {
        // Avoid stacking the exact same destination twice (double taps).
        if (backStack.lastOrNull() != route && route !in backStack) backStack.add(route)
    }

    fun pop() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    /** False also for a page that is still there behind others. */
    fun isInFront(route: Route): Boolean = backStack.lastOrNull() == route

    fun replaceTop(route: Route) {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        push(route)
    }
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("Navigator not provided") }
