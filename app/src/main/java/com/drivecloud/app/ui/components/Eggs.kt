package com.drivecloud.app.ui.components

import android.content.Context
import android.widget.Toast

/** Small hidden surprises. Each is found by tapping one spot a set number of times, and is remembered. */
object Eggs {

    class Egg(val id: String, val hint: String, val reward: String, val taps: Int)

    val all = listOf(
        Egg("logo", "Tap the Drive Cloud logo seven times.", "The logo is a disk. It likes to spin.", 7),
        Egg("settings", "Tap the Settings heading five times.", "The real settings hide in plain sight.", 5),
        Egg("photos", "Tap the Photos heading five times.", "Every picture has a story, even the blurry ones.", 5),
        Egg("quiet", "Tap “Nothing transferring” three times.", "Patience is a feature. So is this.", 3),
    )

    /** Taps in a row count only while they come quickly. */
    private const val GAP_MS = 1_500L
    private val counts = HashMap<String, Pair<Int, Long>>()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("drivecloud_eggs", Context.MODE_PRIVATE)

    fun found(context: Context): Set<String> = prefs(context).getStringSet("found", emptySet()).orEmpty()

    /**
     * Counts one tap on [id]. On the tap that finds it, says so, gives a success tap and returns true.
     */
    @Synchronized
    fun tap(context: Context, id: String, feel: (Feel) -> Unit): Boolean {
        val egg = all.firstOrNull { it.id == id } ?: return false
        if (id in found(context)) return false
        val now = System.currentTimeMillis()
        val (before, last) = counts[id] ?: (0 to 0L)
        val n = if (now - last > GAP_MS) 1 else before + 1
        if (n < egg.taps) {
            counts[id] = n to now
            return false
        }
        counts.remove(id)
        prefs(context).edit().putStringSet("found", found(context) + id).apply()
        feel(Feel.SUCCESS)
        Toast.makeText(context, "Secret found: ${egg.reward}", Toast.LENGTH_LONG).show()
        return true
    }

    /** What the Settings screen lists: each secret's hint, or its reward once found. */
    fun summary(context: Context): String {
        val done = found(context)
        return all.joinToString("\n\n") { egg ->
            if (egg.id in done) "✓  ${egg.reward}" else "?  ${egg.hint}"
        }
    }
}
