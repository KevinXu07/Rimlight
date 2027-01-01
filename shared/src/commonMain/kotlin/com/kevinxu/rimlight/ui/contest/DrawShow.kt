package com.kevinxu.rimlight.ui.contest

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.kevinxu.rimlight.data.model.SongHit
import com.kevinxu.rimlight.ui.components.*
import com.kevinxu.rimlight.ui.detail.jacketShine
import com.kevinxu.rimlight.ui.theme.Mai
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/*
 * A song for a match that matters is not just drawn. All that can come hang on a wall, and their lights go out one after
 * the other until two are left, face to face. A scale tells the constant, the light goes to and fro between them, and
 * out. Then only the one that was drawn has it.
 */

/** Jackets on the wall, at most. */
internal const val WALL = 20

/** Who is on the wall. Everybody but the [drawn] one and its [rival] goes [out], in this order. All are places in [cells]. */
@Immutable
internal class DrawCast(val cells: List<SongHit>, val drawn: Int, val rival: Int?, val out: List<Int>, val drawnFirst: Boolean, val drawnLeft: Boolean) {
    val hit: SongHit get() = cells[drawn]
    val script = DrawScript(out.size, rival != null)
}

/**
 * The [hit] among others from the [pool] whose jackets are [atHand]. The last one to go is the closest to it in constant,
 * at best with the same one: then even those who know them all cannot tell when the scale stops.
 */
internal fun castOf(hit: SongHit, pool: List<SongHit>, atHand: List<Int>, random: Random = Random): DrawCast {
    fun SongHit.off() = abs(chart.ds - hit.chart.ds)
    val byId = pool.groupBy { it.song.id }
    val others = (atHand.distinct() - hit.song.id).mapNotNull { id -> byId[id]?.minBy { it.off() } }.take(WALL - 1)
    val rival = others.minByOrNull { it.off() }
    val cells = (others + hit).shuffled(random)
    val out = cells.indices.filter { cells[it] != hit && cells[it] != rival }.shuffled(random)
    return DrawCast(cells, cells.indexOf(hit), rival?.let(cells::indexOf), out, random.nextBoolean(), random.nextBoolean())
}

/** What happens when, in seconds from the moment the page goes dark. */
@Immutable
internal class DrawScript(outs: Int, isDuel: Boolean) {
    /** The lights go [off] quickly at first, and more and more slowly. */
    val off: List<Float> = buildList {
        var at = 0.9f
        repeat(outs) { i ->
            add(at)
            at += 0.04f + 0.32f * (i / (outs - 1f).coerceAtLeast(1f)).pow(3)
        }
    }

    /** The last two come together, and the scale tells the constant. */
    val meet = if (outs == 0 && !isDuel) DUSK else (off.lastOrNull() ?: 0.9f) + 0.46f
    val tell = meet + 0.3f

    /** From one to the other, faster and then slower again. */
    val turns: List<Float>

    /** Nobody has the light, and then one does. */
    val dark: Float
    val strike: Float

    init {
        var at = tell + 1.5f
        turns = if (isDuel) TURNS.map { length -> at.also { at += length } } else emptyList()
        dark = at
        strike = dark + 0.56f
    }

    private companion object {
        val TURNS = listOf(0.34f, 0.25f, 0.19f, 0.18f, 0.23f, 0.33f, 0.46f)
    }
}

/** How long it takes to get dark, and from the strike on until all has found its place. */
private const val DUSK = 0.45f
private const val AFTER = 2f

/** Seconds to wait for the jackets. */
private const val PATIENCE = 2.5f

/** An alpha that nobody sees, but that is not left out either. */
private const val BARELY = 0.004f

private val Snap = CubicBezierEasing(0.7f, 0f, 0.12f, 1f)

private fun part(time: Float, from: Float, length: Float) = ((time - from) / length).coerceIn(0f, 1f)
private fun soft(x: Float) = 1f - (1f - x).pow(3)
private fun softer(x: Float) = 1f - (1f - x).pow(5)

@Stable
internal class DrawShow {
    var cast by mutableStateOf<DrawCast?>(null)
        private set

    /** Seconds since it began, or below 0 while everything is made ready. */
    var time by mutableFloatStateOf(-1f)
        private set

    /** How dark the page is, from 0 to 1. It gets dark at once, whatever has yet to arrive. */
    var dusk by mutableFloatStateOf(0f)
        private set

    /** Ids of those whose jackets are there. */
    val arrived = mutableStateSetOf<Int>()
    private var isSkipped = false

    val isUp: Boolean get() = cast != null

    /** Whether there still is something to wait for. */
    val isOpen by derivedStateOf { cast?.let { time < it.script.strike } ?: false }

    /** On to the point of it. */
    fun skip() {
        isSkipped = true
    }

    /** [onBeat] is called whenever the light changes, and [onStrike] once it is on the one that was drawn. */
    suspend fun play(cast: DrawCast, onBeat: () -> Unit, onStrike: () -> Unit) {
        val script = cast.script
        isSkipped = false
        arrived.clear()
        time = -1f
        dusk = 0f
        this.cast = cast
        try {
            // All of it is drawn once out of sight. The first time takes long enough to be seen, and that must not be when it counts.
            repeat(3) { withFrameNanos {} }

            val beats = ArrayDeque(script.off.takeLast(6) + script.turns)
            var last = withFrameNanos { it }
            var waited = 0f
            var now = 0f
            var isStruck = false
            do {
                val frame = withFrameNanos { it }
                // A frame that takes too long holds it up. Nothing may be missed.
                val step = ((frame - last) / 1e9f).coerceAtMost(0.05f)
                last = frame
                dusk = (dusk + step / DUSK).coerceAtMost(1f)
                // One that lights up later than the others would give itself away.
                if (time < 0f && arrived.size < cast.cells.size && waited < PATIENCE) {
                    waited += step
                    continue
                }
                now += step
                if (isSkipped && now < script.strike) {
                    now = script.strike
                    dusk = 1f
                    beats.clear()
                }
                time = now
                if (beats.isNotEmpty() && now >= beats.first()) {
                    beats.removeFirst()
                    onBeat()
                }
                if (!isStruck && now >= script.strike) {
                    isStruck = true
                    onStrike()
                }
            } while (now < script.strike + AFTER)
        } finally {
            this.cast = null
            time = -1f
            dusk = 0f
        }
    }

    /** How far something on the page is back that comes [after] so many seconds. It goes when the page gets dark. */
    fun back(after: Float, length: Float): Float {
        val script = cast?.script ?: return 1f
        return if (dusk < 1f) 1f else part(time, script.strike + after, length)
    }

    /** Whether the constant has arrived where the page has it. */
    val hasLanded by derivedStateOf { back(LANDED, 0.01f) > 0f }
}

/** Seconds from the strike on: the constant sets out, travels, and becomes the label on the page. */
private const val LIFT = 0.06f
private const val FLIGHT = 0.72f
private const val LANDED = LIFT + FLIGHT * 0.86f

/** Letters come up out of the line below them, one after the other, some time after the strike. */
internal fun Modifier.rising(show: DrawShow, layout: () -> TextLayoutResult?): Modifier = drawWithContent {
    val text = layout()
    if (!show.isUp || text == null || show.back(1.7f, 0.1f) >= 1f) return@drawWithContent drawContent()
    val end = text.getLineEnd(text.lineCount - 1, visibleEnd = true)
    val step = min(0.028f, 0.36f / end.coerceAtLeast(1))
    for (i in 0 until end) {
        val up = softer(show.back(0.66f + step * i, 0.6f))
        val box = text.getBoundingBox(i)
        if (up <= 0f || box.width <= 0f) continue
        clipRect(box.left, box.top, box.right, box.bottom) { translate(top = (1f - up) * box.height) { this@drawWithContent.drawContent() } }
    }
}

/** Where everything hangs on a stage of this [size]. */
private class Setting(val size: Size, density: Float, private val cast: DrawCast) {
    val isWide = size.width > size.height

    /** A dp on the screen this was made for. */
    val unit = density * min(size.width / density / (if (isWide) 844f else 390f), size.height / density / (if (isWide) 390f else 844f)).coerceAtMost(1.7f)
    val middle = Offset(size.width / 2, size.height * if (isWide) 0.5f else 0.47f)

    private val count = cast.cells.size
    private val gap = 8 * density
    private val columns = (1..count).maxBy(::sizeIn)
    private val rows = ceil(count / columns.toFloat()).toInt()
    val cell: Float = sizeIn(columns)

    private fun sizeIn(columns: Int): Float {
        val rows = ceil(count / columns.toFloat()).toInt()
        val width = size.width - 2 * unit * if (isWide) 56 else 20
        val height = size.height * if (isWide) 0.86f else 0.62f
        return minOf((width - gap * (columns - 1)) / columns, (height - gap * (rows - 1)) / rows, 190 * unit)
    }

    fun place(index: Int): Offset {
        val row = index / columns
        // The last row need not be full.
        val inRow = min(columns, count - row * columns)
        return middle + Offset(index % columns - (inRow - 1) / 2f, row - (rows - 1) / 2f) * (cell + gap)
    }

    /** 0 for the first one to light up, 1 for the last. */
    fun turn(index: Int) = (index % columns + index / columns) / (columns + rows - 2f).coerceAtLeast(1f)

    // The last two, and between or above them the constant with its scale.
    val large = unit * if (isWide) 196 else 166
    private val away = unit * if (isWide) 238 else 92
    private val level = size.height * if (isWide) 0.45f else 0.5f
    val digits = unit * if (isWide) 84 else 96
    val number = Offset(size.width / 2, if (isWide) level - 16 * unit else size.height * 0.235f)
    val scaleAt = number.y + unit * if (isWide) 62 else 66
    val reach = if (isWide) 122 * unit else min(size.width / 2, 300 * unit)
    val step = unit * if (isWide) 17 else 21

    private val isDrawnLeft = cast.rival?.let { (place(cast.drawn).x - place(it).x) }?.takeIf { it != 0f }?.let { it < 0f } ?: cast.drawnLeft

    fun corner(isDrawn: Boolean) = Offset(size.width / 2 + away * if (isDrawn == isDrawnLeft) -1 else 1, level)
}

/** Where a jacket is, how large, and how much light it has. */
private class Pose(val at: Offset, val size: Float, val light: Float)

private fun DrawShow.pose(index: Int, cast: DrawCast, setting: Setting, spot: Rect): Pose {
    val script = cast.script
    // With nobody to stand face to face with, it would give itself away. There is the constant first, and then the jacket.
    if (cast.rival == null && time < script.strike) return Pose(spot.center, setting.large, 0f)
    val place = setting.place(index)
    // The wall slowly comes closer.
    val near = 1f + 0.07f * part(time, 0.8f, script.meet - 0.8f)
    var at = setting.middle + (place - setting.middle) * near
    var size = setting.cell * near
    var light = soft(part(time, 0.1f + 0.45f * setting.turn(index), 0.4f))
    var pop = lerp(0.86f, 1f, light)
    val together = Snap.transform(part(time, script.meet, 0.8f))
    val isDrawn = index == cast.drawn
    if (!isDrawn && index != cast.rival) {
        val since = time - script.off[cast.out.indexOf(index)]
        if (since > 0f) {
            // A bulb gets brighter once more before it goes.
            val gone = soft(part(since, 0.05f, 0.3f))
            light = lerp(1f, 0.075f, gone)
            pop = lerp(1f + 0.05f * part(since, 0f, 0.05f), 0.95f, gone)
        }
        return Pose(at, size * pop, light * (1f - together))
    }
    val corner = setting.corner(isDrawn)
    at = lerp(at, corner, together)
    size = lerp(size, setting.large, together)
    val turn = script.turns.indexOfLast { time >= it }
    if (turn >= 0) {
        val has = { which: Int -> which < 0 || (which % 2 == 0) == (cast.drawnFirst == isDrawn) }
        val done = soft(part(time, script.turns[turn], 0.13f))
        light = lerp(if (has(turn - 1)) 1f else 0.14f, if (has(turn)) 1f else 0.14f, done)
        pop = lerp(if (turn == 0) 1f else if (has(turn - 1)) 1.045f else 0.965f, if (has(turn)) 1.045f else 0.965f, done)
    }
    val out = soft(part(time, script.dark, 0.18f))
    light *= 1f - out
    pop = lerp(pop, 1f, out)
    if (time >= script.strike && isDrawn) {
        val home = Snap.transform(part(time, script.strike + 0.05f, 0.9f))
        light = soft(part(time, script.strike, 0.16f))
        at = lerp(if (cast.rival == null) spot.center else corner, spot.center, home)
        size = lerp(setting.large, spot.width, home)
    }
    return Pose(at, size * pop, light)
}

/** Lies above the page during the [show]. The jacket ends where the page has it, at [spot], and the constant at [label], both in the window. */
@Composable
internal fun DrawStage(show: DrawShow, spot: () -> Rect, label: () -> Rect) {
    val cast = show.cast ?: return
    val script = cast.script
    val tone = Mai.tone(cast.hit.chart.difficulty)
    val ink = Mai.palette.ink
    val colors = listOfNotNull(cast.drawn, cast.rival).associateWith { index ->
        val shine = jacketShine(cast.cells[index].song)
        remember(shine) { shine?.color?.readableOn(Color.Black) ?: Color.White }
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    // The page comes back in the light of the jacket.
    val dawn = { soft(part(show.time, script.strike + 0.25f, 1.1f)) }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .then(if (show.isOpen) Modifier.clickableNoRipple(show::skip) else Modifier)
            // The page below says the same, and stays.
            .clearAndSetSemantics {},
    ) {
        val setting = remember(constraints, density, cast) { Setting(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()), density.density, cast) }
        val home = { spot().translate(-origin) }
        Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black, alpha = soft(show.dusk) * (1f - dawn())) }

        val jacket = @Composable { index: Int ->
            val song = cast.cells[index].song
            // The last two get larger, and are to be sharp then.
            val full = if (index in colors) maxOf(setting.large, spot().width) else setting.cell
            SongCover(
                song,
                Modifier.size(with(density) { full.toDp() }).graphicsLayer {
                    val pose = show.pose(index, cast, setting, home())
                    val scale = pose.size / size.width
                    scaleX = scale
                    scaleY = scale
                    translationX = pose.at.x - size.width / 2
                    translationY = pose.at.y - size.height / 2
                    alpha = if (show.time < 0f) BARELY else pose.light
                    clip = true
                    shape = RoundedCornerShape(lerp(6.dp.toPx(), 10.dp.toPx(), part(pose.size, setting.cell, 120.dp.toPx())) / scale)
                },
                radius = 0.dp,
                onSettled = { show.arrived += song.id },
            )
        }
        cast.out.forEach { key(cast.cells[it].song.id) { jacket(it) } }
        Canvas(Modifier.fillMaxSize()) {
            val together = part(show.time, script.meet, 0.8f)
            for ((index, color) in colors) {
                val pose = show.pose(index, cast, setting, home())
                val strength = when {
                    show.time < 0f -> BARELY
                    show.time < script.turns.firstOrNull() ?: script.dark -> 0.3f * together
                    else -> 0.5f * pose.light * (1f - dawn())
                }
                if (strength > 0f) drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), pose.at, pose.size * 1.25f), pose.size * 1.25f, pose.at, alpha = strength)
            }
            val turn = script.turns.indexOfLast { show.time >= it }
            val holder = if (turn < 0) null else if ((turn % 2 == 0) == cast.drawnFirst) cast.drawn else cast.rival
            drawScale(show, cast, setting, colors[holder] ?: Color.White)
        }
        Constant(show, cast, setting, tint = { lerp(Color.White, ink, dawn()) }) { label().translate(-origin) }
        colors.keys.reversed().forEach { key(cast.cells[it].song.id) { jacket(it) } }
        Canvas(Modifier.fillMaxSize()) { finish(show.time - script.strike, home(), tone.block) }
    }
}

/** The constant that the scale shows. */
private fun DrawShow.told(cast: DrawCast): Double =
    (cast.hit.chart.ds - 6.3 * (1f - softer(part(time, cast.script.tell, 1.3f)))).coerceAtLeast(1.0)

/** Runs by below the number until it stands at the constant. The mark takes the [color] of the one that has the light. */
private fun DrawScope.drawScale(show: DrawShow, cast: DrawCast, setting: Setting, color: Color) {
    val script = cast.script
    val seen = if (show.time < 0f) BARELY else soft(part(show.time, script.tell, 0.4f)) * (1f - soft(part(show.time, script.dark, 0.25f)))
    if (seen <= 0f) return
    val value = show.told(cast).toFloat() * 10
    val span = setting.reach / setting.step
    for (tick in ceil(value - span).toInt()..floor(value + span).toInt()) {
        if (tick !in 10..150) continue
        val away = (tick - value) / span
        val isWhole = tick % 10 == 0
        val length = setting.unit * if (isWhole) 24 else 14
        val x = setting.number.x + away * setting.reach
        val shade = (if (isWhole) 0.8f else 0.4f) * (1f - abs(away)).coerceAtLeast(0f).pow(0.8f)
        drawLine(Color.White, Offset(x, setting.scaleAt - length / 2), Offset(x, setting.scaleAt + length / 2), 2.5f * setting.unit, alpha = seen * shade)
    }
    val mark = 21 * setting.unit
    drawLine(color, setting.number.copy(y = setting.scaleAt - mark), setting.number.copy(y = setting.scaleAt + mark), 4 * setting.unit, alpha = seen)
}

/** The number itself. It alone stays in the dark, and in the end becomes the label on the page. */
@Composable
private fun Constant(show: DrawShow, cast: DrawCast, setting: Setting, tint: () -> Color, label: () -> Rect) {
    val script = cast.script
    val density = LocalDensity.current
    val text by remember(cast) { derivedStateOf { formatDs(show.told(cast)) } }
    val color by remember(cast) { derivedStateOf(tint) }
    Text(
        text,
        style = Mai.numerals(with(density) { setting.digits.toSp() }, color),
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.graphicsLayer {
            val time = show.time
            val flown = Snap.transform(part(time, script.strike + LIFT, FLIGHT))
            // Once more when it has arrived at the constant, and then slowly as long as there is nothing else.
            val beat = 0.05f * (1f - abs(time - script.tell - 1.2f) / 0.16f).coerceAtLeast(0f)
            val grown = (1f + beat) * (1f + 0.06f * part(time, script.dark, 0.56f) * (1f - flown))
            val scale = lerp(1f, 13.sp.toPx() / setting.digits, flown) * grown
            val at = lerp(setting.number, label().center, flown)
            scaleX = scale
            scaleY = scale
            translationX = at.x - size.width / 2
            translationY = at.y - size.height / 2
            alpha = if (time < 0f) BARELY else soft(part(time, script.tell, 0.4f)) * (1f - part(flown, 0.9f, 0.1f))
        },
    )
}

/** The frame closes around the jacket from below, and light runs across it. [since] the strike. */
private fun DrawScope.finish(since: Float, spot: Rect, color: Color) {
    val closed = Snap.transform(part(since, 0.55f, 0.6f))
    if (closed <= 0f || spot.isEmpty) return
    val width = 3.dp.toPx()
    val edge = spot.deflate(width / 2)
    val round = 10.dp.toPx() - width / 2
    val half = Path().apply {
        moveTo(edge.center.x, edge.bottom)
        lineTo(edge.left + round, edge.bottom)
        arcTo(Rect(edge.left, edge.bottom - 2 * round, edge.left + 2 * round, edge.bottom), 90f, 90f, false)
        lineTo(edge.left, edge.top + round)
        arcTo(Rect(edge.left, edge.top, edge.left + 2 * round, edge.top + 2 * round), 180f, 90f, false)
        lineTo(edge.center.x, edge.top)
    }
    val length = PathMeasure().apply { setPath(half, false) }.length
    val line = Stroke(width, pathEffect = if (closed < 1f) PathEffect.dashPathEffect(floatArrayOf(length * closed, length * 2)) else null)
    drawPath(half, color, style = line)
    scale(-1f, 1f, pivot = spot.center) { drawPath(half, color, style = line) }

    val run = part(since, 0.62f, 0.75f)
    if (run <= 0f || run >= 1f) return
    val x = spot.left + spot.width * lerp(-0.4f, 1.4f, run)
    val reach = spot.width * 0.24f
    val shine = Brush.linearGradient(
        listOf(Color.White.copy(alpha = 0f), Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0f)),
        start = Offset(x - reach, spot.center.y - reach * 0.33f),
        end = Offset(x + reach, spot.center.y + reach * 0.33f),
    )
    drawRoundRect(shine, spot.topLeft, spot.size, CornerRadius(10.dp.toPx()))
}
