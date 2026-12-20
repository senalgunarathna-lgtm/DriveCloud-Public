package com.drivecloud.app.transfer

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.drivecloud.app.MainActivity
import com.drivecloud.app.R
import com.drivecloud.app.data.CloudApi
import com.drivecloud.app.data.Servers
import com.drivecloud.app.ui.AppPrefs
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * The rules for when and where backup runs: the folder layout, charging only, quiet hours and a
 * pause switch, plus the alerts and weekly summary. Settings are kept in their own small file.
 */
object BackupRules {
    enum class Layout(val label: String) {
        ALBUM("By app or album"), MONTH("By month"), MONTH_ALBUM("Month and album")
    }

    private var loaded = false
    var layout by mutableStateOf(Layout.ALBUM); private set
    var chargingOnly by mutableStateOf(false); private set
    var quietOn by mutableStateOf(false); private set
    var quietFrom by mutableIntStateOf(23); private set
    var quietTo by mutableIntStateOf(7); private set
    var paused by mutableStateOf(false); private set
    var alertsOn by mutableStateOf(true); private set
    var digestOn by mutableStateOf(true); private set

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("drivecloud_rules", Context.MODE_PRIVATE)

    @Synchronized
    fun load(c: Context) {
        if (loaded) return
        val p = sp(c)
        layout = runCatching { Layout.valueOf(p.getString("layout", "")!!) }.getOrDefault(Layout.ALBUM)
        chargingOnly = p.getBoolean("charging", false)
        quietOn = p.getBoolean("quietOn", false)
        quietFrom = p.getInt("quietFrom", 23)
        quietTo = p.getInt("quietTo", 7)
        paused = p.getBoolean("paused", false)
        alertsOn = p.getBoolean("alerts", true)
        digestOn = p.getBoolean("digest", true)
        loaded = true
    }

    fun setLayout(c: Context, v: Layout) { load(c); layout = v; sp(c).edit().putString("layout", v.name).apply() }
    fun setCharging(c: Context, v: Boolean) { load(c); chargingOnly = v; sp(c).edit().putBoolean("charging", v).apply() }
    fun setQuiet(c: Context, v: Boolean) { load(c); quietOn = v; sp(c).edit().putBoolean("quietOn", v).apply() }
    fun setQuietHours(c: Context, from: Int, to: Int) {
        load(c); quietFrom = from; quietTo = to
        sp(c).edit().putInt("quietFrom", from).putInt("quietTo", to).apply()
    }
    fun setPaused(c: Context, v: Boolean) {
        load(c); paused = v; sp(c).edit().putBoolean("paused", v).apply()
        if (!v) Scheduler.kick(c)
        TileService.requestListeningState(c, android.content.ComponentName(c, BackupTile::class.java))
    }
    fun setAlerts(c: Context, v: Boolean) { load(c); alertsOn = v; sp(c).edit().putBoolean("alerts", v).apply() }
    fun setDigest(c: Context, v: Boolean) { load(c); digestOn = v; sp(c).edit().putBoolean("digest", v).apply() }

    /** The folder on the drive, inside the backup folder, that a photo or video goes into. */
    fun folderFor(c: Context, m: PhoneMedia): String {
        load(c)
        if (layout == Layout.ALBUM) return m.album
        val month = SimpleDateFormat("yyyy-MM", Locale.US).format(Date((m.source.modified * 1000).toLong()))
        return if (layout == Layout.MONTH) month else "$month ${m.album}"
    }

    private fun charging(c: Context): Boolean {
        val intent = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    private fun inQuietHours(): Boolean {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return if (quietFrom == quietTo) false
        else if (quietFrom < quietTo) hour in quietFrom until quietTo
        else hour >= quietFrom || hour < quietTo
    }

    /** Why backup should wait right now, or null when it may run. */
    fun blockReason(c: Context): String? {
        load(c)
        return when {
            paused -> "Backup is paused"
            chargingOnly && !charging(c) -> "Waiting for the charger"
            quietOn && inQuietHours() -> "Quiet hours until ${"%02d".format(quietTo)}:00"
            else -> null
        }
    }

    // ---- what reached the drive, for the weekly summary

    @Synchronized
    fun landed(c: Context, bytes: Long) {
        val key = "day:" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val p = sp(c)
        val old = p.getString(key, "0,0").orEmpty().split(",")
        p.edit().putString(key, "${(old[0].toIntOrNull() ?: 0) + 1},${(old.getOrNull(1)?.toLongOrNull() ?: 0) + bytes}").apply()
    }

    /** Files and bytes backed up during the last [days] days. */
    fun lastDays(c: Context, days: Int): Pair<Int, Long> {
        val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        var files = 0
        var bytes = 0L
        for (i in 0 until days) {
            val day = fmt.format(Date(System.currentTimeMillis() - i * 86_400_000L))
            val v = sp(c).getString("day:$day", null)?.split(",") ?: continue
            files += v[0].toIntOrNull() ?: 0
            bytes += v.getOrNull(1)?.toLongOrNull() ?: 0
        }
        return files to bytes
    }

    fun lastNotified(c: Context, kind: String) = sp(c).getLong("notified:$kind", 0)
    fun markNotified(c: Context, kind: String) { sp(c).edit().putLong("notified:$kind", System.currentTimeMillis()).apply() }
}

/** Once a day: warns about a nearly full drive or a backup that has stopped, and sends the weekly summary. */
class HealthWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        BackupRules.load(c)
        val prefs = AppPrefs(c)
        val day = 86_400_000L
        val now = System.currentTimeMillis()

        if (BackupRules.alertsOn && prefs.backupOn) {
            val last = Camera.lastBackup(c)
            if (last > 0 && now - last > 3 * day && now - BackupRules.lastNotified(c, "stale") > 2 * day) {
                tell(c, 11, "Backup hasn't run for ${(now - last) / day} days",
                    "Check that your computer is on and Tailscale is connected.")
                BackupRules.markNotified(c, "stale")
            }
            if (now - BackupRules.lastNotified(c, "space") > 2 * day) {
                Servers.init(c)
                val server = Servers.all.firstOrNull { it.id == prefs.backupServerId }
                val stats = runCatching {
                    CloudApi { server!!.copy(drive = prefs.backupDrive) }.stats(false)
                }.getOrNull()
                if (stats != null && stats.total > 0 && (stats.free < stats.total * 0.08 || stats.free < 10L shl 30)) {
                    val gb = stats.free / (1L shl 30)
                    tell(c, 12, "Your drive is almost full", "Only $gb GB left. Free some space so backup can carry on.")
                    BackupRules.markNotified(c, "space")
                }
            }
        }
        if (BackupRules.digestOn && prefs.backupOn && now - BackupRules.lastNotified(c, "digest") > 7 * day) {
            val (files, bytes) = BackupRules.lastDays(c, 7)
            if (files > 0) {
                tell(c, 13, "Your week in backup",
                    "$files photos and videos (${android.text.format.Formatter.formatFileSize(c, bytes)}) reached your drive.")
            }
            BackupRules.markNotified(c, "digest")
        }
        return Result.success()
    }

    private fun tell(c: Context, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("health", "Backup health", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(
            id,
            NotificationCompat.Builder(c, "health")
                .setSmallIcon(R.drawable.ic_stat_cloud)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                .build()
        )
    }
}

/** The Quick Settings tile: tap to pause or carry on with backup. */
class BackupTile : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        if (!AppPrefs(this).backupOn) {
            val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION") startActivityAndCollapse(open)
            }
            return
        }
        BackupRules.load(this)
        BackupRules.setPaused(this, !BackupRules.paused)
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        BackupRules.load(this)
        val on = AppPrefs(this).backupOn
        tile.label = "Backup"
        tile.state = if (on && !BackupRules.paused) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when {
                !on -> "Off"
                BackupRules.paused -> "Paused"
                else -> "On"
            }
        }
        tile.updateTile()
    }
}
