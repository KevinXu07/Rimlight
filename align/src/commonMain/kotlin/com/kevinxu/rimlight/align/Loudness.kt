package com.kevinxu.rimlight.align

import kotlin.math.sqrt

/** How many values a second [loudness] gives. */
const val LOUDNESS_RATE = 4

/** How loud a mono sound at [RATE] is over time, for a picture of it. From 0 where it is quiet to 1 where it is loudest. */
fun loudness(sound: FloatArray): List<Float> {
    val width = RATE / LOUDNESS_RATE
    val levels = List((sound.size + width - 1) / width) { part ->
        val from = part * width
        val to = minOf(from + width, sound.size)
        var energy = 0.0
        for (i in from until to) energy += sound[i] * sound[i]
        sqrt(energy / (to - from)).toFloat()
    }
    val loudest = levels.maxOrNull() ?: return emptyList()
    // Music is loud nearly all the time. What little it goes up and down is all there is to see.
    val quiet = levels.sorted()[levels.size / 10] * 0.6f
    if (loudest - quiet < 1e-5f) return levels.map { 0f }
    return levels.map { ((it - quiet) / (loudest - quiet)).coerceIn(0f, 1f) }
}
