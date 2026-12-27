package com.kevinxu.rimlight.align

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sqrt

/** Compares the sound itself at a place that the spectra have already proposed, in four parts of the song. */
internal fun soundsAlike(video: FloatArray, music: FloatArray, offset: Double): Boolean {
    val v = third(video)
    val m = third(music)
    val shift = round(offset * THIRD_RATE).toInt()
    val from = maxOf(0, -shift)
    val to = minOf(m.size, v.size - shift)
    val width = minOf(round(25.0 * THIRD_RATE).toInt(), (to - from) / PARTS)
    if (width < round(8.0 * THIRD_RATE)) return false
    val offsets = List(PARTS) { part ->
        val start = round(from + (to - width - from).toDouble() * part / (PARTS - 1)).toInt()
        val lag = lagBetween(v.copyOfRange(start + shift, start + shift + width), m.copyOfRange(start, start + width)) ?: return false
        shift / THIRD_RATE + lag
    }
    return offsets.all { abs(it - offset) <= 0.1 } && offsets.max() - offsets.min() <= 0.05
}

private const val PARTS = 4
private const val THIRD_RATE = RATE / 3.0

/** Seconds that [video] is behind [music], by the phases of all frequencies alike. Null unless one lag clearly stands out. */
private fun lagBetween(video: DoubleArray, music: DoubleArray): Double? {
    if (!center(video) || !center(music)) return null
    val fft = RealFft(RealFft.sizeFor(video.size + music.size - 1))
    val bins = fft.size / 2 + 1
    val vRe = DoubleArray(bins)
    val vIm = DoubleArray(bins)
    val mRe = DoubleArray(bins)
    val mIm = DoubleArray(bins)
    fft.forward(video.copyOf(fft.size), vRe, vIm)
    fft.forward(music.copyOf(fft.size), mRe, mIm)
    for (k in 0 until bins) {
        val re = vRe[k] * mRe[k] + vIm[k] * mIm[k]
        val im = vIm[k] * mRe[k] - vRe[k] * mIm[k]
        val length = max(sqrt(re * re + im * im), 1e-12)
        vRe[k] = re / length
        vIm[k] = im / length
    }
    val circular = DoubleArray(fft.size)
    fft.inverse(vRe, vIm, circular)
    // Only lags that leave four fifths of the part to compare.
    val most = video.size - kotlin.math.ceil(video.size * 0.8).toInt()
    val curve = DoubleArray(2 * most + 1) { circular[(it - most).mod(fft.size)] }
    val best = curve.indices.maxBy { curve[it] }
    val apart = round(1.5 * THIRD_RATE).toInt()
    var rival = 0.0
    var seen = false
    for (i in curve.indices) if (abs(i - best) >= apart && (!seen || curve[i] > rival)) {
        rival = curve[i]
        seen = true
    }
    val z = curve.standardized()[best]
    return if (z < 7.0 || curve[best] / max(rival, 1e-12) < 1.4) null else (best - most) / THIRD_RATE
}

/** Takes the average off. False if nothing is left then. */
private fun center(signal: DoubleArray): Boolean {
    val mean = signal.average()
    var energy = 0.0
    for (i in signal.indices) {
        signal[i] -= mean
        energy += signal[i] * signal[i]
    }
    return sqrt(energy) > 1e-10
}
