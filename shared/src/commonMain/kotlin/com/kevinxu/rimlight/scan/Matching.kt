package com.kevinxu.rimlight.scan

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Where a patch fits best, by its middle, and how well, up to 1. */
internal class Match(val score: Double, val x: Double, val y: Double)

/**
 * Finds patches in an [image], whatever the light. Compares by way of the frequencies, since trying every place one by
 * one would take minutes.
 */
internal class Matcher(private val image: Plane) {
    private val width = Fourier.sizeFor(image.width)
    private val height = Fourier.sizeFor(image.height)
    private val rows = Fourier(width)
    private val columns = Fourier(height)

    /** The image's frequencies, with the columns side by side. */
    private val re = FloatArray(width * height)
    private val im = FloatArray(width * height)

    /** Sums of all values above and to the left, and of their squares. */
    private val sums = DoubleArray((image.width + 1) * (image.height + 1))
    private val squares = DoubleArray(sums.size)

    init {
        val mean = image.values.average().toFloat()
        val line = image.width + 1
        for (y in 0 until image.height) {
            var sum = 0.0
            var square = 0.0
            for (x in 0 until image.width) {
                val value = image.values[y * image.width + x]
                sum += value
                square += value * value
                val at = (y + 1) * line + x + 1
                sums[at] = sums[at - line] + sum
                squares[at] = squares[at - line] + square
            }
        }
        val a = FloatArray(width * height)
        for (y in 0 until image.height) for (x in 0 until image.width) a[y * width + x] = image.values[y * image.width + x] - mean
        toFrequencies(a, FloatArray(a.size), image.height, re, im)
    }

    /** The best places for [first] and [second], which cost no more together than one of them alone. */
    fun best(first: Plane, second: Plane? = null): List<Match> {
        val a = FloatArray(width * height)
        val b = FloatArray(width * height)
        val firstNorm = place(first, a)
        // Negative, as the result is to come out conjugated.
        val secondNorm = second?.let { patch -> place(patch, b).also { for (i in b.indices) b[i] = -b[i] } }
        val pre = FloatArray(a.size)
        val pim = FloatArray(a.size)
        toFrequencies(a, b, maxOf(first.height, second?.height ?: 0), pre, pim)
        for (i in pre.indices) {
            val r = re[i] * pre[i] + im[i] * pim[i]
            val m = im[i] * pre[i] - re[i] * pim[i]
            // Swapped, which turns the way back into the way there.
            pre[i] = m
            pim[i] = r
        }
        val columnBench = columns.bench()
        for (x in 0 until width) columns.transform(pre, pim, x * height, columnBench)
        turn(pre, height, width, a)
        turn(pim, height, width, b)
        val rowBench = rows.bench()
        for (y in 0 until image.height) rows.transform(a, b, y * width, rowBench)
        return listOfNotNull(best(first, firstNorm, b), second?.let { best(it, secondNorm!!, a) })
    }

    private fun place(patch: Plane, into: FloatArray): Double {
        val mean = patch.values.average().toFloat()
        var norm = 0.0
        for (y in 0 until patch.height) for (x in 0 until patch.width) {
            val value = patch.values[y * patch.width + x] - mean
            into[y * width + x] = value
            norm += value * value
        }
        return sqrt(norm)
    }

    private fun best(patch: Plane, norm: Double, products: FloatArray): Match {
        val line = image.width + 1
        val area = (patch.width * patch.height).toDouble()
        val scale = 1.0 / (width * height)
        var score = Double.NEGATIVE_INFINITY
        var bestX = 0
        var bestY = 0
        for (y in 0..image.height - patch.height) for (x in 0..image.width - patch.width) {
            val top = y * line + x
            val bottom = (y + patch.height) * line + x
            fun under(sums: DoubleArray) = sums[bottom + patch.width] - sums[bottom] - sums[top + patch.width] + sums[top]
            val sum = under(sums)
            val limit = sqrt(maxOf(0.0, under(squares) - sum * sum / area)) * norm
            val product = products[y * width + x] * scale
            // Where there is nothing but one color, neither side means anything.
            val value = if (abs(product) < limit) product / limit else if (abs(product) < limit * 1.125) (if (product > 0) 1.0 else -1.0) else 0.0
            if (value > score) {
                score = value
                bestX = x
                bestY = y
            }
        }
        return Match(score, bestX + patch.width / 2.0, bestY + patch.height / 2.0)
    }

    /** Only the first [filled] rows have something in them. Changes [a] and [b]. */
    private fun toFrequencies(a: FloatArray, b: FloatArray, filled: Int, re: FloatArray, im: FloatArray) {
        val rowBench = rows.bench()
        for (y in 0 until filled) rows.transform(a, b, y * width, rowBench)
        turn(a, width, height, re)
        turn(b, width, height, im)
        val columnBench = columns.bench()
        for (x in 0 until width) columns.transform(re, im, x * height, columnBench)
    }

    /** Swaps rows and columns, in small squares that fit into the fastest memory. */
    private fun turn(from: FloatArray, width: Int, height: Int, to: FloatArray) {
        for (top in 0 until height step 16) for (left in 0 until width step 16) {
            for (y in top until minOf(top + 16, height)) for (x in left until minOf(left + 16, width)) to[x * height + y] = from[y * width + x]
        }
    }
}

/** Fourier transform of [size] complex values. The size has no factors but 2 and 3. */
internal class Fourier(private val size: Int) {
    private val cosine = FloatArray(size) { cos(2 * PI * it / size).toFloat() }
    private val sine = FloatArray(size) { -sin(2 * PI * it / size).toFloat() }

    /** Room to work in, for one thread. */
    fun bench(): Array<FloatArray> = Array(4) { FloatArray(size) }

    /** Transforms the values from [at] on in place. */
    fun transform(re: FloatArray, im: FloatArray, at: Int, bench: Array<FloatArray>) {
        var (xr, xi, yr, yi) = bench
        re.copyInto(xr, 0, at, at + size)
        im.copyInto(xi, 0, at, at + size)
        var n = size
        var stride = 1
        while (n > 1) {
            val radix = if (n % 4 == 0) 4 else if (n % 2 == 0) 2 else 3
            val m = n / radix
            val step = stride * m
            for (p in 0 until m) {
                val from = stride * p
                val to = stride * radix * p
                val c1 = cosine[p * stride]
                val s1 = sine[p * stride]
                when (radix) {
                    2 -> for (q in 0 until stride) {
                        val ar = xr[from + q]
                        val ai = xi[from + q]
                        val br = xr[from + step + q]
                        val bi = xi[from + step + q]
                        yr[to + q] = ar + br
                        yi[to + q] = ai + bi
                        yr[to + stride + q] = (ar - br) * c1 - (ai - bi) * s1
                        yi[to + stride + q] = (ar - br) * s1 + (ai - bi) * c1
                    }
                    3 -> {
                        val c2 = cosine[2 * p * stride]
                        val s2 = sine[2 * p * stride]
                        for (q in 0 until stride) {
                            val ar = xr[from + q]
                            val ai = xi[from + q]
                            val br = xr[from + step + q]
                            val bi = xi[from + step + q]
                            val cr = xr[from + 2 * step + q]
                            val ci = xi[from + 2 * step + q]
                            val halfR = ar - (br + cr) / 2
                            val halfI = ai - (bi + ci) / 2
                            val sideR = (bi - ci) * HALF_ROOT
                            val sideI = (cr - br) * HALF_ROOT
                            yr[to + q] = ar + br + cr
                            yi[to + q] = ai + bi + ci
                            yr[to + stride + q] = (halfR + sideR) * c1 - (halfI + sideI) * s1
                            yi[to + stride + q] = (halfR + sideR) * s1 + (halfI + sideI) * c1
                            yr[to + 2 * stride + q] = (halfR - sideR) * c2 - (halfI - sideI) * s2
                            yi[to + 2 * stride + q] = (halfR - sideR) * s2 + (halfI - sideI) * c2
                        }
                    }
                    else -> {
                        val c2 = cosine[2 * p * stride]
                        val s2 = sine[2 * p * stride]
                        val c3 = cosine[3 * p * stride]
                        val s3 = sine[3 * p * stride]
                        for (q in 0 until stride) {
                            val ar = xr[from + q]
                            val ai = xi[from + q]
                            val br = xr[from + step + q]
                            val bi = xi[from + step + q]
                            val cr = xr[from + 2 * step + q]
                            val ci = xi[from + 2 * step + q]
                            val dr = xr[from + 3 * step + q]
                            val di = xi[from + 3 * step + q]
                            val acr = ar + cr
                            val aci = ai + ci
                            val amr = ar - cr
                            val ami = ai - ci
                            val bdr = br + dr
                            val bdi = bi + di
                            // Turned by a quarter.
                            val bmr = bi - di
                            val bmi = dr - br
                            yr[to + q] = acr + bdr
                            yi[to + q] = aci + bdi
                            yr[to + stride + q] = (amr + bmr) * c1 - (ami + bmi) * s1
                            yi[to + stride + q] = (amr + bmr) * s1 + (ami + bmi) * c1
                            yr[to + 2 * stride + q] = (acr - bdr) * c2 - (aci - bdi) * s2
                            yi[to + 2 * stride + q] = (acr - bdr) * s2 + (aci - bdi) * c2
                            yr[to + 3 * stride + q] = (amr - bmr) * c3 - (ami - bmi) * s3
                            yi[to + 3 * stride + q] = (amr - bmr) * s3 + (ami - bmi) * c3
                        }
                    }
                }
            }
            val r = xr
            xr = yr
            yr = r
            val i = xi
            xi = yi
            yi = i
            n = m
            stride *= radix
        }
        xr.copyInto(re, at)
        xi.copyInto(im, at)
    }

    companion object {
        private const val HALF_ROOT = 0.8660254f

        /** The smallest usable size that holds [length] values. */
        fun sizeFor(length: Int): Int {
            var best = Int.MAX_VALUE
            var threes = 1
            while (threes < 3 * length) {
                var size = threes
                while (size < length) size *= 2
                best = minOf(best, size)
                threes *= 3
            }
            return best
        }
    }
}
