package com.kevinxu.rimlight.align

import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compares this port with the original engine. Needs data that is not part of the project, so each test only runs where
 * the variable it reads is set:
 *
 * - `ALIGN_GOLDEN`: the `mobile-core/data` folder of RhythmAlign Mobile, with the features librosa found
 * - `ALIGN_CASES`: a folder with `NN.video`, `NN.music`, each as `.f32` or `.wav`, and the decisions of the original
 *   in `expected.tsv`
 */
class ParityTest {
    @Test
    fun hearsWhatLibrosaHears() {
        val root = File(System.getenv("ALIGN_GOLDEN") ?: return)
        val worst = HashMap<String, Double>()
        for (case in File(root, "golden").listFiles()!!.sorted()) for ((side, file) in listOf("video" to "recording", "music" to "music")) runBlocking {
            val signal = wav(File(root, "audio/${case.name}/$file.wav"))
            val heard = hear(signal)
            val sustained = sustained(heard.middle)
            fun compare(name: String, found: FloatArray) {
                val expected = npy(File(case, "${side}_$name.npy"))
                assertEquals(expected.size, found.size, name)
                val error = expected.indices.maxOf { abs(expected[it] - found[it]) } / expected.maxOf { abs(it) }
                worst[name] = maxOf(worst[name] ?: 0.0, error)
            }
            compare("mel", heard.middle.data)
            compare("hpss_harmonic", sustained.data)
            compare("onset_strength", onsets(heard.wide).let { o -> FloatArray(o.size) { o[it].toFloat() } })
            compare("pcen_delta", rises(heard.middle).data)
            compare("pcen_hpss_delta", rises(sustained).data)
            compare("chroma_cens", harmony(signal, heard.tuning).data)
        }
        println("largest differences: ${worst.toSortedMap()}")
        assertTrue(worst.filterKeys { it != "chroma_cens" }.values.all { it < 1e-4 }, "$worst")
        // Quantized on the way, so a value that is just at a step can end up on the other side of it.
        assertTrue(worst.getValue("chroma_cens") < 0.05, "$worst")
    }

    @Test
    fun decidesAsTheOriginal() {
        val root = File(System.getenv("ALIGN_CASES") ?: return)
        val start = System.nanoTime()
        val rows = File(root, "expected.tsv").readLines().map { it.split('\t') }
        val different = rows.mapNotNull { (name, kind, reason, offset) ->
            val found = runBlocking { align(load(File(root, "$name.video")), load(File(root, "$name.music"))) }
            val same = when (found) {
                is Alignment.Found -> reason.startsWith("ACCEPT") && abs(found.seconds - offset.toDouble()) < 1e-6
                is Alignment.Unsure -> reason == Reasons.getValue(found.doubt)
            }
            if (same) null else "$name $kind: $reason $offset, but $found"
        }
        println("${rows.size - different.size} of ${rows.size} the same in ${(System.nanoTime() - start) / 1_000_000} ms")
        assertEquals(emptyList(), different)
    }

    private companion object {
        val Reasons = mapOf(
            Doubt.Weak to "ABSTAIN_NO_CLUSTER_MEETS_FLOORS",
            Doubt.Unconfirmed to "ABSTAIN_PRIMARY_NOT_CORROBORATED",
            Doubt.Ambiguous to "ABSTAIN_AMBIGUOUS_CLUSTER",
            Doubt.TooShort to "ABSTAIN_INSUFFICIENT_OVERLAP",
            Doubt.OneMoment to "ABSTAIN_CONCENTRATED_EVIDENCE",
        )

        fun buffer(file: File): ByteBuffer = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)

        /** Either `.f32`, ready for analysis, or `.wav` with samples of 16 bits. */
        suspend fun load(name: File): FloatArray {
            val raw = File("$name.f32")
            if (raw.exists()) return buffer(raw).asFloatBuffer().let { b -> FloatArray(b.remaining()).also { b.get(it) } }
            val b = buffer(File("$name.wav"))
            val samples = ShortArray(b.getInt(40) / 2) { b.getShort(44 + 2 * it) }
            return Samples(b.getInt(24), b.getShort(22).toInt(), samples).forAnalysis()
        }

        /** Mono, with samples as floats. */
        fun wav(file: File): FloatArray {
            val b = buffer(file)
            var at = 12
            while (b.getInt(at) != 0x61746164) at += 8 + b.getInt(at + 4)
            return FloatArray(b.getInt(at + 4) / 4) { b.getFloat(at + 8 + it * 4) }
        }

        fun npy(file: File): DoubleArray {
            val b = buffer(file)
            val start = 10 + b.getShort(8)
            val header = String(b.array(), 10, start - 10)
            check("'fortran_order': False" in header) { header }
            return when {
                "'<f4'" in header -> DoubleArray((b.capacity() - start) / 4) { b.getFloat(start + it * 4).toDouble() }
                else -> DoubleArray((b.capacity() - start) / 8) { b.getDouble(start + it * 8) }
            }
        }
    }
}
