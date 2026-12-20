package com.drivecloud.app.transfer

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns as Column
import com.drivecloud.app.data.ApiException
import com.drivecloud.app.data.CloudApi
import com.drivecloud.app.data.Servers
import com.drivecloud.app.ui.AppPrefs

/** A photo or video on the phone, and the album it is in. */
/** [added] is when the phone got the file, in seconds, or 0 if unknown. */
data class PhoneMedia(val id: Long, val album: String, val source: Source, val added: Long = 0)

/** Automatic backup: finds new photos and videos and queues them for upload. */
object Camera {

    /** How many new photos and videos are queued at a time, and how many may wait before more are added. */
    private const val BATCH = 200
    private const val MAX_WAITING = 300

    /** What to ask for when backup is switched on. */
    val permissions: Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            add(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        add(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }.toTypedArray()

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** True if the app may see the whole gallery, or the photos the user picked. */
    fun allowed(context: Context): Boolean = when {
        Build.VERSION.SDK_INT >= 34 && granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> true
        Build.VERSION.SDK_INT >= 33 -> granted(context, Manifest.permission.READ_MEDIA_IMAGES)
        else -> granted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** True if Android only lets us see the photos the user picked, so backup can't get everything. */
    fun partial(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 34 &&
            granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) &&
            !granted(context, Manifest.permission.READ_MEDIA_IMAGES)

    /**
     * Photos and videos added since [since] (in seconds). Without gallery access Android shows
     * only the files this app made itself.
     */
    /** What the WhatsApp check found: files on the phone, how many the drive has, and what waits. */
    data class WhatsAppCheck(val onPhone: Int, val onDrive: Int?, val waiting: Int, val last: Long)

    /** Counts WhatsApp photos and videos on the phone and on the drive, so the user can see it works. */
    fun whatsAppCheck(context: Context): WhatsAppCheck {
        val prefs = AppPrefs(context)
        val found = find(context, 0, false, onlyWhatsApp = true).take(3000)
        // null means the PC could not be asked right now
        val present: Int? = if (found.isEmpty()) 0 else alreadyOnDrive(context, prefs, found)?.size
        val waiting = Transfers.all().count { it.source == "backup" && !it.done && !it.failed }
        return WhatsAppCheck(found.size, present, waiting, lastBackup(context))
    }

    fun find(
        context: Context, since: Long, cameraOnly: Boolean, whatsApp: Boolean = false, onlyWhatsApp: Boolean = false
    ): List<PhoneMedia> {
        val columns = arrayOf(
            Column._ID, Column.DISPLAY_NAME, Column.SIZE, Column.DATE_MODIFIED, Column.MEDIA_TYPE, Column.BUCKET_DISPLAY_NAME,
            Column.DATE_ADDED
        )
        var where = "${Column.MEDIA_TYPE} IN (?, ?) AND ${Column.DATE_ADDED} >= ?"
        val args = mutableListOf(
            Column.MEDIA_TYPE_IMAGE.toString(), Column.MEDIA_TYPE_VIDEO.toString(), since.toString()
        )
        // Files downloaded from the drive must not be sent straight back to it
        listOf("Download/DriveCloud", "Pictures/DriveCloud", "Movies/DriveCloud").forEach {
            where += " AND ${Column.RELATIVE_PATH} NOT LIKE ?"
            args.add("$it/%")
        }
        if (onlyWhatsApp) {
            where += " AND ${Column.RELATIVE_PATH} LIKE ?"
            args.add("Android/media/com.whatsapp%")
        } else if (cameraOnly) {
            // Camera folder, and optionally the WhatsApp media folders (Android 11+ keeps them here)
            where += if (whatsApp) {
                " AND (${Column.RELATIVE_PATH} LIKE ? OR ${Column.RELATIVE_PATH} LIKE ?)"
            } else {
                " AND ${Column.RELATIVE_PATH} LIKE ?"
            }
            args.add("DCIM/%")
            if (whatsApp) args.add("Android/media/com.whatsapp%")
        }

        val found = mutableListOf<PhoneMedia>()
        context.contentResolver.query(
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), columns, where, args.toTypedArray(),
            "${Column._ID} ASC"
        )?.use { row ->
            while (row.moveToNext()) {
                val id = row.getLong(0)
                val size = row.getLong(2)
                if (size <= 0) continue
                val base = if (row.getInt(4) == Column.MEDIA_TYPE_VIDEO) {
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                }
                // The album becomes a folder on the drive
                val album = row.getString(5).orEmpty()
                    .replace(Regex("""[<>:"/\\|?*]"""), "_").trim().trimEnd('.').ifEmpty { "Other" }
                found.add(
                    PhoneMedia(
                        id, album,
                        Source(ContentUris.withAppendedId(base, id), row.getString(1), size, row.getLong(3).toDouble()),
                        row.getLong(6)
                    )
                )
            }
        }
        return found
    }

    /** Queues anything not queued before. Returns how many were added. */
    @Synchronized
    fun scan(context: Context): Int {
        val prefs = AppPrefs(context)
        if (!prefs.backupOn || !allowed(context)) return 0

        // Wait until the queue has drained: thousands of queued files make the app slow
        val waiting = Transfers.all().count { it.source == "backup" && !it.done && !it.failed }
        if (waiting > MAX_WAITING) return 0

        val seen = seen(context)
        // A few hundred at a time; the rest are picked up by later scans
        val found = find(context, prefs.backupSince, prefs.backupCameraOnly, prefs.backupWhatsApp)
            .filter { it.id.toString() !in seen }
            .take(BATCH)
        if (found.isEmpty()) return 0

        // Files the drive already has (after a reinstall, say) are marked done, not queued again.
        // If the PC can't answer, nothing is queued or marked: the next scan asks again.
        val present = alreadyOnDrive(context, prefs, found) ?: return 0
        val queue = found.filterIndexed { index, _ -> index !in present }
        if (queue.isNotEmpty()) {
            Transfers.backup(
                context,
                queue.map { it.source to "${prefs.backupFolder}/${BackupRules.folderFor(context, it)}" },
                prefs.backupServerId,
                prefs.backupDrive
            )
        }
        store(context).edit().putStringSet("seen", seen + found.map { it.id.toString() }).apply()
        return queue.size
    }

    /**
     * Positions in [found] that the drive already has, or null if the PC can't be asked right now.
     * A PC app from before the bulk question existed is asked about each file instead.
     */
    private fun alreadyOnDrive(context: Context, prefs: AppPrefs, found: List<PhoneMedia>): Set<Int>? {
        Servers.init(context)
        val server = Servers.all.firstOrNull { it.id == prefs.backupServerId } ?: return null
        val drive = server.copy(drive = prefs.backupDrive)
        val api = CloudApi { drive }
        fun pathOf(m: PhoneMedia) = "${prefs.backupFolder}/${BackupRules.folderFor(context, m)}/${m.source.name}"
        try {
            return api.have(found.map { Triple(pathOf(it), it.source.size, it.source.modified) })
        } catch (e: ApiException) {
            // Anything but "this PC app doesn't know that question" means try again later
            if (e.code != 404 && e.code != 405) return null
        } catch (e: Exception) {
            return null
        }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        return try {
            found.mapIndexed { index, m ->
                index to pool.submit<Boolean> {
                    api.uploadStatus(pathOf(m), "check-${m.id}", m.source.size, m.source.modified).complete
                }
            }.filter { (_, answer) -> answer.get() }.map { it.first }.toSet()
        } catch (e: Exception) {
            null
        } finally {
            pool.shutdownNow()
        }
    }

    private fun store(context: Context) = context.getSharedPreferences("drivecloud_backup", Context.MODE_PRIVATE)

    private fun seen(context: Context): Set<String> = store(context).getStringSet("seen", emptySet()).orEmpty()

    /** How many photos and videos backup has picked up so far. */
    fun foundCount(context: Context): Int = seen(context).size

    /** When a file was last backed up, or 0. */
    fun lastBackup(context: Context): Long = store(context).getLong("last", 0)

    fun markDone(context: Context) {
        store(context).edit().putLong("last", System.currentTimeMillis()).apply()
    }

    /** Lets these be picked up again, for example after the backup folder changed. */
    @Synchronized
    fun forget(context: Context, ids: Collection<String>) {
        store(context).edit().putStringSet("seen", seen(context) - ids.toSet()).apply()
    }

    /** Forgets what was already queued. The PC still skips files it has. */
    fun reset(context: Context) {
        store(context).edit().clear().apply()
    }
}
