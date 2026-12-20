package com.drivecloud.app.ui.components

import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.drivecloud.app.ui.MotionLevel
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.BgStyle
import com.drivecloud.app.ui.theme.Look
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val TAU = (2 * PI).toFloat()

/**
 * The time every background is drawn from. It only ever runs forward and never starts over, so there
 * is no moment where a loop ends and the picture jumps. Changing the speed, leaving the app or
 * switching tabs carries on from the same point.
 */
object BackdropClock {
    var seconds by mutableFloatStateOf(0f)
        private set
    private var total = 0.0
    private var last = 0L

    /** Moves on by the time since the last call, however many places are calling. */
    fun advance(factor: Float) {
        val now = SystemClock.uptimeMillis()
        // After a pause the picture continues instead of skipping ahead
        val step = if (last == 0L) 0L else (now - last).coerceIn(0, 120)
        last = now
        total += step / 1000.0 * factor
        seconds = total.toFloat()
    }
}

/** Keeps the backgrounds moving while the app is on screen and nothing covers them. */
@Composable
fun BackdropTicker(running: Boolean) {
    val motion = LocalMotion.current
    val speed = Look.bgSpeed
    val owner = LocalLifecycleOwner.current
    val power = LocalContext.current.getSystemService(PowerManager::class.java)
    LaunchedEffect(running, motion, speed, owner) {
        if (!running || motion == MotionLevel.OFF) return@LaunchedEffect
        val factor = speed.factor * if (motion == MotionLevel.REDUCED) 0.5f else 1f
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                BackdropClock.advance(factor)
                // Battery saver still moves, just with fewer frames
                delay(if (power?.isPowerSaveMode == true) 100L else if (factor >= 2f) 33L else 50L)
            }
        }
    }
}

/** The moving picture behind the screens. */
@Composable
fun GlowBackground(modifier: Modifier = Modifier) {
    val style = Look.bgStyle
    if (style == BgStyle.PLAIN) return
    val accent = Accent
    val light = Look.colors.light
    // The clock is read while drawing, so a new frame redraws this layer and rebuilds nothing
    Box(modifier.fillMaxSize().drawBehind { backdrop(style, BackdropClock.seconds, accent, light) })
}

/** A small live picture of one style, for choosing it in Settings. */
@Composable
fun BackdropPreview(style: BgStyle, modifier: Modifier = Modifier) {
    val accent = Accent
    val light = Look.colors.light
    Canvas(modifier.clipToBounds()) { backdrop(style, BackdropClock.seconds, accent, light, strength = 2.2f) }
}

/** A steady pseudo-random number from 0 to 1 for item [i], different for each [salt]. */
private fun pick(i: Int, salt: Float): Float {
    val v = sin(i * 127.1f + salt * 311.7f) * 43758.547f
    return v - kotlin.math.floor(v)
}

/** Where something is on an endless trip from 0 to 1. */
private fun trip(t: Float, perSecond: Float, start: Float): Float {
    val v = t * perSecond + start
    return v - kotlin.math.floor(v)
}

/** Fades in at the start of a trip and out at its end, so nothing pops in or out. */
private fun edge(f: Float): Float = (minOf(f, 1f - f) * 5f).coerceIn(0f, 1f)

private val Violet = Color(0xFF7C5CFF)
private val Sea = Color(0xFF22D3A6)
private val Deep = Color(0xFF3A6E7E)
private val Ember = Color(0xFFFF8A4C)

private fun DrawScope.blob(color: Color, alpha: Float, centre: Offset, radius: Float) = drawCircle(
    Brush.radialGradient(listOf(color.copy(alpha = alpha.coerceIn(0f, 1f)), Color.Transparent), center = centre, radius = radius),
    radius = radius, center = centre
)

/** Draws [style] as it looks [t] seconds in. */
private fun DrawScope.backdrop(style: BgStyle, t: Float, accent: Color, light: Boolean, strength: Float = 1f) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return
    val ink = (if (light) 0.6f else 1f) * strength
    // Sizes are given for a 400-wide screen, so the little previews look like the real thing
    val u = w / 400f
    fun c(color: Color, alpha: Float) = color.copy(alpha = (alpha * ink).coerceIn(0f, 1f))

    when (style) {
        BgStyle.GLOW -> {
            blob(accent, 0.20f * ink, Offset(w * (0.5f + 0.32f * cos(t * 0.5f)), h * (0.22f + 0.10f * sin(t * 0.4f))), w * 0.8f)
            blob(Deep, 0.24f * ink, Offset(w * (0.5f + 0.34f * sin(t * 0.35f)), h * (0.78f + 0.09f * cos(t * 0.3f))), w * 0.75f)
        }

        BgStyle.AURORA -> listOf(accent, Violet, Sea).forEachIndexed { i, hue ->
            val p = t * (0.34f + i * 0.07f) + i * 2.1f
            blob(
                hue, 0.26f * ink,
                Offset(w * (0.5f + 0.45f * sin(p)), h * (0.42f + 0.34f * cos(p * 0.73f + i))), w * 0.9f
            )
        }

        BgStyle.LAVA -> for (i in 0 until 7) {
            val p = t * (0.22f + pick(i, 1f) * 0.22f) + i
            val centre = Offset(w * (0.12f + 0.76f * pick(i, 2f) + 0.10f * sin(p * 1.3f)), h * (0.5f + 0.5f * sin(p)))
            blob(if (i % 3 == 0) Ember else if (i % 3 == 1) accent else Violet, 0.30f * ink, centre, w * (0.26f + 0.16f * pick(i, 3f)))
        }

        BgStyle.WAVES -> for (layer in 0 until 4) {
            val base = h * (0.56f + layer * 0.11f) + h * 0.012f * sin(t * 0.6f + layer)
            val amp = h * (0.020f + layer * 0.007f)
            val way = if (layer % 2 == 0) 1f else -1f
            val path = Path().apply {
                moveTo(0f, h)
                val step = w / 36f
                for (n in 0..36) {
                    val x = n * step
                    lineTo(x, base + amp * sin(x / w * (1.3f + layer * 0.4f) * TAU + way * t * (0.9f + layer * 0.22f)))
                }
                lineTo(w, h)
                close()
            }
            drawPath(path, c(if (layer == 2) Violet else accent, 0.11f - layer * 0.015f))
        }

        BgStyle.FLOW -> for (i in 0 until 4) {
            val f = trip(t, 0.06f, i / 4f)
            val x = w * (-0.8f + 2.6f * f)
            drawRect(
                Brush.linearGradient(
                    listOf(Color.Transparent, c(if (i % 2 == 0) accent else Violet, 0.22f * edge(f)), Color.Transparent),
                    start = Offset(x - w * 0.35f, 0f), end = Offset(x + w * 0.35f, h * 0.35f)
                )
            )
        }

        BgStyle.BUBBLES -> for (i in 0 until 16) {
            val f = trip(t, 0.045f + pick(i, 1f) * 0.06f, pick(i, 2f))
            val r = (9f + 26f * pick(i, 3f)) * u
            val at = Offset(w * pick(i, 4f) + 16f * u * sin(t * 0.9f + i), h + r - (h + 2 * r) * f)
            drawCircle(c(accent, 0.08f), r, at)
            drawCircle(c(accent, 0.28f), r, at, style = Stroke(1.2f * u))
            drawCircle(c(Color.White, 0.25f), r * 0.16f, at - Offset(r * 0.36f, r * 0.36f))
        }

        BgStyle.STARS -> {
            val star = if (light) accent else Color.White
            for (i in 0 until 70) {
                val x = trip(t, 0.002f + 0.004f * pick(i, 5f), pick(i, 1f)) * w
                val glow = 0.3f + 0.7f * (0.5f + 0.5f * sin(t * (0.8f + 1.8f * pick(i, 3f)) + i))
                drawCircle(c(star, 0.6f * glow), (0.7f + 1.5f * pick(i, 4f)) * u, Offset(x, pick(i, 2f) * h))
            }
            // Now and then one falls
            val fall = trip(t, 0.14f, 0f)
            if (fall < 0.16f) {
                val n = (t * 0.14f).toInt()
                val head = Offset(w * (0.2f + 0.7f * pick(n, 8f)) + w * 0.5f * (fall / 0.16f), h * 0.45f * pick(n, 9f) + h * 0.22f * (fall / 0.16f))
                drawLine(
                    Brush.linearGradient(listOf(Color.Transparent, c(star, 0.8f * edge(fall / 0.16f))), head - Offset(70f * u, 60f * u), head),
                    head - Offset(70f * u, 60f * u), head, 1.8f * u, StrokeCap.Round
                )
            }
        }

        BgStyle.FIREFLIES -> for (i in 0 until 22) {
            val a = t * (0.15f + 0.25f * pick(i, 1f)) + i * 1.7f
            val at = Offset(
                w * (pick(i, 2f) + 0.09f * sin(a) + 0.05f * sin(a * 2.3f)),
                h * (pick(i, 3f) + 0.05f * cos(a * 1.4f) + 0.03f * sin(a * 2.9f))
            )
            val glow = (0.5f + 0.5f * sin(t * (0.9f + pick(i, 4f)) + i)).let { it * it }
            blob(if (i % 4 == 0) Ember else accent, 0.45f * glow * ink, at, 20f * u)
            drawCircle(c(Color.White, 0.8f * glow), 1.6f * u, at)
        }

        BgStyle.SNOW -> for (i in 0 until 55) {
            val near = pick(i, 1f)
            val f = trip(t, 0.035f + 0.06f * near, pick(i, 2f))
            val x = pick(i, 3f) * w + (8f + 16f * near) * u * sin(t * (0.5f + near) + i)
            drawCircle(c(if (light) accent else Color.White, 0.2f + 0.35f * near), (1f + 2.4f * near) * u, Offset(x, (h + 20f * u) * f - 10f * u))
        }

        BgStyle.RAIN -> for (i in 0 until 48) {
            val near = pick(i, 1f)
            val f = trip(t, 0.45f + 0.5f * near, pick(i, 2f))
            val x = pick(i, 3f) * (w + 40f * u)
            val y = (h + 60f * u) * f - 30f * u
            val len = (12f + 16f * near) * u
            drawLine(c(accent, 0.14f + 0.2f * near), Offset(x - f * 30f * u, y), Offset(x - f * 30f * u + len * 0.12f, y - len), (0.8f + near) * u, StrokeCap.Round)
        }

        BgStyle.RIPPLE -> listOf(Offset(0.25f, 0.28f), Offset(0.82f, 0.55f), Offset(0.38f, 0.84f)).forEachIndexed { n, at ->
            for (ring in 0 until 3) {
                val f = trip(t, 0.11f, ring / 3f + n * 0.21f)
                drawCircle(c(accent, 0.28f * (1f - f) * (f * 8f).coerceAtMost(1f)), f * w * 0.75f, Offset(at.x * w, at.y * h), style = Stroke(2f * u))
            }
        }

        BgStyle.ORBITS -> {
            val mid = Offset(w * 0.5f, h * 0.42f)
            blob(accent, 0.28f * ink, mid, w * 0.24f)
            for (i in 0 until 5) {
                val r = w * (0.17f + i * 0.13f)
                drawCircle(c(accent, 0.10f), r, mid, style = Stroke(1f * u))
                val a = t * (0.75f - i * 0.11f) * (if (i % 2 == 0) 1f else -1f) + i * 1.3f
                val at = mid + Offset(cos(a) * r, sin(a) * r)
                blob(if (i % 2 == 0) accent else Violet, 0.5f * ink, at, 16f * u)
                drawCircle(c(Color.White, 0.75f), (2.2f + i * 0.4f) * u, at)
            }
        }

        BgStyle.NETWORK -> {
            // Dots that drift about, joined by a line while they are near each other
            val dots = List(24) { i ->
                Offset(
                    w * (pick(i, 1f) + 0.10f * sin(t * (0.16f + 0.2f * pick(i, 3f)) + i)),
                    h * (pick(i, 2f) + 0.06f * cos(t * (0.14f + 0.2f * pick(i, 4f)) + i * 2f))
                )
            }
            val reach = w * 0.34f
            for (a in dots.indices) for (b in a + 1 until dots.size) {
                val d = hypot(dots[a].x - dots[b].x, dots[a].y - dots[b].y)
                if (d < reach) drawLine(c(accent, 0.22f * (1f - d / reach)), dots[a], dots[b], 1f * u)
            }
            dots.forEach { drawCircle(c(accent, 0.5f), 2f * u, it) }
        }

        BgStyle.GRID -> {
            // The floor of an old video game, rolling towards you
            val horizon = h * 0.46f
            blob(Violet, 0.25f * ink, Offset(w / 2, horizon), w * 0.6f)
            for (i in -9..9) drawLine(c(accent, 0.16f), Offset(w / 2 + i * w * 0.035f, horizon), Offset(w / 2 + i * w * 0.32f, h), 1f * u)
            for (i in 0 until 10) {
                val f = trip(t, 0.05f, i / 10f)
                val y = horizon + (h - horizon) * f * f
                drawLine(c(accent, 0.26f * (f * 4f).coerceAtMost(1f)), Offset(0f, y), Offset(w, y), 1f * u)
            }
        }

        BgStyle.PLAIN -> Unit
    }
}

