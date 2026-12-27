package com.kevinxu.rimlight.scan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** What a page says about one track or about all of them. Whatever could not be read is null. */
data class Score(
    /** In ten thousandths of a percent, so that sums are exact. */
    val rate: Int?,
    val dx: Int?,
)

data class ReadTrack(val score: Score, val title: String?)

/** The result of a competition as read from a photo. A draft: someone has to look at it before it counts. */
class ReadPage(
    /** x and y of each corner of the page in the photo, from the top left on with the clock. */
    val corners: List<Pair<Double, Double>>,
    /** From the top down. Null where no track has been played. */
    val tracks: List<ReadTrack?>,
    val total: Score,
    /** What each track looks like, from the front. */
    val pictures: List<Picture>,
    val totalPicture: Picture,
) {
    val ratesAddUp: Boolean get() = addUp { it.rate }
    val dxAddUp: Boolean get() = addUp { it.dx }

    private fun addUp(value: (Score) -> Int?): Boolean = addUp(tracks.filterNotNull().map { value(it.score) }, value(total))
}

/** Whether all [parts] and the [total] are there, and right. */
internal fun addUp(parts: List<Int?>, total: Int?): Boolean = parts.isNotEmpty() && total != null && null !in parts && parts.sumOf { it!! } == total

/** Reads results. Takes a moment to set up, and some megabytes as long as it is there. */
class PageReader(marks: ByteArray, weights: ByteArray, characters: String, titles: Collection<String>) {
    private val finder = PanelFinder(marks)
    private val text = TextReader(weights, characters)
    private val titles = TitleIndex(titles)

    /** Null if there is no result to be found in the [photo]. */
    suspend fun read(photo: Picture): ReadPage? = withContext(Dispatchers.Default) {
        val panel = finder.find(photo) ?: return@withContext null
        val picture = panel.picture
        coroutineScope {
            val rows = List(panel.slots) { row ->
                val strip = picture.part(0, row * ROW_STEP, PANEL_WIDTH, row * ROW_STEP + ROW_HEIGHT)
                strip to async { if (finder.isFilled(strip)) readRow(strip) else null }
            }
            val bottom = picture.height
            val total = async {
                Fields(
                    rate = picture.part(85, bottom - 237, 1206, bottom - 18),
                    dx = picture.part(1100, bottom - 270, 1233, bottom - 218),
                    tracks = panel.slots,
                ).also { it.read() }
            }
            val tracks = rows.map { it.second.await() }
            val filled = tracks.filterNotNull()
            readAgain(filled.map { it.fields }, total.await())
            ReadPage(panel.corners, tracks.map { it?.run { ReadTrack(fields.score, title) } }, total.await().score, rows.map { it.first }, picture.part(85, bottom - 270, 1233, bottom - 18))
        }
    }

    private class Row(val fields: Fields, val title: String?)

    private suspend fun readRow(strip: Picture): Row = coroutineScope {
        val fields = Fields(rate = strip.part(295, 147, 978, 291), dx = strip.part(1130, 248, 1232, 290), tracks = 1)
        val scores = async { fields.read() }
        // Some versions of the game have a mark for the type of chart before the title.
        val starts = listOf(525, 645)
        val readings = starts.map { async { text.read(strip.part(it, 55, 1225, 100)) } }.awaitAll()
        // A short title can get lost in a line that is mostly empty.
        val title = titles.find(readings)
            ?: titles.find(readings + starts.map { async { text.read(strip.part(it, 55, it + 200, 100).stretched(gray = true)) } }.awaitAll())
        scores.await()
        Row(fields, title)
    }

    /**
     * If a column does not add up, first forgives what comes after a rate, then reads all of it once more, cut out a
     * little differently. Only takes that if it adds up then. Never works out a value from the others, since that would
     * hide a wrong one.
     */
    private suspend fun readAgain(tracks: List<Fields>, total: Fields) = coroutineScope {
        val all = tracks + total
        if (!addUp(tracks.map { it.score.rate }, total.score.rate)) {
            fun take(rates: List<Int?>): Boolean = addUp(rates.dropLast(1), rates.last()).also { isRight ->
                if (isRight) all.forEachIndexed { i, fields -> fields.score = fields.score.copy(rate = rates[i]) }
            }
            take(all.map { it.forgivenRate() }) || take(all.map { async { it.rateAgain() } }.awaitAll())
        }
        if (!addUp(tracks.map { it.score.dx }, total.score.dx)) {
            val dx = all.map { async { it.dxAgain() } }.awaitAll()
            if (addUp(dx.dropLast(1), dx.last())) all.forEachIndexed { i, fields -> fields.score = fields.score.copy(dx = dx[i]) }
        }
    }

    /** Where the two numbers of a row or of the total are. */
    private inner class Fields(private val rate: Picture, private val dx: Picture, private val tracks: Int) {
        var score = Score(null, null)
        private var startsWithDash = false
        private var rateText = ""

        suspend fun read() = coroutineScope {
            val dxText = async { text.read(dx) }
            rateText = text.read(rate)
            startsWithDash = rateText.firstOrNull().let { it == '-' || it == '—' }
            score = Score(rateOf(rateText, tracks), dxOf(dxText.await()))
        }

        fun forgivenRate(): Int? = rateOf(rateText, tracks, forgiving = true)

        fun rateAgain(): Int? {
            // A dash that is not there comes from the left edge.
            val part = if (startsWithDash) rate.part(50, 0, rate.width, rate.height) else rate.part(8, 5, rate.width - 6, rate.height - 2)
            return rateOf(text.read(part), tracks, forgiving = true)
        }

        fun dxAgain(): Int? = dxOf(text.read(dx.stretched(gray = false)))
    }
}

private val Rate = Regex("(0|[1-9][0-9]{0,2})\\.([0-9]{4})(.*)")
private val Dx = Regex("0|[1-9][0-9]{0,4}")

/**
 * Exactly four decimals, and at most 101 % for each of the [tracks]. The large percent sign may look like digits, which is
 * all right if [forgiving]. Only good for a rate that is made sure of in another way.
 */
internal fun rateOf(text: String, tracks: Int, forgiving: Boolean = false): Int? {
    val (whole, decimals, rest) = Rate.matchEntire(text.narrow())?.destructured ?: return null
    if (!forgiving && rest != "" && rest != "%") return null
    return (whole + decimals).toInt().takeIf { it <= 1_010_000 * tracks }
}

internal fun dxOf(text: String): Int? = text.narrow().takeIf { Dx.matches(it) }?.toInt()

/** Digits as wide as Chinese characters are the same ones. */
private fun String.narrow(): String = trim().map { if (it in '！'..'～') it - 0xFEE0 else it }.joinToString("")
