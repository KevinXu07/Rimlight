package com.kevinxu.rimlight.scan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

/** Sizes on a panel seen from the front: that of one with two tracks, and what each further track adds. */
internal const val PANEL_WIDTH = 1280
private const val PANEL_HEIGHT = 1005
internal const val ROW_STEP = 285
internal const val ROW_HEIGHT = 306

internal fun panelHeight(slots: Int): Int = PANEL_HEIGHT + ROW_STEP * (slots - 2)

/** The result of a competition as found in a photo. */
internal class Panel(
    val slots: Int,
    /** x and y of each corner in the photo, from the top left on with the clock. */
    val corners: List<Pair<Double, Double>>,
    /** Seen from the front. */
    val picture: Picture,
)

/**
 * Finds the result of a competition in a photo by its two headings, and then exactly by the labels in every row. All it
 * knows is what these look like, from one photo taken from the front: [marks] has their brightness, one after another.
 */
internal class PanelFinder(marks: ByteArray) {
    private val heading: Plane
    private val total: Plane
    private val rowMarks: List<Mark>
    private val totalMarks: List<Mark>

    /** A label and the place of its corner on a panel with two tracks. */
    private class Mark(val left: Int, val top: Int, val patch: Plane)

    init {
        var at = 0
        fun next(width: Int, height: Int) = Plane(width, height, FloatArray(width * height) { (marks[at++].toInt() and 0xFF).toFloat() })
        fun mark(left: Int, top: Int, right: Int, bottom: Int) = Mark(left, top, next(right - left, bottom - top))
        heading = next(277, 80)
        total = next(204, 61)
        rowMarks = listOf(mark(68, 51, 146, 98), mark(357, 117, 458, 153), mark(1010, 250, 1120, 285), mark(890, 208, 968, 286))
        totalMarks = listOf(mark(504, 615, 782, 697), mark(116, 706, 245, 756), mark(948, 740, 1070, 783), mark(1070, 843, 1196, 957))
    }

    /** A heading in the small picture, the width of the panel that it speaks for, and how much it is tilted. */
    private class Heading(val score: Double, val x: Double, val y: Double, val width: Double, val tilt: Int)

    suspend fun find(photo: Picture): Panel? {
        for ((side, widths) in Levels) {
            val scale = side.toDouble() / minOf(photo.width, photo.height)
            val small = photo.shrunk(RED, (photo.width * scale).roundToInt(), (photo.height * scale).roundToInt())
            search(photo, small, scale, widths)?.let { return it }
        }
        return null
    }

    /** Whether there is a result in this row. Tracks that have not been played leave an empty one. */
    fun isFilled(row: Picture): Boolean {
        val green = row.plane(GREEN)
        return rowMarks.count { mark ->
            val patch = mark.patch
            val around = green.part(mark.left - 20, mark.top - 20, mark.left + patch.width + 20, mark.top + patch.height + 20)
            Matcher(around).best(patch).single().score >= MARK_SCORE
        } >= 2
    }

    private suspend fun findHeading(image: Plane, template: Plane, widths: IntProgression): Heading? {
        val matcher = Matcher(image)
        var best: Heading? = null
        for (tilt in Tilts) {
            val turned = if (tilt == 0) template else template.turned(tilt)
            val sizes = widths.map { it to (it * template.height.toDouble() / template.width).roundToInt() }
                .filter { (width, height) -> width <= image.width && height in 1..image.height }
            val found = coroutineScope {
                sizes.chunked(2).map { pair ->
                    async(Dispatchers.Default) { matcher.best(turned.shrunk(pair[0].first, pair[0].second), pair.getOrNull(1)?.let { turned.shrunk(it.first, it.second) }) }
                }.awaitAll().flatten()
            }
            for ((i, match) in found.withIndex()) if (match.score > (best?.score ?: -1.0)) {
                best = Heading(match.score, match.x, match.y, sizes[i].first * HEADING_SPACE / template.width, tilt)
            }
            if (best != null && best.score >= SURE_SCORE) break
        }
        return best?.takeIf { it.score >= HEADING_SCORE }
    }

    private suspend fun search(photo: Picture, small: Plane, scale: Double, widths: IntProgression): Panel? {
        val upper = findHeading(small, heading, widths) ?: return null
        // The second heading is below the first, in a similar size.
        val left = maxOf(0, (upper.x - upper.width * 0.45).toInt())
        val top = maxOf(0, (upper.y + upper.width * 0.32).toInt())
        val right = minOf(upper.x + upper.width * 0.45, small.width.toDouble()).toInt()
        val bottom = minOf(upper.y + upper.width * 1.35, small.height.toDouble()).toInt()
        if (left >= right || top >= bottom) return null
        val expected = upper.width * total.width / HEADING_SPACE
        val lower = findHeading(small.part(left, top, right, bottom), total, (expected * 0.8).roundToInt()..(expected * 1.24).roundToInt() step 2) ?: return null

        // From here on in the photo itself.
        val ux = upper.x / scale
        val uy = upper.y / scale
        val lx = (lower.x + left) / scale
        val ly = (lower.y + top) / scale
        val upperWidth = upper.width / scale
        val lowerWidth = lower.width / scale
        if (upperWidth / lowerWidth !in 0.7..1.4 || abs(lx - ux) >= upperWidth * 0.35) return null
        val distance = (ly - uy) * 2 * PANEL_WIDTH / (upperWidth + lowerWidth)
        return (2..4).filter { abs(distance - (707 + (it - 2) * ROW_STEP)) < 195 }
            .mapNotNull { slots -> candidate(photo, Line(ux, uy, upperWidth, upper.tilt), Line(lx, ly, lowerWidth, lower.tilt), slots) }
            // The first of those that are equally good.
            .maxByOrNull { it.second }?.first
    }

    /** One that goes across the whole panel, through a heading. */
    private class Line(val x: Double, val y: Double, width: Double, tilt: Int) {
        val dx = width / 2
        val dy = -tan(tilt * PI / 180) * dx
    }

    /** The panel if it has this many [slots], and how many of its marks are where they should be. */
    private suspend fun candidate(photo: Picture, upper: Line, lower: Line, slots: Int): Pair<Panel, Int>? {
        val further = ROW_STEP * (slots - 2)
        val width = PANEL_WIDTH.toDouble()
        val height = panelHeight(slots)
        val lowerY = 656.0 + further
        val rough = Projection.between(
            from = doubleArrayOf(0.0, UPPER_Y, width, UPPER_Y, width, lowerY, 0.0, lowerY),
            to = doubleArrayOf(
                upper.x - upper.dx, upper.y - upper.dy, upper.x + upper.dx, upper.y + upper.dy,
                lower.x + lower.dx, lower.y + lower.dy, lower.x - lower.dx, lower.y - lower.dy,
            ),
        ) ?: return null
        val green = photo.seenThrough(rough, PANEL_WIDTH, height).plane(GREEN)

        val marks = (0 until slots).flatMap { row -> rowMarks.map { it to ROW_STEP * row } } + totalMarks.map { it to further }
        val found = coroutineScope {
            marks.map { (mark, offset) ->
                async(Dispatchers.Default) {
                    val patch = mark.patch
                    val left = maxOf(0, mark.left - REACH)
                    val top = maxOf(0, mark.top + offset - REACH)
                    val right = minOf(PANEL_WIDTH, mark.left + patch.width + REACH)
                    val bottom = minOf(height, mark.top + patch.height + offset + REACH)
                    val match = Matcher(green.part(left, top, right, bottom)).best(patch).single()
                    if (match.score < MARK_SCORE) return@async null
                    val x = left + match.x
                    val y = top + match.y
                    Pair4(rough.x(x, y), rough.y(x, y), mark.left + patch.width / 2.0, mark.top + offset + patch.height / 2.0)
                }
            }.awaitAll().filterNotNull()
        }
        val pairs = listOf(Pair4(upper.x, upper.y, HEADING_X, UPPER_Y), Pair4(lower.x, lower.y, HEADING_X, lowerY)) + found
        if (pairs.size < LEAST_MARKS) return null
        val fit = fit(pairs, tolerance = 12.0) ?: return null
        val support = fit.agrees.count { it }
        if (support < LEAST_MARKS || !fit.agrees[0] || !fit.agrees[1]) return null

        val toPhoto = fit.projection.inverse() ?: return null
        val outline = listOf(0.0 to 0.0, width to 0.0, width to height.toDouble(), 0.0 to height.toDouble())
        val corners = outline.map { (x, y) -> toPhoto.x(x, y) to toPhoto.y(x, y) }
        // Seen from behind, or far from where the headings had put it.
        if (area(corners) <= 0) return null
        for ((x, y) in outline) {
            val px = rough.x(x, y)
            val py = rough.y(x, y)
            val dx = fit.projection.x(px, py) - x
            val dy = fit.projection.y(px, py) - y
            if (!(sqrt(dx * dx + dy * dy) <= 160)) return null
        }
        return Panel(slots, corners, photo.seenThrough(toPhoto, PANEL_WIDTH, height)) to support
    }

    private fun area(corners: List<Pair<Double, Double>>): Double = corners.indices.sumOf { i ->
        val (ax, ay) = corners[i]
        val (bx, by) = corners[(i + 1) % corners.size]
        (ax * by - ay * bx) / 2
    }

    private companion object {
        /** How long the short side of the photo is made, and the widths in which the heading is looked for then. */
        val Levels = listOf(360 to (41 until 114 step 2), 540 to (34 until 65 step 2))
        val Tilts = intArrayOf(0, 5, -5, 9, -9)
        const val HEADING_SCORE = 0.48
        const val SURE_SCORE = 0.72
        const val MARK_SCORE = 0.53
        const val LEAST_MARKS = 7

        /** How far from its place a mark is looked for. */
        const val REACH = 65

        /** The width of the panel in the photo that the headings were taken from. */
        const val HEADING_SPACE = 935.0

        /** The middle of the headings, and the height of the upper one, which is above the panel. */
        const val HEADING_X = 643.0
        const val UPPER_Y = -51.0
    }
}
