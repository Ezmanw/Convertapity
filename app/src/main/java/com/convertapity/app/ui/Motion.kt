package com.convertapity.app.ui

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** True when the user turned animations off in system settings (Remove animations / animator scale 0). */
@Composable
fun reducedMotion(): Boolean {
    val ctx = LocalContext.current
    return remember {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/**
 * A clock in seconds that keeps ticking every frame. [speed] scales how fast it advances (changes are smoothed),
 * so things driven by it can speed up while work is running without jumping.
 */
@Composable
fun rememberAmbientClock(speed: Float = 1f): State<Float> {
    val time = remember { mutableFloatStateOf(0f) }
    val smoothSpeed by animateFloatAsState(speed, tween(900), label = "speed")
    val frozen = reducedMotion() || LocalInspectionMode.current
    val currentSpeed = rememberUpdatedFloat(smoothSpeed)
    LaunchedEffect(frozen) {
        if (frozen) return@LaunchedEffect
        var last = withInfiniteAnimationFrameMillis { it }
        while (true) {
            withInfiniteAnimationFrameMillis { now ->
                time.floatValue += (now - last) / 1000f * currentSpeed.floatValue
                last = now
            }
        }
    }
    return time
}

@Composable
private fun rememberUpdatedFloat(v: Float) = remember { mutableFloatStateOf(v) }.also { it.floatValue = v }

private class Blob(
    val morph: Morph,
    /** Position as a fraction of the screen. */
    val x: Float, val y: Float,
    /** Size as a fraction of screen width. */
    val size: Float,
    /** Degrees per second; negative spins the other way. */
    val spin: Float,
    /** Seconds per morph cycle. */
    val morphPeriod: Float,
    val phase: Float,
)

/**
 * Big, soft Material shapes that slowly drift, spin and morph into each other behind the content.
 * Reads the clock only in the draw phase, so it redraws every frame without recomposing anything.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AmbientBackground(modifier: Modifier = Modifier, speed: Float = 1f) {
    val clock = rememberAmbientClock(speed)
    val c = MaterialTheme.colorScheme
    val colors = listOf(c.primaryContainer, c.tertiaryContainer, c.secondaryContainer, c.primaryContainer)
    val blobs = remember {
        listOf(
            Blob(Morph(MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf), 0.92f, 0.06f, 0.78f, 6f, 9f, 0f),
            Blob(Morph(MaterialShapes.Sunny, MaterialShapes.Flower), 0.02f, 0.42f, 0.62f, -4.5f, 11f, 2f),
            Blob(Morph(MaterialShapes.SoftBurst, MaterialShapes.Cookie12Sided), 0.88f, 0.86f, 0.7f, 5f, 13f, 4f),
            Blob(Morph(MaterialShapes.Pentagon, MaterialShapes.Gem), 0.30f, 1.02f, 0.4f, -7f, 8f, 1f),
        )
    }
    val path = remember { Path() }
    Canvas(modifier.fillMaxSize()) {
        val t = clock.value
        blobs.forEachIndexed { i, b ->
            val progress = (sin(2 * PI * (t + b.phase) / b.morphPeriod).toFloat() + 1f) / 2f
            val drift = 18.dp.toPx()
            val center = Offset(
                size.width * b.x + drift * cos(t * 0.21f + i * 1.7f),
                size.height * b.y + drift * sin(t * 0.17f + i * 2.3f),
            )
            drawMorph(path, b.morph, progress, center, size.width * b.size, t * b.spin + i * 40f, colors[i].copy(alpha = 0.55f))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun DrawScope.drawMorph(path: Path, morph: Morph, progress: Float, center: Offset, px: Float, degrees: Float, color: Color) {
    path.rewind()
    morph.toPath(progress, path)
    // Material shape polygons are normalised into a unit square centred on (0.5, 0.5)
    translate(center.x - px / 2, center.y - px / 2) {
        rotate(degrees, pivot = Offset(px / 2, px / 2)) {
            scale(px, px, pivot = Offset.Zero) { drawPath(path, color) }
        }
    }
}

/** App mark: a spinning, gently morphing cookie with the convert arrows. Spins faster while [busy]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpinningLogo(size: Dp = 40.dp, busy: Boolean = false) {
    val clock = rememberAmbientClock(if (busy) 6f else 1f)
    val c = MaterialTheme.colorScheme
    val morph = remember { Morph(MaterialShapes.Cookie12Sided, MaterialShapes.Cookie9Sided) }
    val path = remember { Path() }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val t = clock.value
            val progress = (sin(t * 0.9f) + 1f) / 2f
            drawMorph(path, morph, progress, center, this.size.minDimension, t * 24f, c.primary)
        }
        Icon(Icons.Rounded.Sync, null, Modifier.size(size * 0.5f), tint = c.onPrimary)
    }
}

/** A Material shape that keeps turning; used as a decorative icon backdrop. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpinningShape(color: Color, modifier: Modifier = Modifier, degreesPerSecond: Float = 18f) {
    val clock = rememberAmbientClock()
    val morph = remember { Morph(MaterialShapes.Cookie9Sided, MaterialShapes.Sunny) }
    val path = remember { Path() }
    Canvas(modifier) {
        val t = clock.value
        drawMorph(path, morph, (sin(t * 0.7f) + 1f) / 2f, center, size.minDimension, t * degreesPerSecond, color)
    }
}
