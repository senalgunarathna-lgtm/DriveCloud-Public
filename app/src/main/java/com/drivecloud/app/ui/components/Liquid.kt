package com.drivecloud.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.unit.dp
import com.drivecloud.app.ui.MotionLevel
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/*
 * "Liquid" touch: every press flexes the control like a drop of glass (squeezed a little more
 * vertically than sideways, springing back with overshoot), lights it from the touch point with a
 * soft glow, and runs one specular highlight across it. One implementation, used by the app-wide
 * indication (every clickable and Material button) and by the custom controls.
 */

private val Glow = Color.White

private class Liquid {
    val flex = Animatable(0f)    // 0 at rest, 1 fully pressed (springs, may overshoot)
    val light = Animatable(0f)   // glow strength
    val sweep = Animatable(0f)   // specular band, 0..1 across the control
    var origin by mutableStateOf(Offset.Unspecified)

    fun ContentDrawScope.render(still: Boolean) {
        val f = if (still) 0f else flex.value
        val sx = 1f - 0.03f * f
        val sy = 1f - 0.05f * f
        scale(sx, sy) { this@render.drawContent() }
        val g = light.value
        if (g <= 0.004f) return
        val w = size.width
        val h = size.height
        val centre = if (origin == Offset.Unspecified) Offset(w / 2, h / 2) else origin
        val radius = max(min(w, h) * 1.1f, 56.dp.toPx())
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Glow.copy(alpha = 0.18f * g), Glow.copy(alpha = 0.06f * g), Color.Transparent),
                center = centre, radius = radius
            ),
            radius = radius, center = centre
        )
        val s = sweep.value
        if (!still && s > 0f && s < 1f) {
            val span = w * 0.55f
            val x = -span + (w + span * 2) * s
            val a = 0.12f * (1f - kotlin.math.abs(s - 0.5f) * 1.2f).coerceIn(0f, 1f)
            drawRect(
                Brush.linearGradient(
                    listOf(Color.Transparent, Glow.copy(alpha = a), Color.Transparent),
                    start = Offset(x, 0f), end = Offset(x + span, h * 0.6f)
                )
            )
        }
    }
}

private class LiquidNode(private val source: InteractionSource) :
    Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val liquid = Liquid()

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> {
                        liquid.origin = i.pressPosition
                        launch { liquid.flex.animateTo(1f, spring(0.55f, 520f)) }
                        launch { liquid.light.animateTo(1f, tween(120)) }
                        launch { liquid.sweep.snapTo(0f); liquid.sweep.animateTo(1f, tween(520)) }
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        launch { liquid.flex.animateTo(0f, spring(0.38f, 300f)) }
                        launch { liquid.light.animateTo(0f, tween(420)) }
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val motion = currentValueOf(LocalMotion)
        with(liquid) { render(still = motion == MotionLevel.OFF) }
    }
}

/** Replaces the grey ripple everywhere: Material buttons, icon buttons, list rows and our own. */
object LiquidIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = LiquidNode(interactionSource)
    override fun equals(other: Any?) = other === LiquidIndication
    override fun hashCode() = 17
}

/** The same flex and glow for controls that track their own press state. */
@Composable
fun Modifier.liquidPress(source: InteractionSource, enabled: Boolean = true): Modifier {
    val pressed by source.collectIsPressedAsState()
    val state = remember { Liquid() }
    val motion = LocalMotion.current
    androidx.compose.runtime.LaunchedEffect(pressed, enabled) {
        if (enabled && pressed) {
            launch { state.flex.animateTo(1f, spring(0.55f, 520f)) }
            launch { state.light.animateTo(1f, tween(120)) }
            launch { state.sweep.snapTo(0f); state.sweep.animateTo(1f, tween(520)) }
        } else {
            launch { state.flex.animateTo(0f, spring(0.38f, 300f)) }
            launch { state.light.animateTo(0f, tween(420)) }
        }
    }
    return this.drawWithContent {
        with(state) { render(motion == MotionLevel.OFF) }
    }
}
