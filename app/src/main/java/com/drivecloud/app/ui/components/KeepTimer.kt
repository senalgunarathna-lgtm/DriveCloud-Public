package com.drivecloud.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.Bright
import com.drivecloud.app.ui.theme.Muted
import kotlin.math.roundToInt

private val presets = listOf(0 to "Never", 24 to "1 day", 72 to "3 days", 168 to "1 week", 720 to "1 month")

private enum class Unit(val label: String, val hours: Int, val max: Int) {
    HOURS("Hours", 1, 72), DAYS("Days", 24, 90), WEEKS("Weeks", 168, 52), MONTHS("Months", 720, 12)
}

private fun unitOf(hours: Int) = when {
    hours <= 0 -> Unit.DAYS
    hours % 720 == 0 -> Unit.MONTHS
    hours % 168 == 0 -> Unit.WEEKS
    hours % 24 == 0 -> Unit.DAYS
    else -> Unit.HOURS
}

/** "3 days", "2 weeks", "36 hours". */
fun keepLabel(hours: Int): String {
    val unit = unitOf(hours)
    val n = hours / unit.hours
    val name = unit.label.lowercase().removeSuffix("s")
    return "$n $name${if (n == 1) "" else "s"}"
}

/**
 * How long a backed-up photo or video stays on the phone: a preset, or any number of hours, days,
 * weeks or months. 0 means never.
 */
@Composable
fun KeepTimer(hours: Int, onChange: (Int) -> kotlin.Unit) {
    val feel = rememberFeel()
    var custom by remember { mutableStateOf(hours > 0 && presets.none { it.first == hours }) }
    var unit by remember { mutableStateOf(unitOf(hours)) }
    val amount = (hours / unit.hours).coerceIn(1, unit.max)

    Column(Modifier.fillMaxWidth().animateContentSize(spring(0.8f, 380f))) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            presets.forEach { (value, label) ->
                DcFilterChip(
                    selected = !custom && hours == value,
                    onClick = { custom = false; onChange(value) },
                    label = { Text(label) }
                )
            }
            DcFilterChip(
                selected = custom,
                onClick = {
                    custom = true
                    if (hours <= 0) { unit = Unit.DAYS; onChange(14 * 24) }
                },
                label = { Text("Custom") }
            )
        }

        AnimatedVisibility(
            visible = custom,
            enter = expandVertically(spring(0.8f, 380f)) + fadeIn(),
            exit = shrinkVertically(spring(0.8f, 380f)) + fadeOut()
        ) {
            Column(Modifier.padding(top = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Keep for", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.width(10.dp))
                    AnimatedContent(
                        targetState = amount to unit,
                        transitionSpec = {
                            val up = targetState.first > initialState.first
                            (slideInVertically(spring(0.8f, 420f)) { if (up) it / 2 else -it / 2 } + fadeIn()) togetherWith
                                (slideOutVertically(spring(0.8f, 420f)) { if (up) -it / 2 else it / 2 } + fadeOut())
                        },
                        label = "amount"
                    ) { (n, u) ->
                        Text(
                            "$n ${u.label.lowercase().let { if (n == 1) it.removeSuffix("s") else it }}",
                            color = Bright, fontSize = 22.sp, fontWeight = FontWeight.Bold
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Unit.entries.forEach { u ->
                        DcFilterChip(
                            selected = unit == u,
                            onClick = {
                                unit = u
                                onChange(amount.coerceAtMost(u.max) * u.hours)
                            },
                            label = { Text(u.label) }
                        )
                    }
                }
                Slider(
                    value = amount.toFloat(),
                    onValueChange = { v ->
                        val whole = v.roundToInt().coerceIn(1, unit.max)
                        if (whole != amount) {
                            feel(Feel.TICK)
                            onChange(whole * unit.hours)
                        }
                    },
                    valueRange = 1f..unit.max.toFloat(),
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
                )
            }
        }

        Text(
            if (hours == 0) "Photos and videos stay on this phone until you remove them."
            else "After ${keepLabel(hours)} on this phone, a backed-up copy is removed. " +
                "It stays on your drive and can be brought back. Favorites and pictures you chose to keep stay.",
            color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp)
        )
    }
}
