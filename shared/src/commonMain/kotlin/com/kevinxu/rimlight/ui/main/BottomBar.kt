package com.kevinxu.rimlight.ui.main

import androidx.compose.animation.core.EaseOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.kevinxu.rimlight.ui.theme.Mai
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/** The main pages, in bar order. */
internal enum class Tab(val title: String) { Home("主页"), Songs("曲库"), Tools("工具"), Settings("设置") }

/**
 * A capsule of thick glass over the page, which [backdrop] has, or a solid one without it. The lens that marks the
 * [selected] tab lies at [place], in tabs from the first, and with it icons fill and empty along with a swipe.
 */
@Composable
internal fun BottomBar(backdrop: LayerBackdrop?, selected: Tab, place: () -> Float, onSelect: (Tab) -> Unit) {
    val scope = rememberCoroutineScope()
    val lens = remember { BarLens(scope, selected.ordinal, Tab.entries.lastIndex) }
    val currentPlace by rememberUpdatedState(place)
    val currentOnSelect by rememberUpdatedState(onSelect)
    LaunchedEffect(lens) { snapshotFlow { currentPlace() }.collect(lens::follow) }

    val p = Mai.palette
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val inset = with(LocalDensity.current) { Inset.toPx() }
    val tint = p.ink.copy(alpha = 0.1f)
    val glass = p.sheet.copy(alpha = 0.55f)
    Box(
        Modifier.fillMaxWidth().padding(bottom = 12.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(76.dp * Tab.entries.size + Inset * 2)
                .height(64.dp)
                .graphicsLayer { translationX = 4.dp.toPx() * lens.pull.sign * EaseOut.transform(abs(lens.pull)) }
                .dropShadow(CircleShape, Shadow(radius = 10.dp, color = Color.Black, alpha = if (p.dark) 0.2f else 0.1f))
                .pointerInput(lens, direction) {
                    with(lens) { dragTabs(inset, direction, { currentPlace() }) { currentOnSelect(Tab.entries[it]) } }
                },
        ) {
            val near = { tab: Tab -> (1f - abs(lens.at - tab.ordinal)).coerceIn(0f, 1f) }
            if (backdrop == null) {
                Box(Modifier.matchParentSize().background(p.sheet, CircleShape))
                Lens(lens, direction, Modifier.background(tint, CircleShape))
                Tabs(near, Modifier.selectableGroup(), selected, onSelect)
            } else {
                val down by rememberDown()
                Tabs(
                    near,
                    Modifier.drawBackdrop(
                        backdrop = backdrop,
                        shape = { CircleShape },
                        effects = { thickGlass() },
                        highlight = { shine(down - PI.toFloat() / 4, 0.75f) },
                        layerBlock = {
                            val grown = 1f + 16.dp.toPx() / size.width.coerceAtLeast(1f) * lens.pressed
                            scaleX = grown
                            scaleY = grown
                        },
                        onDrawSurface = { drawRect(glass) },
                    ).glow(lens, direction).selectableGroup(),
                    selected,
                    onSelect,
                )
                // Never seen itself: it is what the lens shows, which has all icons as if they were selected. It is less
                // high than the bar, so that the lens has a rim to bend.
                val solid = rememberLayerBackdrop()
                Tabs(
                    { 1f },
                    Modifier.clearAndSetSemantics {}.padding(vertical = Inset).alpha(0f).layerBackdrop(solid).drawBackdrop(
                        backdrop = backdrop,
                        shape = { CircleShape },
                        effects = { thickGlass() },
                        onDrawSurface = { drawRect(glass) },
                        enabled = lens.isPressed,
                    ).glow(lens, direction),
                    scale = { 1f + 0.2f * lens.pressed },
                )
                Lens(
                    lens,
                    direction,
                    Modifier.drawBackdrop(
                        backdrop = remember(backdrop, solid) { Stacked(backdrop, solid) },
                        shape = { CircleShape },
                        effects = { bend(10.dp.toPx() * lens.pressed, 14.dp.toPx() * lens.pressed, depth = 1f, fringe = 0.5f) },
                        highlight = { shine(down + PI.toFloat() / 2, lens.pressed) },
                        layerBlock = {
                            scaleX = lens.scaleX
                            scaleY = lens.scaleY
                        },
                        onDrawSurface = {
                            drawRect(tint, alpha = 1f - lens.pressed)
                            drawRect(Color.Black, alpha = 0.03f * lens.pressed)
                        },
                        enabled = lens.isPressed,
                    ).then(
                        // Most of the time it only is a tint, which takes no glass.
                        if (!lens.isPressed) Modifier.background(tint, CircleShape) else Modifier.innerShadow(CircleShape) {
                            radius = 8.dp.toPx() * lens.pressed
                            offset = Offset(0f, radius)
                            color = Color.Black
                            alpha = 0.15f * lens.pressed
                        },
                    ),
                )
            }
        }
    }
}

private val Inset = 4.dp

/** Puts [look] on the tab where the [lens] is. */
@Composable
private fun BoxScope.Lens(lens: BarLens, direction: Int, look: Modifier) {
    Box(Modifier.matchParentSize().padding(Inset)) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(1f / Tab.entries.size)
                .graphicsLayer { translationX = direction * lens.at * size.width }
                .then(look),
        )
    }
}

/** Light that spreads through the bar from where it is pressed. */
private fun Modifier.glow(lens: BarLens, direction: Int) = drawBehind {
    if (lens.pressed == 0f) return@drawBehind
    drawRect(Color.White, alpha = 0.06f * lens.pressed, blendMode = BlendMode.Plus)
    val x = Inset.toPx() + (lens.at + 0.5f) * (size.width - 2 * Inset.toPx()) / Tab.entries.size
    val spot = Brush.radialGradient(
        0.5f to Color.White,
        1f to Color.White.copy(alpha = 0f),
        center = Offset(if (direction > 0) x else size.width - x, size.height / 2),
        radius = size.height * 1.2f,
    )
    drawRect(spot, alpha = 0.12f * lens.pressed, blendMode = BlendMode.Plus)
}

/** All tabs side by side, filled as far as [near] says. Fingers are up to the bar; [onSelect] is for everything else. */
@Composable
private fun Tabs(
    near: (Tab) -> Float,
    modifier: Modifier,
    selected: Tab? = null,
    onSelect: ((Tab) -> Unit)? = null,
    scale: () -> Float = { 1f },
) {
    val p = Mai.palette
    Row(modifier.fillMaxSize().padding(horizontal = Inset)) {
        Tab.entries.forEach { tab ->
            val color = lerp(p.sub, p.ink, near(tab))
            Column(
                Modifier
                    .then(if (onSelect != null) Modifier.tab(tab == selected) { onSelect(tab) } else Modifier)
                    .weight(1f)
                    .fillMaxHeight()
                    .graphicsLayer {
                        scaleX = scale()
                        scaleY = scale()
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
            ) {
                TabIcon(tab, near(tab), color)
                Text(tab.title, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, color = color, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** A tab for screen readers and keyboards. */
private fun Modifier.tab(isSelected: Boolean, onSelect: () -> Unit) = this
    .semantics(mergeDescendants = true) {
        selected = isSelected
        role = Role.Tab
        onClick {
            onSelect()
            true
        }
    }
    .onKeyEvent {
        val isMeant = it.key == Key.Enter || it.key == Key.NumPadEnter || it.key == Key.Spacebar || it.key == Key.DirectionCenter
        if (isMeant && it.type == KeyEventType.KeyUp) onSelect()
        isMeant
    }
    .focusable()

@Composable
private fun TabIcon(tab: Tab, fill: Float, color: Color) {
    Canvas(Modifier.size(24.dp)) { tabIcon(tab, fill, color) }
}

/** Icon that is an outline at [fill] 0 and solid at 1, on a grid of 24 units across all there is to draw on. */
internal fun DrawScope.tabIcon(tab: Tab, fill: Float, color: Color) = scale(size.width / 24f, pivot = Offset.Zero) {
    when (tab) {
        Tab.Home -> house(fill, color)
        Tab.Songs -> disc(fill, color)
        Tab.Tools -> tiles(fill, color)
        Tab.Settings -> sliders(fill, color)
    }
}

private const val LINE = 1.8f

private val House = Path().apply {
    moveTo(12f, 3.9f)
    lineTo(20.1f, 10.5f)
    lineTo(20.1f, 18.1f)
    quadraticTo(20.1f, 20.1f, 18.1f, 20.1f)
    lineTo(5.9f, 20.1f)
    quadraticTo(3.9f, 20.1f, 3.9f, 18.1f)
    lineTo(3.9f, 10.5f)
    close()
}

/** The same with a slot for the doorstep. */
private val SolidHouse = Path().apply {
    fillType = PathFillType.EvenOdd
    addPath(House)
    addRoundRect(RoundRect(8.6f, 15.3f, 15.4f, 15.3f + LINE, CornerRadius(LINE / 2)))
}

/** A house with a line for the doorstep, which the walls leave out once they are solid. */
private fun DrawScope.house(fill: Float, color: Color) {
    drawPath(House, color, style = Stroke(LINE, join = StrokeJoin.Round))
    drawPath(SolidHouse, color, alpha = fill)
    val y = 15.3f + LINE / 2
    drawLine(color, Offset(9.5f, y), Offset(14.5f, y), LINE, StrokeCap.Round, alpha = 1f - fill)
}

/** A record: the outer ring thickens inward until only the hole is left. */
private fun DrawScope.disc(fill: Float, color: Color) {
    val center = Offset(12f, 12f)
    val outer = 9.6f
    val hole = 2.4f
    val width = lerp(LINE, outer - hole, fill)
    drawCircle(color, outer - width / 2, center, style = Stroke(width))
    drawCircle(color, hole + LINE / 2, center, alpha = 1f - fill, style = Stroke(LINE))
}

/** Four tiles, two by two. */
private fun DrawScope.tiles(fill: Float, color: Color) {
    for (x in listOf(3f, 13f)) for (y in listOf(3f, 13f)) {
        val topLeft = Offset(x + LINE / 2, y + LINE / 2)
        val box = Size(8f - LINE, 8f - LINE)
        drawRoundRect(color, topLeft, box, CornerRadius(1.6f), style = Stroke(LINE))
        drawRoundRect(color, topLeft, box, CornerRadius(1.6f), alpha = fill)
    }
}

private fun DrawScope.sliders(fill: Float, color: Color) {
    val knob = 3.4f
    listOf(7f to 15.5f, 17f to 8.5f).forEach { (y, x) ->
        drawLine(color, Offset(3f, y), Offset(x - knob, y), LINE, StrokeCap.Round)
        drawLine(color, Offset(x + knob, y), Offset(21f, y), LINE, StrokeCap.Round)
        drawCircle(color, knob - LINE / 2, Offset(x, y), style = Stroke(LINE))
        drawCircle(color, knob - LINE / 2, Offset(x, y), alpha = fill)
    }
}
