package com.drivecloud.app.ui.components

import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import com.drivecloud.app.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.data.OcrState
import com.drivecloud.app.data.ShareInfo
import com.drivecloud.app.data.ShareLink
import com.drivecloud.app.data.VersionInfo
import com.drivecloud.app.ui.CloudViewModel
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.Bright
import com.drivecloud.app.ui.theme.Muted
import com.drivecloud.app.ui.theme.SurfaceLow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private val Lengths = listOf("1 hour" to 60, "6 hours" to 360, "1 day" to 1440)

private fun left(seconds: Long): String = when {
    seconds <= 0 -> "ending"
    seconds < 3600 -> "${(seconds / 60).coerceAtLeast(1)} min left"
    else -> "${seconds / 3600} h ${(seconds % 3600) / 60} min left"
}

/** Makes a link to one folder that a friend can open for a little while, and lists the ones still open. */
@Composable
fun ShareDialog(vm: CloudViewModel, folder: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val feel = rememberFeel()
    val scope = rememberCoroutineScope()
    var minutes by remember { mutableIntStateOf(60) }
    var busy by remember { mutableStateOf(false) }
    var made by remember { mutableStateOf<ShareLink?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<List<ShareInfo>>(emptyList()) }

    suspend fun refresh() {
        vm.load { it.shares() }.onSuccess { open = it }
    }
    LaunchedEffect(Unit) {
        while (true) {
            refresh()
            delay(15_000)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceLow,
        title = { Text("Share “${folder.substringAfterLast('/')}”", color = Bright) },
        text = {
            Column(Modifier.animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "A friend can watch and download this folder only, with no account. The link stops working on its own.",
                    color = Muted, fontSize = 13.sp
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Lengths.forEach { (label, m) ->
                        DcFilterChip(selected = minutes == m, onClick = { feel(Feel.TICK); minutes = m }, label = { Text(label) })
                    }
                }
                AnimatedVisibility(made != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    made?.let { link ->
                        Column(
                            Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Link ready for ${link.minutes} minutes", color = Bright, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Your PC's public door is open now. It closes by itself when nobody is watching.",
                                color = Muted, fontSize = 12.sp
                            )
                        }
                    }
                }
                problem?.let { Text(it, color = Muted, fontSize = 12.sp) }
                AnimatedVisibility(open.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("OPEN NOW", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                        open.forEach { item ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.folder.substringAfterLast('/').ifEmpty { "Drive" }, color = Bright, maxLines = 1)
                                    Text(
                                        (if (item.state == "watching") item.name else "Not opened yet") + " · " + left(item.secondsLeft),
                                        color = Muted, fontSize = 12.sp, maxLines = 1
                                    )
                                }
                                DcTextButton(onClick = {
                                    scope.launch {
                                        vm.load { it.endShare(item.id) }
                                        feel(Feel.HEAVY)
                                        refresh()
                                    }
                                }) { Text("End", color = Accent) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val link = made
            if (link == null) {
                DcTextButton(enabled = !busy, onClick = {
                    busy = true
                    problem = null
                    scope.launch {
                        vm.load { it.makeShare(folder, minutes) }
                            .onSuccess { made = it; feel(Feel.SUCCESS); refresh() }
                            .onFailure { problem = it.message ?: "Couldn't make a link"; feel(Feel.ERROR) }
                        busy = false
                    }
                }) {
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Accent)
                    else Text("Make a link", color = Accent)
                }
            } else {
                DcTextButton(onClick = {
                    feel(Feel.SUCCESS)
                    val text = "Watch “${folder.substringAfterLast('/')}” on my Drive Cloud: ${link.link}" +
                        "\nIf the link doesn't open, install Drive Cloud, then enter this code: ${link.code}"
                    context.startActivity(
                        Intent.createChooser(
                            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }) { Text("Send it", color = Accent) }
            }
        },
        dismissButton = { DcTextButton(onClick = onDismiss) { Text("Done", color = Muted) } }
    )
}

/** Earlier copies of a file that was replaced, newest first. Tap one to bring it back. */
@Composable
fun VersionsDialog(vm: CloudViewModel, path: String, onDismiss: () -> Unit) {
    val feel = rememberFeel()
    var versions by remember { mutableStateOf<List<VersionInfo>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<VersionInfo?>(null) }
    LaunchedEffect(path) {
        vm.load { it.versions(path) }.onSuccess { versions = it }.onFailure { problem = it.message; versions = emptyList() }
    }
    val dates = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceLow,
        title = { Text("Earlier versions", color = Bright) },
        text = {
            Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(path.substringAfterLast('/'), color = Muted, fontSize = 13.sp, maxLines = 1)
                when (val list = versions) {
                    null -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Accent)
                    else -> if (list.isEmpty()) {
                        Text(problem ?: "Nothing yet. When this file is replaced, the old copy is kept here.", color = Muted, fontSize = 13.sp)
                    } else list.forEach { v ->
                        Row(
                            Modifier.fillMaxWidth().glass(RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(dates.format(Date((v.savedAt * 1000).toLong())), color = Bright, fontSize = 14.sp)
                                Text(
                                    formatSize(v.size) + " · replaced " +
                                        DateUtils.getRelativeTimeSpanString((v.savedAt * 1000).toLong()),
                                    color = Muted, fontSize = 12.sp
                                )
                            }
                            DcTextButton(onClick = { feel(Feel.CLICK); picked = v }) { Text("Restore", color = Accent) }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { DcTextButton(onClick = onDismiss) { Text("Close", color = Muted) } }
    )

    picked?.let { v ->
        ConfirmDialog(
            title = "Bring this version back?",
            text = "The file as it is now is kept too, so you can switch back.",
            confirm = "Restore",
            onConfirm = { vm.restoreVersion(path, v.id); onDismiss() },
            onDismiss = { picked = null }
        )
    }
}

/** Settings: lets the PC read the words inside pictures, PDFs and notes so that search can find them. */
@Composable
fun OcrControls(vm: CloudViewModel) {
    val feel = rememberFeel()
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<OcrState?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            vm.load { it.ocrState() }.onSuccess { state = it; problem = null }.onFailure { problem = "Connect to your PC to change this" }
            delay(if (state?.working == true) 4_000 else 20_000)
        }
    }
    val s = state
    Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Find words inside files", color = Bright)
                Text(
                    "Your PC reads screenshots, scans, PDFs and notes, so searching “invoice 4821” finds the picture. Nothing leaves your PC.",
                    color = Muted, fontSize = 12.sp
                )
            }
            DcSwitch(s?.enabled == true, onCheckedChange = { on ->
                if (s != null) scope.launch {
                    vm.load { it.setOcr(on) }.onSuccess { state = it; feel(Feel.SUCCESS) }.onFailure { feel(Feel.ERROR) }
                }
            })
        }
        when {
            problem != null -> Text(problem!!, color = Muted, fontSize = 12.sp)
            s != null && s.enabled && s.engine.isEmpty() ->
                Text("This PC has no text reader, so only PDFs and notes are searched.", color = Muted, fontSize = 12.sp)
            s != null && s.enabled -> Text(
                if (s.working) "Reading… ${s.progress} of ${s.of} · ${s.readFiles} files searchable"
                else "${s.readFiles} files searchable · reads new files every 15 minutes",
                color = Muted, fontSize = 12.sp
            )
        }
    }
}

/** Shows the reason for the last crash, once, so it can be sent to be fixed. */
@Composable
fun CrashReportDialog() {
    val context = LocalContext.current
    val file = remember { java.io.File(context.filesDir, com.drivecloud.app.App.CRASH_FILE) }
    var text by remember { mutableStateOf(runCatching { if (file.exists()) file.readText() else "" }.getOrDefault("")) }
    if (text.isEmpty()) return
    AlertDialog(
        onDismissRequest = { file.delete(); text = "" },
        containerColor = SurfaceLow,
        title = { Text("Drive Cloud closed unexpectedly", color = Bright) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Send this to get it fixed. It shows the most recent crash:", color = Muted, fontSize = 13.sp)
                Text(
                    text.takeLast(1500), color = Bright, fontSize = 10.sp, lineHeight = 13.sp,
                    modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(max = 260.dp)
                )
            }
        },
        confirmButton = {
            DcTextButton(onClick = {
                context.startActivity(
                    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }) { Text("Share", color = Accent) }
        },
        dismissButton = { DcTextButton(onClick = { file.delete(); text = "" }) { Text("Dismiss", color = Muted) } }
    )
}
