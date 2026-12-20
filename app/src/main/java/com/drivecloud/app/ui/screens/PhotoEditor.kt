package com.drivecloud.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import com.drivecloud.app.ui.components.GlassHost
import com.drivecloud.app.ui.components.GlassMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.drivecloud.app.ui.CloudViewModel
import com.drivecloud.app.ui.components.Feel
import com.drivecloud.app.ui.components.MorphingLoader
import com.drivecloud.app.ui.components.rememberFeel
import com.drivecloud.app.ui.components.upright
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private val Gold = Color(0xFFFFB31A)
private val Bench = Color(0xFF111112)
private val Button = Color(0xFF2B2B2D)
private val Grey = Color(0xFF9A9AA0)

/** One line drawn by finger, in parts of the picture so that it fits any size of it. */
private data class Line(val color: Int, val width: Float, val points: List<Offset>)

/** Everything done to the picture. Nothing is applied until it is saved, so every step can be undone. */
private data class Edit(
    val quarter: Int = 0,
    val flip: Boolean = false,
    val ratio: Float? = null,
    val shift: Offset = Offset.Zero,
    val light: Float = 0f,
    val contrast: Float = 0f,
    val color: Float = 0f,
    val warmth: Float = 0f,
    val fade: Float = 0f,
    val style: Style = Style.NONE,
    val lines: List<Line> = emptyList()
)

private fun gray(amount: Float): ColorMatrix = ColorMatrix().apply { setToSaturation(1f - amount) }

private fun tone(r: Float, g: Float, b: Float, contrast: Float = 1f, lift: Float = 0f): ColorMatrix {
    val o = 128f * (1f - contrast) + lift
    return ColorMatrix(floatArrayOf(r * contrast, 0f, 0f, 0f, o, 0f, g * contrast, 0f, 0f, o, 0f, 0f, b * contrast, 0f, o, 0f, 0f, 0f, 1f, 0f))
}

/** Both in one: first [first], then this. */
private infix fun ColorMatrix.after(first: ColorMatrix): ColorMatrix {
    val a = values
    val b = first.values
    val out = FloatArray(20)
    for (row in 0 until 4) for (col in 0 until 5) {
        var v = if (col == 4) a[row * 5 + 4] else 0f
        for (k in 0 until 4) v += a[row * 5 + k] * b[k * 5 + col]
        out[row * 5 + col] = v
    }
    return ColorMatrix(out)
}

private enum class Style(val label: String, val matrix: ColorMatrix) {
    NONE("Original", ColorMatrix()),
    VIVID("Vivid", tone(1f, 1f, 1f, 1.12f) after gray(-0.35f)),
    WARM("Warm", tone(1.08f, 1.01f, 0.88f, 1.03f)),
    COOL("Cool", tone(0.92f, 1f, 1.1f, 1.03f)),
    FILM("Film", tone(1.04f, 1f, 0.94f, 0.88f, 10f) after gray(0.18f)),
    DUSK("Dusk", tone(1.1f, 0.94f, 1.06f, 1.05f) after gray(0.1f)),
    MONO("Mono", gray(1f)),
    NOIR("Noir", tone(1f, 1f, 1f, 1.4f, -8f) after gray(1f)),
    SEPIA("Sepia", tone(1.12f, 0.98f, 0.78f, 0.95f) after gray(1f))
}

private val Edit.matrix: ColorMatrix
    get() = tone(1f + warmth * 0.18f, 1f, 1f - warmth * 0.18f, (1f + contrast * 0.5f) * (1f - fade * 0.3f), light * 70f + fade * 24f) after
        gray(-color) after style.matrix

private val Edit.plain: Boolean get() = this == Edit()

/** Turned, mirrored and cropped, but with its own colors. */
private fun shape(src: Bitmap, e: Edit): Bitmap {
    var out = src
    if (e.quarter % 4 != 0 || e.flip) {
        out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply {
            postRotate(e.quarter * 90f)
            if (e.flip) postScale(-1f, 1f)
        }, true)
    }
    val ratio = e.ratio ?: return out
    var w = out.width
    var h = out.height
    if (w.toFloat() / h > ratio) w = (h * ratio).toInt() else h = (w / ratio).toInt()
    w = w.coerceIn(1, out.width)
    h = h.coerceIn(1, out.height)
    val x = ((out.width - w) / 2f * (1f + e.shift.x.coerceIn(-1f, 1f))).toInt().coerceIn(0, out.width - w)
    val y = ((out.height - h) / 2f * (1f + e.shift.y.coerceIn(-1f, 1f))).toInt().coerceIn(0, out.height - h)
    return Bitmap.createBitmap(out, x, y, w, h)
}

/** The finished picture: shape, colors, then what was drawn on it. */
private fun finish(src: Bitmap, e: Edit): Bitmap {
    val shaped = shape(src, e)
    val out = Bitmap.createBitmap(shaped.width, shaped.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawBitmap(shaped, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(e.matrix.values) })
    val w = out.width.toFloat()
    val h = out.height.toFloat()
    e.lines.forEach { line ->
        val path = Path()
        line.points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x * w, p.y * h) else path.lineTo(p.x * w, p.y * h) }
        if (line.points.size == 1) path.lineTo(line.points[0].x * w + 0.1f, line.points[0].y * h)
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = line.color
            style = Paint.Style.STROKE
            strokeWidth = line.width * w
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        })
    }
    return out
}

/** Looks at how dark, flat and colorful the picture is and evens it out. */
private fun auto(src: Bitmap, e: Edit): Edit {
    val small = Bitmap.createScaledBitmap(src, 48, 48, true)
    val px = IntArray(48 * 48).also { small.getPixels(it, 0, 48, 0, 0, 48, 48) }
    val lum = px.map { (0.299f * (it shr 16 and 255) + 0.587f * (it shr 8 and 255) + 0.114f * (it and 255)) }.sorted()
    val low = lum[lum.size / 20]
    val high = lum[lum.size * 19 / 20]
    val mid = lum[lum.size / 2]
    return e.copy(
        light = ((118f - mid) / 70f * 0.45f).coerceIn(-0.35f, 0.5f),
        contrast = ((190f - (high - low)) / 190f * 0.6f).coerceIn(-0.1f, 0.4f),
        color = 0.12f
    )
}

private enum class Tool(val label: String, val icon: ImageVector) {
    CROP("Crop", Icons.Default.Crop), ADJUST("Adjust", Icons.Default.Tune), STYLE("Style", Icons.Default.FilterVintage), MARK("Markup", Icons.Default.Draw)
}

private enum class Dial(val label: String, val icon: ImageVector) {
    LIGHT("Light", Icons.Default.WbSunny), CONTRAST("Contrast", Icons.Default.Contrast), COLOR("Color", Icons.Default.Palette),
    WARMTH("Warmth", Icons.Default.Thermostat), FADE("Fade", Icons.Default.Gradient)
}

/** Crop, adjust, style and draw on a picture. Saved as a copy, or over the original with the old one kept in its history. */
@Composable
fun PhotoEditor(vm: CloudViewModel, path: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val feel = rememberFeel()
    val scope = rememberCoroutineScope()
    var big by remember { mutableStateOf<Bitmap?>(null) }
    var small by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(Edit()) }
    val before = remember { mutableStateListOf<Edit>() }
    val after = remember { mutableStateListOf<Edit>() }
    var tool by remember { mutableStateOf(Tool.ADJUST) }
    var dial by remember { mutableStateOf(Dial.LIGHT) }
    var ink by remember { mutableStateOf(Color(0xFFFF3B30)) }
    var nib by remember { mutableFloatStateOf(0.012f) }
    var drawing by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var comparing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveMenu by remember { mutableStateOf(false) }

    fun remember() {
        before.add(edit)
        if (before.size > 60) before.removeAt(0)
        after.clear()
    }
    fun change(next: Edit) {
        if (next == edit) return
        remember()
        edit = next
    }

    LaunchedEffect(path) {
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = vm.fullImageAt(path)!!
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 4096) sample *= 2
                val read = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })!!
                // Phones store a turn instead of turning the picture; without this the copy came out sideways
                val full = upright(read, bytes)
                val k = 1200f / maxOf(full.width, full.height)
                small = if (k < 1f) Bitmap.createScaledBitmap(full, (full.width * k).toInt(), (full.height * k).toInt(), true) else full
                big = full
            }.onFailure { failed = true }
        }
    }

    val shown = remember(small, edit.quarter, edit.flip, edit.ratio, edit.shift) { small?.let { shape(it, edit) } }
    val name = path.substringAfterLast('/')
    val ext = name.substringAfterLast('.', "").lowercase()
    // Only these can be written back in their own format
    val canReplace = ext in setOf("jpg", "jpeg", "png")

    fun save(replace: Boolean) {
        saving = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val png = ext == "png"
                    val dir = File(context.cacheDir, "share").apply { mkdirs() }
                    val file = if (replace) File(dir, name) else File(dir, "${name.substringBeforeLast('.')} (edited)." + if (png) "png" else "jpg")
                    file.outputStream().use {
                        finish(big!!, edit).compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it)
                    }
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                    val folder = path.substringBeforeLast('/', "")
                    if (replace) vm.replaceOriginal(uri, folder) else vm.uploadTo(listOf(uri), folder)
                }.isSuccess
            }
            feel(if (ok) Feel.SUCCESS else Feel.ERROR)
            vm.showToast(
                if (!ok) "Couldn't save that"
                else if (replace) "Replacing the original. The old one stays in its history" else "Saving the copy next to the original"
            )
            if (ok) onDismiss() else saving = false
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        GlassHost {
        Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("Cancel", Button, Color.White, true) { onDismiss() }
                Text(name, color = Grey, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
                Box {
                    val ready = big != null && !saving && !edit.plain
                    Pill(if (saving) "Saving…" else "Save", Gold, Color.Black, ready) { if (canReplace) saveMenu = true else save(false) }
                    GlassMenu(saveMenu, { saveMenu = false }) {
                        item("Save a copy", Icons.Default.FileCopy) { save(false) }
                        item("Replace the original", Icons.Default.History) { save(true) }
                    }
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                val picture = if (comparing) small else shown
                when {
                    picture != null -> Image(
                        picture.asImageBitmap(), contentDescription = "The picture being edited", contentScale = ContentScale.Fit,
                        colorFilter = if (comparing) null else ColorFilter.colorMatrix(edit.matrix),
                        modifier = Modifier
                            .aspectRatio(picture.width.toFloat() / picture.height)
                            .drawWithContent {
                                drawContent()
                                if (!comparing) (edit.lines + if (drawing.isEmpty()) emptyList() else listOf(Line(ink.toArgb(), nib, drawing))).forEach { line ->
                                    val p = androidx.compose.ui.graphics.Path()
                                    line.points.forEachIndexed { i, o ->
                                        if (i == 0) p.moveTo(o.x * size.width, o.y * size.height) else p.lineTo(o.x * size.width, o.y * size.height)
                                    }
                                    if (line.points.size == 1) p.lineTo(line.points[0].x * size.width + 0.1f, line.points[0].y * size.height)
                                    drawPath(p, Color(line.color), style = Stroke(line.width * size.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }
                            }
                            .pointerInput(tool, edit.ratio != null) {
                                if (tool == Tool.MARK) detectDragGestures(
                                    onDragStart = { at -> drawing = listOf(Offset(at.x / size.width, at.y / size.height)) },
                                    onDragCancel = { drawing = emptyList() },
                                    onDragEnd = {
                                        change(edit.copy(lines = edit.lines + Line(ink.toArgb(), nib, drawing)))
                                        drawing = emptyList()
                                    }
                                ) { finger, _ ->
                                    finger.consume()
                                    drawing = drawing + Offset((finger.position.x / size.width).coerceIn(0f, 1f), (finger.position.y / size.height).coerceIn(0f, 1f))
                                }
                                else if (tool == Tool.CROP && edit.ratio != null) detectDragGestures(onDragStart = { remember() }) { finger, d ->
                                    finger.consume()
                                    edit = edit.copy(
                                        shift = Offset(
                                            (edit.shift.x - d.x / (size.width / 2f)).coerceIn(-1f, 1f),
                                            (edit.shift.y - d.y / (size.height / 2f)).coerceIn(-1f, 1f)
                                        )
                                    )
                                }
                            }
                    )
                    failed -> Text("Couldn't open this picture", color = Grey)
                    else -> MorphingLoader()
                }
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Small(Icons.AutoMirrored.Filled.Undo, "Undo", before.isNotEmpty()) { after.add(edit); edit = before.removeAt(before.lastIndex) }
                Small(Icons.AutoMirrored.Filled.Redo, "Redo", after.isNotEmpty()) { before.add(edit); edit = after.removeAt(after.lastIndex) }
                Spacer(Modifier.weight(1f))
                // Held down, it shows the picture as it was
                Box(
                    Modifier.size(44.dp).clip(CircleShape).pointerInput(Unit) {
                        detectTapGestures(onPress = { feel(Feel.CLICK); comparing = true; tryAwaitRelease(); comparing = false })
                    },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Compare, "Hold to compare", tint = if (edit.plain) Grey.copy(alpha = 0.4f) else Color.White, modifier = Modifier.size(24.dp)) }
            }

            Column(Modifier.fillMaxWidth().background(Bench).padding(top = 14.dp, bottom = 12.dp)) {
                AnimatedContent(
                    tool, label = "tool", modifier = Modifier.fillMaxWidth().height(142.dp),
                    transitionSpec = { fadeIn() togetherWith fadeOut() }
                ) { now ->
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        when (now) {
                            Tool.CROP -> {
                                Strip {
                                    Knob(Icons.Default.RotateLeft, "Left") { change(edit.copy(quarter = (edit.quarter + 3) % 4)) }
                                    Knob(Icons.Default.RotateRight, "Right") { change(edit.copy(quarter = (edit.quarter + 1) % 4)) }
                                    Knob(Icons.Default.Flip, "Mirror", on = edit.flip) { change(edit.copy(flip = !edit.flip)) }
                                    listOf<Pair<String, Float?>>(
                                        "Free" to null, "1:1" to 1f, "4:3" to 4f / 3f, "3:4" to 3f / 4f, "16:9" to 16f / 9f, "9:16" to 9f / 16f
                                    ).forEach { (label, r) ->
                                        Knob(null, if (r == null) "Whole" else label, on = edit.ratio == r, mark = if (r == null) "□" else label) {
                                            change(edit.copy(ratio = r, shift = Offset.Zero))
                                        }
                                    }
                                }
                                Text(if (edit.ratio != null) "Drag the picture to move the crop" else " ", color = Grey, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                            }

                            Tool.ADJUST -> {
                                fun get(d: Dial) = when (d) {
                                    Dial.LIGHT -> edit.light; Dial.CONTRAST -> edit.contrast; Dial.COLOR -> edit.color
                                    Dial.WARMTH -> edit.warmth; Dial.FADE -> edit.fade
                                }
                                Strip {
                                    Knob(Icons.Default.AutoFixHigh, "Auto") { small?.let { change(auto(it, edit)) } }
                                    Dial.entries.forEach { d ->
                                        val v = (get(d) * 100).roundToInt()
                                        Knob(d.icon, if (v == 0) d.label else "${if (v > 0) "+" else ""}$v", on = dial == d) { dial = d }
                                    }
                                }
                                var started by remember { mutableStateOf(false) }
                                val value = get(dial)
                                CentreSlider(
                                    value, if (dial == Dial.FADE) 0f else -1f,
                                    onChange = { raw ->
                                        // One step to undo for the whole drag, and a notch at zero
                                        if (!started) { started = true; remember() }
                                        val v = if (kotlin.math.abs(raw) < 0.04f) 0f else raw
                                        if ((v == 0f) != (value == 0f)) feel(Feel.CLICK)
                                        else if ((v * 20).roundToInt() != (value * 20).roundToInt()) feel(Feel.TICK)
                                        edit = when (dial) {
                                            Dial.LIGHT -> edit.copy(light = v); Dial.CONTRAST -> edit.copy(contrast = v); Dial.COLOR -> edit.copy(color = v)
                                            Dial.WARMTH -> edit.copy(warmth = v); Dial.FADE -> edit.copy(fade = v)
                                        }
                                    },
                                    onDone = { started = false }
                                )
                            }

                            Tool.STYLE -> {
                                val sample = remember(shown) { shown?.let { b -> Bitmap.createScaledBitmap(b, 120, (120f * b.height / b.width).toInt().coerceIn(1, 360), true).asImageBitmap() } }
                                Strip {
                                    Style.entries.forEach { s ->
                                        Column(
                                            Modifier.clickable { feel(Feel.TICK); change(edit.copy(style = s)) },
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            val on = edit.style == s
                                            Box(
                                                Modifier.size(68.dp, 84.dp).clip(RoundedCornerShape(14.dp)).background(Button)
                                                    .border(2.dp, if (on) Gold else Color.Transparent, RoundedCornerShape(14.dp))
                                            ) {
                                                if (sample != null) Image(sample, null, contentScale = ContentScale.Crop, colorFilter = ColorFilter.colorMatrix(s.matrix), modifier = Modifier.fillMaxSize().padding(if (on) 4.dp else 0.dp).clip(RoundedCornerShape(11.dp)))
                                            }
                                            Spacer(Modifier.height(7.dp))
                                            Text(s.label, color = if (on) Gold else Grey, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }

                            Tool.MARK -> {
                                Strip {
                                    listOf(0xFFFF3B30, 0xFFFFB31A, 0xFFFFE34D, 0xFF34C759, 0xFF2F8CFF, 0xFFB277FF, 0xFFFFFFFF, 0xFF000000).forEach { c ->
                                        val col = Color(c)
                                        val on = ink == col
                                        Box(
                                            Modifier.size(40.dp).clip(CircleShape).border(2.5.dp, if (on) Gold else Color.Transparent, CircleShape).padding(5.dp)
                                                .clip(CircleShape).background(col).border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                                                .clickable { feel(Feel.TICK); ink = col }
                                        )
                                    }
                                }
                                Slider(
                                    value = nib, onValueChange = { nib = it }, valueRange = 0.004f..0.06f, modifier = Modifier.padding(horizontal = 34.dp),
                                    colors = SliderDefaults.colors(thumbColor = ink, activeTrackColor = ink, inactiveTrackColor = Button)
                                )
                                Text("Draw on the picture with your finger", color = Grey, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Tools(tool) { tool = it }
            }
        }
        }
    }
}

/** Fills from zero towards the thumb, so more and less look different. [low] is the left end; the right is 1. */
@Composable
private fun CentreSlider(value: Float, low: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    androidx.compose.foundation.Canvas(
        Modifier.padding(horizontal = 34.dp).fillMaxWidth().height(44.dp).pointerInput(low) {
            detectDragGestures(onDragEnd = { done() }, onDragCancel = { done() }) { finger, _ ->
                finger.consume()
                change((low + (finger.position.x / size.width) * (1f - low)).coerceIn(low, 1f))
            }
        }.pointerInput(low) {
            detectTapGestures { at -> change((low + (at.x / size.width) * (1f - low)).coerceIn(low, 1f)); done() }
        }
    ) {
        val y = size.height / 2
        fun x(v: Float) = (v - low) / (1f - low) * size.width
        drawLine(Button, Offset(0f, y), Offset(size.width, y), 4.dp.toPx(), StrokeCap.Round)
        drawLine(Gold, Offset(x(0f), y), Offset(x(value), y), 4.dp.toPx(), StrokeCap.Round)
        drawLine(Grey, Offset(x(0f), y - 8.dp.toPx()), Offset(x(0f), y + 8.dp.toPx()), 1.5.dp.toPx())
        drawCircle(Gold, 11.dp.toPx(), Offset(x(value), y))
        drawCircle(Bench, 4.dp.toPx(), Offset(x(value), y))
    }
}

/** The floating bar of tools, with a light that slides to the one in use. */
@Composable
private fun Tools(tool: Tool, onPick: (Tool) -> Unit) {
    val feel = rememberFeel()
    BoxWithConstraints(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(Color(0xFF232324)).padding(5.dp)) {
        val slot = maxWidth / Tool.entries.size
        val x by animateDpAsState(slot * tool.ordinal, spring(0.72f, 420f), label = "tool")
        Box(Modifier.offset(x = x).size(slot, 60.dp).clip(RoundedCornerShape(30.dp)).background(Color.White.copy(alpha = 0.09f)))
        Row {
            Tool.entries.forEach { t ->
                val tint = if (t == tool) Gold else Grey
                Column(
                    Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(30.dp)).clickable { if (t != tool) feel(Feel.TICK); onPick(t) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Icon(t.icon, null, tint = tint, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(t.label, color = tint, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun Strip(content: @Composable RowScope.() -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically, content = content
    )
}

@Composable
private fun Knob(icon: ImageVector?, label: String, on: Boolean = false, mark: String = "", onClick: () -> Unit) {
    val feel = rememberFeel()
    Column(Modifier.width(60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(54.dp).clip(CircleShape).background(Button).border(2.dp, if (on) Gold else Color.Transparent, CircleShape)
                .clickable { feel(Feel.TICK); onClick() },
            contentAlignment = Alignment.Center
        ) {
            val tint = if (on) Gold else Color.White
            if (icon != null) Icon(icon, label, tint = tint, modifier = Modifier.size(24.dp))
            else Text(mark, color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = if (on) Gold else Grey, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun Small(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val feel = rememberFeel()
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled) { feel(Feel.CLICK); onClick() }, contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (enabled) Color.White else Grey.copy(alpha = 0.4f), modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun Pill(label: String, fill: Color, ink: Color, enabled: Boolean, onClick: () -> Unit) {
    val feel = rememberFeel()
    Text(
        label, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.graphicsLayer { alpha = if (enabled) 1f else 0.35f }.clip(CircleShape).background(fill)
            .clickable(enabled = enabled) { feel(Feel.CLICK); onClick() }.padding(horizontal = 20.dp, vertical = 10.dp)
    )
}
