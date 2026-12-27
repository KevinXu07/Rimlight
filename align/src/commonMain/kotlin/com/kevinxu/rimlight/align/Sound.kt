package com.kevinxu.rimlight.align

/** A decoded sound of any length, which stays where it is until a part of it is needed. */
interface Sound {
    /** Frames per second. */
    val rate: Int
    val channels: Int
    val frames: Long

    /** Reads [count] frames from [from] on, with their channels side by side. Can be called from several threads at once. */
    fun read(from: Long, count: Int, into: ShortArray)
}

/** Bytes that have to be free to compare two sounds, as measured with some up to 20 minutes long. */
fun memoryFor(video: Sound, music: Sound): Long = listOf(video, music).sumOf { it.frames * RATE / it.rate } * 12

/** The sound as [align] needs it. */
suspend fun Sound.forAnalysis(): FloatArray {
    val resampler = if (rate == RATE) null else Resampler(rate, RATE)
    val result = FloatArray((resampler?.lengthOf(frames) ?: frames).toInt())
    inPieces(result.size, 1 shl 15) { from, to ->
        val piece = resampled(resampler, from.toLong(), to - from) { start, count -> arrayOf(mono(start, count)) }
        piece.single().copyInto(result, from)
    }
    return result
}

/** [count] frames from [from] on of what [resampler] makes of [source], or of the source itself. */
internal inline fun resampled(resampler: Resampler?, from: Long, count: Int, source: (Long, Int) -> Array<FloatArray>): Array<FloatArray> {
    if (resampler == null) return source(from, count)
    val start = resampler.firstFor(from)
    val sides = source(start, (resampler.endFor(from + count - 1) - start).toInt())
    return Array(sides.size) { resampler.resample(sides[it], from, count) }
}

/** The average of all channels. Silent beyond the ends. */
internal fun Sound.mono(from: Long, count: Int): FloatArray = FloatArray(count).also { result ->
    part(from, count) { data, at, i ->
        var sum = 0
        for (c in 0 until channels) sum += data[at + c]
        result[i] = sum / (FULL * channels)
    }
}

/** Left and right. Silent beyond the ends. */
internal fun Sound.stereo(from: Long, count: Int): Array<FloatArray> {
    // More than two channels are rare, and not worth telling apart.
    if (channels != 2) return mono(from, count).let { arrayOf(it, it) }
    val left = FloatArray(count)
    val right = FloatArray(count)
    part(from, count) { data, at, i ->
        left[i] = data[at] / FULL
        right[i] = data[at + 1] / FULL
    }
    return arrayOf(left, right)
}

private inline fun Sound.part(from: Long, count: Int, take: (data: ShortArray, at: Int, i: Int) -> Unit) {
    val first = maxOf(from, 0)
    val end = minOf(from + count, frames)
    if (end <= first) return
    val data = ShortArray((end - first).toInt() * channels)
    read(first, (end - first).toInt(), data)
    val skipped = (first - from).toInt()
    for (i in 0 until (end - first).toInt()) take(data, i * channels, skipped + i)
}

/** What the loudest sample is one short of. */
internal const val FULL = 32768f
