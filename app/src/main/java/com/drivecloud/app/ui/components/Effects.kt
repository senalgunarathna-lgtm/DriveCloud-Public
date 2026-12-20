package com.drivecloud.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.ui.MotionLevel
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.AppBg
import com.drivecloud.app.ui.theme.Bright
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CountUpText(
    target: Long,
    format: (Long) -> String,
    color: Color = Bright,
    sizeSp: Int = 14,
    weight: FontWeight = FontWeight.Normal
) {
    val motion = LocalMotion.current
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target, motion) {
        if (motion == MotionLevel.OFF) {
            anim.snapTo(target.toFloat())
        } else {
            anim.animateTo(target.toFloat(), tween(motionDuration(motion, 700)))
        }
    }
    Text(format(anim.value.toLong()), color = color, fontSize = sizeSp.sp, fontWeight = weight)
}

@Composable
fun SwipeActions(
    rightLabel: String,
    leftLabel: String,
    onSwipeRight: () -> Unit,
    onSwipeLeft: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    val threshold = 140f
    val feel = rememberFeel()
    // A tap when the swipe has gone far enough to act
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        snapshotFlow { abs(dx.value) > threshold }.collect { far ->
            if (far && !armed) feel(Feel.HOLD)
            armed = far
        }
    }

    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))) {
        Row(
            Modifier.matchParentSize().padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(rightLabel, color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text(leftLabel, color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
        Box(
            Modifier
                .offset { IntOffset(dx.value.roundToInt(), 0) }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val v = dx.value
                            scope.launch {
                                when {
                                    v > threshold -> {
                                        dx.animateTo(0f, spring())
                                        onSwipeRight()
                                    }
                                    v < -threshold -> {
                                        dx.animateTo(0f, spring())
                                        onSwipeLeft()
                                    }
                                    else -> dx.animateTo(0f, spring(dampingRatio = 0.5f))
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { dx.animateTo(0f, spring()) }
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            scope.launch { dx.snapTo(dx.value + amount) }
                        }
                    )
                }
        ) {
            content()
        }
    }
}

/**
 * The download icon drops from above into the Transfers tab, which sits in the middle of the dock.
 * On landing it makes a ring that spreads out from the tab, and [onLand] fires on that same frame,
 * so the chime and tap line up with what is seen.
 */
@Composable
fun FlyingIcon(trigger: Int, onLand: () -> Unit = {}, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val density = LocalDensity.current
    val progress = remember { Animatable(1f) }
    val ripple = remember { Animatable(1f) }
    val landed by rememberUpdatedState(onLand)

    LaunchedEffect(trigger) {
        if (trigger <= 0) return@LaunchedEffect
        if (motion == MotionLevel.OFF) {
            landed()
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        ripple.snapTo(0f)
        // Speeds up as it reaches the tab, like something dropping in
        progress.animateTo(1f, tween(motionDuration(motion, 520), easing = FastOutLinearInEasing))
        landed()
        ripple.animateTo(1f, tween(motionDuration(motion, 420), easing = LinearOutSlowInEasing))
    }

    val active by remember { derivedStateOf { progress.value < 1f || ripple.value < 1f } }
    if (active) {
        val fall = with(density) { -340.dp.toPx() }
        Box(modifier.fillMaxSize().padding(bottom = 56.dp), contentAlignment = Alignment.BottomCenter) {
            // The icon drops straight down into the middle of the dock
            if (progress.value < 1f) {
                Box(
                    Modifier
                        .offset { IntOffset(0, (fall * (1f - progress.value)).roundToInt()) }
                        .size(40.dp)
                        .graphicsLayer {
                            val v = progress.value
                            scaleX = 1f - 0.45f * v
                            scaleY = 1f - 0.45f * v
                        }
                        .clip(CircleShape)
                        .background(Accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        tint = AppBg,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            // The ring that spreads out from the Transfers tab on landing
            if (progress.value >= 1f && ripple.value < 1f) {
                val r = ripple.value
                Box(
                    Modifier
                        .size(40.dp)
                        .graphicsLayer {
                            scaleX = 1f + 1.6f * r
                            scaleY = 1f + 1.6f * r
                            alpha = (1f - r) * 0.7f
                        }
                        .border(2.dp, Accent, CircleShape)
                )
            }
        }
    }
}
