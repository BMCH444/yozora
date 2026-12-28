package com.lagradost.cloudstream3.yozora

/** What the user asked for in the player, the player itself does the waiting. */
object SleepTimer {
    var minutes: Int? = null
        private set
    var afterEpisode = false
        private set

    val isOn: Boolean get() = minutes != null || afterEpisode

    fun setMinutes(value: Int) {
        clear()
        minutes = value
    }

    fun setAfterEpisode() {
        clear()
        afterEpisode = true
    }

    /** Both places that start the next episode look at [afterEpisode], so it is only reset here. */
    fun onEpisodeChanged() {
        afterEpisode = false
    }

    fun clear() {
        minutes = null
        afterEpisode = false
    }
}
