package com.kevinxu.rimlight.data.align

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.kevinxu.rimlight.align.Alignment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/** A file someone has chosen, the way they know it. */
@Immutable
data class ChosenFile(
    val name: String?,
    val details: String?,
    val picture: ImageBitmap?,
    val durationMs: Long,
    /** See [com.kevinxu.rimlight.align.loudness]. Empty until it has been listened to. */
    val loudness: List<Float> = emptyList(),
)

/** What is being done. Without a [progress] nobody can say how long it takes. */
@Immutable
data class Busy(val label: String, val progress: Float? = null)

/** What can be changed after the music has been found in the video. */
@Immutable
data class Adjustments(
    /** Milliseconds the music is moved by, later if positive. */
    val nudge: Int = 0,
    /** In percent. */
    val originalVolume: Int = 120,
    val musicVolume: Int = 60,
)

@Immutable
data class AlignState(
    val video: ChosenFile? = null,
    val music: ChosenFile? = null,
    val busy: Busy? = null,
    val result: Alignment? = null,
    val adjustments: Adjustments = Adjustments(),
    /** A short part with the new sound, as a file to play. */
    val clip: String? = null,
    /** Where that part is, from 0 to 1. */
    val clipAt: Float = 0.3f,
    /** Whether the video has been saved just as it would be now. */
    val isSaved: Boolean = false,
    /** Whether the two together were too loud, so that something has been cut off. */
    val isClipped: Boolean = false,
    val problem: String? = null,
)

/** Puts clean music under a video of someone playing. Goes on when the page is left, and tells about it from outside the app. */
interface AlignWork {
    val state: StateFlow<AlignState>

    fun align()

    fun save()

    fun cancel()

    fun adjust(change: (Adjustments) -> Adjustments)

    fun moveClip(to: Float)

    /** Shows the saved video in whatever the device has for that. */
    fun open()

    fun share()

    /** What opens the system's picker for the video, or for the music. */
    @Composable
    fun rememberPicker(isVideo: Boolean): () -> Unit

    /** Has to be on the page as long as it is open. Asks for what the work needs the first time it is about to begin, then does it. */
    @Composable
    fun rememberStarter(): (() -> Unit) -> Unit

    /** Plays the current clip over and over. */
    @Composable
    fun Player(clip: String, isPlaying: Boolean, modifier: Modifier)
}

/** Null where the app cannot work on videos. */
expect fun createAlignWork(scope: CoroutineScope): AlignWork?
