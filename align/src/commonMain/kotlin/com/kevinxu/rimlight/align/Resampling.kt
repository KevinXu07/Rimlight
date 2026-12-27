package com.kevinxu.rimlight.align

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Changes the rate of a signal from [from] to [to] with a windowed sinc. Keeps everything up to 91.3 % of what the lower
 * rate can hold and nothing beyond 100 %, as soxr does at the quality the original engine uses.
 */
internal class Resampler(from: Int, to: Int) {
    private val up = to / gcd(from, to)
    private val down = from / gcd(from, to)

    /** How far the filter reaches to either side, in samples of the input. */
    private val reach: Int
    private val taps: Int

    /** For every position between two input samples, the weights of the samples around it. */
    private val weights: Array<FloatArray>

    init {
        val lower = minOf(1.0, up.toDouble() / down)
        val cutoff = lower * (PASS + 1) / 2
        // In cycles per input sample, whose highest frequency is one half.
        val transition = lower * (1 - PASS) / 2
        reach = ceil((ATTENUATION - 7.95) / (2.285 * 2 * PI * transition) / 2).toInt()
        taps = 2 * reach
        weights = Array(up) { phase ->
            val at = phase.toDouble() / up
            val exact = DoubleArray(taps) { i ->
                val x = i - reach + 1 - at
                cutoff * sinc(cutoff * x) * kaiser(x / reach, BETA)
            }
            val sum = exact.sum()
            FloatArray(taps) { (exact[it] / sum).toFloat() }
        }
    }

    /** Samples that come out of [input] ones. */
    fun lengthOf(input: Long): Long = (input * up + down - 1) / down

    /** The first sample of the input that [output] is made of. */
    fun firstFor(output: Long): Long = (output * down).floorDiv(up) - reach + 1

    /** One past the last sample of the input that [output] is made of. */
    fun endFor(output: Long): Long = (output * down).floorDiv(up) + reach + 1

    /**
     * The [count] samples of the output from [from] on. [input] starts with sample [firstFor] of the first of them and
     * goes at least to [endFor] the last.
     */
    fun resample(input: FloatArray, from: Long, count: Int): FloatArray {
        val start = firstFor(from)
        return FloatArray(count) { n ->
            val position = (from + n) * down
            val first = (firstFor(from + n) - start).toInt()
            val w = weights[position.mod(up)]
            // Four sums side by side, since a single one has to wait for each addition.
            var s0 = 0f
            var s1 = 0f
            var s2 = 0f
            var s3 = 0f
            var i = 0
            while (i + 3 < taps) {
                s0 += w[i] * input[first + i]
                s1 += w[i + 1] * input[first + i + 1]
                s2 += w[i + 2] * input[first + i + 2]
                s3 += w[i + 3] * input[first + i + 3]
                i += 4
            }
            while (i < taps) {
                s0 += w[i] * input[first + i]
                i++
            }
            s0 + s1 + s2 + s3
        }
    }

    private companion object {
        const val PASS = 0.913
        const val ATTENUATION = 110.0
        const val BETA = 0.1102 * (ATTENUATION - 8.7)
    }
}

/**
 * Drops every other sample. Only the lower half of what is left is free of what has been folded over, which is more
 * than the octave below needs.
 */
internal fun halved(input: FloatArray): FloatArray {
    val output = FloatArray((input.size + 1) / 2)
    for (n in output.indices) {
        val at = 2 * n
        var sum = 0.5 * input[at]
        for (i in HalfBand.indices) {
            val away = 2 * i + 1
            val before = if (at - away >= 0) input[at - away] else 0f
            val after = if (at + away < input.size) input[at + away] else 0f
            sum += HalfBand[i] * (before.toDouble() + after)
        }
        output[n] = sum.toFloat()
    }
    return output
}

/** Weights at 1, 3, 5, … samples from the middle; those in between are zero. */
private val HalfBand: DoubleArray = DoubleArray(12) {
    val x = 2 * it + 1
    0.5 * sinc(0.5 * x) * kaiser(x / 24.0, 11.0)
}.let { weights ->
    val sum = weights.sum() * 2
    DoubleArray(weights.size) { weights[it] * 0.5 / sum }
}

/** A third of the samples, filtered exactly as `scipy.signal.resample_poly(x, 1, 3)` does. */
internal fun third(input: FloatArray): DoubleArray = DoubleArray((input.size + 2) / 3) { n ->
    var sum = 0.0
    val first = 3 * n - THIRD_REACH
    for (i in maxOf(0, -first) until minOf(ThirdBand.size, input.size - first)) sum += ThirdBand[i] * input[first + i]
    sum
}

private const val THIRD_REACH = 30

private val ThirdBand: DoubleArray = DoubleArray(2 * THIRD_REACH + 1) {
    val x = (it - THIRD_REACH).toDouble()
    sinc(x / 3) / 3 * kaiser(x / THIRD_REACH, 5.0)
}.let { weights ->
    val sum = weights.sum()
    DoubleArray(weights.size) { weights[it] / sum }
}

private fun sinc(x: Double): Double = if (abs(x) < 1e-12) 1.0 else sin(PI * x) / (PI * x)

/** The Kaiser window, for [x] from -1 to 1. */
private fun kaiser(x: Double, beta: Double): Double = if (abs(x) >= 1) (if (abs(x) == 1.0) 1 / bessel(beta) else 0.0) else bessel(beta * sqrt(1 - x * x)) / bessel(beta)

private fun bessel(x: Double): Double {
    var term = 1.0
    var sum = 1.0
    var k = 1
    while (term > sum * 1e-17) {
        term *= (x / (2 * k)) * (x / (2 * k))
        sum += term
        k++
    }
    return sum
}

private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
