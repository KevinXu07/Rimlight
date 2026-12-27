package com.kevinxu.rimlight.align

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Why no place has been found that could be trusted. */
enum class Doubt {
    /** No place stands out. */
    Weak,

    /** One stands out, but nothing else confirms it. */
    Unconfirmed,

    /** Several are equally good. */
    Ambiguous,

    /** Music and recording have too little in common. */
    TooShort,

    /** Only a brief moment of them matches. */
    OneMoment,
}

sealed interface Alignment {
    /** The music starts [seconds] into the recording, or before it if negative. */
    data class Found(val seconds: Double) : Alignment

    data class Unsure(val doubt: Doubt) : Alignment
}

/**
 * Finds out where in [video] the song [music] is played, both mono at [RATE]. Rather says that it is unsure than to name
 * a wrong place.
 */
suspend fun align(video: FloatArray, music: FloatArray): Alignment {
    // Too little of either to tell anything, and too short for some of the steps.
    if (minOf(video.size, music.size) < RATE) return Alignment.Unsure(Doubt.TooShort)
    val (v, m) = coroutineScope {
        val v = async { listen(video) }
        val m = async { listen(music) }
        v.await() to m.await()
    }
    return decide(curvesOf(v, m), video, music)
}

private class Listened(val harmony: Grid, val onsets: Grid, val rises: Grid, val sustainedRises: Grid)

private suspend fun listen(signal: FloatArray): Listened {
    val heard = hear(signal)
    val onsets = onsets(heard.wide)
    return Listened(
        harmony = changes(harmony(signal, heard.tuning)),
        onsets = Grid(1, onsets.size, FloatArray(onsets.size) { onsets[it].toFloat() }),
        rises = rises(heard.middle),
        sustainedRises = rises(sustained(heard.middle)),
    )
}

private suspend fun curvesOf(video: Listened, music: Listened): List<Curve> {
    val frames = video.onsets.columns
    val harmony = correlation(video.harmony, music.harmony).standardized()
    val refinement = correlation(video.onsets.centered(), music.onsets.centered()).standardized()
    return listOf(
        Curve(Method.Harmony, if (harmony.size == refinement.size) DoubleArray(harmony.size) { harmony[it] + 0.2 * refinement[it] } else harmony, frames),
        Curve(Method.Onset, correlation(video.onsets, music.onsets), frames),
        Curve(Method.Rises, correlation(video.rises, music.rises), frames, video.rises, music.rises),
        Curve(Method.SustainedRises, correlation(video.sustainedRises, music.sustainedRises), frames, video.sustainedRises, music.sustainedRises),
    )
}

private fun Grid.centered(): Grid {
    val mean = data.average().toFloat()
    return Grid(rows, columns, FloatArray(data.size) { data[it] - mean })
}

private fun decide(curves: List<Curve>, video: FloatArray, music: FloatArray): Alignment {
    val videoLength = video.size.toDouble() / RATE
    val musicLength = music.size.toDouble() / RATE
    val clusters = clustersOf(curves, videoLength, musicLength)

    fun spread(support: Support, offset: Double) = isSpread(curves.first { it.method == support.method }, offset)

    val accepted = clusters.filter { it.overlap >= LEAST_OVERLAP && (it.isAgreedOn || it.isCorroborated) }
    if (accepted.size > 1) return Alignment.Unsure(Doubt.Ambiguous)
    accepted.singleOrNull()?.let { cluster ->
        val deciding = if (cluster.isAgreedOn) listOf(Family.Tonal, Family.Pcen) else listOf(Family.Pcen)
        if (hasRival(cluster, deciding, clusters)) return Alignment.Unsure(Doubt.Ambiguous)
        val offset = cluster.best()
        return when (spread(cluster.families.getValue(Family.Pcen), offset)) {
            true -> Alignment.Found(offset)
            false -> Alignment.Unsure(Doubt.OneMoment)
            null -> Alignment.Unsure(Doubt.TooShort)
        }
    }

    val doubt = doubtOf(clusters)
    if (doubt != Doubt.Unconfirmed) return Alignment.Unsure(doubt)
    // One family is sure and only the onsets are missing. The sound itself can stand in for them.
    val confirmed = clusters.filter { cluster ->
        if (cluster.corroborationLacks() != setOf(Cluster.Lack.Onset)) return@filter false
        val support = cluster.families.getValue(Family.Pcen)
        overlapOf(support.offset, videoLength, musicLength) >= LEAST_OVERLAP &&
            !hasRival(cluster, listOf(Family.Pcen), clusters) &&
            spread(support, support.offset) == true &&
            soundsAlike(video, music, support.offset)
    }
    return when (confirmed.size) {
        0 -> Alignment.Unsure(Doubt.Unconfirmed)
        1 -> Alignment.Found(confirmed.single().families.getValue(Family.Pcen).offset)
        else -> Alignment.Unsure(Doubt.Ambiguous)
    }
}

/** The exact place, by the candidate that stands out most. */
private fun Cluster.best(): Double =
    candidates.filter { it.method == Method.SustainedRises }.ifEmpty { candidates }.maxBy { it.margin ?: 0.0 }.offset

private fun doubtOf(clusters: List<Cluster>): Doubt {
    if (clusters.isEmpty()) return Doubt.Weak
    val best = clusters.maxBy { it.score }
    if (best.overlap < LEAST_OVERLAP) return Doubt.TooShort
    if (best.agreementLacks() == setOf(Cluster.Lack.Uniqueness)) return Doubt.Ambiguous
    val pcen = best.families[Family.Pcen]
    if (pcen != null && pcen.z >= PRIMARY_Z) {
        val lacks = best.corroborationLacks()
        if (Cluster.Lack.Uniqueness in lacks) return Doubt.Ambiguous
        if (lacks.isNotEmpty()) return Doubt.Unconfirmed
    }
    return Doubt.Weak
}
