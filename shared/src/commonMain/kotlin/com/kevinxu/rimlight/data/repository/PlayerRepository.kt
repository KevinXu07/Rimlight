package com.kevinxu.rimlight.data.repository

import androidx.compose.runtime.Immutable
import com.kevinxu.rimlight.data.local.AppSettings
import com.kevinxu.rimlight.data.local.FileStore
import com.kevinxu.rimlight.data.local.Prober
import com.kevinxu.rimlight.data.local.SavedAccount
import com.kevinxu.rimlight.data.local.SettingsStore
import com.kevinxu.rimlight.data.model.Gains
import com.kevinxu.rimlight.data.model.History
import com.kevinxu.rimlight.data.model.Look
import com.kevinxu.rimlight.data.model.LookItem
import com.kevinxu.rimlight.data.model.PlayerData
import com.kevinxu.rimlight.data.model.PlayerProfile
import com.kevinxu.rimlight.data.model.Record
import com.kevinxu.rimlight.data.model.plateNamed
import com.kevinxu.rimlight.data.remote.AppJson
import com.kevinxu.rimlight.data.remote.LxnsApi
import com.kevinxu.rimlight.data.remote.MaimaiApi
import com.kevinxu.rimlight.data.remote.TokenExpiredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** How long the scores may wait for the name of a plate to be looked up. */
private val PLATE_PATIENCE = 8.seconds

/** Scores older than this may have changed: it is about how long a credit lasts. */
private val FRESH = 10.minutes

@Immutable
class PlayerState(val data: PlayerData) {
    private val index: Map<Long, Record> = data.records.associateBy { key(it.songId, it.levelIndex) }

    fun record(songId: Int, chartIndex: Int): Record? = index[key(songId, chartIndex)]

    private fun key(songId: Int, levelIndex: Int) = songId.toLong() * 16 + levelIndex
}

/** The signed-in player and their records, from whichever [Prober] they use. */
class PlayerRepository(
    private val divingFish: MaimaiApi,
    private val lxns: LxnsApi,
    private val files: FileStore,
    private val settings: SettingsStore,
    private val library: StateFlow<SongLibrary?>,
) {
    private val _player = MutableStateFlow<PlayerState?>(null)
    val player: StateFlow<PlayerState?> = _player.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _syncFailed = MutableStateFlow(false)

    /** Whether the last sync of whoever is signed in went wrong, so that the scores may be out of date. */
    val syncFailed: StateFlow<Boolean> = _syncFailed.asStateFlow()

    private val histories = HistoryRepository(files)

    /** What the scores of whoever is signed in were like before. */
    val history: StateFlow<History?> = histories.history

    val isLoggedIn: Boolean get() = settings.settings.value.token != null

    /** Whether it is worth asking for the scores once more, for someone who comes back to the app. */
    val isOutdated: Boolean
        get() {
            val syncedAt = _player.value?.data?.syncedAt ?: return isLoggedIn
            val age = Clock.System.now().toEpochMilliseconds() - syncedAt
            // The clock may have been set back.
            return isLoggedIn && (_syncFailed.value || age !in 0..FRESH.inWholeMilliseconds)
        }

    suspend fun loadCache() {
        val signedIn = settings.settings.value
        if (signedIn.token == null) return
        val saved = files.read(FileStore.PLAYER)?.let { raw -> runCatching { AppJson.decodeFromString<PlayerData>(raw) }.getOrNull() }
        histories.open(signedIn.prober, signedIn.currentUser.orEmpty(), saved)
        if (saved != null) _player.value = PlayerState(saved)
    }

    /** Signs in to [prober]; on LXNS [secret] is the API key, and [username] doesn't matter. */
    suspend fun login(prober: Prober, username: String, secret: String, remember: Boolean): Result<Unit> = attempt {
        val token = when (prober) {
            Prober.DivingFish -> divingFish.login(username.trim(), secret)
            Prober.Lxns -> secret.trim()
        }
        val data = fetch(prober, token)
        val account = when (prober) {
            Prober.DivingFish -> SavedAccount(username.trim(), secret.takeIf { remember })
            Prober.Lxns -> SavedAccount(data.profile.username, token.takeIf { remember }, prober, data.profile.nickname.ifBlank { null })
        }
        // Only now, so that a failed attempt leaves whoever is signed in as they were.
        settings.update { s ->
            s.copy(
                prober = prober,
                currentUser = account.username,
                token = token,
                accounts = listOf(account) + s.accounts.filterNot { it.isSameAs(account) },
            )
        }
        store(data)
    }

    /** Pulls the latest records, and gives what got better in them. Null if nothing did. */
    suspend fun sync(): Result<Gains?> {
        val before = settings.settings.value
        // Someone may sign out or switch accounts in the meantime.
        fun isStillSignedIn(): Boolean {
            val now = settings.settings.value
            return now.token != null && now.prober == before.prober && now.currentUser == before.currentUser
        }
        _syncing.value = true
        return try {
            attempt {
                val token = checkNotNull(before.token) { "Nobody is signed in" }
                val data = try {
                    fetch(before.prober, token)
                } catch (e: TokenExpiredException) {
                    fetch(before.prober, renewToken(before) ?: throw e)
                }
                if (isStillSignedIn()) store(data) else null
            }.onFailure { if (isStillSignedIn()) _syncFailed.value = true }
        } finally {
            _syncing.value = false
        }
    }

    /** Diving-Fish sessions expire after a while; signs in again if the password was saved. */
    private suspend fun renewToken(signedIn: AppSettings): String? {
        val account = signedIn.currentAccount ?: return null
        val token = divingFish.login(account.username, account.password ?: return null)
        settings.update { if (it.isCurrent(account)) it.copy(token = token) else it }
        return token
    }

    private suspend fun fetch(prober: Prober, token: String): PlayerData = when (prober) {
        Prober.DivingFish -> {
            val answer = divingFish.fetchRecords(token)
            val profile = answer.profile()
            playerData(profile.copy(outfit = profile.outfit.copy(plate = plateId(profile.plate))), answer.records)
        }
        Prober.Lxns -> coroutineScope {
            val player = async { lxns.fetchPlayer(token) }
            val scores = async { lxns.fetchScores(token) }
            val songs = library.value?.byId.orEmpty()
            playerData(player.await().profile(), scores.await().map { it.toRecord(songs[it.songId]) })
        }
    }

    /** The picture of the plate Diving-Fish calls [name]. The scores are there without it, so it is fine to find none. */
    private suspend fun plateId(name: String): Int? {
        if (name.isBlank()) return null
        val known = _player.value?.data?.profile
        if (known?.plate == name && known.outfit.plate != null) return known.outfit.plate
        return try {
            withContext(Dispatchers.Default) { withTimeoutOrNull(PLATE_PATIENCE) { looks(Look.Plate).plateNamed(name)?.id } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun playerData(profile: PlayerProfile, records: List<Record>) =
        PlayerData(profile, records, Clock.System.now().toEpochMilliseconds())

    private suspend fun store(data: PlayerData): Gains? {
        val signedIn = settings.settings.value
        val songs = library.value?.byId.orEmpty()
        val gains = histories.add(signedIn.prober, signedIn.currentUser.orEmpty(), data) { songs[it]?.isNew }
        files.write(FileStore.PLAYER, AppJson.encodeToString(PlayerData.serializer(), data))
        _player.value = PlayerState(data)
        _syncFailed.value = false
        return gains
    }

    /** What was recorded of the account stays for the next time, unless it is no longer among those that can be chosen. */
    suspend fun logout() {
        val signedIn = settings.settings.value
        if (signedIn.currentAccount == null) histories.delete(signedIn.prober, signedIn.currentUser.orEmpty())
        settings.update { it.copy(token = null, currentUser = null) }
        files.delete(FileStore.PLAYER)
        _player.value = null
        histories.close()
        _syncFailed.value = false
    }

    private val looks = mutableMapOf<Look, List<LookItem>>()

    /** All there is to choose from on LXNS, whoever is signed in. It is asked for once per run. */
    suspend fun looks(look: Look): List<LookItem> = looks[look]
        ?: lxns.fetchLooks(look, today = Clock.System.todayIn(TimeZone.currentSystemDefault()).toString()).also { looks[look] = it }

    /** Also takes what was recorded of it. While it is still signed in, that begins anew. */
    suspend fun forgetAccount(account: SavedAccount) {
        settings.update { s -> s.copy(accounts = s.accounts.filterNot { it.isSameAs(account) }) }
        histories.delete(account.prober, account.username)
        val signedIn = settings.settings.value
        if (signedIn.isCurrent(account)) histories.open(account.prober, account.username, _player.value?.data)
    }

    private fun SavedAccount.isSameAs(other: SavedAccount) = prober == other.prober && username == other.username

    /** Like [runCatching], but a cancelled caller is not a failure to report. */
    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
