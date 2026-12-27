package com.kevinxu.rimlight.align

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Fourier transform of real signals whose length [size] is a power of two. Holds its own working memory, so every
 * thread needs one; a [copy] shares the tables.
 */
internal class RealFft private constructor(val size: Int, private val tables: Tables) {
    constructor(size: Int) : this(size, Tables(size))

    private val half = size / 2
    private val a = DoubleArray(half)
    private val b = DoubleArray(half)

    fun copy() = RealFft(size, tables)

    /** Reads [size] values of [input], writes size / 2 + 1 bins. */
    fun forward(input: DoubleArray, re: DoubleArray, im: DoubleArray) {
        for (i in 0 until half) {
            a[i] = input[2 * i]
            b[i] = input[2 * i + 1]
        }
        transform(a, b)
        re[0] = a[0] + b[0]
        im[0] = 0.0
        re[half] = a[0] - b[0]
        im[half] = 0.0
        for (k in 1 until half) {
            val m = half - k
            val evenRe = (a[k] + a[m]) / 2
            val evenIm = (b[k] - b[m]) / 2
            val oddRe = (b[k] + b[m]) / 2
            val oddIm = (a[m] - a[k]) / 2
            val c = tables.cosine[k]
            val s = tables.sine[k]
            re[k] = evenRe + oddRe * c + oddIm * s
            im[k] = evenIm + oddIm * c - oddRe * s
        }
    }

    /** The opposite of [forward], already divided by [size]. */
    fun inverse(re: DoubleArray, im: DoubleArray, output: DoubleArray) {
        for (k in 0 until half) {
            val m = half - k
            val evenRe = (re[k] + re[m]) / 2
            val evenIm = (im[k] - im[m]) / 2
            val diffRe = (re[k] - re[m]) / 2
            val diffIm = (im[k] + im[m]) / 2
            val c = tables.cosine[k]
            val s = tables.sine[k]
            val oddRe = diffRe * c - diffIm * s
            val oddIm = diffIm * c + diffRe * s
            // Conjugated, so that the same transform goes backwards.
            a[k] = evenRe - oddIm
            b[k] = -(evenIm + oddRe)
        }
        transform(a, b)
        for (i in 0 until half) {
            output[2 * i] = a[i] / half
            output[2 * i + 1] = -b[i] / half
        }
    }

    private fun transform(re: DoubleArray, im: DoubleArray) {
        val n = half
        val swap = tables.swap
        for (i in 0 until n) {
            val j = swap[i]
            if (i < j) {
                val r = re[i]; re[i] = re[j]; re[j] = r
                val m = im[i]; im[i] = im[j]; im[j] = m
            }
        }
        var span = 1
        // The first two rounds need no factors, so they are done as one.
        if (n >= 4) {
            var i = 0
            while (i < n) {
                val r0 = re[i] + re[i + 1]
                val i0 = im[i] + im[i + 1]
                val r1 = re[i] - re[i + 1]
                val i1 = im[i] - im[i + 1]
                val r2 = re[i + 2] + re[i + 3]
                val i2 = im[i + 2] + im[i + 3]
                val r3 = re[i + 2] - re[i + 3]
                val i3 = im[i + 2] - im[i + 3]
                re[i] = r0 + r2
                im[i] = i0 + i2
                re[i + 1] = r1 + i3
                im[i + 1] = i1 - r3
                re[i + 2] = r0 - r2
                im[i + 2] = i0 - i2
                re[i + 3] = r1 - i3
                im[i + 3] = i1 + r3
                i += 4
            }
            span = 4
        }
        val cosine = tables.cosine
        val sine = tables.sine
        while (span < n) {
            // One round of [size] has twice as many factors as this one of [half] needs.
            val step = size / (2 * span)
            var start = 0
            while (start < n) {
                var factor = 0
                for (i in start until start + span) {
                    val j = i + span
                    val c = cosine[factor]
                    val s = sine[factor]
                    val r = re[j] * c + im[j] * s
                    val m = im[j] * c - re[j] * s
                    re[j] = re[i] - r
                    im[j] = im[i] - m
                    re[i] += r
                    im[i] += m
                    factor += step
                }
                start += 2 * span
            }
            span *= 2
        }
    }

    private class Tables(size: Int) {
        init {
            require(size >= 2 && size and (size - 1) == 0) { "Not a power of two: $size" }
        }

        val cosine = DoubleArray(size / 2) { cos(2 * PI * it / size) }
        val sine = DoubleArray(size / 2) { sin(2 * PI * it / size) }
        val swap = IntArray(size / 2).also { swap ->
            for (i in 1 until swap.size) swap[i] = (swap[i shr 1] shr 1) or (if (i and 1 == 1) swap.size shr 1 else 0)
        }
    }

    companion object {
        /** The smallest usable size that holds [length] values. */
        fun sizeFor(length: Int): Int {
            var size = 2
            while (size < length) size *= 2
            return size
        }
    }
}
