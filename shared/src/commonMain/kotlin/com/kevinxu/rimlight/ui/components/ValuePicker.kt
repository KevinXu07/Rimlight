package com.kevinxu.rimlight.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kevinxu.rimlight.ui.theme.Mai
import kotlin.math.roundToInt

private val ThumbSize = 20.dp

/** Picks one value on the same line as a [RangePicker]. The ink begins at [from], which stands for no change. */
@Composable
fun ValuePicker(
    value: Float,
    onValueChange: (Float) -> Unit,
    bounds: ClosedFloatingPointRange<Float>,
    label: String,
    modifier: Modifier = Modifier,
    from: Float = bounds.start,
    /** How the value is read out. */
    format: (Float) -> String,
) {
    val p = Mai.palette
    val change by rememberUpdatedState(onValueChange)
    var isHeld by remember { mutableStateOf(false) }
    val span = bounds.endInclusive - bounds.start
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .pointerInput(bounds) {
                val inset = ThumbSize.toPx() / 2
                fun pick(x: Float) = change(bounds.start + ((x - inset) / (size.width - inset * 2)).coerceIn(0f, 1f) * span)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    isHeld = true
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume(); pick(c.position.x) }
                    if (drag != null) horizontalDrag(drag.id) { it.consume(); pick(it.position.x) }
                    // A tap goes there as well, but not the beginning of a scroll.
                    else if (currentEvent.changes.none { it.isConsumed }) pick(down.position.x)
                    isHeld = false
                }
            }
            .drawBehind {
                val inset = ThumbSize.toPx() / 2
                fun x(v: Float) = inset + (v - bounds.start) / span * (size.width - inset * 2)
                val stroke = 4.dp.toPx()
                drawLine(p.fill, Offset(inset, center.y), Offset(size.width - inset, center.y), stroke, StrokeCap.Round)
                drawLine(p.ink, Offset(x(from), center.y), Offset(x(value), center.y), stroke, StrokeCap.Round)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val track = constraints.maxWidth
        val size by animateDpAsState(if (isHeld) 26.dp else ThumbSize, label = "thumb")
        Box(
            Modifier
                .offset {
                    val thumb = ThumbSize.toPx()
                    IntOffset(((value - bounds.start) / span * (track - thumb) + (thumb - size.toPx()) / 2).roundToInt(), 0)
                }
                .size(size)
                .background(p.ink, CircleShape)
                .semantics {
                    contentDescription = label
                    stateDescription = format(value)
                    progressBarRangeInfo = ProgressBarRangeInfo(value, bounds)
                    setProgress { change(it.coerceIn(bounds)); true }
                },
        )
    }
}
