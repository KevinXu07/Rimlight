package com.kevinxu.rimlight.align

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** Something about a file or the device that keeps it from working, in words for the user. */
class MediaProblem(message: String, cause: Throwable? = null) : Exception(message, cause)

/** A sound that lies in a [file] as plain 16-bit samples. */
class DecodedSound internal constructor(
    private val file: File,
    override val rate: Int,
    override val channels: Int,
    override val frames: Long,
    /** When it starts on the clock of the file it is from. */
    val startUs: Long,
) : Sound, Closeable {
    private val channel: FileChannel = RandomAccessFile(file, "r").channel

    override fun read(from: Long, count: Int, into: ShortArray) {
        val bytes = ByteBuffer.allocate(count * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        var at = from * channels * 2
        while (bytes.hasRemaining()) {
            // A position of its own, so that several threads do not get into each other's way.
            val read = channel.read(bytes, at)
            if (read < 0) break
            at += read
        }
        bytes.flip()
        bytes.asShortBuffer().run { get(into, 0, remaining()) }
    }

    override fun close() {
        channel.close()
        file.delete()
    }
}

/** Decodes the first sound track of [uri] into [file]. */
suspend fun decodeSound(context: Context, uri: Uri, file: File, onProgress: (Float) -> Unit): DecodedSound = withContext(Dispatchers.IO) {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.open(context, uri)
        val format = extractor.select("audio/") ?: throw MediaProblem("所选文件没有音轨")
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val decoder = try {
            MediaCodec.createDecoderByType(mime).also { codec = it }.apply {
                configure(format, null, null, 0)
                start()
            }
        } catch (e: Exception) {
            throw MediaProblem("设备不支持该音频格式（$mime）", e)
        }
        file.parentFile?.mkdirs()
        file.outputStream().buffered(1 shl 20).use { out -> decode(extractor, decoder, format, onProgress) { bytes, size -> out.write(bytes, 0, size) } }
            .let { (rate, channels, bytes, startUs) -> DecodedSound(file, rate, channels, bytes / (channels * 2), startUs) }
    } catch (e: Throwable) {
        file.delete()
        throw e
    } finally {
        runCatching { codec?.release() }
        extractor.release()
    }
}

private data class Decoded(val rate: Int, val channels: Int, val bytes: Long, val startUs: Long)

private suspend fun decode(
    extractor: MediaExtractor,
    decoder: MediaCodec,
    format: MediaFormat,
    onProgress: (Float) -> Unit,
    write: (ByteArray, Int) -> Unit,
): Decoded {
    val durationUs = format.long(MediaFormat.KEY_DURATION)
    var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    var encoding = AudioFormat.ENCODING_PCM_16BIT
    var startUs = -1L
    var written = 0L
    var isRead = false
    var isDone = false
    val info = MediaCodec.BufferInfo()
    while (!isDone) {
        currentCoroutineContext().ensureActive()
        // All free inputs are filled before anything is waited for, so the decoder never runs dry.
        while (!isRead) {
            val index = decoder.dequeueInputBuffer(0)
            if (index < 0) break
            val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
            if (size < 0) {
                decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                isRead = true
            } else {
                decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                extractor.advance()
            }
        }
        val index = decoder.dequeueOutputBuffer(info, if (isRead) 10_000 else 1_000)
        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            val actual = decoder.outputFormat
            rate = actual.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            encoding = actual.int(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        } else if (index >= 0) {
            if (info.size > 0) {
                if (startUs < 0) startUs = info.presentationTimeUs
                val samples = decoder.getOutputBuffer(index)!!.apply {
                    position(info.offset)
                    limit(info.offset + info.size)
                }.to16Bit(encoding)
                write(samples, samples.size)
                written += samples.size
                if (durationUs > 0) onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
            }
            decoder.releaseOutputBuffer(index, false)
            isDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
        }
    }
    if (written == 0L) throw MediaProblem("所选文件的音轨是空的")
    return Decoded(rate, channels, written, startUs.coerceAtLeast(0))
}

private fun ByteBuffer.to16Bit(encoding: Int): ByteArray {
    order(ByteOrder.LITTLE_ENDIAN)
    fun convert(size: Int, next: () -> Int): ByteArray {
        val result = ByteBuffer.allocate(remaining() / size * 2).order(ByteOrder.LITTLE_ENDIAN)
        while (result.hasRemaining()) result.putShort(next().toShort())
        return result.array()
    }
    return when (encoding) {
        AudioFormat.ENCODING_PCM_FLOAT -> convert(4) { (float.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt() }
        AudioFormat.ENCODING_PCM_8BIT -> convert(1) { ((get().toInt() and 0xFF) - 128) * 256 }
        AudioFormat.ENCODING_PCM_32BIT -> convert(4) { int shr 16 }
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> convert(3) { get(); short.toInt() }
        else -> ByteArray(remaining()).also { get(it) }
    }
}

internal fun MediaExtractor.open(context: Context, uri: Uri) {
    try {
        setDataSource(context, uri, null)
    } catch (e: Exception) {
        throw MediaProblem("打不开所选文件", e)
    }
}

/** Selects the first track of a [kind]. */
internal fun MediaExtractor.select(kind: String): MediaFormat? {
    val track = (0 until trackCount).firstOrNull { getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true } ?: return null
    selectTrack(track)
    return getTrackFormat(track)
}

internal fun MediaFormat.long(key: String): Long = if (containsKey(key)) getLong(key) else 0

internal fun MediaFormat.int(key: String, default: Int = 0): Int = if (containsKey(key)) getInteger(key) else default
