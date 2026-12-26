package com.kevinxu.rimlight.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.LocalPlatformContext
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.data.model.Song
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.navigation.Route
import com.kevinxu.rimlight.ui.theme.Mai

/** Height of the pictures in two panes next to each other. */
internal val SampleHeight = 66.dp

/**
 * Leads to the random pick, with a few jackets lined up as on the page behind it: three close together, or five
 * [across] a pane that has the page to itself.
 */
@Composable
internal fun RandomPickPane(note: String, modifier: Modifier, across: Boolean = false) {
    val navigator = LocalNavigator.current
    val deck = rememberDeck(if (across) 5 else 3)
    Pane({ navigator.push(Route.RandomPick()) }, modifier) {
        PaneHeading("随机选曲", note)
        val slot = Modifier.padding(top = 14.dp).height(SampleHeight)
        when {
            deck.isEmpty() -> Spacer(slot)
            across -> Row(slot.widthIn(max = 420.dp).fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Beside(deck[3], 2)
                Beside(deck[1], 1)
                Middle(deck[0])
                Beside(deck[2], 1)
                Beside(deck[4], 2)
            }
            // However wide the pane is, they stay together.
            else -> Box(slot.widthIn(max = 140.dp).fillMaxWidth()) {
                Beside(deck[1], 1, Modifier.align(Alignment.CenterStart))
                Beside(deck[2], 1, Modifier.align(Alignment.CenterEnd))
                Middle(deck[0], Modifier.align(Alignment.Center))
            }
        }
    }
}

@Composable
private fun Middle(song: Song, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(9.dp)
    // Until the jacket is there, its place would let the shadow show through.
    SongCover(song, modifier.shadow(10.dp, shape).background(Mai.palette.page, shape).size(SampleHeight), radius = 9.dp)
}

/** A jacket that is [steps] away from the middle. */
@Composable
private fun Beside(song: Song, steps: Int, modifier: Modifier = Modifier) {
    SongCover(song, modifier.size(if (steps == 1) 50.dp else 40.dp).alpha(if (steps == 1) 0.6f else 0.35f), radius = 7.dp)
}

/** [size] songs at random, an odd number of them; the same ones for as long as the app runs. */
@Composable
private fun rememberDeck(size: Int): List<Song> {
    val context = LocalPlatformContext.current
    val library by LocalAppGraph.current.songs.library.collectAsStateWithLifecycle()
    var ids by rememberSaveable { mutableStateOf(listOf<Int>()) }
    LaunchedEffect(library) {
        val songs = library?.songs?.filterNot { it.isUtage } ?: return@LaunchedEffect
        if (ids.isEmpty()) ids = coversAtHand(context, preferred = songs, others = emptyList(), limit = size).take(size).map { it.id }
    }
    return remember(library, ids) { ids.mapNotNull { library?.byId?.get(it) }.takeIf { it.size == size }.orEmpty() }
}
