package com.myrgic.stage.ui

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private const val STEPS = 180
private const val PERIOD_MS = 3000
private const val HALF_LIFE_MS = 6000f

/**
 * The trefoil, after `trefoil-mark.js`: a point on the (2,3) orbit, hue locked
 * to its closure, and a trace that fades with the substrate's half-life.
 * It stands still when the device has animations turned off.
 */
@Composable
fun Mark(modifier: Modifier = Modifier) {
    val resolver = LocalContext.current.contentResolver
    val still = remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    if (still) return Trace(modifier) { 0f }
    val head by rememberInfiniteTransition(label = "mark").animateFloat(
        0f, 1f, infiniteRepeatable(tween(PERIOD_MS, easing = LinearEasing)), label = "head",
    )
    Trace(modifier) { head }
}

@Composable
private fun Trace(modifier: Modifier, head: () -> Float) = Canvas(modifier) {
    // In the source the trefoil spans 215 of a 480 square's half, with a stroke of 36.
    val scale = size.minDimension * 215f / 480f
    val width = size.minDimension * 36f / 480f
    fun at(u: Float): Offset {
        val phase = 2 * PI * u
        val r = scale * (2.0 / 3 + cos(3 * phase) / 3)
        return Offset(center.x + (r * cos(2 * phase)).toFloat(), center.y + (r * sin(2 * phase)).toFloat())
    }
    val now = head()
    for (i in STEPS downTo 1) {
        val age = i / STEPS.toFloat()
        val u = now - age
        val alpha = 0.5f.pow(age * PERIOD_MS / HALF_LIFE_MS)
        val hue = ((u % 1f + 1f) % 1f) * 360f
        val solid = Color.hsl(hue, 0.7f, 0.6f)
        // Mixed with the substrate rather than made translucent: segments overlap.
        val mixed = Color(
            Tokens.bg.red + (solid.red - Tokens.bg.red) * alpha,
            Tokens.bg.green + (solid.green - Tokens.bg.green) * alpha,
            Tokens.bg.blue + (solid.blue - Tokens.bg.blue) * alpha,
        )
        drawLine(mixed, at(u), at(u + 1f / STEPS), width, StrokeCap.Round)
    }
}
