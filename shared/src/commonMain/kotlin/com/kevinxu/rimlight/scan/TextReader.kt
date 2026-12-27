package com.kevinxu.rimlight.scan

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Reads a line of text: the small recognition model of PP-OCRv6, written out by hand. That takes a few hundred lines
 * instead of the tens of megabytes of a library that can run any model.
 *
 * [weights] has what the model has learned, in the order in which it is needed and in 8 bits per value, or 16 in the
 * small layers. [characters] are those it can tell apart.
 */
internal class TextReader(weights: ByteArray, private val characters: String) {
    private val stem: List<Filter>
    private val blocks: List<Block>
    private val shortcut: Filter
    private val narrow: Filter
    private val along: Filter
    private val attention: List<Attention>
    private val lastNorm: Norm
    private val letters: Filter

    init {
        val source = Source(weights)
        stem = listOf(source.filter(48, 3 * 9), source.filter(24, 48 * 4), source.filter(48, 24 * 4), source.filter(48, 96 * 9), source.filter(96, 48))
        blocks = listOf(
            Block(source, 96, squeezes = true),
            Block(source, 96),
            Block(source, 96),
            Block(source, 96, out = 192),
            Block(source, 192, squeezes = true),
            Block(source, 192),
            Block(source, 192, squeezes = true),
            Block(source, 192),
            Block(source, 192, squeezes = true),
            Block(source, 192),
            Block(source, 192, out = 384),
            Block(source, 384, squeezes = true),
            Block(source, 384),
        )
        shortcut = source.filter(WIDTH, 384)
        narrow = source.filter(WIDTH, 384)
        along = source.filter(WIDTH, 7)
        attention = List(2) { Attention(source) }
        lastNorm = Norm(source, 1e-6f)
        letters = source.filter(characters.length + 1, WIDTH)
        check(source.isUsedUp) { "The weights do not belong to this model" }
    }

    fun read(line: Picture): String {
        val width = maxOf(8, (line.width * HEIGHT.toDouble() / line.height).roundToInt())
        // The model has been trained on lines of at least this length, with nothing at the end of short ones.
        val padded = maxOf(320, (width + 7) / 8 * 8)
        val picture = line.resized(width, HEIGHT)
        val input = Layers(HEIGHT, padded, Array(3) { color ->
            val shift = 8 * color
            FloatArray(HEIGHT * padded).also { values ->
                for (y in 0 until HEIGHT) for (x in 0 until width) {
                    values[y * padded + x] = (picture.pixels[y * width + x] shr shift and 0xFF) / 127.5f - 1
                }
            }
        })
        return textOf(input)
    }

    private fun textOf(input: Layers): String {
        val first = slide(stem[0], input, kernel = 3, stride = 2, before = 1).apply { rectify() }
        val second = slide(stem[1], first, kernel = 2, stride = 1, before = 0).apply { rectify() }
        val third = slide(stem[2], second, kernel = 2, stride = 1, before = 0).apply { rectify() }
        val both = Layers(first.height, first.width, brightest(first).values + third.values)
        val fourth = slide(stem[3], both, kernel = 3, stride = 2, before = 1).apply { rectify() }
        var layers = mix(stem[4], fourth).apply { rectify() }
        for (block in blocks) layers = block.through(layers)

        val columns = averaged(layers)
        val side = mix(shortcut, columns).apply { swish() }
        val main = mix(narrow, columns).apply { swish() }
        val near = slideAlong(along, main).apply { swish() }
        near.add(main)
        for (step in attention) step.through(near)
        lastNorm.through(near).let { result ->
            result.add(side)
            return textOf(mostLikely(result))
        }
    }

    /** For each place in the line, the number of the character that is most likely there. */
    private fun mostLikely(layers: Layers): IntArray {
        val best = IntArray(layers.size)
        val most = FloatArray(layers.size) { Float.NEGATIVE_INFINITY }
        val scores = FloatArray(layers.size)
        for (character in 0 until letters.outputs) {
            scores.fill(letters.bias[character])
            letters.addTo(scores, character, layers.values, 0, layers.size)
            for (i in scores.indices) if (scores[i] > most[i]) {
                most[i] = scores[i]
                best[i] = character
            }
        }
        return best
    }

    /** The same character in a row is only one, unless there is a gap, which is number 0. */
    private fun textOf(numbers: IntArray): String = buildString {
        for (i in numbers.indices) if (numbers[i] != 0 && (i == 0 || numbers[i] != numbers[i - 1])) append(characters[numbers[i] - 1])
    }

    /** Looks around in each layer, weighs the layers against each other, then mixes them. */
    private class Block(source: Source, private val channels: Int, private val out: Int = channels, squeezes: Boolean = false) {
        private val look = source.filter(channels, 9)
        private val squeeze = if (squeezes) source.filter(channels / 4, channels) else null
        private val weigh = if (squeezes) source.filter(channels, channels / 4) else null
        private val widen = source.filter(2 * channels, channels)
        private val join = source.filter(out, 2 * channels)

        fun through(input: Layers): Layers {
            // Wherever the layers become more, their height is halved.
            val seen = slideEach(look, input, step = if (out == channels) 1 else 2)
            if (squeeze != null && weigh != null) {
                val means = Layers(1, 1, Array(channels) { floatArrayOf(seen.values[it].average().toFloat()) })
                val weights = mix(weigh, mix(squeeze, means).apply { rectify() })
                for (c in 0 until channels) {
                    val weight = (weights.values[c][0] / 6 + 0.5f).coerceIn(0f, 1f)
                    val values = seen.values[c]
                    for (i in values.indices) values[i] *= weight
                }
            }
            val mixed = mix(join, mix(widen, seen).apply { bend() })
            if (out == channels) mixed.add(seen)
            return mixed
        }
    }

    /** Lets every place in the line take something from all others. */
    private class Attention(source: Source) {
        private val firstNorm = Norm(source, 1e-5f)
        private val ask = source.filter(3 * WIDTH, WIDTH)
        private val answer = source.filter(WIDTH, WIDTH)
        private val secondNorm = Norm(source, 1e-5f)
        private val widen = source.filter(2 * WIDTH, WIDTH)
        private val join = source.filter(WIDTH, 2 * WIDTH)

        fun through(layers: Layers) {
            val size = layers.size
            // The first third asks, the second one is asked, and the last one is what is taken.
            val asked = mix(ask, firstNorm.through(layers)).values
            val taken = Layers(1, size, Array(WIDTH) { FloatArray(size) })
            val shares = FloatArray(size)
            for (head in 0 until HEADS) for (place in 0 until size) {
                shares.fill(0f)
                for (i in 0 until WIDTH / HEADS) {
                    val question = asked[head * (WIDTH / HEADS) + i][place] * SCALE
                    val keys = asked[WIDTH + head * (WIDTH / HEADS) + i]
                    for (other in 0 until size) shares[other] += question * keys[other]
                }
                val most = shares.max()
                var sum = 0f
                for (other in 0 until size) {
                    shares[other] = exp(shares[other] - most)
                    sum += shares[other]
                }
                for (i in 0 until WIDTH / HEADS) {
                    val values = asked[2 * WIDTH + head * (WIDTH / HEADS) + i]
                    var value = 0f
                    for (other in 0 until size) value += shares[other] * values[other]
                    taken.values[head * (WIDTH / HEADS) + i][place] = value / sum
                }
            }
            layers.add(mix(answer, taken))
            layers.add(mix(join, mix(widen, secondNorm.through(layers)).apply { swish() }))
        }

        private companion object {
            const val HEADS = 8

            /** One over the square root of the values per head. */
            const val SCALE = 0.2581989f
        }
    }

    /** Brings the values at each place to the same average and spread, then scales every layer. */
    private class Norm(source: Source, private val least: Float) {
        private val gain = source.floats(WIDTH)
        private val shift = source.floats(WIDTH)

        fun through(layers: Layers): Layers {
            val size = layers.size
            val mean = FloatArray(size)
            for (values in layers.values) for (i in 0 until size) mean[i] += values[i]
            for (i in 0 until size) mean[i] /= WIDTH.toFloat()
            val spread = FloatArray(size)
            for (values in layers.values) for (i in 0 until size) spread[i] += (values[i] - mean[i]) * (values[i] - mean[i])
            for (i in 0 until size) spread[i] = 1 / sqrt(spread[i] / WIDTH + least)
            return Layers(1, size, Array(WIDTH) { c ->
                val values = layers.values[c]
                FloatArray(size) { (values[it] - mean[it]) * spread[it] * gain[c] + shift[c] }
            })
        }
    }

    private companion object {
        const val HEIGHT = 48

        /** Layers in the second half of the model. */
        const val WIDTH = 120
    }
}

/** Pictures of the same size, each showing something else about the line. */
private class Layers(val height: Int, val width: Int, val values: Array<FloatArray>) {
    val size: Int get() = height * width

    fun add(other: Layers) {
        for (c in values.indices) {
            val to = values[c]
            val from = other.values[c]
            for (i in to.indices) to[i] += from[i]
        }
    }

    fun rectify() {
        for (layer in values) for (i in layer.indices) if (layer[i] < 0) layer[i] = 0f
    }

    fun swish() {
        for (layer in values) for (i in layer.indices) layer[i] = layer[i] / (1 + exp(-layer[i]))
    }

    /** Multiplies every value by the share of a normal distribution that is below it. */
    fun bend() {
        for (layer in values) for (i in layer.indices) {
            val x = layer[i]
            if (x <= -Bell.END) layer[i] = 0f else if (x < Bell.END) {
                val at = (x + Bell.END) * Bell.STEPS
                val index = at.toInt()
                layer[i] = x * (Bell.table[index] + (Bell.table[index + 1] - Bell.table[index]) * (at - index))
            }
        }
    }
}

/** The normal distribution, summed up. Looked up, since there are millions of values. */
private object Bell {
    const val END = 6f
    const val STEPS = 256

    val table: FloatArray = run {
        // Simpson's rule from one step to the next.
        val result = FloatArray(2 * END.toInt() * STEPS + 2)
        fun height(x: Double) = exp(-x * x / 2) / sqrt(2 * kotlin.math.PI)
        var sum = 0.0
        val step = 1.0 / STEPS
        for (i in 1 until result.size) {
            val x = -END + (i - 1) * step
            sum += (height(x) + 4 * height(x + step / 2) + height(x + step)) * step / 6
            result[i] = sum.toFloat()
        }
        result
    }
}

/** What each of the [outputs] adds up from its inputs, and what it starts with. */
private class Filter(val outputs: Int, val inputs: Int, val weights: FloatArray, val bias: FloatArray) {

    /** Adds what [output] takes from the [layers], at the places from [from] until [to], to [sum]. */
    fun addTo(sum: FloatArray, output: Int, layers: Array<FloatArray>, from: Int, to: Int) {
        val row = output * inputs
        // Four at a time, so that the sum is read and written less often.
        var c = 0
        while (c + 3 < inputs) {
            val a = layers[c]
            val b = layers[c + 1]
            val d = layers[c + 2]
            val e = layers[c + 3]
            val wa = weights[row + c]
            val wb = weights[row + c + 1]
            val wd = weights[row + c + 2]
            val we = weights[row + c + 3]
            for (i in from until to) sum[i] += wa * a[i] + wb * b[i] + wd * d[i] + we * e[i]
            c += 4
        }
        while (c < inputs) {
            val a = layers[c]
            val wa = weights[row + c]
            for (i in from until to) sum[i] += wa * a[i]
            c++
        }
    }
}

private class Source(private val data: ByteArray) {
    private var at = 0
    val isUsedUp: Boolean get() = at == data.size

    fun floats(count: Int) = FloatArray(count) {
        val bits = (data[at].toInt() and 0xFF) or (data[at + 1].toInt() and 0xFF shl 8) or (data[at + 2].toInt() and 0xFF shl 16) or (data[at + 3].toInt() shl 24)
        at += 4
        Float.fromBits(bits)
    }

    fun filter(outputs: Int, inputs: Int): Filter {
        val scales = floats(outputs)
        val weights = FloatArray(outputs * inputs)
        // Rounding hurts most where there are few weights, and there it also costs least not to.
        val isSmall = weights.size <= 20_000
        for (i in weights.indices) {
            val value = if (isSmall) (data[at++].toInt() and 0xFF) or (data[at++].toInt() shl 8) else data[at++].toInt()
            weights[i] = value * scales[i / inputs]
        }
        return Filter(outputs, inputs, weights, floats(outputs))
    }
}

/** Every new layer is a sum of all old ones, place by place. */
private fun mix(filter: Filter, input: Layers): Layers {
    systemProduct?.let { multiply ->
        val sums = multiply(filter.weights, input.values, input.size)
        for (c in sums.indices) for (i in sums[c].indices) sums[c][i] += filter.bias[c]
        return Layers(input.height, input.width, sums)
    }
    val result = Array(filter.outputs) { c -> FloatArray(input.size).also { it.fill(filter.bias[c]) } }
    // Only as much at once as stays in fast memory while all outputs go through it.
    for (from in 0 until input.size step 256) {
        val to = minOf(from + 256, input.size)
        for (c in result.indices) filter.addTo(result[c], c, input.values, from, to)
    }
    return Layers(input.height, input.width, result)
}

/** Every new layer is a sum of what is around each place in all old ones. There is nothing beyond the edges. */
private fun slide(filter: Filter, input: Layers, kernel: Int, stride: Int, before: Int): Layers {
    val height = (input.height + stride - 1) / stride
    val width = (input.width + stride - 1) / stride
    // With a layer of its own for each way to move the input, it is only another sum of layers.
    if (systemProduct != null) return mix(filter, Layers(height, width, Array(input.values.size * kernel * kernel) { n ->
        input.moved(n / (kernel * kernel), n / kernel % kernel - before, n % kernel - before, height, width, stride)
    }))
    val result = Array(filter.outputs) { c ->
        val sum = FloatArray(height * width).also { it.fill(filter.bias[c]) }
        var next = c * filter.inputs
        for (layer in input.values) for (ky in 0 until kernel) for (kx in 0 until kernel) {
            val weight = filter.weights[next++]
            for (y in 0 until height) {
                val row = y * stride + ky - before
                if (row !in 0 until input.height) continue
                val from = row * input.width + kx - before
                for (x in 0 until width) {
                    val column = x * stride + kx - before
                    if (column in 0 until input.width) sum[y * width + x] += weight * layer[from + x * stride]
                }
            }
        }
        sum
    }
    return Layers(height, width, result)
}

/** What is [down] and [right] of each place in one layer, or 0 beyond the edges. */
private fun Layers.moved(layer: Int, down: Int, right: Int, height: Int, width: Int, stride: Int): FloatArray {
    val result = FloatArray(height * width)
    for (y in 0 until height) {
        val row = y * stride + down
        if (row !in 0 until this.height) continue
        for (x in 0 until width) {
            val column = x * stride + right
            if (column in 0 until this.width) result[y * width + x] = values[layer][row * this.width + column]
        }
    }
    return result
}

/** Every new layer is a sum of what is around each place in the same old one. Takes every row, or every other one. */
private fun slideEach(filter: Filter, input: Layers, step: Int): Layers {
    val height = (input.height + step - 1) / step
    val width = input.width
    return Layers(height, width, Array(filter.outputs) { c ->
        val layer = input.values[c]
        val sum = FloatArray(height * width).also { it.fill(filter.bias[c]) }
        for (y in 0 until height) for (ky in 0..2) {
            val row = y * step + ky - 1
            if (row !in 0 until input.height) continue
            val from = row * width
            val to = y * width
            val a = filter.weights[c * 9 + ky * 3]
            val b = filter.weights[c * 9 + ky * 3 + 1]
            val d = filter.weights[c * 9 + ky * 3 + 2]
            sum[to] += b * layer[from] + d * layer[from + 1]
            for (x in 1 until width - 1) sum[to + x] += a * layer[from + x - 1] + b * layer[from + x] + d * layer[from + x + 1]
            sum[to + width - 1] += a * layer[from + width - 2] + b * layer[from + width - 1]
        }
        sum
    })
}

private fun slideAlong(filter: Filter, input: Layers): Layers = Layers(1, input.width, Array(filter.outputs) { c ->
    FloatArray(input.width) { x ->
        var sum = filter.bias[c]
        for (k in 0 until 7) if (x + k - 3 in 0 until input.width) sum += filter.weights[c * 7 + k] * input.values[c][x + k - 3]
        sum
    }
})

/** The highest value of each place and those to the right and below. */
private fun brightest(input: Layers): Layers = Layers(input.height, input.width, Array(input.values.size) { c ->
    val layer = input.values[c]
    FloatArray(input.size) { i ->
        val right = if ((i + 1) % input.width == 0) i else i + 1
        val below = if (i + input.width >= input.size) 0 else input.width
        maxOf(maxOf(layer[i], layer[right]), maxOf(layer[i + below], layer[right + below]))
    }
})

/** Averages three rows and two columns each, which leaves one row. */
private fun averaged(input: Layers): Layers = Layers(1, input.width / 2, Array(input.values.size) { c ->
    val layer = input.values[c]
    FloatArray(input.width / 2) { x ->
        var sum = 0f
        for (y in 0 until 3) sum += layer[y * input.width + 2 * x] + layer[y * input.width + 2 * x + 1]
        sum / 6
    }
})
