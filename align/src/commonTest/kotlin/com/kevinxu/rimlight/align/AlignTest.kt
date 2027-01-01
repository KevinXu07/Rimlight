package com.kevinxu.rimlight.align

import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AlignTest {
    @Test
    fun transformMatchesItsDefinition() {
        for (size in listOf(2, 4, 8, 64, 512)) {
            val random = Random(size)
            val input = DoubleArray(size) { random.nextDouble(-1.0, 1.0) }
            val re = DoubleArray(size / 2 + 1)
            val im = DoubleArray(size / 2 + 1)
            val fft = RealFft(size)
            fft.forward(input, re, im)
            for (k in re.indices) {
                assertEquals(input.indices.sumOf { input[it] * cos(2 * PI * k * it / size) }, re[k], 1e-9)
                assertEquals(-input.indices.sumOf { input[it] * sin(2 * PI * k * it / size) }, im[k], 1e-9)
            }
            val back = DoubleArray(size)
            fft.inverse(re, im, back)
            for (i in back.indices) assertEquals(input[i], back[i], 1e-12)
        }
    }

    @Test
    fun resamplingKeepsTonesWhereTheyAre() {
        for ((from, to) in listOf(44100 to 22050, 48000 to 22050, 44100 to 48000, 32000 to 44100)) {
            val tone = tone(from, 1000.0)
            val resampler = Resampler(from, to)
            assertEquals(to.toLong(), resampler.lengthOf(tone.frames))
            val output = resampled(resampler, 0, to) { start, count -> arrayOf(tone.mono(start, count)) }.single()
            for (i in to / 10 until to * 9 / 10) assertEquals(sin(2 * PI * 1000 * i / to).toFloat() / 2, output[i], 1e-4f)
            // In pieces it has to be the same, also where there is nothing yet.
            val piece = resampled(resampler, -50, 500) { start, count -> arrayOf(tone.mono(start, count)) }.single()
            for (i in 50 until 500) assertEquals(output[i - 50], piece[i])
        }
        // What the lower rate cannot hold must not come back as another tone.
        val high = tone(44100, 12000.0)
        val output = resampled(Resampler(44100, 22050), 2000, 18000) { start, count -> arrayOf(high.mono(start, count)) }.single()
        assertTrue(output.all { abs(it) < 1e-4f })
    }

    @Test
    fun loudnessFollowsTheSound() {
        // One second each of silence, a quiet tone and one three times as loud, and a bit more.
        val sound = FloatArray(RATE * 3 + 100) { i -> sin(2 * PI * 440 * i / RATE).toFloat() * listOf(0f, 0.3f, 0.9f, 0.9f)[i / RATE] }
        val levels = loudness(sound)
        assertEquals(3 * LOUDNESS_RATE + 1, levels.size)
        assertTrue(levels.all { it in 0f..1f })
        assertEquals(0f, levels.first())
        assertEquals(1f / 3, levels[LOUDNESS_RATE + 1], 0.02f)
        assertEquals(1f, levels[2 * LOUDNESS_RATE + 1], 0.02f)
        // Nothing to be heard is not the same as everything being as loud as it gets.
        assertTrue(loudness(FloatArray(RATE)).all { it == 0f })
        assertEquals(emptyList(), loudness(FloatArray(0)))
    }

    @Test
    fun mixesMusicIn() {
        val original = Samples(1000, 1, ShortArray(6000) { 8192 })
        val music = Samples(1000, 2, ShortArray(2000) { if (it % 2 == 0) 16384 else -16384 })
        val mixed = ShortArray(12000)
        Soundtrack(original, music, 2.0, 1f, 0.5f).read(0, 6000, mixed)
        fun left(second: Double) = mixed[(second * 1000).toInt() * 2].toInt()
        fun right(second: Double) = mixed[(second * 1000).toInt() * 2 + 1].toInt()
        assertEquals(4096, left(1.999))
        assertEquals(4096 + 4096, left(2.0))
        assertEquals(4096 - 4096, right(2.999))
        // The music is over, and the original comes back.
        assertEquals(4096, left(3.0))
        assertEquals(5461, left(4.0))
        assertEquals(8192, left(5.0))
        assertEquals(8192, right(5.999))
    }

    @Test
    fun mixesMusicThatStartedEarlier() {
        val original = Samples(1000, 2, ShortArray(8000))
        val music = Samples(1000, 1, ShortArray(3000) { (it * 10).toShort() })
        val soundtrack = Soundtrack(original, music, -1.0, 1f, 2f)
        val mixed = ShortArray(6)
        soundtrack.read(0, 3, mixed)
        assertContentEquals(shortArrayOf(10000, 10000, 10010, 10010, 10020, 10020), mixed)
        soundtrack.read(1998, 3, mixed)
        assertContentEquals(shortArrayOf(29980, 29980, 29990, 29990, 0, 0), mixed)
        assertEquals(29990 / 32768f, soundtrack.peak)
    }

    @Test
    fun peaksStayApart() {
        val values = doubleArrayOf(0.0, 3.0, 0.0, 5.0, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0, 1.0, 9.0)
        // The last value is the highest one but no local maximum, and still counts.
        assertContentEquals(intArrayOf(12, 3, 8), peaksOf(values, 4))
    }

    @Test
    fun findsWhereTheSongStarts() = runTest {
        val song = song(7, 45)
        val video = noisy(FloatArray(RATE * 5) + song, 0.05f)
        val found = assertIs<Alignment.Found>(align(video, song))
        assertEquals(5.0, found.seconds, 0.03)
    }

    @Test
    fun findsASongThatHadAlreadyStarted() = runTest {
        val song = song(8, 50)
        val video = noisy(song.copyOfRange(RATE * 6, song.size), 0.05f)
        val found = assertIs<Alignment.Found>(align(video, song))
        assertEquals(-6.0, found.seconds, 0.03)
    }

    @Test
    fun doesNotGuess() = runTest {
        assertIs<Alignment.Unsure>(align(noisy(song(9, 45), 0.05f), song(10, 45)))
        assertEquals(Alignment.Unsure(Doubt.TooShort), align(song(9, 10), song(9, 10)))
        assertEquals(Alignment.Unsure(Doubt.TooShort), align(FloatArray(100), song(9, 40)))
        assertIs<Alignment.Unsure>(align(FloatArray(RATE * 40), FloatArray(RATE * 40)))
    }

    /** Notes and beats at random, which never repeat. */
    private fun song(seed: Int, seconds: Int): FloatArray {
        val random = Random(seed)
        val result = FloatArray(seconds * RATE)
        var at = 0
        while (at < result.size) {
            val length = random.nextInt(RATE / 8, RATE / 2)
            val pitch = 110.0 * 2.0.pow(random.nextInt(0, 36) / 12.0)
            for (i in 0 until minOf(length, result.size - at)) {
                val t = i.toDouble() / RATE
                val tone = (1..4).sumOf { sin(2 * PI * pitch * it * t) / it } * exp(-3 * t)
                result[at + i] = (0.2 * tone + 0.2 * random.nextDouble(-1.0, 1.0) * exp(-40 * t)).toFloat()
            }
            at += length
        }
        return result
    }

    private fun noisy(signal: FloatArray, level: Float): FloatArray {
        val random = Random(1)
        return FloatArray(signal.size) { signal[it] + level * (random.nextFloat() - 0.5f) }
    }

    private fun tone(rate: Int, frequency: Double) = Samples(rate, 1, ShortArray(rate) { (sin(2 * PI * frequency * it / rate) * 16384).toInt().toShort() })
}

/** A sound in memory. */
internal class Samples(override val rate: Int, override val channels: Int, private val data: ShortArray) : Sound {
    override val frames: Long get() = (data.size / channels).toLong()

    override fun read(from: Long, count: Int, into: ShortArray) {
        data.copyInto(into, 0, from.toInt() * channels, (from.toInt() + count) * channels)
    }
}
