package com.drivecloud.app.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.ui.MotionLevel
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.Bright
import com.drivecloud.app.ui.theme.Look
import com.drivecloud.app.ui.theme.Muted
import com.drivecloud.app.ui.theme.SurfaceLow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt

// ---- the material: what is behind shows through blurred, and bends where the glass curves at its edge

/** Something that glass can lie on. It keeps a live drawing of itself for the glass to look through. */
@Stable
class LiquidSource(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
    /** Off while nothing lies on it, so that it costs nothing. */
    var active by mutableStateOf(true)
}

@Composable
fun rememberLiquidSource(): LiquidSource {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiquidSource(layer) }
}

fun Modifier.liquidSource(source: LiquidSource): Modifier = this
    .onGloballyPositioned { source.origin = it.positionInWindow() }
    .drawWithContent {
        if (source.active) {
            source.layer.record { this@drawWithContent.drawContent() }
            drawLayer(source.layer)
        } else {
            drawContent()
        }
    }

/**
 * Glass of any rounded [shape] over [source]. [at] gives its place when it is being scaled or moved by
 * an animation; otherwise it is found from the layout.
 */
fun Modifier.liquidGlass(source: LiquidSource, shape: Shape, tint: Color, at: (() -> Offset)? = null): Modifier =
    this.then(LiquidElement(source, shape, tint, at))

private data class LiquidElement(
    val source: LiquidSource, val shape: Shape, val tint: Color, val at: (() -> Offset)?
) : ModifierNodeElement<LiquidGlassNode>() {
    override fun create() = LiquidGlassNode(source, shape, tint, at)
    override fun update(node: LiquidGlassNode) {
        node.source = source
        node.shape = shape
        node.tint = tint
        node.at = at
        node.invalidateDraw()
    }
    override fun InspectorInfo.inspectableProperties() { name = "liquidGlass" }
}

private class LiquidGlassNode(var source: LiquidSource, var shape: Shape, var tint: Color, var at: (() -> Offset)?) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    private var glass: GraphicsLayer? = null
    private var place by mutableStateOf(Offset.Zero)
    private var madeFor = Triple(Size.Zero, -1f, 0f)

    override fun onAttach() { glass = requireGraphicsContext().createGraphicsLayer() }

    override fun onDetach() {
        glass?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        glass = null
        madeFor = Triple(Size.Zero, -1f, 0f)
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) { place = coordinates.positionInWindow() }

    override fun ContentDrawScope.draw() {
        val pane = glass
        if (pane != null && size.minDimension >= 1f) {
            val outline = shape.createOutline(size, layoutDirection, this)
            val radius = (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
            val wanted = Triple(size, radius, density)
            if (wanted != madeFor) {
                madeFor = wanted
                if (Build.VERSION.SDK_INT >= 31) pane.renderEffect = glassEffect(size, radius, density).asComposeRenderEffect()
                pane.clip = true
                pane.setRoundRectOutline(Offset.Zero, size, radius)
            }
            val from = (at?.invoke() ?: place) - source.origin
            pane.record { translate(-from.x, -from.y) { drawLayer(source.layer) } }
            drawLayer(pane)
        }
        drawRect(tint)
        drawContent()
    }
}

@RequiresApi(31)
private fun glassEffect(size: Size, radius: Float, density: Float): RenderEffect {
    val soft = 16f * density
    val blur = RenderEffect.createBlurEffect(soft, soft, Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT < 33) return blur
    // A phone whose graphics driver won't take the lens still gets the blur
    return runCatching { RenderEffect.createChainEffect(Lens.effect(size, radius, density), blur) }
        .onFailure { android.util.Log.w("DriveCloud", "no lens: $it"); println("LENS $it") }.getOrDefault(blur)
}

/** Bends what is seen through the rim, splits its colors a little and makes them richer, as thick glass does. */
@RequiresApi(33)
private object Lens {
    private const val CODE = """
        uniform shader content;
        uniform float2 size;
        uniform float radius;
        uniform float depth;
        uniform float bend;
        float inside(float2 p) {
            float2 q = abs(p - size * 0.5) - size * 0.5 + radius;
            return radius - length(max(q, 0.0)) - min(max(q.x, q.y), 0.0);
        }
        half4 main(float2 p) {
            float d = inside(p);
            float t = clamp(1.0 - d / depth, 0.0, 1.0);
            float lens = 1.0 - sqrt(max(1.0 - t * t, 0.0));
            float2 slope = float2(inside(p + float2(1.0, 0.0)) - inside(p - float2(1.0, 0.0)),
                                  inside(p + float2(0.0, 1.0)) - inside(p - float2(0.0, 1.0)));
            float2 inward = slope / max(length(slope), 0.001);
            float2 shift = inward * lens * bend;
            half4 near = content.eval(p + shift * 0.90);
            half4 mid = content.eval(p + shift);
            half4 far = content.eval(p + shift * 1.10);
            half3 c = half3(far.r, mid.g, near.b);
            half grey = dot(c, half3(0.299, 0.587, 0.114));
            c = mix(half3(grey), c, 1.45);
            c += half3(lens * 0.10);
            return half4(clamp(c, 0.0, 1.0), 1.0);
        }
    """

    fun effect(size: Size, radius: Float, density: Float): RenderEffect {
        // Early builds of this shader language call "eval" "sample"
        val shader = runCatching { RuntimeShader(CODE) }
            .getOrElse { RuntimeShader(CODE.replace(Regex("content\\.eval\\(([^()]*)\\)"), "sample(content, $1)")) }
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("depth", minOf(22f * density, size.minDimension / 2))
        shader.setFloatUniform("bend", minOf(46f * density, size.minDimension * 0.8f))
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }
}

private val menuTint: Color get() = if (Look.colors.light) Color(0x9EFFFFFF) else Color(0x80161618)

// ---- panes: menus, dialogs and sheets, drawn in the app's own window so they can be glass

private enum class PaneKind { MENU, SHEET }

@Stable
private class Pane(val kind: PaneKind) {
    var shown by mutableStateOf(true)
    var anchor by mutableStateOf(Rect.Zero)
    var dismiss by mutableStateOf({})
    var locals by mutableStateOf<CompositionLocalContext?>(null)
    var content by mutableStateOf<@Composable () -> Unit>({})
}

@Stable
class GlassHostState internal constructor(internal val source: LiquidSource) {
    private val list = mutableStateListOf<Pane>()
    internal var view: View? = null
    /** True while a menu or dialog is up. */
    val busy: Boolean get() = list.isNotEmpty()

    private fun open(pane: Pane) { if (pane !in list) list.add(pane) }

    @Composable
    private fun Show(pane: Pane) = PaneView(this, pane) { list.remove(pane) }

    @Composable
    internal fun Panes() = list.toList().forEach { key(it) { Show(it) } }

    /** Keeps a pane up for as long as the caller is on screen; it animates away by itself afterwards. */
    @Composable
    private fun Keep(pane: Pane, dismiss: () -> Unit, content: @Composable () -> Unit) {
        val locals = currentCompositionLocalContext
        SideEffect {
            pane.dismiss = dismiss
            pane.content = content
            pane.locals = locals
        }
        DisposableEffect(pane) {
            pane.shown = true
            open(pane)
            onDispose { pane.shown = false }
        }
    }

    @Composable
    internal fun Menu(anchor: () -> Rect, dismiss: () -> Unit, content: @Composable () -> Unit) {
        val pane = remember { Pane(PaneKind.MENU).also { it.anchor = anchor() } }
        Keep(pane, dismiss, content)
    }

    @Composable
    internal fun Sheet(dismiss: () -> Unit, content: @Composable () -> Unit) = Keep(remember { Pane(PaneKind.SHEET) }, dismiss, content)
}

val LocalGlassHost = staticCompositionLocalOf<GlassHostState?> { null }

/** The host of this window, or null where there is none and Android's own menus have to do. */
@Composable
private fun hostHere(): GlassHostState? = LocalGlassHost.current?.takeIf { it.view === LocalView.current }

/** Wrap a whole window in this once: menus and dialogs opened inside are then made of glass. */
@Composable
fun GlassHost(content: @Composable () -> Unit) {
    val source = rememberLiquidSource()
    val host = remember(source) { GlassHostState(source) }
    host.view = LocalView.current
    source.active = host.busy
    CompositionLocalProvider(LocalGlassHost provides host) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().liquidSource(source)) { content() }
            host.Panes()
        }
    }
}

@Composable
private fun PaneView(host: GlassHostState, pane: Pane, onGone: () -> Unit) {
    val locals = pane.locals ?: return
    CompositionLocalProvider(locals) {
        val feel = rememberFeel()
        val still = LocalMotion.current == MotionLevel.OFF
        val menu = pane.kind == PaneKind.MENU
        // Grows past its size and settles, like something soft; leaves quicker than it came
        val grow = remember { Animatable(0f) }
        val fade = remember { Animatable(0f) }
        LaunchedEffect(pane.shown) {
            if (pane.shown) {
                feel(Feel.OPEN)
                if (still) { grow.snapTo(1f); fade.snapTo(1f); return@LaunchedEffect }
                launch { fade.animateTo(1f, tween(motionMs0(150))) }
                grow.animateTo(1f, if (menu) spring(0.66f, 420f) else spring(0.78f, 340f))
            } else {
                if (!still) {
                    launch { grow.animateTo(0f, tween(motionMs0(if (menu) 170 else 230))) }
                    fade.animateTo(0f, tween(motionMs0(if (menu) 150 else 210)))
                }
                onGone()
            }
        }
        BackHandler(enabled = pane.shown) { pane.dismiss() }

        var place by remember { mutableStateOf(Offset.Zero) }
        var origin by remember { mutableStateOf(TransformOrigin.Center) }
        var pull by remember { mutableFloatStateOf(0f) }
        val shape = RoundedCornerShape(if (menu) 28.dp else 36.dp)
        val glassy = Look.blur && Build.VERSION.SDK_INT >= 31

        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = fade.value }
                .background(Color.Black.copy(alpha = if (menu) 0.14f else 0.38f))
                .then(if (pane.shown) Modifier.pointerInput(pane) { detectTapGestures { pane.dismiss() } } else Modifier)
        )
        Box(
            Modifier.fillMaxSize().then(if (menu) Modifier.systemBarsPadding() else Modifier.statusBarsPadding().navigationBarsPadding().imePadding())
        ) {
            Box(
                Modifier
                    .layout { measurable, c ->
                        val edge = 14.dp.roundToPx()
                        val w = c.maxWidth - edge * 2
                        val h = c.maxHeight - edge * 2
                        if (menu) {
                            val p = measurable.measure(
                                Constraints(minOf(196.dp.roundToPx(), w), minOf(290.dp.roundToPx(), w).coerceAtLeast(0), 0, h.coerceAtLeast(0))
                            )
                            layout(c.maxWidth, c.maxHeight) {
                                val here = coordinates?.positionInWindow() ?: Offset.Zero
                                val a = pane.anchor.translate(-here.x, -here.y)
                                val gap = 8.dp.toPx()
                                val right = a.center.x > c.maxWidth / 2f
                                val x = (if (right) a.right - p.width else a.left).coerceIn(edge.toFloat(), maxOf(edge.toFloat(), (c.maxWidth - edge - p.width).toFloat()))
                                val below = a.bottom + gap + p.height <= c.maxHeight - edge
                                val y = (if (below) a.bottom + gap else a.top - gap - p.height)
                                    .coerceIn(edge.toFloat(), maxOf(edge.toFloat(), (c.maxHeight - edge - p.height).toFloat()))
                                place = Offset(x.roundToInt() + here.x, y.roundToInt() + here.y)
                                // It comes out of the button that was pressed
                                origin = TransformOrigin(
                                    ((a.center.x - x) / p.width).coerceIn(0f, 1f), if (below) 0f else 1f
                                )
                                p.place(x.roundToInt(), y.roundToInt())
                            }
                        } else {
                            val wide = minOf(w, 520.dp.roundToPx()).coerceAtLeast(0)
                            val p = measurable.measure(Constraints(wide, wide, 0, h.coerceAtLeast(0)))
                            layout(c.maxWidth, c.maxHeight) {
                                val here = coordinates?.positionInWindow() ?: Offset.Zero
                                val x = (c.maxWidth - p.width) / 2
                                val y = c.maxHeight - edge - p.height
                                place = Offset(x + here.x, y + here.y)
                                p.place(x, y)
                            }
                        }
                    }
                    .graphicsLayer {
                        val g = grow.value
                        alpha = fade.value
                        if (menu) {
                            transformOrigin = origin
                            scaleX = 0.30f + 0.70f * g
                            scaleY = 0.22f + 0.78f * g
                        } else {
                            transformOrigin = TransformOrigin(0.5f, 1f)
                            translationY = (1f - g) * size.height * 0.55f + pull
                            scaleX = 0.92f + 0.08f * g
                            scaleY = 0.92f + 0.08f * g
                        }
                    }
                    .clip(shape)
                    .then(
                        if (glassy) Modifier.liquidGlass(host.source, shape, if (menu) menuTint else menuTint.copy(alpha = if (Look.colors.light) 0.78f else 0.66f)) { place }
                        else Modifier.background(Look.colors.barSolid)
                    )
                    .specular(shape, 0.07f)
                    .rim(shape, if (Look.colors.light) Color(0x66FFFFFF) else Color(0x5CFFFFFF), 1.dp)
                    // Touches on the glass itself must not close it
                    .pointerInput(Unit) { detectTapGestures { } }
            ) {
                if (menu) pane.content()
                else Column {
                    // Pull the handle down to put it away
                    Box(
                        Modifier.fillMaxWidth().height(22.dp).pointerInput(pane) {
                            detectVerticalDragGestures(
                                onDragEnd = { if (pull > 70.dp.toPx()) { feel(Feel.CLICK); pane.dismiss() } else pull = 0f },
                                onDragCancel = { pull = 0f }
                            ) { change, d -> change.consume(); pull = (pull + d).coerceAtLeast(0f) }
                        },
                        contentAlignment = Alignment.BottomCenter
                    ) { Box(Modifier.size(38.dp, 4.dp).clip(CircleShape).background(Bright.copy(alpha = 0.28f))) }
                    pane.content()
                }
            }
        }
    }
}

/** A duration that follows the animation speed chosen in Settings. */
private fun motionMs0(ms: Int): Int = ceil(ms * Look.speed.factor).toInt()

// ---- menus

class GlassMenuItem(
    val label: String, val icon: ImageVector?, val checked: Boolean, val tint: Color?, val keep: Boolean, val line: Boolean, val onClick: () -> Unit
)

class GlassMenuScope {
    internal val items = mutableListOf<GlassMenuItem>()
    private var line = false

    /** [checked] puts a tick behind it. [keep] leaves the menu open after it is pressed. */
    fun item(label: String, icon: ImageVector? = null, checked: Boolean = false, tint: Color? = null, keep: Boolean = false, onClick: () -> Unit) {
        items += GlassMenuItem(label, icon, checked, tint, keep, line, onClick)
        line = false
    }

    /** A thin line before the next one. */
    fun divider() { line = items.isNotEmpty() }
}

/**
 * A menu of liquid glass that springs out of the box it is in. Tap a line, or hold and slide: the
 * light follows the finger with a tick for each line, and letting go picks it.
 */
@Composable
fun BoxScope.GlassMenu(expanded: Boolean, onDismissRequest: () -> Unit, build: GlassMenuScope.() -> Unit) {
    val items = GlassMenuScope().apply(build).items
    val host = hostHere()
    if (host == null) {
        DropdownMenu(expanded, onDismissRequest, shape = RoundedCornerShape(24.dp)) {
            items.forEach { it ->
                DropdownMenuItem(
                    text = { Text(it.label, color = it.tint ?: Bright) },
                    leadingIcon = it.icon?.let { i -> { Icon(i, null, tint = it.tint ?: Bright) } },
                    trailingIcon = if (it.checked) ({ Icon(Icons.Default.Check, null, tint = Accent) }) else null,
                    onClick = { if (!it.keep) onDismissRequest(); it.onClick() }
                )
            }
        }
        return
    }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Box(Modifier.matchParentSize().onGloballyPositioned { bounds = it.boundsInWindow() })
    if (expanded) host.Menu({ bounds }, onDismissRequest) { MenuLines(items, onDismissRequest) }
}

@Composable
private fun MenuLines(items: List<GlassMenuItem>, dismiss: () -> Unit) {
    val feel = rememberFeel()
    val still = LocalMotion.current == MotionLevel.OFF
    val now by rememberUpdatedState(items)
    val close by rememberUpdatedState(dismiss)
    val scroll = rememberScrollState()
    val rows = remember { mutableStateMapOf<Int, Rect>() }
    var lit by remember { mutableIntStateOf(-1) }

    fun choose(i: Int) {
        val item = now.getOrNull(i) ?: return
        feel(if (item.keep) Feel.TICK else Feel.CLICK)
        if (!item.keep) close()
        item.onClick()
    }

    Column(
        Modifier.width(IntrinsicSize.Max).verticalScroll(scroll).padding(vertical = 8.dp)
            .pointerInput(Unit) {
                fun rowAt(y: Float) = rows.entries.firstOrNull { y >= it.value.top && y < it.value.bottom }?.key ?: -1
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    lit = rowAt(down.position.y)
                    var sliding = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                        val over = if (finger.position.x in 0f..size.width.toFloat()) rowAt(finger.position.y) else -1
                        // A menu that has to scroll keeps its drags for scrolling
                        if (!sliding && scroll.maxValue == 0 && over != rowAt(down.position.y)) sliding = true
                        if (!sliding && scroll.isScrollInProgress) lit = -1
                        if (sliding) {
                            finger.consume()
                            if (over != lit) { lit = over; if (over >= 0) feel(Feel.TICK) }
                        }
                        if (!finger.pressed) {
                            if (sliding && lit >= 0) choose(lit)
                            break
                        }
                    }
                    lit = -1
                }
            }
    ) {
        items.forEachIndexed { i, item ->
            // Lines follow each other in
            val arrive = remember { Animatable(if (still) 1f else 0f) }
            LaunchedEffect(Unit) { if (!still) { delay(20L + i * 18L); arrive.animateTo(1f, spring(0.72f, 420f)) } }
            val glow by animateColorAsState(if (lit == i) Bright.copy(alpha = 0.16f) else Color.Transparent, tween(90), label = "lit")
            val push by animateFloatAsState(if (lit == i) 0.97f else 1f, spring(0.5f, 600f), label = "push")
            if (item.line) Box(Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth().height(0.7.dp).background(Bright.copy(alpha = 0.18f)))
            Row(
                Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { c -> rows[i] = c.parentLayoutCoordinates?.localBoundingBoxOf(c) ?: Rect.Zero }
                    .graphicsLayer {
                        val a = arrive.value
                        alpha = a.coerceIn(0f, 1f)
                        translationY = (1f - a) * 14.dp.toPx()
                        scaleX = push
                        scaleY = push
                    }
                    .padding(horizontal = 7.dp)
                    .clip(RoundedCornerShape(20.dp)).background(glow)
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { choose(i) }
                    .padding(horizontal = 14.dp).heightIn(min = 50.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val ink = item.tint ?: Bright
                if (item.icon != null) {
                    Icon(item.icon, null, tint = ink, modifier = Modifier.size(23.dp))
                    Spacer(Modifier.width(16.dp))
                }
                Text(item.label, color = ink, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                Spacer(Modifier.width(18.dp))
                if (item.checked) Icon(Icons.Default.Check, "Chosen", tint = Accent, modifier = Modifier.size(21.dp))
            }
        }
    }
}

// ---- dialogs and sheets

/** A dialog of glass that rises from the bottom, where a thumb reaches it. Takes what Material's takes. */
@Composable
fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = SurfaceLow
) {
    val host = hostHere()
    if (host == null) {
        AlertDialog(onDismissRequest, confirmButton, dismissButton = dismissButton, title = title, text = text, containerColor = containerColor)
        return
    }
    host.Sheet(onDismissRequest) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 20.dp)) {
            val base = LocalTextStyle.current
            if (title != null) {
                CompositionLocalProvider(LocalTextStyle provides base.copy(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold, color = Bright)) { title() }
                Spacer(Modifier.height(10.dp))
            }
            if (text != null) Box(Modifier.weight(1f, fill = false)) {
                CompositionLocalProvider(LocalTextStyle provides base.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Muted)) { text() }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                dismissButton?.invoke()
                confirmButton()
            }
        }
    }
}

/** A sheet of glass with anything in it. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun GlassSheet(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val host = hostHere()
    if (host == null) ModalBottomSheet(onDismissRequest, containerColor = SurfaceLow, content = content)
    else host.Sheet(onDismissRequest) { Column(Modifier.padding(top = 10.dp), content = content) }
}
