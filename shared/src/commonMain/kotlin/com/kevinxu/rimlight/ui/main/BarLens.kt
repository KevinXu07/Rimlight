// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
// Adapted for Rimlight from the example app of MiuiX, which has it from Kyant0/AndroidLiquidGlass (Apache-2.0).
package com.kevinxu.rimlight.ui.main

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.*
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The piece of glass that marks the selected one of the tabs, from 0 to [last]. It goes along with the pager, hurries
 * ahead of it to a tab that has been tapped, and can be dragged along the bar. It swells while it is pressed.
 */
@Stable
internal class BarLens(private val scope: CoroutineScope, first: Int, private val last: Int) {
    private val place = Animatable(first.toFloat(), 0.001f)
    private val press = Animatable(0f, 0.001f)
    private val stretchX = Animatable(1f, 0.001f)
    private val stretchY = Animatable(1f, 0.001f)
    private val drawn = Animatable(0f, 0.001f)
    private var target = first.toFloat()
    private var release: Job? = null
    private var isHeld = false

    /** Where it is, in tabs. */
    val at: Float get() = place.value

    /** How hard it is pressed, from 0 to 1. */
    val pressed: Float get() = press.value

    /** Unlike [pressed] this only changes when it starts and ends. */
    val isPressed by derivedStateOf { press.value > 0f }

    /** How far a finger has drawn the bar aside, in widths of the bar. */
    val pull: Float get() = drawn.value.coerceIn(-1f, 1f)

    /** It gets longer and flatter the faster it goes. */
    val scaleX: Float get() = stretchX.value / (1f - (speed * 0.75f).coerceIn(-0.2f, 0.2f))
    val scaleY: Float get() = stretchY.value * (1f - (speed * 0.25f).coerceIn(-0.2f, 0.2f))
    private val speed: Float get() = place.velocity / last / 10f

    /** Goes along with the pager, unless a finger has it. A leap to another tab looks as if that had been pressed. */
    fun follow(to: Float) {
        if (isHeld || to == target) return
        val isLeap = abs(to - target) >= 1f
        if (isLeap) swell()
        move(to)
        if (isLeap) settle()
    }

    /**
     * Lets a finger press a tab and slide on to others. It counts where the finger is lifted. [direction] is -1 where
     * the first tab is on the right, and [place] is where the lens belongs without the finger.
     */
    suspend fun PointerInputScope.dragTabs(inset: Float, direction: Int, place: () -> Float, onSelect: (Int) -> Unit) = awaitEachGesture {
        val down = awaitFirstDown()
        val tabWidth = (size.width - 2 * inset) / (last + 1)
        val from = if (direction > 0) down.position.x else size.width - down.position.x
        isHeld = true
        swell()
        move(((from - inset) / tabWidth).toInt().coerceIn(0, last).toFloat())
        val isLifted = drag(down.id) {
            val by = it.positionChange().x
            it.consume()
            move((target + direction * by / tabWidth).coerceIn(0f, last.toFloat()))
            scope.launch(start = CoroutineStart.UNDISPATCHED) { drawn.snapTo(drawn.value + by / size.width) }
        }
        val tab = target.roundToInt()
        isHeld = false
        move(if (isLifted) tab.toFloat() else place())
        settle()
        scope.launch { drawn.animateTo(0f, spring(1f, 300f)) }
        if (isLifted) onSelect(tab)
    }

    private fun move(to: Float) {
        target = to
        scope.launch(start = CoroutineStart.UNDISPATCHED) { place.animateTo(to, spring(1f, 1000f, 0.001f)) }
    }

    private fun swell() {
        release?.cancel()
        shape(press = 1f, scale = 78f / 56f)
    }

    /** Lies down again once it has arrived. */
    private fun settle() {
        release?.cancel()
        release = scope.launch {
            withFrameNanos { }
            snapshotFlow { place.value }.first { abs(it - target) < 0.025f * last }
            shape(press = 0f, scale = 1f)
        }
    }

    private fun shape(press: Float, scale: Float) {
        scope.launch { this@BarLens.press.animateTo(press, spring(1f, 1000f, 0.001f)) }
        scope.launch { stretchX.animateTo(scale, spring(0.6f, 250f, 0.001f)) }
        scope.launch { stretchY.animateTo(scale, spring(0.7f, 250f, 0.001f)) }
    }
}
