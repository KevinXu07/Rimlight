package com.kevinxu.rimlight.data.align

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.view.Surface
import androidx.compose.foundation.AndroidEmbeddedExternalSurface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

private val Media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()

/** Plays [clip] over and over while [isPlaying], and shows where it is otherwise. Another clip goes on at the same place. */
@Composable
internal fun ClipPlayer(clip: String, isPlaying: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val player = remember { LoopingPlayer(context) }
    LaunchedEffect(clip) { player.load(clip) }
    LaunchedEffect(isPlaying) { player.isWanted = isPlaying }
    LifecycleResumeEffect(player) {
        player.isVisible = true
        onPauseOrDispose { player.isVisible = false }
    }
    DisposableEffect(player) { onDispose(player::release) }
    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidEmbeddedExternalSurface(Modifier.aspectRatio(player.ratio, matchHeightConstraintsFirst = player.ratio < 1f)) {
            onSurface { surface, _, _ ->
                player.show(surface)
                surface.onDestroyed { player.show(null) }
            }
        }
    }
}

private class LoopingPlayer(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(Media)
        .setOnAudioFocusChangeListener { change -> if (change > 0) update() else if (isReady && player.isPlaying) player.pause() }.build()
    private val player = MediaPlayer()
    private var surface: Surface? = null
    private var isReady = false
    private var isReleased = false

    /** Width by height, a phone's until it is known. */
    var ratio by mutableFloatStateOf(9f / 16f)
        private set

    var isWanted = false
        set(value) {
            field = value
            update()
        }
    var isVisible = false
        set(value) {
            field = value
            update()
        }

    fun load(clip: String) {
        val at = if (isReady) player.currentPosition else 0
        isReady = false
        player.reset()
        player.setAudioAttributes(Media)
        player.setSurface(surface)
        player.isLooping = true
        player.setOnVideoSizeChangedListener { _, width, height -> if (width > 0 && height > 0) ratio = width.toFloat() / height }
        player.setOnPreparedListener {
            isReady = true
            // Also draws the first picture where nothing is to be played yet.
            it.seekTo(at)
            update()
        }
        // Rather nothing to see than an end to everything. Saving does not depend on it.
        player.setOnErrorListener { _, _, _ -> isReady = false; true }
        runCatching {
            player.setDataSource(clip)
            player.prepareAsync()
        }
    }

    fun show(on: Surface?) {
        surface = on
        // The surface goes away after the page, and with it the player.
        if (!isReleased) player.setSurface(on)
    }

    private fun update() {
        if (!isReady) return
        if (isWanted && isVisible) {
            if (!player.isPlaying && audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) player.start()
        } else if (player.isPlaying) {
            player.pause()
            audio.abandonAudioFocusRequest(focus)
        }
    }

    fun release() {
        isReady = false
        isReleased = true
        audio.abandonAudioFocusRequest(focus)
        player.release()
    }
}
