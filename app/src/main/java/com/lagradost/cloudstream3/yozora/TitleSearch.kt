package com.lagradost.cloudstream3.yozora

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.search.SEARCH_HISTORY_KEY
import com.lagradost.cloudstream3.ui.search.SearchHistoryItem
import com.lagradost.cloudstream3.ui.search.SearchSuggestionApi
import com.lagradost.cloudstream3.utils.AppContextUtils.filterProviderByPreferredMedia
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What was searched before, the newest first. */
object SearchHistory {
    private val folder get() = "$currentAccount/$SEARCH_HISTORY_KEY"

    // Written under the same names as before, so old searches stay and the TV layout sees the same list
    fun list(): List<SearchHistoryItem> =
        getKeys(folder).orEmpty().mapNotNull { getKey<SearchHistoryItem>(it) }.sortedByDescending { it.searchedAt }

    fun add(text: String) {
        if (YozoraPrefs.incognito.isOn) return
        val key = text.hashCode().toString()
        setKey(folder, key, SearchHistoryItem(System.currentTimeMillis(), text, emptyList(), key))
    }

    /** The [SearchHistoryItem.key] is only the last part of the place where it is kept. */
    fun remove(item: SearchHistoryItem) = removeKey(folder, item.key)

    fun clear() {
        removeKeys(folder)
    }
}

/** Something to search for. The picture and the kind are only there for known titles. */
data class Suggestion(val name: String, val poster: String? = null, val kind: TitleKind? = null, val year: Int? = null)

/** One search in all the sources, under every name the title has. It stays while other tabs are open. */
class TitleSearch : ViewModel() {
    var typed by mutableStateOf("")
        private set
    var searched by mutableStateOf("")
        private set
    var loading by mutableStateOf(false)
        private set
    var groups by mutableStateOf<List<TitleGroup>>(emptyList())
        private set
    var page by mutableStateOf(SearchPage.Empty)
        private set
    var suggestions by mutableStateOf<List<Suggestion>>(emptyList())
        private set
    val history = mutableStateListOf<SearchHistoryItem>()

    private var searching: Job? = null
    private var suggesting: Job? = null
    private var merging: Job? = null

    fun reloadHistory() {
        history.clear()
        history.addAll(SearchHistory.list())
    }

    fun forget(item: SearchHistoryItem) {
        SearchHistory.remove(item)
        reloadHistory()
    }

    fun forgetAll() {
        SearchHistory.clear()
        reloadHistory()
    }

    fun type(text: String) {
        typed = text
        suggesting?.cancel()
        if (text.trim().length < 2) {
            suggestions = emptyList()
            return
        }
        suggesting = viewModelScope.launch {
            delay(300)
            suggestions = suggest(text.trim())
        }
    }

    /** Real titles with their picture. Without an answer the plain words have to do. */
    private suspend fun suggest(text: String): List<Suggestion> = withContext(Dispatchers.IO) {
        val known = try {
            OneName.suggest(text)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
        known.ifEmpty { SearchSuggestionApi.getSuggestions(text).take(6).map { Suggestion(it) } }
    }

    fun clear() {
        searching?.cancel()
        merging?.cancel()
        suggesting?.cancel()
        typed = ""
        searched = ""
        groups = emptyList()
        page = SearchPage.Empty
        suggestions = emptyList()
        loading = false
        reloadHistory()
    }

    fun search(context: Context, text: String) {
        val query = text.trim()
        if (query.isEmpty()) return
        searching?.cancel()
        merging?.cancel()
        suggesting?.cancel()
        suggestions = emptyList()
        typed = query
        searched = query
        groups = emptyList()
        page = SearchPage.Empty
        loading = true
        SearchHistory.add(query)
        val sources = context.filterProviderByPreferredMedia(hasHomePageIsRequired = false)
        searching = viewModelScope.launch {
            // The code of a source may not stop when asked, so it does not run in our own scope
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                run(scope, query, sources)
            } finally {
                scope.cancel()
            }
        }
    }

    private suspend fun run(scope: CoroutineScope, query: String, sources: List<MainAPI>) {
        val found = LinkedHashMap<String, List<SearchResponse>>()
        val meaning = scope.async { withTimeoutOrNull(25_000) { OneName.work(query) } }
        var work: Work? = null
        // Sources find little for "film X 2024 subtitled"
        val words = cleanTitle(query).name

        fun show() {
            val lists = found.values.toList()
            val now = work
            merging?.cancel()
            merging = viewModelScope.launch {
                val (all, sorted) = withContext(Dispatchers.Default) {
                    mergeResults(query, lists, now).let { it to organise(query, it, now) }
                }
                groups = all
                page = sorted
            }
        }

        val understood = viewModelScope.launch {
            work = meaning.await()
            if (work != null) show()
        }
        sources.map { api ->
            viewModelScope.launch {
                suspend fun ask(name: String) {
                    val answer = scope.async { withTimeoutOrNull(25_000) { APIRepository(api).search(name, 1) } }.await()
                    if (answer is Resource.Success) {
                        found[api.name] = (found[api.name].orEmpty() + answer.value.items).distinctBy { it.url }
                        show()
                    }
                }
                ask(words)
                val title = meaning.await() ?: return@launch
                // The same title may stand under another name in this source
                for (name in title.searchNames.filter { plainKey(it) != plainKey(words) }) {
                    if (found[api.name].orEmpty().any { title.isCalled(it.name) }) break
                    ask(name)
                }
            }
        }.also { jobs ->
            try {
                jobs.joinAll()
                understood.join()
            } finally {
                jobs.forEach { it.cancel() }
                understood.cancel()
            }
        }
        merging?.join()
        loading = false
        // Results that are the same title under two names only join once their real names are known
        val unknown = groups.filter { it.best.type.hasOneName() }.take(24)
        unknown.map { group ->
            viewModelScope.launch { OneName.find(CleanTitle(group.name), group.kind, group.year) }
        }.also { jobs ->
            try {
                jobs.joinAll()
            } finally {
                jobs.forEach { it.cancel() }
            }
        }
        show()
    }
}
