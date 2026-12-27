package com.kevinxu.rimlight.align

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The sound of a video with music mixed in, as long as the original and at the same rate. The music starts [offset]
 * seconds into it, or is cut at the front if that is negative. Mixes the way FFmpeg's `amix` does, as the original
 * program did: both at half their volume, and the original back at full within two seconds once the music is over.
 */
class Soundtrack(
    private val original: Sound,
    private val music: Sound,
    offset: Double,
    private val originalVolume: Float,
    private val musicVolume: Float,
) {
    val rate: Int get() = original.rate
    val frames: Long get() = original.frames

    /** The highest value so far of what has been read, where everything above 1 is cut off. */
    var peak = 0f
        private set

    private val resampler = if (music.rate == rate) null else Resampler(music.rate, rate)
    private val shift = (offset * rate).roundToLong()
    private val musicEnd = max(0, shift + (resampler?.lengthOf(music.frames) ?: music.frames))

    /** Reads [count] frames from [from] on, left and right side by side. */
    fun read(from: Long, count: Int, into: ShortArray) {
        val own = original.stereo(from, count)
        val added = resampled(resampler, from - shift, count, music::stereo)
        val musicGain = musicVolume / 2
        for (i in 0 until count) {
            val since = from + i - musicEnd
            val fading = if (since <= 0) 2f else max(1f, 2f - since / (2f * rate))
            for (side in 0..1) {
                val value = own[side][i] * originalVolume / fading + added[side][i] * musicGain
                peak = max(peak, abs(value))
                into[2 * i + side] = (value * FULL).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
    }
}
