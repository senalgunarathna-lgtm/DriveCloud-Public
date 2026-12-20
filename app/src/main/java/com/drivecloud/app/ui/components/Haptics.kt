package com.drivecloud.app.ui.components

import android.os.Build
import android.os.VibrationEffect.Composition
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.drivecloud.app.ui.HapticLevel

val LocalHapticLevel = compositionLocalOf { HapticLevel.FULL }

/** What just happened, so that each kind of thing feels different. */
enum class Feel {
    /** Moving a selection: tabs, chips, pages. */
    TICK,
    /** Pressing something. */
    CLICK,
    /** A menu or dialog springs open. */
    OPEN,
    SWITCH_ON,
    SWITCH_OFF,
    /** Press and hold, or a pull that is far enough. */
    HOLD,
    SUCCESS,
    ERROR,
    /** Something that removes or can't be taken back. */
    HEAVY
}

/** The few that are still felt on "Light". */
private val essential = setOf(Feel.HOLD, Feel.SUCCESS, Feel.ERROR, Feel.HEAVY, Feel.SWITCH_ON, Feel.SWITCH_OFF)

fun View.feel(kind: Feel, level: HapticLevel) {
    if (level == HapticLevel.OFF || level == HapticLevel.LIGHT && kind !in essential) return
    if (Build.VERSION.SDK_INT >= 33 && level == HapticLevel.FULL && Texture.play(context, kind)) return
    val constant = when (kind) {
        Feel.TICK -> HapticFeedbackConstants.CLOCK_TICK
        Feel.CLICK, Feel.OPEN -> HapticFeedbackConstants.VIRTUAL_KEY
        Feel.SWITCH_ON ->
            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.CLOCK_TICK
        Feel.SWITCH_OFF ->
            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.CLOCK_TICK
        Feel.HOLD, Feel.HEAVY -> HapticFeedbackConstants.LONG_PRESS
        Feel.SUCCESS ->
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        Feel.ERROR ->
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
    }
    performHapticFeedback(constant)
}

/** Short patterns made of the motor's own crisp effects. Android scales them with the phone's touch vibration setting. */
@androidx.annotation.RequiresApi(33)
private object Texture {
    private class Beat(val primitive: Int, val strength: Float, val after: Int = 0)

    private val patterns = mapOf(
        Feel.OPEN to listOf(Beat(Composition.PRIMITIVE_LOW_TICK, 0.5f), Beat(Composition.PRIMITIVE_TICK, 0.8f, 28)),
        Feel.SWITCH_ON to listOf(Beat(Composition.PRIMITIVE_TICK, 0.4f), Beat(Composition.PRIMITIVE_CLICK, 0.75f, 38)),
        Feel.SWITCH_OFF to listOf(Beat(Composition.PRIMITIVE_CLICK, 0.55f), Beat(Composition.PRIMITIVE_TICK, 0.35f, 34)),
        Feel.SUCCESS to listOf(Beat(Composition.PRIMITIVE_TICK, 0.6f), Beat(Composition.PRIMITIVE_CLICK, 1f, 70)),
        Feel.HEAVY to listOf(Beat(Composition.PRIMITIVE_CLICK, 1f), Beat(Composition.PRIMITIVE_TICK, 0.5f, 45), Beat(Composition.PRIMITIVE_LOW_TICK, 0.35f, 45))
    )
    private var able: Boolean? = null
    private val touch = android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_TOUCH)

    fun play(context: android.content.Context, kind: Feel): Boolean {
        val beats = patterns[kind] ?: return false
        return runCatching {
            val motor = context.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator ?: return false
            val can = able ?: motor.areAllPrimitivesSupported(
                Composition.PRIMITIVE_TICK, Composition.PRIMITIVE_LOW_TICK, Composition.PRIMITIVE_CLICK
            ).also { able = it }
            if (!can) return false
            val made = android.os.VibrationEffect.startComposition()
            beats.forEach { made.addPrimitive(it.primitive, it.strength, it.after) }
            motor.vibrate(made.compose(), touch)
            true
        }.getOrDefault(false)
    }
}

@Composable
fun rememberFeel(): (Feel) -> Unit {
    val view = LocalView.current
    val level = LocalHapticLevel.current
    return remember(view, level) { { kind: Feel -> view.feel(kind, level) } }
}
