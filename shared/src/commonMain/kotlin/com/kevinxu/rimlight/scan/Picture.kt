package com.kevinxu.rimlight.scan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Opaque pixels, one Int each: red, green and blue from the highest bits down. Whatever is above them is ignored. */
class Picture(val width: Int, val height: Int, val pixels: IntArray = IntArray(width * height)) {

    fun part(left: Int, top: Int, right: Int, bottom: Int): Picture {
        val result = Picture(right - left, bottom - top)
        for (y in 0 until result.height) pixels.copyInto(result.pixels, y * result.width, (top + y) * width + left, (top + y) * width + right)
        return result
    }

    /** One color alone, [shift] bits up. */
    internal fun plane(shift: Int): Plane = Plane(width, height, FloatArray(pixels.size) { (pixels[it] shr shift and 0xFF).toFloat() })
}

internal const val RED = 16
internal const val GREEN = 8
internal const val BLUE = 0

/** Brightness from 0 to 255. */
internal class Plane(val width: Int, val height: Int, val values: FloatArray = FloatArray(width * height)) {
    fun part(left: Int, top: Int, right: Int, bottom: Int): Plane {
        val result = Plane(right - left, bottom - top)
        for (y in 0 until result.height) values.copyInto(result.values, y * result.width, (top + y) * width + left, (top + y) * width + right)
        return result
    }
}

/** Works through 0 until [count] in pieces of at most [piece], several at a time. */
internal suspend fun inPieces(count: Int, piece: Int, work: (from: Int, to: Int) -> Unit) = coroutineScope {
    for (from in 0 until count step piece) launch(Dispatchers.Default) {
        ensureActive()
        work(from, minOf(from + piece, count))
    }
}

/** The source pixels that one target pixel covers, and how much of each. */
private class Cover(from: Double, to: Double, size: Int) {
    val first: Int
    val weights: FloatArray

    init {
        val end = minOf(to, size.toDouble())
        first = floor(from + 1e-3).toInt().coerceAtMost(size - 1)
        val last = (ceil(end - 1e-3).toInt() - 1).coerceIn(first, size - 1)
        weights = FloatArray(last - first + 1) {
            ((minOf(end, first + it + 1.0) - maxOf(from, (first + it).toDouble())) / (end - from)).toFloat()
        }
    }
}

/** One color of a picture in another size. Every pixel is the average of the area it stands for. */
internal suspend fun Picture.shrunk(shift: Int, width: Int, height: Int): Plane {
    val columns = List(width) { Cover(it * this.width.toDouble() / width, (it + 1) * this.width.toDouble() / width, this.width) }
    val result = Plane(width, height)
    inPieces(height, 16) { from, to ->
        for (y in from until to) {
            val rows = Cover(y * this.height.toDouble() / height, (y + 1) * this.height.toDouble() / height, this.height)
            for (x in 0 until width) {
                val cover = columns[x]
                var sum = 0f
                for (j in rows.weights.indices) {
                    val at = (rows.first + j) * this.width + cover.first
                    var line = 0f
                    for (i in cover.weights.indices) line += cover.weights[i] * (pixels[at + i] shr shift and 0xFF)
                    sum += rows.weights[j] * line
                }
                result.values[y * width + x] = sum.roundToInt().toFloat()
            }
        }
    }
    return result
}

internal fun Plane.shrunk(width: Int, height: Int): Plane {
    val columns = List(width) { Cover(it * this.width.toDouble() / width, (it + 1) * this.width.toDouble() / width, this.width) }
    val rows = List(height) { Cover(it * this.height.toDouble() / height, (it + 1) * this.height.toDouble() / height, this.height) }
    return Plane(width, height, FloatArray(width * height) { n ->
        val row = rows[n / width]
        val column = columns[n % width]
        var sum = 0f
        for (j in row.weights.indices) for (i in column.weights.indices) {
            sum += row.weights[j] * column.weights[i] * values[(row.first + j) * this.width + column.first + i]
        }
        sum.roundToInt().toFloat()
    })
}

/** Turned by [degrees] around the middle, against the clock. The corners take on what is next to them. */
internal fun Plane.turned(degrees: Int): Plane {
    val angle = degrees * kotlin.math.PI / 180
    val c = kotlin.math.cos(angle)
    val s = kotlin.math.sin(angle)
    val centerX = width / 2.0
    val centerY = height / 2.0
    return Plane(width, height, FloatArray(values.size) { n ->
        val dx = n % width - centerX
        val dy = n / width - centerY
        val x = c * dx - s * dy + centerX
        val y = s * dx + c * dy + centerY
        val left = floor(x).toInt()
        val top = floor(y).toInt()
        val fx = (x - left).toFloat()
        val fy = (y - top).toFloat()
        fun at(x: Int, y: Int) = values[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]
        val upper = at(left, top) * (1 - fx) + at(left + 1, top) * fx
        val lower = at(left, top + 1) * (1 - fx) + at(left + 1, top + 1) * fx
        (upper * (1 - fy) + lower * fy).roundToInt().toFloat()
    })
}

/** What this picture shows where [toHere] leads from each place of the result. Black beyond the edges. */
internal suspend fun Picture.seenThrough(toHere: Projection, width: Int, height: Int): Picture {
    val result = Picture(width, height)
    val m = toHere.m
    inPieces(height, 32) { from, to ->
        for (y in from until to) for (x in 0 until width) {
            val w = m[6] * x + m[7] * y + m[8]
            if (w == 0.0) continue
            // In steps of 1/32 pixel, and weights that add up to 1024.
            val px = (m[0] * x + m[1] * y + m[2]) / w * 32
            val py = (m[3] * x + m[4] * y + m[5]) / w * 32
            if (!(abs(px) < 1e8 && abs(py) < 1e8)) continue
            val hx = px.roundToInt()
            val hy = py.roundToInt()
            val left = hx shr 5
            val top = hy shr 5
            if (left < -1 || top < -1 || left >= this.width || top >= this.height) continue
            val fx = hx and 31
            val fy = hy and 31
            val a = pixelAt(left, top)
            val b = pixelAt(left + 1, top)
            val c = pixelAt(left, top + 1)
            val d = pixelAt(left + 1, top + 1)
            var color = 0
            for (shift in 0..16 step 8) {
                val upper = (a shr shift and 0xFF) * (32 - fx) + (b shr shift and 0xFF) * fx
                val lower = (c shr shift and 0xFF) * (32 - fx) + (d shr shift and 0xFF) * fx
                color = color or ((upper * (32 - fy) + lower * fy + 512 shr 10) shl shift)
            }
            result.pixels[y * width + x] = color
        }
    }
    return result
}

private fun Picture.pixelAt(x: Int, y: Int): Int = if (x < 0 || y < 0 || x >= width || y >= height) 0 else pixels[y * width + x]

/** In another size, with straight lines between the pixels. Rounds as OpenCV does, which the text model has learned from. */
internal fun Picture.resized(width: Int, height: Int): Picture {
    val columns = Steps(this.width, width)
    val rows = Steps(this.height, height)
    val result = Picture(width, height)
    for (y in 0 until height) {
        val upper = rows.first[y] * this.width
        val lower = rows.second(y) * this.width
        val fy = rows.share[y]
        for (x in 0 until width) {
            val left = columns.first[x]
            val right = columns.second(x)
            val fx = columns.share[x]
            var color = 0
            for (shift in 0..16 step 8) {
                val a = (pixels[upper + left] shr shift and 0xFF) * (2048 - fx) + (pixels[upper + right] shr shift and 0xFF) * fx
                val b = (pixels[lower + left] shr shift and 0xFF) * (2048 - fx) + (pixels[lower + right] shr shift and 0xFF) * fx
                val value = ((2048 - fy) * (a shr 4) shr 16) + (fy * (b shr 4) shr 16) + 2 shr 2
                color = color or (value.coerceIn(0, 255) shl shift)
            }
            result.pixels[y * width + x] = color
        }
    }
    return result
}

private class Steps(private val from: Int, to: Int) {
    val first = IntArray(to)
    val share = IntArray(to)

    init {
        for (i in 0 until to) {
            val at = ((i + 0.5) * from / to - 0.5).toFloat()
            val whole = floor(at).toInt()
            first[i] = whole.coerceIn(0, from - 1)
            share[i] = if (whole < 0 || whole >= from - 1) 0 else ((at - whole) * 2048).roundToInt()
        }
    }

    fun second(i: Int): Int = minOf(first[i] + 1, from - 1)
}

/** Stretched so that the darkest value becomes black and the brightest one white, over all colors or, if [gray], without them. */
internal fun Picture.stretched(gray: Boolean): Picture {
    val source = if (!gray) this else Picture(width, height, IntArray(pixels.size) {
        val p = pixels[it]
        val light = ((p and 0xFF) * 3735 + (p shr 8 and 0xFF) * 19235 + (p shr 16 and 0xFF) * 9798 + 16384) shr 15
        light * 0x010101
    })
    var least = 255
    var most = 0
    for (p in source.pixels) for (shift in 0..16 step 8) {
        val value = p shr shift and 0xFF
        if (value < least) least = value
        if (value > most) most = value
    }
    if (most <= least) return source
    val table = IntArray(256) { ((it - least) * 255.0 / (most - least)).roundToInt().coerceIn(0, 255) }
    return Picture(width, height, IntArray(pixels.size) {
        val p = source.pixels[it]
        table[p shr 16 and 0xFF] shl 16 or (table[p shr 8 and 0xFF] shl 8) or table[p and 0xFF]
    })
}
