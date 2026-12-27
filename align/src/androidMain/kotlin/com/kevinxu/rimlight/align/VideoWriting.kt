package com.kevinxu.rimlight.align

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val BITRATE = 320_000

/** What the encoder puts before the first real sample, as measured on a phone with [PlatformEncoders]. */
private const val ENCODER_DELAY = 2048

/** Part of every device since Android 10, and with a known delay. Others may differ in that. */
private val PlatformEncoders = setOf("c2.android.aac.encoder", "OMX.google.aac.encoder")

/** A part of a video. Begins with the last picture before [fromUs] that can stand on its own. */
class Clip(val fromUs: Long, val lengthUs: Long)

/**
 * Writes the pictures of [video] as they are, with [sound] in place of all other tracks. The sound starts at
 * [soundStartUs] on the clock of the video. With a [clip] it is only that part, on a clock of its own.
 */
suspend fun writeVideo(
    context: Context,
    video: Uri,
    sound: Soundtrack,
    soundStartUs: Long,
    output: FileDescriptor,
    clip: Clip? = null,
    onProgress: (Float) -> Unit = {},
): Unit = withContext(Dispatchers.IO) {
    val extractor = MediaExtractor()
    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null
    try {
        extractor.open(context, video)
        val format = extractor.select("video/") ?: throw MediaProblem("所选文件没有视频轨")
        val startUs = if (clip == null) 0 else {
            extractor.seekTo(clip.fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            extractor.sampleTime.coerceAtLeast(0)
        }
        val endUs = if (clip == null) Long.MAX_VALUE else startUs + clip.lengthUs
        encoder = createEncoder(sound.rate)
        encoder.start()
        muxer = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        format.int(MediaFormat.KEY_ROTATION).takeIf { it != 0 }?.let(muxer::setOrientationHint)
        copy(extractor, format, muxer, SoundPump(encoder, muxer, sound, soundStartUs, startUs, endUs), startUs, endUs, onProgress)
        muxer.stop()
    } finally {
        runCatching { encoder?.release() }
        // Fails if nothing has been written, which only happens on the way out of another problem.
        runCatching { muxer?.release() }
        extractor.release()
    }
}

private suspend fun copy(
    extractor: MediaExtractor,
    format: MediaFormat,
    muxer: MediaMuxer,
    sound: SoundPump,
    startUs: Long,
    endUs: Long,
    onProgress: (Float) -> Unit,
) {
    val track = muxer.addTrack(format)
    val durationUs = format.long(MediaFormat.KEY_DURATION)
    val buffer = ByteBuffer.allocateDirect(maxOf(format.int(MediaFormat.KEY_MAX_INPUT_SIZE), 8 shl 20))
    val info = MediaCodec.BufferInfo()
    // The muxer has to know both tracks before it starts, and the encoder only tells about its own once it is running.
    while (!sound.isStarted) {
        currentCoroutineContext().ensureActive()
        if (sound.isOver) throw MediaProblem("视频的这一段没有声音")
        sound.pump(10_000)
    }
    var count = 0
    var isOver = false
    while (!isOver || !sound.isOver) {
        currentCoroutineContext().ensureActive()
        val at = extractor.sampleTime
        if (at < 0 || at >= endUs) isOver = true
        // In the order of time, so that the muxer never has to hold much of one track back.
        if (isOver || (!sound.isOver && at - startUs > sound.writtenUs)) {
            sound.pump(if (isOver) 10_000 else 1_000)
            continue
        }
        // Pictures from before the first one that can stand on its own come after it, but cannot be shown without others.
        if (at >= startUs) {
            val size = extractor.readSampleData(buffer, 0)
            val isKey = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
            info.set(0, size, at - startUs, if (isKey) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            muxer.writeSampleData(track, buffer, info)
            if (durationUs > 0 && ++count % 30 == 0) onProgress((at.toFloat() / durationUs).coerceIn(0f, 1f))
        }
        extractor.advance()
    }
}

/** Gets the [sound] through the [encoder] into the [muxer], a little with every call of [pump]. */
private class SoundPump(
    private val encoder: MediaCodec,
    private val muxer: MediaMuxer,
    private val sound: Soundtrack,
    soundStartUs: Long,
    startUs: Long,
    endUs: Long,
) {
    /** When the first sample is heard on the clock of the output. */
    private val firstUs = (soundStartUs - startUs).coerceAtLeast(0)

    /**
     * An output file cannot say that the encoder's delay is to be left out. So as many samples of the sound are, and what
     * comes after them is in its right place.
     */
    private val first = ((startUs - soundStartUs).coerceAtLeast(0) * sound.rate / 1_000_000 + ENCODER_DELAY).coerceAtMost(sound.frames)
    private val end = if (endUs == Long.MAX_VALUE) sound.frames else ((endUs - soundStartUs).coerceAtLeast(0) * sound.rate / 1_000_000).coerceIn(first, sound.frames)
    private var next = first
    private var isFed = false
    private var track = -1
    private val info = MediaCodec.BufferInfo()

    val isStarted: Boolean get() = track >= 0
    var isOver = false
        private set

    /** How far the sound has been written. */
    var writtenUs = -1L
        private set

    fun pump(waitUs: Long) {
        while (!isFed) {
            val index = encoder.dequeueInputBuffer(0)
            if (index < 0) break
            val buffer = encoder.getInputBuffer(index)!!.order(ByteOrder.LITTLE_ENDIAN)
            val count = minOf((buffer.remaining() / 4).toLong(), 16_384L, end - next).toInt()
            val atUs = firstUs + (next - first) * 1_000_000 / sound.rate
            if (count == 0) {
                encoder.queueInputBuffer(index, 0, 0, atUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                isFed = true
            } else {
                val samples = ShortArray(count * 2)
                sound.read(next, count, samples)
                buffer.asShortBuffer().put(samples)
                encoder.queueInputBuffer(index, 0, count * 4, atUs, 0)
                next += count
            }
        }
        val index = encoder.dequeueOutputBuffer(info, waitUs)
        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            track = muxer.addTrack(encoder.outputFormat)
            muxer.start()
        } else if (index >= 0) {
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                muxer.writeSampleData(track, encoder.getOutputBuffer(index)!!, info)
                writtenUs = info.presentationTimeUs
            }
            isOver = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            encoder.releaseOutputBuffer(index, false)
        }
    }
}

private fun createEncoder(rate: Int): MediaCodec {
    val mime = MediaFormat.MIMETYPE_AUDIO_AAC
    val encoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info -> info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
    val chosen = encoders.firstOrNull { it.name in PlatformEncoders } ?: encoders.firstOrNull() ?: throw MediaProblem("设备没有 AAC 编码器")
    val limits = chosen.getCapabilitiesForType(mime).audioCapabilities
    if (limits?.isSampleRateSupported(rate) == false) throw MediaProblem("设备的 AAC 编码器不支持 $rate Hz 采样率")
    val format = MediaFormat.createAudioFormat(mime, rate, 2).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, limits?.bitrateRange?.clamp(BITRATE) ?: BITRATE)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
    }
    return MediaCodec.createByCodecName(chosen.name).apply { configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
}
