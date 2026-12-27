// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
// Adapted for Rimlight from the example app of MiuiX, which has it from Kyant0/AndroidLiquidGlass (Apache-2.0).
package com.kevinxu.rimlight.ui.main

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.*
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BackdropEffectScope
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.colorControls
import top.yukonga.miuix.kmp.blur.highlight.BloomStroke
import top.yukonga.miuix.kmp.blur.highlight.Highlight
import top.yukonga.miuix.kmp.blur.highlight.LightPosition
import top.yukonga.miuix.kmp.blur.highlight.LightSource
import top.yukonga.miuix.kmp.blur.runtimeShaderEffect
import top.yukonga.miuix.kmp.blur.sensor.rememberDeviceTilt

/** What thick glass does to the things below it: they are a little blurred, more colorful, and bent at the rim. */
internal fun BackdropEffectScope.thickGlass() {
    // The blur takes what it needs from here, and the bar grows by up to 16 dp beyond the rim.
    padding = maxOf(padding, 40.dp.toPx())
    colorControls(saturation = 1.5f)
    blur(4.dp.toPx(), 4.dp.toPx())
    bend(height = 24.dp.toPx(), amount = 24.dp.toPx())
}

/**
 * Bends what is below a capsule within [height] of its rim, by up to [amount]. With [depth] it bulges toward the
 * middle, and [fringe] splits the colors where it bends the most.
 */
internal fun BackdropEffectScope.bend(height: Float, amount: Float, depth: Float = 0f, fringe: Float = 0f) {
    if (height <= 0f || amount <= 0f) return
    padding = maxOf(padding, amount)
    val scale = downscaleFactor.coerceAtLeast(1).toFloat()
    val room = padding / scale
    runtimeShaderEffect(key = "CapsuleLens", shaderString = CAPSULE_LENS, uniformShaderName = "content") {
        setFloatUniform("size", size.width / scale, size.height / scale)
        setFloatUniform("offset", -room, -room)
        setFloatUniform("height", height / scale)
        setFloatUniform("amount", amount / scale)
        setFloatUniform("depth", depth)
        setFloatUniform("fringe", fringe)
    }
}

private const val CAPSULE_LENS = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float height;
uniform float amount;
uniform float depth;
uniform float fringe;

half4 main(float2 coord) {
    float2 middle = size * 0.5;
    float2 p = coord + offset - middle;
    float radius = min(middle.x, middle.y);
    float2 corner = max(abs(p) - (middle - float2(radius)), 0.0);
    float inside = radius - length(corner);
    if (inside >= height) return content.eval(coord);

    float x = 1.0 - max(inside, 0.0) / height;
    float2 outward = sign(p) * normalize(corner);
    float2 shift = -amount * (1.0 - sqrt(1.0 - x * x)) * normalize(outward + depth * normalize(p));
    float2 spot = coord + shift;
    if (fringe == 0.0) return content.eval(spot);

    float2 split = shift * fringe * (p.x * p.y) / (middle.x * middle.y);
    half4 red = content.eval(spot + split);
    half4 orange = content.eval(spot + split * 0.667);
    half4 yellow = content.eval(spot + split * 0.333);
    half4 green = content.eval(spot);
    half4 cyan = content.eval(spot - split * 0.333);
    half4 blue = content.eval(spot - split * 0.667);
    half4 purple = content.eval(spot - split);
    return half4(
        (red.r + orange.r + yellow.r) / 3.5 + purple.r / 7.0,
        orange.g / 7.0 + (yellow.g + green.g + cyan.g) / 3.5,
        (cyan.b + blue.b + purple.b) / 3.0,
        (red.a + orange.a + yellow.a + green.a + cyan.a + blue.a + purple.a) / 7.0
    );
}
"""

/** Two things to look at through the same glass, [above] over [below]. */
@Stable
internal class Stacked(private val below: Backdrop, private val above: Backdrop) : Backdrop {
    override val isCoordinatesDependent get() = below.isCoordinatesDependent || above.isCoordinatesDependent
    override val offsetResidualX get() = below.offsetResidualX
    override val offsetResidualY get() = below.offsetResidualY

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Int,
    ) {
        with(below) { drawBackdrop(density, coordinates, layerBlock, downscaleFactor) }
        with(above) { drawBackdrop(density, coordinates, layerBlock, downscaleFactor) }
    }
}

/**
 * Which way is down on the screen, in radians, for light that stays where it is while the phone is turned.
 * It leaves out small changes: a hand is never still, and each one draws the glass anew.
 */
@Composable
internal fun rememberDown(): State<Float> {
    val tilt = rememberDeviceTilt()
    val down = remember { mutableFloatStateOf(FLAT) }
    LaunchedEffect(tilt) {
        snapshotFlow { tilt.value }.collect {
            // There is no telling on a phone that lies on the table.
            val angle = if (hypot(it.gravityX, it.gravityY) > 0.1f) atan2(it.gravityY, it.gravityX) else FLAT
            val change = abs(angle - down.floatValue)
            if (min(change, 2 * PI.toFloat() - change) > 0.07f) down.floatValue = angle
        }
    }
    return down
}

private const val FLAT = (-PI / 2).toFloat()

/** Light along the rim of glass, coming from the [angle]. */
internal fun shine(angle: Float, alpha: Float) = Highlight(
    width = 1.dp,
    alpha = alpha,
    style = BloomStroke(
        color = Color.White.copy(alpha = 0.12f),
        innerBlurRadius = 2.dp,
        primaryLight = LightSource(LightPosition(0.5f + cos(angle), 0.7f + sin(angle), -0.05f), Color.White, 1f),
        secondaryLight = LightSource(LightPosition(0.5f, 0.8f, -0.5f), Color.White, 0.4f),
        dualPeak = true,
    ),
)
