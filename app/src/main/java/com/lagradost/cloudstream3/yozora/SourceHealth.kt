package com.lagradost.cloudstream3.yozora

import android.content.Context
import androidx.core.content.edit
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

enum class Health { Unknown, Works, Down }

/** How many times in a row a source failed. Null when it was never asked. */
fun healthOf(failures: Int?): Health = when (failures) {
    null -> Health.Unknown
    // One failure happens to everyone
    0, 1 -> Health.Works
    else -> Health.Down
}

/** Remembers which sources answered the last time they were asked. */
object SourceHealth {
    private val store get() = CloudStreamApp.context?.getSharedPreferences("yozora_sources", Context.MODE_PRIVATE)

    private val state by lazy {
        MutableStateFlow(store?.all.orEmpty().mapNotNull { (name, value) -> (value as? Int)?.let { name to it } }.toMap())
    }
    val failures: StateFlow<Map<String, Int>> get() = state

    fun of(source: String): Health = healthOf(state.value[source])

    fun record(source: String, answered: Boolean) {
        val context = CloudStreamApp.context ?: return
        // Without internet nobody answers, that says nothing about the source
        if (!answered && !context.isOnline()) return
        val before = state.value[source]
        val now = if (answered) 0 else (before ?: 0) + 1
        if (now == before) return
        state.update { it + (source to now) }
        store?.edit { putInt(source, now) }
    }

    /** Asks a source for something small. [APIRepository] writes down how it went. */
    suspend fun check(api: MainAPI) {
        val repository = APIRepository(api)
        val answered = if (api.hasMainPage && api.mainPage.isNotEmpty()) repository.getMainPage(1, 0)
        else repository.search("love", 1)
        // The user asked now, so do not wait for a second failure
        if (answered is Resource.Failure) record(api.name, false)
    }
}
