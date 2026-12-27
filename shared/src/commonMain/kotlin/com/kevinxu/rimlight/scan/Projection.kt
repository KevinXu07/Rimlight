package com.kevinxu.rimlight.scan

import kotlin.math.abs
import kotlin.math.sqrt

/** Leads from the places on one flat surface to those on another one, as seen by a camera. */
internal class Projection(val m: DoubleArray) {

    fun x(x: Double, y: Double): Double = (m[0] * x + m[1] * y + m[2]) / (m[6] * x + m[7] * y + m[8])

    fun y(x: Double, y: Double): Double = (m[3] * x + m[4] * y + m[5]) / (m[6] * x + m[7] * y + m[8])

    /** The way back, if there is one. */
    fun inverse(): Projection? {
        val (a, b, c) = m
        val d = m[3]
        val e = m[4]
        val f = m[5]
        val g = m[6]
        val h = m[7]
        val i = m[8]
        val determinant = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        if (determinant == 0.0 || determinant.isNaN()) return null
        return Projection(
            doubleArrayOf(
                e * i - f * h, c * h - b * i, b * f - c * e,
                f * g - d * i, a * i - c * g, c * d - a * f,
                d * h - e * g, b * g - a * h, a * e - b * d,
            ).also { r -> for (k in r.indices) r[k] /= determinant },
        )
    }

    companion object {
        /** The one that leads from four places to four others, each given as x, y, x, y, … */
        fun between(from: DoubleArray, to: DoubleArray): Projection? {
            val a = Array(8) { DoubleArray(9) }
            for (i in 0 until 4) {
                val x = from[2 * i]
                val y = from[2 * i + 1]
                val u = to[2 * i]
                val v = to[2 * i + 1]
                doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -x * u, -y * u, u).copyInto(a[i])
                doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -x * v, -y * v, v).copyInto(a[i + 4])
            }
            val solution = solve(a) ?: return null
            return Projection(solution.copyOf(9).also { it[8] = 1.0 })
        }
    }
}

/** Solves linear equations given as rows, with the right side last. Null if there is no single solution. */
private fun solve(a: Array<DoubleArray>): DoubleArray? {
    val n = a.size
    for (column in 0 until n) {
        val pivot = (column until n).maxBy { abs(a[it][column]) }
        if (abs(a[pivot][column]) < 1e-12) return null
        val row = a[pivot]
        a[pivot] = a[column]
        a[column] = row
        for (other in column + 1 until n) {
            val factor = a[other][column] / row[column]
            if (factor != 0.0) for (k in column..n) a[other][k] -= factor * row[k]
        }
    }
    val result = DoubleArray(n)
    for (i in n - 1 downTo 0) {
        var sum = a[i][n]
        for (k in i + 1 until n) sum -= a[i][k] * result[k]
        result[i] = sum / a[i][i]
    }
    return result
}

/** Places that belong together. */
internal class Pair4(val fromX: Double, val fromY: Double, val toX: Double, val toY: Double)

/** A projection and which of the pairs it agrees with. */
internal class Fit(val projection: Projection, val agrees: BooleanArray)

/** The projection that most of the [pairs] agree with, to within [tolerance]. There are few enough of them to try every four. */
internal fun fit(pairs: List<Pair4>, tolerance: Double): Fit? {
    var best: Projection? = null
    var bestCount = 0
    var bestError = 0.0
    val n = pairs.size
    for (a in 0 until n) for (b in a + 1 until n) for (c in b + 1 until n) for (d in c + 1 until n) {
        val four = intArrayOf(a, b, c, d)
        val from = DoubleArray(8) { pairs[four[it / 2]].run { if (it % 2 == 0) fromX else fromY } }
        val to = DoubleArray(8) { pairs[four[it / 2]].run { if (it % 2 == 0) toX else toY } }
        if (!isConvexAlike(from, to)) continue
        val candidate = Projection.between(from, to) ?: continue
        var count = 0
        var error = 0.0
        for (pair in pairs) {
            val distance = candidate.missBy(pair)
            if (distance <= tolerance) {
                count++
                error += distance
            }
        }
        if (count > bestCount || count == bestCount && error < bestError) {
            best = candidate
            bestCount = count
            bestError = error
        }
    }
    val rough = best ?: return null
    val agrees = BooleanArray(n) { rough.missBy(pairs[it]) <= tolerance }
    return Fit(refined(rough, pairs.filterIndexed { i, _ -> agrees[i] }), agrees)
}

/** Whether all corners turn the same way on both sides. Otherwise the four would have to be seen from behind. */
private fun isConvexAlike(from: DoubleArray, to: DoubleArray): Boolean {
    for (skipped in 0 until 4) {
        val (a, b, c) = (0 until 4).filter { it != skipped }
        fun turn(p: DoubleArray) = (p[2 * b] - p[2 * a]) * (p[2 * c + 1] - p[2 * a + 1]) - (p[2 * b + 1] - p[2 * a + 1]) * (p[2 * c] - p[2 * a])
        if (turn(from) * turn(to) <= 0) return false
    }
    return true
}

private fun Projection.missBy(pair: Pair4): Double {
    val dx = x(pair.fromX, pair.fromY) - pair.toX
    val dy = y(pair.fromX, pair.fromY) - pair.toY
    return sqrt(dx * dx + dy * dy)
}

/** Moves [start] to where the squared distances of all [pairs] are smallest, by Gauss and Newton. */
private fun refined(start: Projection, pairs: List<Pair4>): Projection {
    // Around the middle and in a similar size for all of them, as the equations would be too uneven otherwise.
    val cx = pairs.sumOf { it.fromX } / pairs.size
    val cy = pairs.sumOf { it.fromY } / pairs.size
    val scale = pairs.sumOf { abs(it.fromX - cx) + abs(it.fromY - cy) } / pairs.size
    if (scale == 0.0) return start
    val s = start.m
    var h = doubleArrayOf(
        s[0] * scale, s[1] * scale, s[0] * cx + s[1] * cy + s[2],
        s[3] * scale, s[4] * scale, s[3] * cx + s[4] * cy + s[5],
        s[6] * scale, s[7] * scale, s[6] * cx + s[7] * cy + s[8],
    )
    if (h[8] == 0.0) return start
    h = DoubleArray(9) { h[it] / h[8] }
    fun error(h: DoubleArray) = pairs.sumOf { p ->
        val x = (p.fromX - cx) / scale
        val y = (p.fromY - cy) / scale
        val w = h[6] * x + h[7] * y + 1
        val dx = (h[0] * x + h[1] * y + h[2]) / w - p.toX
        val dy = (h[3] * x + h[4] * y + h[5]) / w - p.toY
        dx * dx + dy * dy
    }
    var last = error(h)
    for (round in 0 until 10) {
        val a = Array(8) { DoubleArray(9) }
        for (p in pairs) {
            val x = (p.fromX - cx) / scale
            val y = (p.fromY - cy) / scale
            val w = h[6] * x + h[7] * y + 1
            val u = (h[0] * x + h[1] * y + h[2]) / w
            val v = (h[3] * x + h[4] * y + h[5]) / w
            val du = doubleArrayOf(x / w, y / w, 1 / w, 0.0, 0.0, 0.0, -u * x / w, -u * y / w)
            val dv = doubleArrayOf(0.0, 0.0, 0.0, x / w, y / w, 1 / w, -v * x / w, -v * y / w)
            for (i in 0 until 8) {
                for (k in 0 until 8) a[i][k] += du[i] * du[k] + dv[i] * dv[k]
                a[i][8] += du[i] * (p.toX - u) + dv[i] * (p.toY - v)
            }
        }
        val step = solve(a) ?: break
        val next = DoubleArray(9) { if (it < 8) h[it] + step[it] else 1.0 }
        val now = error(next)
        if (!(now < last)) break
        h = next
        val done = last - now < 1e-9 * last
        last = now
        if (done) break
    }
    return Projection(
        doubleArrayOf(
            h[0] / scale, h[1] / scale, h[2] - (h[0] * cx + h[1] * cy) / scale,
            h[3] / scale, h[4] / scale, h[5] - (h[3] * cx + h[4] * cy) / scale,
            h[6] / scale, h[7] / scale, 1 - (h[6] * cx + h[7] * cy) / scale,
        ),
    )
}
