package com.kevinxu.rimlight.align

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Works through 0 until [count] in pieces of at most [piece], several at a time. Stops between two pieces when cancelled. */
internal suspend fun inPieces(count: Int, piece: Int, work: (from: Int, to: Int) -> Unit) = coroutineScope {
    for (from in 0 until count step piece) launch(Dispatchers.Default) {
        ensureActive()
        work(from, minOf(from + piece, count))
    }
}
