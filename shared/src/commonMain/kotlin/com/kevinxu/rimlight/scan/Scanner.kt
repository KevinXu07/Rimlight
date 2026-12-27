package com.kevinxu.rimlight.scan

import com.kevinxu.rimlight.data.repository.SongLibrary
import com.kevinxu.rimlight.resources.Res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Has a [PageReader] ready from the first photo on, as another one is never far. */
class Scanner {
    private val mutex = Mutex()
    private var reader: Pair<SongLibrary, PageReader>? = null

    /** Null if there is no page of results in the [photo]. */
    suspend fun read(photo: Picture, library: SongLibrary): ReadPage? = withContext(Dispatchers.Default) {
        mutex.withLock {
            val ready = reader?.takeIf { it.first === library }?.second ?: PageReader(
                marks = Res.readBytes("files/scan_marks.bin"),
                weights = Res.readBytes("files/scan_weights.bin"),
                characters = Res.readBytes("files/scan_characters.txt").decodeToString(),
                titles = library.songs.filterNot { it.isUtage }.map { it.title }.distinct(),
            ).also { reader = library to it }
            ready.read(photo)
        }
    }
}
