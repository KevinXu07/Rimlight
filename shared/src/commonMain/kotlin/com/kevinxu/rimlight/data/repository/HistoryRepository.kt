package com.kevinxu.rimlight.data.repository

import com.kevinxu.rimlight.data.local.FileStore
import com.kevinxu.rimlight.data.local.Prober
import com.kevinxu.rimlight.data.model.Gains
import com.kevinxu.rimlight.data.model.History
import com.kevinxu.rimlight.data.model.PlayerData
import com.kevinxu.rimlight.data.remote.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.encodeUtf8

/**
 * What got better with every sync. Probers only know the best scores there are now, so nobody else can tell. That is
 * why it stays when an account signs out, each of them in a file of its own.
 */
class HistoryRepository(private val files: FileStore) {
    private val _history = MutableStateFlow<History?>(null)

    /** Of whoever is signed in. Null until their scores have been synced. */
    val history: StateFlow<History?> = _history.asStateFlow()

    /** Begins with the scores that are [known] if there is no history yet. */
    suspend fun open(prober: Prober, username: String, known: PlayerData?) {
        _history.value = read(prober, username) ?: known?.let { History(it) }?.also {
            // Without room for it now, the next sync has something to compare with at least while the app runs.
            runCatching { write(prober, username, it) }
        }
    }

    fun close() {
        _history.value = null
    }

    /** Adds what is better in [data] than it was the last time, and returns it. */
    suspend fun add(prober: Prober, username: String, data: PlayerData, isNewSong: (Int) -> Boolean?): Gains? {
        val saved = read(prober, username)
        return withContext(Dispatchers.Default) {
            val after = saved?.with(data.records, data.syncedAt, isNewSong) ?: History(data)
            if (after != saved) write(prober, username, after)
            _history.value = after
            after.gains.lastOrNull()?.takeIf { saved != null && after.gains.size > saved.gains.size }
        }
    }

    suspend fun delete(prober: Prober, username: String) = files.delete(fileOf(prober, username))

    private suspend fun read(prober: Prober, username: String): History? = withContext(Dispatchers.Default) {
        files.read(fileOf(prober, username))?.let { raw -> runCatching { AppJson.decodeFromString<History>(raw) }.getOrNull() }
    }

    private suspend fun write(prober: Prober, username: String, history: History) =
        files.write(fileOf(prober, username), AppJson.encodeToString(history))

    /** Usernames can be anything, file names cannot. */
    private fun fileOf(prober: Prober, username: String): String =
        "history-${prober.name.lowercase()}-${username.encodeUtf8().sha256().hex().take(16)}.json"
}
