package com.drivecloud.app

import android.app.Application
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** Keeps a short history of crashes, so the reason can be sent to be fixed. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val text = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
                val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
                val entry = "----- ${java.util.Date()} · version $version · thread ${thread.name}\n${text.take(3000)}\n"
                val file = File(filesDir, CRASH_FILE)
                val kept = (if (file.exists()) file.readText() else "") + entry
                // The newest reports only, so the file never grows without limit
                file.writeText(kept.takeLast(MAX_CHARS))
            }
            previous?.uncaughtException(thread, error)
        }
    }

    companion object {
        const val CRASH_FILE = "crash-history.txt"
        private const val MAX_CHARS = 20_000
    }
}
