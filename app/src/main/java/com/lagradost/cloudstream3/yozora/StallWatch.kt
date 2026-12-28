package com.lagradost.cloudstream3.yozora

/**
 * Decides when a link is too slow to keep. All the times are in milliseconds.
 *
 * One long wait is enough, and so are many short ones close together.
 */
class StallWatch(
    val startLimit: Long = 20_000,
    val limit: Long = 12_000,
    private val shortWait: Long = 1_500,
    private val maxWaits: Int = 4,
    private val window: Long = 120_000,
) {
    private var waitingSince: Long? = null
    private var hasPlayed = false
    private val waits = ArrayDeque<Long>()

    fun onNewLink() {
        waitingSince = null
        hasPlayed = false
        waits.clear()
    }

    /** How long this wait may take. */
    val currentLimit: Long get() = if (hasPlayed) limit else startLimit

    fun onWaiting(now: Long) {
        if (waitingSince == null) waitingSince = now
    }

    fun onPlaying(now: Long) {
        val since = waitingSince
        waitingSince = null
        // Jumping in a video that is fine only takes a moment, that is not a slow link
        if (hasPlayed && since != null && now - since >= shortWait) waits.addLast(now)
        hasPlayed = true
    }

    /** Paused or ended, nobody is waiting. */
    fun onStopped() {
        waitingSince = null
    }

    fun isTooSlow(now: Long): Boolean {
        while (waits.isNotEmpty() && now - waits.first() > window) waits.removeFirst()
        return waits.size >= maxWaits || waitingSince?.let { now - it >= currentLimit } == true
    }
}
