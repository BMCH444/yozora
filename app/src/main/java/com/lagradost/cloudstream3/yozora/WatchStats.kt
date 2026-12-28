package com.lagradost.cloudstream3.yozora

import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit
import java.util.Calendar

/** What was watched in one day. [titles] has the seconds of each title. */
@Serializable
data class DayWatched(val titles: Map<String, Long> = emptyMap(), val finished: Set<Int> = emptySet()) {
    val seconds: Long get() = titles.values.sum()
}

/** The last seven days, today is the last one. */
data class WeekWatched(val days: List<Pair<Long, DayWatched>>) {
    val seconds: Long get() = days.sumOf { it.second.seconds }
    val finished: Int get() = days.flatMap { it.second.finished }.toSet().size
    val mostWatched: List<Pair<String, Long>>
        get() = days.flatMap { it.second.titles.entries }.groupBy({ it.key }, { it.value })
            .map { it.key to it.value.sum() }.sortedByDescending { it.second }.take(3)
}

fun weekOf(today: Long, days: Map<Long, DayWatched>) =
    WeekWatched((today - 6..today).map { it to (days[it] ?: DayWatched()) })

/** Counts the time a video really played. */
class WatchClock {
    private var last: Long? = null

    /** Returns the milliseconds since the last call. A long gap means it was not playing in between. */
    fun tick(now: Long, playing: Boolean): Long {
        val before = last
        last = if (playing) now else null
        val passed = if (before == null) 0 else now - before
        return if (playing && passed in 1..MAX_GAP) passed else 0
    }

    private companion object {
        const val MAX_GAP = 15_000L
    }
}

object WatchStats {
    private const val FOLDER = "yz_watched"
    private const val KEEP_DAYS = 35
    private val json = Json { ignoreUnknownKeys = true }
    private val folder get() = "$currentAccount/$FOLDER"

    /** Days since 1970 in the time zone of the phone. */
    fun today(): Long = Calendar.getInstance().let {
        TimeUnit.MILLISECONDS.toDays(it.timeInMillis + it.timeZone.getOffset(it.timeInMillis))
    }

    private fun read(day: Long): DayWatched = getKey<String>(folder, "$day")?.let {
        runCatching { json.decodeFromString(DayWatched.serializer(), it) }.getOrNull()
    } ?: DayWatched()

    private fun change(edit: (DayWatched) -> DayWatched) {
        if (YozoraPrefs.incognito.isOn) return
        val day = today()
        setKey(folder, "$day", json.encodeToString(DayWatched.serializer(), edit(read(day))))
    }

    @Synchronized
    fun addSeconds(title: String, seconds: Long) {
        if (seconds > 0 && title.isNotBlank()) change { it.copy(titles = it.titles + (title to (it.titles[title] ?: 0) + seconds)) }
    }

    @Synchronized
    fun addFinished(id: Int) = change { it.copy(finished = it.finished + id) }

    fun week(): WeekWatched {
        val today = today()
        getKeys(folder)?.forEach { key ->
            val day = key.substringAfterLast('/').toLongOrNull() ?: return@forEach
            if (day < today - KEEP_DAYS) removeKey(folder, "$day")
        }
        return weekOf(today, (today - 6..today).associateWith(::read))
    }

    fun clear() {
        removeKeys(folder)
    }
}
