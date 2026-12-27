package com.kevinxu.rimlight.align

import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sqrt

/*
 * Places where the music may belong in the recording, as proposed by four ways of listening, and what speaks for each
 * of them. A port of the decision layer of RhythmAlign 1.2.2.
 */

/** Ways of listening that depend on each other count as one family, and have one vote. */
internal enum class Family { Tonal, Onset, Pcen }

/** In the order that decides between equals. */
internal enum class Method(val family: Family) {
    Harmony(Family.Tonal),
    Onset(Family.Onset),
    Rises(Family.Pcen),
    SustainedRises(Family.Pcen),
}

/** How well the music fits at every place. */
internal class Curve(
    val method: Method,
    val values: DoubleArray,
    /** Frames of the recording. */
    val frames: Int,
    /** The rows compared, of the recording and of the music. */
    val video: Grid? = null,
    val music: Grid? = null,
) {
    private val mean = values.average()
    private val spread = sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)

    /** Peaks at least a second and a half apart, the best one first. */
    val peaks: IntArray by lazy { peaksOf(values, APART) }

    /** How far the value there is above the average, in standard deviations. */
    fun z(index: Int): Double = if (spread == 0.0) 0.0 else (values[index] - mean) / spread

    /** Seconds from the start of the recording to that of the music. */
    fun offset(index: Int): Double = -((index - (frames - 1)).toDouble() * HOP) / RATE

    private companion object {
        const val APART = (1.5 * RATE / HOP).toInt()
    }
}

internal fun DoubleArray.standardized(): DoubleArray {
    val mean = average()
    val spread = sqrt(sumOf { (it - mean) * (it - mean) } / size)
    return if (spread == 0.0) DoubleArray(size) else DoubleArray(size) { (this[it] - mean) / spread }
}

/** The local maxima, without those that have a higher one closer than [apart]. The highest value is always among them. */
internal fun peaksOf(values: DoubleArray, apart: Int): IntArray {
    val found = ArrayList<Int>()
    var i = 1
    while (i < values.size - 1) {
        if (values[i - 1] < values[i]) {
            var ahead = i + 1
            while (ahead < values.size - 1 && values[ahead] == values[i]) ahead++
            if (values[ahead] < values[i]) {
                found += (i + ahead - 1) / 2
                i = ahead
            }
        }
        i++
    }
    val keep = BooleanArray(found.size) { true }
    for (j in found.indices.sortedBy { values[found[it]] }.asReversed()) {
        if (!keep[j]) continue
        var k = j - 1
        while (k >= 0 && found[j] - found[k] < apart) keep[k--] = false
        k = j + 1
        while (k < found.size && found[k] - found[j] < apart) keep[k++] = false
    }
    val best = values.indices.maxBy { values[it] }
    val kept = found.filterIndexed { j, _ -> keep[j] }.toMutableList()
    if (best !in kept) kept += best
    return kept.sortedBy { values[it] }.asReversed().toIntArray()
}

/** One of the best peaks of a curve. */
internal class Candidate(val method: Method, val peak: Int, val offset: Double, val z: Double, val margin: Double?)

/** What a family says about a place. */
internal class Support(val z: Double, val margin: Double, val method: Method, val offset: Double)

/** Candidates that mean the same place. */
internal class Cluster(first: Candidate) {
    val candidates = arrayListOf(first)
    var offset = first.offset
        private set
    val families = HashMap<Family, Support>()
    var overlap = 0.0

    fun add(candidate: Candidate) {
        candidates += candidate
        offset = candidates.map { it.offset }.sorted()[candidates.size / 2]
    }

    /** Whether two independent families agree on it. */
    val isAgreedOn: Boolean get() = agreementLacks().isEmpty()

    /** Whether one family is very sure of it and the onsets do not object. */
    val isCorroborated: Boolean get() = corroborationLacks().isEmpty()

    fun agreementLacks(): Set<Lack> = buildSet {
        val tonal = families[Family.Tonal]
        val pcen = families[Family.Pcen]
        if (tonal == null || tonal.z < TONAL_Z) add(Lack.Strength)
        if (pcen == null || pcen.z < PCEN_Z) add(Lack.Strength)
        if (tonal != null && tonal.margin < 1.0 || pcen != null && pcen.margin < 1.0) add(Lack.Uniqueness)
    }

    fun corroborationLacks(): Set<Lack> = buildSet {
        val pcen = families[Family.Pcen]
        val onset = families[Family.Onset]
        if (pcen == null || pcen.z < PRIMARY_Z) add(Lack.Strength)
        if (pcen != null && pcen.margin < PRIMARY_MARGIN) add(Lack.Uniqueness)
        if (onset == null || onset.z < ONSET_Z) add(Lack.Onset)
    }

    val score: Double get() = families.values.maxOfOrNull { it.z } ?: 0.0

    enum class Lack { Strength, Uniqueness, Onset }
}

private const val TONAL_Z = 5.0
private const val PCEN_Z = 5.6
internal const val PRIMARY_Z = 7.0
private const val PRIMARY_MARGIN = 1.4
private const val ONSET_Z = 2.0

/** Seconds within which two places are the same. */
internal const val SAME = 0.15

/** Seconds that music and recording have to share. */
internal const val LEAST_OVERLAP = 30.0

private const val PER_METHOD = 4

internal fun overlapOf(offset: Double, video: Double, music: Double): Double =
    if (offset >= 0) maxOf(0.0, minOf(offset + music, video) - offset) else maxOf(0.0, minOf(music + offset, video))

internal fun clustersOf(curves: List<Curve>, video: Double, music: Double): List<Cluster> {
    val candidates = curves.flatMap { curve ->
        val best = curve.peaks.take(PER_METHOD)
        best.map { peak ->
            val rival = best.filter { it != peak }.maxOfOrNull { curve.values[it] }
            Candidate(curve.method, peak, curve.offset(peak), curve.z(peak), rival?.takeIf { it > 0 }?.let { curve.values[peak] / it })
        }
    }.sortedWith(compareBy({ it.offset }, { it.method }, { it.peak }))

    val clusters = ArrayList<Cluster>()
    for (candidate in candidates) {
        val near = clusters.firstOrNull { abs(candidate.offset - it.offset) <= SAME }
        if (near != null) near.add(candidate) else clusters += Cluster(candidate)
    }
    for (cluster in clusters) {
        for (curve in curves.sortedBy { it.method }) {
            val own = cluster.candidates.filter { it.method == curve.method }
            val strongest = own.maxWithOrNull(compareBy({ it.z }, { -it.peak })) ?: continue
            val margin = marginOf(curve, own.map { it.peak }, strongest.peak)
            val before = cluster.families[curve.method.family]
            if (before == null || strongest.z > before.z) {
                cluster.families[curve.method.family] = Support(strongest.z, margin, curve.method, strongest.offset)
            }
        }
        cluster.overlap = overlapOf(cluster.offset, video, music)
    }
    return clusters
}

/** By how much a peak beats the best one that means another place. */
private fun marginOf(curve: Curve, own: List<Int>, peak: Int): Double {
    val here = curve.values[peak]
    val elsewhere = curve.peaks.filter { it !in own }.maxOfOrNull { curve.values[it] }
    return if (elsewhere == null || elsewhere <= 0) (if (here > 0) Double.POSITIVE_INFINITY else 0.0) else here / elsewhere
}

/** Whether another place is as good as this one to all the families that decide. */
internal fun hasRival(cluster: Cluster, deciding: List<Family>, clusters: List<Cluster>): Boolean = clusters.any { other ->
    other !== cluster && abs(other.offset - cluster.offset) > 2 * SAME && deciding.all { family ->
        val theirs = other.families[family]
        theirs != null && theirs.z >= 0.95 * cluster.families.getValue(family).z
    }
}

/** Whether the match is spread over the song, or null if there is nothing to compare. One loud moment in common proves nothing. */
internal fun isSpread(curve: Curve, offset: Double): Boolean? {
    val video = curve.video ?: return null
    val music = curve.music ?: return null
    val shift = round(offset * RATE / HOP).toInt()
    val from = maxOf(0, -shift)
    val to = minOf(music.columns, video.columns - shift)
    if (to <= from) return null
    // One second each.
    val sums = DoubleArray((to - from + PER_SECOND - 1) / PER_SECOND)
    for (row in 0 until music.rows) for (t in from until to) sums[(t - from) / PER_SECOND] += music[row, t].toDouble() * video[row, t + shift]
    val total = sums.sum()
    return total > 0 && sums.max() / total <= 0.25
}

private val PER_SECOND = round(RATE.toDouble() / HOP).toInt()
