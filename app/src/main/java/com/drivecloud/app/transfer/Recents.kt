package com.drivecloud.app.transfer

import android.content.Context

/** A file this phone put on a drive, and when. */
data class Added(val serverId: String, val drive: String, val path: String, val time: Long)

/**
 * What this phone has sent to the drive lately, newest first, so the Recent list can show it.
 * Files the drive already had (so nothing was sent) are not recorded.
 */
object Recents {
    private const val MAX = 300

    private fun store(context: Context) =
        context.applicationContext.getSharedPreferences("drivecloud_recent", Context.MODE_PRIVATE)

    @Synchronized
    fun add(context: Context, serverId: String, drive: String, path: String) {
        val line = listOf(System.currentTimeMillis(), serverId, drive, path).joinToString("\t")
        val old = store(context).getString("list", "").orEmpty().lineSequence().filter { it.isNotBlank() }
        val kept = (sequenceOf(line) + old).take(MAX).joinToString("\n")
        store(context).edit().putString("list", kept).apply()
    }

    fun list(context: Context, serverId: String, drive: String): List<Added> =
        store(context).getString("list", "").orEmpty().lineSequence().mapNotNull { line ->
            val p = line.split("\t", limit = 4)
            if (p.size < 4) null else p[0].toLongOrNull()?.let { Added(p[1], p[2], p[3], it) }
        }.filter { it.serverId == serverId && it.drive == drive }.toList()
}
