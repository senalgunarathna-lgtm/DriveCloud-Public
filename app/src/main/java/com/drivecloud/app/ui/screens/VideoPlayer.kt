package com.drivecloud.app.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.drivecloud.app.ui.CloudViewModel
import kotlinx.coroutines.delay

/** Plays a video straight from the drive, and carries on where you stopped last time. */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(vm: CloudViewModel, path: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val positions = remember { context.getSharedPreferences("drivecloud_positions", Context.MODE_PRIVATE) }
    val key = remember(path) { vm.imageKey("video", path) }
    var error by remember(path) { mutableStateOf<String?>(null) }

    val player = remember(path) {
        val http = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(vm.mediaHeaders())
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(20_000)
            .setKeepPostFor302Redirects(false)
        // Start as soon as a second of video is ready instead of waiting for a long cushion, keep
        // only ~20 s ahead (a 4K stream of 50 s would hold hundreds of MB in RAM) and nothing behind.
        val load = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(8_000, 20_000, 1_000, 2_000)
            .setBackBuffer(0, false)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(load)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context)
                    .setDataSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, http))
            )
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(vm.mediaUrl(path)))
                seekTo(positions.getLong(key, 0))
                prepare()
                playWhenReady = true
            }
    }

    var speed by remember(path) { mutableFloatStateOf(1f) }
    var hint by remember { mutableStateOf<String?>(null) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    LaunchedEffect(hint) { if (hint != null) { delay(700); hint = null } }
    val feel = com.drivecloud.app.ui.components.rememberFeel()

    fun remember() {
        val position = player.currentPosition
        val length = player.duration
        val editor = positions.edit()
        // Near the start or the end there is nothing worth resuming
        if (position < 5_000 || (length > 0 && position > length - 10_000)) editor.remove(key)
        else editor.putLong(key, position)
        editor.apply()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = "This phone can't play it (${e.errorCodeName}). Try downloading it."
            }
        }
        player.addListener(listener)
        onDispose {
            remember()
            player.release()
        }
    }

    // Stop the sound when the app goes to the background
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                player.pause()
                remember()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(player) {
        while (true) {
            delay(5_000)
            if (player.isPlaying) remember()
        }
    }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    BackHandler(onBack = onClose)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        AndroidView(
            factory = { PlayerView(it).apply { setShowNextButton(false); setShowPreviousButton(false); playerView = this } },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
        )
        // Double-tap the left or right side to jump 10 seconds; one tap shows or hides the controls
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.7f)
                .align(Alignment.Center)
                .pointerInput(player) {
                    detectTapGestures(
                        onTap = {
                            playerView?.let { v -> if (v.isControllerFullyVisible) v.hideController() else v.showController() }
                        },
                        onDoubleTap = { at ->
                            val back = at.x < size.width / 2f
                            val target = (player.currentPosition + if (back) -10_000 else 10_000)
                                .coerceIn(0, if (player.duration > 0) player.duration else Long.MAX_VALUE)
                            player.seekTo(target)
                            hint = if (back) "−10 s" else "+10 s"
                            feel(com.drivecloud.app.ui.components.Feel.TICK)
                        }
                    )
                }
        )
        hint?.let {
            Text(
                it, color = Color.White, fontSize = 20.sp,
                modifier = Modifier.align(Alignment.Center).background(Color(0x99000000), androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
            }
            Text(
                path.substringAfterLast('/'),
                color = Color.White,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (speed == 1f) "1×" else "${speed}×".replace(".0×", "×"),
                color = Color.White, fontSize = 14.sp,
                modifier = Modifier
                    .background(Color(0x55FFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .clickable {
                        speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; 2f -> 0.5f; else -> 1f }
                        player.setPlaybackSpeed(speed)
                        feel(com.drivecloud.app.ui.components.Feel.TICK)
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
            if (!vm.server.isPass) {
                IconButton(onClick = {
                    vm.download(path)
                    vm.showToast("Downloading")
                }) {
                    Icon(Icons.Default.Download, contentDescription = "Download", tint = Color.White)
                }
            }
        }
        error?.let {
            Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center).padding(32.dp))
        }
    }
}
