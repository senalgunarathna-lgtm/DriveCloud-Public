package com.drivecloud.app

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.drivecloud.app.transfer.BackupRules
import com.drivecloud.app.transfer.Camera
import com.drivecloud.app.transfer.Scheduler
import com.drivecloud.app.transfer.Transfers

/** Opened from the home-screen shortcut: pauses or resumes backup and goes away at once. */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BackupRules.load(this)
        if (intent?.action == "com.drivecloud.app.BACKUP_NOW") {
            // Look for new photos and videos now, then start the queue, off the main thread
            val app = applicationContext
            Toast.makeText(this, "Backup started", Toast.LENGTH_SHORT).show()
            Thread {
                Transfers.init(app)
                Camera.scan(app)
                Scheduler.kick(app)
            }.start()
        } else {
            BackupRules.setPaused(this, !BackupRules.paused)
            Toast.makeText(this, if (BackupRules.paused) "Backup paused" else "Backup is running again", Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}
