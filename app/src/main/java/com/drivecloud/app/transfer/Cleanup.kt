package com.drivecloud.app.transfer

import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
import com.drivecloud.app.data.ApiException
import com.drivecloud.app.data.CloudApi
import com.drivecloud.app.data.Servers
import com.drivecloud.app.ui.AppPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Removes photos and videos from the phone once they are safely on the drive.
 *
 * Nothing is offered for deletion unless the drive is reached right now and shows a file of the
 * same name and exactly the same size in the backup folder. Android itself then asks before
 * anything is removed, unless the user has allowed the app to manage media.
 */
object Cleanup {
    /** Android can only ask for this from version 11. */
    val supported get() = Build.VERSION.SDK_INT >= 30

    private fun prefs(context: Context) = context.getSharedPreferences("drivecloud_cleanup", Context.MODE_PRIVATE)

    /** How many hours a backed-up photo or video stays on the phone, or 0 for never removing them. */
    fun keepHours(context: Context): Int {
        val p = prefs(context)
        return p.getInt("keepHours", p.getInt("keepDays", 0) * 24)
    }

    fun setKeepHours(context: Context, hours: Int) {
        prefs(context).edit().putInt("keepHours", hours.coerceIn(0, 8760)).apply()
    }

    /** Pictures marked "always keep on this phone": never offered for removal, whatever the timer says. */
    fun pinned(context: Context): Set<Long> =
        prefs(context).getStringSet("pinned", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

    fun setPinned(context: Context, id: Long, on: Boolean) {
        val now = prefs(context).getStringSet("pinned", emptySet()).orEmpty().toMutableSet()
        if (on) now.add(id.toString()) else now.remove(id.toString())
        prefs(context).edit().putStringSet("pinned", now).apply()
    }

    /** Whether pictures you marked as favorites on the drive also stay on the phone. */
    fun keepFavorites(context: Context): Boolean = prefs(context).getBoolean("keepFav", true)

    fun setKeepFavorites(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("keepFav", on).apply()
    }

    private fun favoriteNames(context: Context, app: AppPrefs): Set<String> {
        if (!keepFavorites(context)) return emptySet()
        val saved = context.getSharedPreferences("drivecloud_extra", Context.MODE_PRIVATE)
            .getString("favorites:${app.backupServerId}:${app.backupDrive}", "").orEmpty()
        return saved.split("\n").filter { it.isNotBlank() }.map { it.substringAfterLast('/') }.toSet()
    }

    /**
     * Backed-up photos and videos that have been on the phone since before [cutoff] (in seconds).
     * Each one is checked against the drive first, so nothing is offered unless the drive has it.
     */
    suspend fun olderThan(context: Context, cutoff: Long): List<PhoneMedia> =
        safeToDelete(context, 0).filter { it.added in 1..cutoff }

    /**
     * Backed-up items that were checked against the drive. [addedSince] limits it to files that
     * arrived on the phone after that time.
     */
    suspend fun safeToDelete(context: Context, addedSince: Long): List<PhoneMedia> = withContext(Dispatchers.IO) {
        val app = AppPrefs(context)
        val server = Servers.find(app.backupServerId)?.takeIf { it.canWrite } ?: return@withContext emptyList()
        if (!supported || !Camera.allowed(context)) return@withContext emptyList()
        val api = CloudApi { server.copy(drive = app.backupDrive) }
        if (!api.ping()) return@withContext emptyList()

        val keep = pinned(context)
        val loved = favoriteNames(context, app)
        Camera.find(context, addedSince, app.backupCameraOnly)
            .filter { it.id !in keep && it.source.name !in loved }
            .groupBy { "${app.backupFolder}/${BackupRules.folderFor(context, it)}" }
            .flatMap { (folder, items) ->
                val there = try {
                    api.list(folder).associate { it.name to it.size }
                } catch (e: ApiException) {
                    emptyMap()
                } catch (e: java.io.IOException) {
                    emptyMap()
                }
                items.filter { there[it.source.name] == it.source.size }
            }
    }

    /** A file on the drive's backup folder that this phone no longer has. */
    data class Missing(val path: String, val size: Long)

    /** Names and sizes of every photo and video on the phone, wherever it is. */
    private fun onPhone(context: Context): Set<Pair<String, Long>> {
        val columns = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE)
        val found = HashSet<Pair<String, Long>>()
        listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).forEach { uri ->
            context.contentResolver.query(uri, columns, null, null, null)?.use { row ->
                while (row.moveToNext()) found.add(row.getString(0).orEmpty() to row.getLong(1))
            }
        }
        return found
    }

    /** What was backed up and is not on the phone any more. Null when the drive can't be reached. */
    suspend fun missingFromPhone(context: Context): List<Missing>? = withContext(Dispatchers.IO) {
        val app = AppPrefs(context)
        val server = Servers.find(app.backupServerId)?.takeIf { it.canWrite } ?: return@withContext null
        val api = CloudApi { server.copy(drive = app.backupDrive) }
        if (!api.ping()) return@withContext null
        val here = onPhone(context)
        runCatching {
            api.list(app.backupFolder).filter { it.isDirectory }.flatMap { album ->
                api.list("${app.backupFolder}/${album.name}")
                    .filter { !it.isDirectory && (it.name to it.size) !in here }
                    .map { Missing("${app.backupFolder}/${album.name}/${it.name}", it.size) }
            }
        }.getOrNull()
    }

    /** What to launch so that Android removes these (after asking the user). */
    fun request(context: Context, items: List<PhoneMedia>): IntentSender? {
        if (!supported || items.isEmpty()) return null
        // Android limits how much can be asked for in one go
        return MediaStore.createDeleteRequest(context.contentResolver, items.take(500).map { it.source.uri })
            .intentSender
    }
}
