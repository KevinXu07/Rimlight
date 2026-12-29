package com.kevinxu.rimlight.data.contest

import com.kevinxu.rimlight.data.local.FileStore
import com.kevinxu.rimlight.data.local.StorageException
import com.kevinxu.rimlight.data.remote.AppJson
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Keeps the contest. What is shown has always been saved before, as nobody can ask the players to do it all again. */
class ContestStore(private val files: FileStore, scope: CoroutineScope) {
    private val mutex = Mutex()
    private val isLoaded = CompletableDeferred<Unit>()
    private val _contest = MutableStateFlow<Contest?>(null)

    /** Null until loaded. */
    val contest: StateFlow<Contest?> = _contest.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            val saved = files.read(FILE)
            _contest.value = saved?.let { text ->
                // Whatever is wrong with it, the next change must not be the end of it.
                runCatching { AppJson.decodeFromString<Contest>(text).upgraded() }.onFailure { runCatching { files.write(UNREADABLE, text) } }.getOrNull()
            } ?: Contest()
            isLoaded.complete(Unit)
        }
    }

    /** Returns why the change could not be made, or null once it has been saved. */
    suspend fun change(change: Contest.() -> Contest): String? {
        isLoaded.await()
        return mutex.withLock {
            try {
                val next = _contest.value!!.change()
                withContext(Dispatchers.IO) { files.write(FILE, AppJson.encodeToString(next)) }
                _contest.value = next
                null
            } catch (e: Refusal) {
                e.message
            } catch (e: StorageException) {
                e.message
            }
        }
    }

    private companion object {
        const val FILE = "contest.json"
        const val UNREADABLE = "contest-unreadable.json"
    }
}
