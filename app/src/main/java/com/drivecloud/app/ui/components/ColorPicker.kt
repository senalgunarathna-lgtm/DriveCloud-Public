package com.drivecloud.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.drivecloud.app.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.Bright
import com.drivecloud.app.ui.theme.Muted
import com.drivecloud.app.ui.theme.SurfaceLow

private fun hsv(h: Float, s: Float, v: Float) = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))

private fun hex(c: Color) = "#%06X".format(0xFFFFFF and android.graphics.Color.argb(255, (c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()))

/** Picks any color: drag in the square for shade, along the bar for the hue. */
@Composable
fun ColorPickerDialog(start: Color, onPick: (Color) -> Unit, onDismiss: () -> Unit) {
    val feel = rememberFeel()
    val seed = remember {
        val out = FloatArray(3)
        android.graphics.Color.colorToHSV(android.graphics.Color.argb(255, (start.red * 255).toInt(), (start.green * 255).toInt(), (start.blue * 255).toInt()), out)
        out
    }
    var hue by remember { mutableFloatStateOf(seed[0]) }
    var sat by remember { mutableFloatStateOf(seed[1].coerceAtLeast(0.05f)) }
    var value by remember { mutableFloatStateOf(seed[2].coerceAtLeast(0.2f)) }
    val color = hsv(hue, sat, value)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceLow,
        title = { Text("Pick a color", color = Bright) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Canvas(
                    Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(16.dp))
                        .pointerInput(hue) {
                            detectTapGestures { p ->
                                sat = (p.x / size.width).coerceIn(0f, 1f)
                                value = 1f - (p.y / size.height).coerceIn(0f, 1f)
                                feel(Feel.TICK)
                            }
                        }
                        .pointerInput(hue) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                sat = (change.position.x / size.width).coerceIn(0f, 1f)
                                value = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                            }
                        }
                ) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, hsv(hue, 1f, 1f))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val at = Offset(sat * size.width, (1f - value) * size.height)
                    drawCircle(Color.White, 11.dp.toPx(), at, style = Stroke(3.dp.toPx()))
                    drawCircle(color, 8.dp.toPx(), at)
                }
                Canvas(
                    Modifier.fillMaxWidth().height(30.dp)
                        .pointerInput(Unit) { detectTapGestures { p -> hue = (p.x / size.width).coerceIn(0f, 1f) * 360f; feel(Feel.TICK) } }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                hue = (change.position.x / size.width).coerceIn(0f, 0.999f) * 360f
                            }
                        }
                ) {
                    drawRoundRect(
                        Brush.horizontalGradient((0..6).map { hsv(it * 60f, 1f, 1f) }),
                        topLeft = Offset(0f, size.height * 0.25f), size = Size(size.width, size.height * 0.5f),
                        cornerRadius = CornerRadius(size.height)
                    )
                    val x = hue / 360f * size.width
                    drawCircle(Color.White, size.height / 2, Offset(x, size.height / 2), style = Stroke(3.dp.toPx()))
                    drawCircle(hsv(hue, 1f, 1f), size.height / 2 - 4.dp.toPx(), Offset(x, size.height / 2))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(color))
                    Text(hex(color), color = Bright, fontSize = 16.sp)
                    Spacer(Modifier.weight(1f))
                    Text("Preview", color = color, fontSize = 16.sp)
                }
            }
        },
        confirmButton = { DcTextButton(onClick = { feel(Feel.SUCCESS); onPick(color); onDismiss() }) { Text("Use this color", color = Accent) } },
        dismissButton = { DcTextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } }
    )
}
