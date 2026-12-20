package com.drivecloud.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drivecloud.app.ui.theme.Look

/** A card, in the same surface and bright top edge as the bottom bar. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(22.dp)): Modifier {
    val c = Look.colors
    return this
        .clip(shape)
        .background(c.barSolid)
        .specular(shape)
        .rim(shape, c.barEdge)
}

/**
 * The light on the edge of liquid glass: the rim catches light at the top-left and, fainter,
 * at the bottom-right (where light bends back through the glass), and is dim in between.
 */
fun Modifier.rim(shape: Shape, edge: Color, width: Dp = 1.2.dp): Modifier = this
    .border(
        width,
        Brush.linearGradient(
            0f to edge.copy(alpha = (edge.alpha * 1.2f).coerceAtMost(1f)),
            0.38f to edge.copy(alpha = edge.alpha * 0.18f),
            0.62f to edge.copy(alpha = edge.alpha * 0.18f),
            1f to edge.copy(alpha = edge.alpha * 0.85f),
            start = androidx.compose.ui.geometry.Offset.Zero,
            end = androidx.compose.ui.geometry.Offset(900f, 900f)
        ),
        shape
    )

/** A soft specular sheen on the upper part of the surface, like a window reflected in glass. */
fun Modifier.specular(shape: Shape, strength: Float = 0.10f): Modifier = this.drawWithContent {
    drawContent()
    val h = size.height
    if (h > 0f) {
        drawRect(
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = strength), Color.White.copy(alpha = strength * 0.25f), Color.Transparent),
                endY = h * 0.55f
            ),
            size = size.copy(height = h * 0.55f)
        )
    }
}

/** The content behind the dock, which the dock blurs. */
val LocalUnder = compositionLocalOf<LiquidSource?> { null }

/**
 * A floating bar. With blur on, whatever scrolls underneath shows through frosted;
 * with it off, or where there is nothing to blur, the bar is simply solid.
 */
fun Modifier.frosted(shape: Shape, under: LiquidSource?): Modifier {
    val c = Look.colors
    val clipped = this.clip(shape)
    val filled = if (Look.blur && under != null && android.os.Build.VERSION.SDK_INT >= 31) {
        clipped.liquidGlass(under, shape, c.barTint.copy(alpha = if (c.light) 0.55f else 0.50f))
    } else {
        clipped.background(c.barSolid)
    }
    return filled.specular(shape, 0.07f).rim(shape, c.barEdge)
}

/** The dock's look for buttons: its solid fill and bright top edge. */
fun Modifier.barStyle(shape: Shape): Modifier {
    val c = Look.colors
    return this
        .clip(shape)
        .background(c.barSolid)
        .specular(shape, 0.12f)
        .rim(shape, c.barEdge)
}

/**
 * Lets a scrolling list melt away at its top and bottom instead of being cut off.
 * The fade follows a smootherstep curve, so it has no visible starting line.
 */
fun Modifier.fadingEdges(top: Dp = 14.dp, bottom: Dp = 0.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        fun stops(reverse: Boolean) = Array(9) { i ->
            val t = i / 8f
            val eased = t * t * t * (t * (t * 6 - 15) + 10)
            t to Color.Black.copy(alpha = if (reverse) 1f - eased else eased)
        }
        val h = size.height
        if (top > 0.dp && h > 0) {
            drawRect(
                Brush.verticalGradient(*stops(false), endY = top.toPx()),
                size = size.copy(height = top.toPx()),
                blendMode = BlendMode.DstIn
            )
        }
        if (bottom > 0.dp && h > 0) {
            val start = h - bottom.toPx()
            drawRect(
                Brush.verticalGradient(*stops(true), startY = start, endY = h),
                topLeft = androidx.compose.ui.geometry.Offset(0f, start),
                size = size.copy(height = bottom.toPx()),
                blendMode = BlendMode.DstIn
            )
        }
    }

/** A round frosted back button, as at the top of a page that sits above the tabs. */
@androidx.compose.runtime.Composable
fun GlassBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val source = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val feel = rememberFeel()
    val shape = androidx.compose.foundation.shape.CircleShape
    androidx.compose.foundation.layout.Box(
        modifier
            .size(46.dp)
            .clip(shape)
            .liquidPress(source)
            // Solid: it sits inside what the bars blur, and blurring that from within costs a lot
            .barStyle(shape)
            .androidxClickable(source) { feel(Feel.CLICK); onClick() },
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        androidx.compose.material3.Icon(
            Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Back", tint = com.drivecloud.app.ui.theme.Bright
        )
    }
}

private fun Modifier.androidxClickable(source: androidx.compose.foundation.interaction.MutableInteractionSource, onClick: () -> Unit) =
    this.clickable(source, indication = null, onClick = onClick)
