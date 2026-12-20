package com.drivecloud.app.ui.components

import android.Manifest
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.transfer.BackupRules
import com.drivecloud.app.transfer.Camera
import com.drivecloud.app.ui.CloudViewModel
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.Bright
import com.drivecloud.app.ui.theme.Muted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val Good = Color(0xFF34C759)
private val Warn = Color(0xFFFFB020)

@Composable
private fun SwitchRow(label: String, note: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, color = Bright)
            if (note != null) Text(note, color = Muted, fontSize = 12.sp)
        }
        DcSwitch(checked, onChange)
    }
}

private fun hourLabel(h: Int) = "%02d:00".format(h)

/** Folder layout, charging only, quiet hours, pause, and the alerts. */
@Composable
fun BackupRulesControls() {
    val context = LocalContext.current
    BackupRules.load(context)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun needNotifications() {
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val feel = rememberFeel()

    Text("Put backups in folders", color = Bright, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BackupRules.Layout.entries.forEach {
            DcFilterChip(
                selected = BackupRules.layout == it,
                onClick = { BackupRules.setLayout(context, it) },
                label = { Text(it.label) }
            )
        }
    }
    Text(
        when (BackupRules.layout) {
            BackupRules.Layout.ALBUM -> "WhatsApp, Screenshots, Camera… each in its own folder."
            BackupRules.Layout.MONTH -> "One folder per month, like 2025-03."
            BackupRules.Layout.MONTH_ALBUM -> "Per month and app, like 2025-03 WhatsApp Images."
        } + " Applies to new photos; ones already backed up stay where they are.",
        color = Muted, fontSize = 12.sp
    )

    SwitchRow("Pause backup", "Also on the Quick Settings tile and the home-screen shortcut", BackupRules.paused) {
        BackupRules.setPaused(context, it)
    }
    SwitchRow("Only while charging", null, BackupRules.chargingOnly) { BackupRules.setCharging(context, it) }
    SwitchRow("Quiet hours", "No backing up between these times", BackupRules.quietOn) { BackupRules.setQuiet(context, it) }
    AnimatedVisibility(
        visible = BackupRules.quietOn,
        enter = expandVertically(spring(0.8f, 380f)) + fadeIn(),
        exit = shrinkVertically(spring(0.8f, 380f)) + fadeOut()
    ) {
        Column {
            Text("From ${hourLabel(BackupRules.quietFrom)}", color = Bright, fontSize = 14.sp)
            Slider(
                value = BackupRules.quietFrom.toFloat(),
                onValueChange = {
                    val h = it.roundToInt()
                    if (h != BackupRules.quietFrom) { feel(Feel.TICK); BackupRules.setQuietHours(context, h, BackupRules.quietTo) }
                },
                valueRange = 0f..23f, steps = 22,
                colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
            )
            Text("Until ${hourLabel(BackupRules.quietTo)}", color = Bright, fontSize = 14.sp)
            Slider(
                value = BackupRules.quietTo.toFloat(),
                onValueChange = {
                    val h = it.roundToInt()
                    if (h != BackupRules.quietTo) { feel(Feel.TICK); BackupRules.setQuietHours(context, BackupRules.quietFrom, h) }
                },
                valueRange = 0f..23f, steps = 22,
                colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
            )
        }
    }
    WhatsAppBackupControls()
    SwitchRow("Warn me about problems", "A full drive, or no backup for 3 days", BackupRules.alertsOn) {
        BackupRules.setAlerts(context, it)
        if (it) needNotifications()
    }
    SwitchRow("Weekly summary", "What was backed up in the last week", BackupRules.digestOn) {
        BackupRules.setDigest(context, it)
        if (it) needNotifications()
    }
}

/** The WhatsApp setting, and a button that counts WhatsApp files on the phone and on the drive. */
@Composable
fun WhatsAppBackupControls() {
    val context = LocalContext.current
    val prefs = remember { com.drivecloud.app.ui.AppPrefs(context) }
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<Camera.WhatsAppCheck?>(null) }
    var checking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    SwitchRow(
        "WhatsApp backup",
        "With Camera only, also back up WhatsApp photos and videos",
        prefs.backupWhatsApp
    ) { prefs.setBackupWhatsApp(it) }

    DcButton(onClick = {
        checking = true; failed = false
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Camera.whatsAppCheck(context) }.getOrNull() }
            result = r
            failed = r == null
            checking = false
        }
    }) { Text(if (checking) "Checking…" else "Check WhatsApp backup") }

    val r = result
    when {
        failed -> Text("Could not check. Is the computer on and connected?", color = Warn, fontSize = 12.sp)
        r != null && r.onPhone == 0 -> Text("No WhatsApp photos or videos found on this phone.", color = Muted, fontSize = 12.sp)
        r != null -> {
            val onDrive = r.onDrive
            val all = onDrive != null && onDrive >= r.onPhone
            Text(
                if (onDrive == null) "${r.onPhone} WhatsApp files on phone. Could not ask the computer."
                else "${onDrive} of ${r.onPhone} WhatsApp files are on the drive" +
                    if (all) "" else " · ${r.onPhone - onDrive} waiting",
                color = if (all) Good else Warn, fontWeight = FontWeight.SemiBold, fontSize = 13.sp
            )
            Text(
                if (r.waiting > 0) "${r.waiting} backup items are still in the queue"
                else if (r.last == 0L) "Nothing backed up yet" else "Last backup: ${DateUtils.getRelativeTimeSpanString(r.last)}",
                color = Muted, fontSize = 12.sp
            )
            if (!prefs.backupWhatsApp && prefs.backupCameraOnly) {
                Text("WhatsApp backup is off, so WhatsApp files are skipped in Camera only mode.", color = Warn, fontSize = 12.sp)
            }
        }
    }
}

private class Check(val ok: Boolean, val title: String, val detail: String)

/** A glance at whether backup is really working: a green tick, or a list of what needs attention. */
@Composable
fun BackupHealthCard(vm: CloudViewModel) {
    val context = LocalContext.current
    val feel = rememberFeel()
    BackupRules.load(context)
    var space by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    LaunchedEffect(vm.server.id, vm.online) {
        if (vm.online) space = vm.load { api -> api.stats(false).let { it.free to it.total } }.getOrNull()
    }
    val prefs = vm.prefs
    val failed = vm.transfers.count { it.source == "backup" && it.failed }
    val last = Camera.lastBackup(context)
    val checks = buildList {
        add(Check(prefs.backupOn, "Backup is on", if (prefs.backupOn) "New photos go to your drive" else "Switch it on above"))
        if (prefs.backupOn) {
            add(Check(!Camera.partial(context) && Camera.allowed(context), "Access to all photos",
                if (Camera.allowed(context) && !Camera.partial(context)) "Allowed" else "Allow all photos in Android settings"))
            add(Check(vm.online, "Computer reachable", if (vm.online) vm.server.name else "Is it on, with Tailscale connected?"))
            val fresh = last == 0L || System.currentTimeMillis() - last < 3 * 86_400_000L
            add(Check(fresh, "Recent backup",
                if (last == 0L) "Nothing sent yet" else DateUtils.getRelativeTimeSpanString(last).toString()))
            add(Check(failed == 0, "No failed uploads", if (failed == 0) "All good" else "$failed failed, see Transfers"))
            space?.let { (free, total) ->
                val fine = total <= 0 || (free >= total * 0.08 && free >= (10L shl 30))
                add(Check(fine, "Space on the drive", android.text.format.Formatter.formatFileSize(context, free) + " free"))
            }
            if (BackupRules.paused) add(Check(false, "Backup is paused", "Turn it back on under rules"))
        }
    }
    val bad = checks.count { !it.ok }
    LaunchedEffect(bad == 0) { if (bad == 0 && prefs.backupOn) feel(Feel.SUCCESS) }
    val tint by animateColorAsState(if (bad == 0) Good else Warn, spring(), label = "tint")
    val pop by animateFloatAsState(if (bad == 0) 1f else 0.92f, spring(0.45f, Spring.StiffnessLow), label = "pop")

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).graphicsLayer { scaleX = pop; scaleY = pop }.clip(CircleShape).background(tint),
                contentAlignment = Alignment.Center
            ) {
                Icon(if (bad == 0) Icons.Default.Check else Icons.Default.PriorityHigh, null, tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    if (bad == 0) "Backup is healthy" else if (bad == 1) "1 thing needs attention" else "$bad things need attention",
                    color = Bright, fontWeight = FontWeight.SemiBold
                )
                Text("Checked just now", color = Muted, fontSize = 12.sp)
            }
        }
        checks.forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (c.ok) Good else Warn))
                Spacer(Modifier.width(10.dp))
                Text(c.title, color = Bright, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Text(c.detail, color = Muted, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}
