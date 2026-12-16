package com.fortnitecloudsync.ui

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager

/**
 * Speaks one countdown sentence with the phone's own speech output.
 *
 * The event is `TYPE_ANNOUNCEMENT`, which TalkBack puts in its queue instead of
 * cutting in. A TalkBack sentence that is being read finishes first, so the count
 * never talks over the screen reader. Nothing is spoken when no screen reader is
 * running.
 */
object CountdownAnnouncer {

    /**
     * The last sentence this process said.
     *
     * A rotation builds the screen again, and the countdown effect runs again with
     * the same sentence, so the last count was said twice. One sentence said twice
     * in a row is that repeat: the countdown only ever says a new number.
     */
    private var last: String? = null
    private var lastId: Long = 0L

    /** True when this sentence is new, and it is then remembered. False for a repeat. */
    fun shouldSay(sentence: String): Boolean {
        if (sentence.isBlank() || sentence == last) return false
        last = sentence
        return true
    }

    /**
     * True when this countdown id is new. A rotation repeats the same id, so it is
     * not said twice. A new match gets a new id, so the same sentence as the last
     * match can be said again.
     */
    fun shouldSay(sentence: String, id: Long): Boolean {
        if (sentence.isBlank()) return false
        if (id > 0L) {
            if (id == lastId) return false
            lastId = id
            last = sentence
            return true
        }
        return shouldSay(sentence)
    }

    fun announce(context: Context, sentence: String, id: Long = 0L) {
        if (!shouldSay(sentence, id)) return
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            ?: return
        if (!manager.isEnabled) return
        val event = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            AccessibilityEvent(AccessibilityEvent.TYPE_ANNOUNCEMENT)
        } else {
            @Suppress("DEPRECATION")
            AccessibilityEvent.obtain(AccessibilityEvent.TYPE_ANNOUNCEMENT)
        }
        event.packageName = context.packageName
        event.className = CountdownAnnouncer::class.java.name
        event.text.add(sentence)
        manager.sendAccessibilityEvent(event)
    }

    /** Forget what was said, for a test or a fresh session. */
    internal fun reset() {
        last = null
        lastId = 0L
    }
}
