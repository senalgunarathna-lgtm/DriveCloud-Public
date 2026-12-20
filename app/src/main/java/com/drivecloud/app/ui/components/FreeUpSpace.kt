package com.drivecloud.app.ui.components

import com.drivecloud.app.ui.DownloadDest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import com.drivecloud.app.ui.components.DcTextButton as TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.transfer.Cleanup
import com.drivecloud.app.transfer.Transfers
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.Bright
import com.drivecloud.app.ui.theme.Muted
import com.drivecloud.app.ui.theme.Panel2
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val HOLD_MS = 10_000

/** A button that only does its work after being held down for ten seconds. */
@Composable
fun HoldButton(label: String, modifier: Modifier = Modifier, onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val feel = rememberFeel()
    val done by rememberUpdatedState(onDone)
    var holding by remember { mutableStateOf(false) }

    // One tick a second, so the wait can be felt
    LaunchedEffect(holding) {
        while (holding) {
            delay(1_000)
            if (holding) feel(Feel.TICK)
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(CircleShape)
            .background(Panel2)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    holding = true
                    feel(Feel.CLICK)
                    val filling = scope.launch {
                        progress.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
                        holding = false
                        feel(Feel.CLICK)
                        done()
                        progress.snapTo(0f)
                    }
                    tryAwaitRelease()
                    holding = false
                    if (progress.value < 1f) {
                        filling.cancel()
                        scope.launch { progress.animateTo(0f, tween(250)) }
                    }
                })
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = progress.value
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                }
                .background(Accent.copy(alpha = 0.45f))
        )
        val left = ((1f - progress.value) * HOLD_MS / 1000).toInt() + 1
        Text(
            if (holding) "Keep holding… ${left.coerceAtMost(10)}" else label,
            color = Bright,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        )
    }
}

/** The settings for removing backed-up photos and videos from the phone. */
@Composable
fun FreeUpSpaceControls() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hours by remember { mutableIntStateOf(Cleanup.keepHours(context)) }
    var keepFav by remember { mutableStateOf(Cleanup.keepFavorites(context)) }
    var choosing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    val remove = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        note = if (result.resultCode == android.app.Activity.RESULT_OK) "Removed from this phone" else "Nothing was removed"
    }

    if (!Cleanup.supported) {
        Text("Freeing space needs Android 11 or newer.", color = Muted, fontSize = 13.sp)
        return
    }
    Text(
        "Removes photos and videos from this phone once the drive shows the same file. They stay on the drive. " +
            "Removal from the phone is permanent.",
        color = Muted,
        fontSize = 13.sp
    )
    Text("Keep on this phone after backup", color = Bright, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    KeepTimer(hours) { chosen ->
        hours = chosen
        Cleanup.setKeepHours(context, chosen)
    }
    Text("Always keep on this phone", color = Bright, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("My favorites", color = Bright, modifier = Modifier.weight(1f))
        DcSwitch(keepFav, { keepFav = it; Cleanup.setKeepFavorites(context, it) })
    }
    TextButton(onClick = { choosing = true }) {
        val n = Cleanup.pinned(context).size
        Text(if (n == 0) "Choose pictures to keep" else "$n kept · choose more", color = Accent)
    }
    if (choosing) KeepPicker { choosing = false }
    Spacer(Modifier.height(4.dp))
    HoldButton("Hold 10 seconds: free up space now") {
        note = "Checking your drive…"
        scope.launch {
            val items = Cleanup.safeToDelete(context, 0)
            val request = Cleanup.request(context, items)
            if (request == null) {
                note = "Nothing to remove. Is the PC on, and has backup finished?"
            } else {
                note = "${items.size.coerceAtMost(500)} backed-up files found"
                remove.launch(IntentSenderRequest.Builder(request).build())
            }
        }
    }
    if (note.isNotEmpty()) Text(note, color = Muted, fontSize = 13.sp)

    // The other direction: copies on the drive that are no longer on the phone
    var back by remember { mutableStateOf<List<Cleanup.Missing>?>(null) }
    TextButton(onClick = {
        note = "Looking on your drive…"
        scope.launch {
            val missing = Cleanup.missingFromPhone(context)
            note = when {
                missing == null -> "Can't reach your PC"
                missing.isEmpty() -> "Everything backed up is still on this phone"
                else -> ""
            }
            back = missing?.takeIf { it.isNotEmpty() }
        }
    }) { Text("Get photos back to this phone", color = Accent) }
    back?.let { missing ->
        ConfirmDialog(
            title = "Download to this phone?",
            text = "${missing.size} photos and videos (${formatSize(missing.sumOf { it.size })}) will be copied " +
                "from your drive into Pictures and Movies.",
            confirm = "Download",
            onConfirm = {
                missing.forEach {
                    Transfers.download(
                        context, it.path,
                        if (isVideoFile(it.path)) DownloadDest.MOVIES else DownloadDest.PICTURES
                    )
                }
                note = "Downloading. See the Transfers tab."
            },
            onDismiss = { back = null }
        )
    }
    if (Build.VERSION.SDK_INT >= 31 && !MediaStore.canManageMedia(context)) {
        TextButton(onClick = {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, Uri.parse("package:${context.packageName}"))
            )
        }) { Text("Let Drive Cloud delete without asking each time", color = Accent, fontSize = 13.sp) }
    }
}

/**
 * Once the set time has passed, offers to remove backed-up photos and videos from the phone.
 * Checked each time the app is opened. Android asks before anything is removed, unless the
 * user has allowed Drive Cloud to manage media.
 */
@Composable
fun DeleteAfterBackupEffect() {
    val context = LocalContext.current
    val remove = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }
    var refused by remember { mutableStateOf(false) }
    val busy = Transfers.items.any { it.source == "backup" && it.active }

    LaunchedEffect(busy) {
        val hours = Cleanup.keepHours(context)
        if (busy || hours == 0 || refused) return@LaunchedEffect
        delay(2_000)
        val cutoff = System.currentTimeMillis() / 1000 - hours * 3_600L
        val request = Cleanup.request(context, Cleanup.olderThan(context, cutoff)) ?: return@LaunchedEffect
        refused = true  // ask once each time the app is opened
        remove.launch(IntentSenderRequest.Builder(request).build())
    }
}
