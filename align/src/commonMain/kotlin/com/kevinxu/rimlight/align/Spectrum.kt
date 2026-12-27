package com.kevinxu.rimlight.align

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.expm1
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sqrt

/*
 * What is heard in a signal, frame by frame. Every step does the same as its namesake in librosa 0.11.0, with the
 * settings the original engine calls it with.
 */

/** Samples per second of all that is analyzed. */
const val RATE = 22050

/** Samples from one frame to the next. */
internal const val HOP = 512

private const val WINDOW = 2048
private const val BINS = WINDOW / 2 + 1

/** Frames that are worked on as one. */
private const val PIECE = 256

/** One row per band, one column per frame. */
internal class Grid(val rows: Int, val columns: Int, val data: FloatArray = FloatArray(rows * columns)) {
    operator fun get(row: Int, column: Int): Float = data[row * columns + column]
}

internal fun framesOf(samples: Int, hop: Int = HOP): Int = 1 + samples / hop

/** What the spectrum of a signal is needed for, taken from it in one go. */
internal class Heard(
    /** 128 bands up to the highest frequency. */
    val wide: Grid,
    /** 96 bands from 30 to 4000 Hz. */
    val middle: Grid,
    /** How far the instruments are off concert pitch, in thirds of a semitone. */
    val tuning: Double,
)

internal suspend fun hear(signal: FloatArray): Heard {
    val frames = framesOf(signal.size)
    val wide = Grid(128, frames)
    val middle = Grid(96, frames)
    val wideBands = melBands(128, 0.0, RATE / 2.0)
    val middleBands = melBands(96, 30.0, 4000.0)
    val fft = RealFft(WINDOW)
    val hann = DoubleArray(WINDOW) { 0.5 - 0.5 * cos(2 * PI * it / WINDOW) }
    val peaks = arrayOfNulls<Peaks>((frames + PIECE - 1) / PIECE)

    inPieces(frames, PIECE) { from, to ->
        val own = fft.copy()
        val frame = DoubleArray(WINDOW)
        val re = DoubleArray(BINS)
        val im = DoubleArray(BINS)
        val power = DoubleArray(BINS)
        val magnitude = FloatArray(BINS)
        val found = Peaks()
        for (t in from until to) {
            val start = t * HOP - WINDOW / 2
            for (i in 0 until WINDOW) {
                val at = start + i
                frame[i] = if (at in signal.indices) signal[at] * hann[i] else 0.0
            }
            own.forward(frame, re, im)
            for (k in 0 until BINS) {
                val p = re[k] * re[k] + im[k] * im[k]
                power[k] = p
                magnitude[k] = sqrt(p).toFloat()
            }
            for (band in 0 until 128) wide.data[band * frames + t] = wideBands[band].of(power)
            for (band in 0 until 96) middle.data[band * frames + t] = middleBands[band].of(power)
            found.add(magnitude)
        }
        peaks[from / PIECE] = found
    }
    return Heard(wide, middle, tuningOf(peaks.filterNotNull()))
}

/** A triangle over some of the frequencies. */
private class Band(val first: Int, val weights: FloatArray) {
    fun of(power: DoubleArray): Float {
        var sum = 0.0
        for (i in weights.indices) sum += weights[i] * power[first + i]
        return sum.toFloat()
    }
}

private fun melBands(count: Int, lowest: Double, highest: Double): List<Band> {
    val from = melOf(lowest)
    val to = melOf(highest)
    val edges = DoubleArray(count + 2) { frequencyOf(from + (to - from) * it / (count + 1)) }
    return List(count) { band ->
        val scale = 2.0 / (edges[band + 2] - edges[band])
        val weights = FloatArray(BINS) { k ->
            val f = k * RATE.toDouble() / WINDOW
            val rising = (f - edges[band]) / (edges[band + 1] - edges[band])
            val falling = (edges[band + 2] - f) / (edges[band + 2] - edges[band + 1])
            (minOf(rising, falling).coerceAtLeast(0.0) * scale).toFloat()
        }
        val first = weights.indexOfFirst { it > 0f }
        if (first < 0) Band(0, FloatArray(0)) else Band(first, weights.copyOfRange(first, weights.indexOfLast { it > 0f } + 1))
    }
}

/** Slaney's scale: even up to 1000 Hz, logarithmic from there on. */
private const val LINEAR = 200.0 / 3
private const val BEND = 1000.0 / LINEAR
private val LogStep = ln(6.4) / 27

private fun melOf(f: Double): Double = if (f >= 1000) BEND + ln(f / 1000) / LogStep else f / LINEAR

private fun frequencyOf(mel: Double): Double = if (mel >= BEND) 1000 * exp(LogStep * (mel - BEND)) else mel * LINEAR

// Onsets

/** How much louder it gets from one frame to the next, over all bands. */
internal fun onsets(wide: Grid): DoubleArray {
    val db = FloatArray(wide.data.size) { (10 * log10(maxOf(1e-10f, wide.data[it]).toDouble())).toFloat() }
    val floor = db.max() - 80f
    val frames = wide.columns
    // The window sees an onset two frames early.
    val late = 1 + WINDOW / (2 * HOP)
    val result = DoubleArray(frames)
    for (band in 0 until wide.rows) for (t in late until frames) {
        val now = maxOf(db[band * frames + t - late + 1], floor)
        val before = maxOf(db[band * frames + t - late], floor)
        if (now > before) result[t] += (now - before).toDouble()
    }
    for (t in result.indices) result[t] /= wide.rows.toDouble()
    return result
}

// Loudness against what came before

/** Without what is only heard for a moment. */
internal suspend fun sustained(middle: Grid): Grid {
    val frames = middle.columns
    val bands = middle.rows
    val lasting = FloatArray(middle.data.size)
    inPieces(bands, 8) { from, to ->
        for (band in from until to) medians(middle.data, band * frames, 1, frames, lasting)
    }
    val broad = FloatArray(middle.data.size)
    inPieces(frames, PIECE) { from, to ->
        for (t in from until to) medians(middle.data, t, frames, bands, broad)
    }
    val result = Grid(bands, frames)
    for (i in result.data.indices) {
        val most = maxOf(lasting[i], broad[i])
        val share = if (most < TINY) 0.5f else {
            val a = (lasting[i] / most).let { it * it }
            val b = (broad[i] / most).let { it * it }
            a / (a + b)
        }
        result.data[i] = middle.data[i] * share
    }
    return result
}

/** The smallest normal float. */
private const val TINY = 1.17549435e-38f

private const val KERNEL = 31

/** The median of the [KERNEL] values around each of [count] ones, which lie [step] apart from [start] on. Mirrored at the ends. */
private fun medians(data: FloatArray, start: Int, step: Int, count: Int, into: FloatArray) {
    val half = KERNEL / 2
    fun at(i: Int): Float {
        var j = i.mod(2 * count)
        if (j >= count) j = 2 * count - 1 - j
        return data[start + j * step]
    }

    val sorted = FloatArray(KERNEL) { at(it - half) }.apply { sort() }
    into[start] = sorted[half]
    for (i in 1 until count) {
        val leaving = at(i - half - 1)
        val coming = at(i + half)
        if (leaving != coming) {
            var place = sorted.binarySearch(leaving)
            if (coming > leaving) {
                while (place + 1 < KERNEL && sorted[place + 1] < coming) { sorted[place] = sorted[place + 1]; place++ }
            } else {
                while (place > 0 && sorted[place - 1] > coming) { sorted[place] = sorted[place - 1]; place-- }
            }
            sorted[place] = coming
        }
        into[start + i * step] = sorted[half]
    }
}

private fun FloatArray.binarySearch(value: Float): Int {
    var low = 0
    var high = size - 1
    while (low < high) {
        val middle = (low + high) ushr 1
        if (this[middle] < value) low = middle + 1 else high = middle
    }
    return low
}

/** Where each band stands out against its own recent level, as a rise only and on the same scale for all bands. */
internal suspend fun rises(bands: Grid): Grid {
    val frames = bands.columns
    val result = Grid(bands.rows, frames)
    // Per-channel energy normalization.
    val time = 0.4 * RATE / HOP
    val b = (sqrt(1 + 4 * time * time) - 1) / (2 * time * time)
    val eps = 1e-6
    inPieces(bands.rows, 8) { from, to ->
        val row = DoubleArray(frames)
        for (band in from until to) {
            var level = 1.0
            var last = 0.0
            for (t in 0 until frames) {
                val value = bands[band, t].toDouble()
                level = b * value + (1 - b) * level
                val smooth = exp(-0.98 * (ln(eps) + ln1p(level / eps)))
                val now = sqrt(2.0) * expm1(0.5 * ln1p(value * smooth / 2))
                row[t] = if (t == 0) 0.0 else maxOf(0.0, now - last)
                last = now
            }
            val mean = row.average()
            var spread = 0.0
            for (v in row) spread += (v - mean) * (v - mean)
            val scale = sqrt(spread / frames) + 1e-12
            for (t in 0 until frames) result.data[band * frames + t] = ((row[t] - mean) / scale).toFloat()
        }
    }
    return result
}

// Harmony

private const val PER_OCTAVE = 36
private const val OCTAVES = 7
private const val LOWEST = 32.70319566257483

/** Tones that stand out in the frames added, for finding the tuning. */
private class Peaks {
    var count = 0
        private set
    var pitches = FloatArray(1024)
        private set
    var strengths = FloatArray(1024)
        private set

    fun add(magnitude: FloatArray) {
        val least = 0.1f * magnitude.max()
        for (k in First..Last) {
            val here = magnitude[k]
            if (here <= least) continue
            val before = magnitude[k - 1].let { if (it > least) it else 0f }
            val after = magnitude[k + 1].let { if (it > least) it else 0f }
            if (here <= before || here < after) continue
            val slope = (magnitude[k + 1] - magnitude[k - 1]) / 2
            val bend = magnitude[k + 1] + magnitude[k - 1] - 2 * here
            val shift = if (abs(slope) >= abs(bend)) 0f else -slope / bend
            if (count == pitches.size) {
                pitches = pitches.copyOf(count * 2)
                strengths = strengths.copyOf(count * 2)
            }
            pitches[count] = ((k + shift).toDouble() * RATE / WINDOW).toFloat()
            strengths[count] = here + 0.5f * slope * shift
            count++
        }
    }

    private companion object {
        /** From 150 to 4000 Hz. */
        val First = (0 until BINS).first { it * RATE.toDouble() / WINDOW >= 150 }
        val Last = (0 until BINS).last { it * RATE.toDouble() / WINDOW < 4000 }
    }
}

/** Which deviation from the scale most of the stronger half of the tones have. */
private fun tuningOf(pieces: List<Peaks>): Double {
    val strengths = FloatArray(pieces.sumOf { it.count })
    var at = 0
    for (piece in pieces) {
        piece.strengths.copyInto(strengths, at, 0, piece.count)
        at += piece.count
    }
    if (strengths.isEmpty()) return 0.0
    strengths.sort()
    val n = strengths.size
    val median = if (n % 2 == 1) strengths[n / 2] else (strengths[n / 2 - 1] + strengths[n / 2]) / 2
    val counts = IntArray(100)
    for (piece in pieces) for (i in 0 until piece.count) {
        if (piece.strengths[i] < median) continue
        var off = (PER_OCTAVE * log2(piece.pitches[i] / 27.5)).mod(1.0)
        if (off >= 0.5) off -= 1.0
        counts[floor((off + 0.5) * 100).toInt().coerceIn(0, 99)]++
    }
    return -0.5 + counts.indices.maxBy { counts[it] } / 100.0
}

/** The filters for one octave. They fit all of them, since the signal is halved from one to the next. */
private class Octave(tuning: Double) {
    val size: Int

    /** Of each filter: the first bin, and what it takes from the ones that count. */
    val first = IntArray(PER_OCTAVE)
    val re: Array<DoubleArray>
    val im: Array<DoubleArray>

    init {
        val lowest = LOWEST * 2.0.pow(tuning / PER_OCTAVE + OCTAVES - 1)
        val width = 2.0.pow(2.0 / PER_OCTAVE).let { (it - 1) / (it + 1) }
        val lengths = DoubleArray(PER_OCTAVE) { RATE / width / (lowest * 2.0.pow(it.toDouble() / PER_OCTAVE)) }
        size = RealFft.sizeFor(lengths.max().let { kotlin.math.ceil(it) }.toInt())
        val turnRe = DoubleArray(size) { cos(2 * PI * it / size) }
        val turnIm = DoubleArray(size) { -kotlin.math.sin(2 * PI * it / size) }
        val filters = lengths.mapIndexed { i, length ->
            val frequency = lowest * 2.0.pow(i.toDouble() / PER_OCTAVE)
            val from = floor(-length / 2)
            val count = kotlin.math.ceil(floor(length / 2) - from).toInt()
            val left = (size - count) / 2
            val window = DoubleArray(count) { 0.5 - 0.5 * cos(2 * PI * it / count) }
            // As long as the wave it looks for, and of the same strength for all pitches.
            val scale = sqrt(length) / size / window.sum()
            val waveRe = DoubleArray(count) { cos(2 * PI * frequency * (from + it) / RATE) * window[it] * scale }
            val waveIm = DoubleArray(count) { kotlin.math.sin(2 * PI * frequency * (from + it) / RATE) * window[it] * scale }
            val outRe = DoubleArray(size / 2 + 1)
            val outIm = DoubleArray(size / 2 + 1)
            for (k in outRe.indices) {
                var r = 0.0
                var m = 0.0
                for (n in 0 until count) {
                    val turn = ((n + left).toLong() * k % size).toInt()
                    r += waveRe[n] * turnRe[turn] - waveIm[n] * turnIm[turn]
                    m += waveRe[n] * turnIm[turn] + waveIm[n] * turnRe[turn]
                }
                outRe[k] = r
                outIm[k] = m
            }
            // Leaves out the weakest bins, which make up one percent.
            val strength = DoubleArray(outRe.size) { sqrt(outRe[it] * outRe[it] + outIm[it] * outIm[it]) }
            val total = strength.sum()
            var sum = 0.0
            val least = strength.sorted().first { sum += it; sum / total >= 0.01 }
            for (k in outRe.indices) if (strength[k] < least) { outRe[k] = 0.0; outIm[k] = 0.0 }
            first[i] = strength.indexOfFirst { it >= least }
            val end = strength.indexOfLast { it >= least } + 1
            outRe.copyOfRange(first[i], end) to outIm.copyOfRange(first[i], end)
        }
        re = Array(PER_OCTAVE) { filters[it].first }
        im = Array(PER_OCTAVE) { filters[it].second }
    }
}

/** Which of the twelve notes are heard, smoothed over about a second. */
internal suspend fun harmony(signal: FloatArray, tuning: Double): Grid {
    val octave = Octave(tuning)
    val fft = RealFft(octave.size)
    var part = signal
    var hop = HOP
    val signals = List(OCTAVES) { i ->
        if (i > 0) {
            part = halved(part)
            hop /= 2
        }
        part to hop
    }
    val frames = signals.minOf { (part, hop) -> framesOf(part.size, hop) }
    val notes = Grid(12, frames)
    inPieces(frames, PIECE) { from, to ->
        val own = fft.copy()
        val frame = DoubleArray(octave.size)
        val re = DoubleArray(octave.size / 2 + 1)
        val im = DoubleArray(octave.size / 2 + 1)
        val sums = DoubleArray(12)
        for (t in from until to) {
            sums.fill(0.0)
            // Each halving makes the signal and the filters stronger by the square root of two, and the filters longer by it.
            var gain = 1.0
            for ((part, hop) in signals) {
                val start = t * hop - octave.size / 2
                for (i in frame.indices) {
                    val at = start + i
                    frame[i] = if (at in part.indices) part[at].toDouble() else 0.0
                }
                own.forward(frame, re, im)
                for (i in 0 until PER_OCTAVE) {
                    val fr = octave.re[i]
                    val fi = octave.im[i]
                    val first = octave.first[i]
                    var r = 0.0
                    var m = 0.0
                    for (k in fr.indices) {
                        r += fr[k] * re[first + k] - fi[k] * im[first + k]
                        m += fr[k] * im[first + k] + fi[k] * re[first + k]
                    }
                    sums[(i + 1) % PER_OCTAVE / 3] += sqrt(r * r + m * m) * gain
                }
                gain *= sqrt(2.0)
            }
            val total = sums.sum()
            for (note in 0 until 12) {
                val share = if (total < TINY) 0f else (sums[note] / total).toFloat()
                var steps = 0
                for (step in Steps) if (share > step) steps++
                notes.data[note * frames + t] = steps * 0.25f
            }
        }
    }
    return smoothed(notes)
}

private val Steps = floatArrayOf(0.4f, 0.2f, 0.1f, 0.05f)

private fun smoothed(notes: Grid): Grid {
    val half = 21
    val window = DoubleArray(2 * half + 1) { 0.5 - 0.5 * cos(2 * PI * it / (2 * half)) }
    val sum = window.sum()
    val frames = notes.columns
    val result = Grid(notes.rows, frames)
    for (t in 0 until frames) {
        var length = 0.0
        for (note in 0 until notes.rows) {
            var value = 0.0
            for (i in maxOf(-half, -t)..minOf(half, frames - 1 - t)) value += window[i + half] * notes[note, t + i]
            value /= sum
            result.data[note * frames + t] = value.toFloat()
            length += value * value
        }
        val scale = maxOf(sqrt(length).toFloat(), TINY)
        for (note in 0 until notes.rows) result.data[note * frames + t] /= scale
    }
    return result
}

/** From one frame to the next. */
internal fun changes(grid: Grid): Grid {
    val result = Grid(grid.rows, grid.columns)
    for (row in 0 until grid.rows) for (t in 1 until grid.columns) {
        result.data[row * grid.columns + t] = grid[row, t] - grid[row, t - 1]
    }
    return result
}

// Comparison

/** How well [music] fits [video] at every possible place, all rows together. The value at i is for a shift of i - video.columns + 1. */
internal suspend fun correlation(video: Grid, music: Grid): DoubleArray {
    val length = video.columns + music.columns - 1
    val fft = RealFft(RealFft.sizeFor(length))
    val bins = fft.size / 2 + 1
    val pieces = arrayOfNulls<Array<DoubleArray>>((video.rows + ROWS - 1) / ROWS)
    inPieces(video.rows, ROWS) { from, to ->
        val own = fft.copy()
        val sumRe = DoubleArray(bins)
        val sumIm = DoubleArray(bins)
        val vRe = DoubleArray(bins)
        val vIm = DoubleArray(bins)
        val mRe = DoubleArray(bins)
        val mIm = DoubleArray(bins)
        val line = DoubleArray(fft.size)
        fun load(grid: Grid, row: Int) {
            for (t in 0 until grid.columns) line[t] = grid[row, t].toDouble()
            line.fill(0.0, grid.columns, line.size)
        }
        for (row in from until to) {
            load(video, row)
            own.forward(line, vRe, vIm)
            load(music, row)
            own.forward(line, mRe, mIm)
            for (k in 0 until bins) {
                sumRe[k] += mRe[k] * vRe[k] + mIm[k] * vIm[k]
                sumIm[k] += mIm[k] * vRe[k] - mRe[k] * vIm[k]
            }
        }
        pieces[from / ROWS] = arrayOf(sumRe, sumIm)
    }
    val re = DoubleArray(bins)
    val im = DoubleArray(bins)
    for (piece in pieces) if (piece != null) for (k in 0 until bins) {
        re[k] += piece[0][k]
        im[k] += piece[1][k]
    }
    val circular = DoubleArray(fft.size)
    fft.inverse(re, im, circular)
    // Shifts below zero have come out at the far end.
    return DoubleArray(length) { circular[(it - video.columns + 1).mod(fft.size)] }
}

private const val ROWS = 12
