package com.lagradost.cloudstream3.yozora

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.launchSafe
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.utils.AppContextUtils.filterHomePageListByFilmQuality
import com.lagradost.cloudstream3.utils.DataStoreHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Where a part of a row comes from. The main source of the home screen has no name here. */
data class RowPart(val source: String?, val row: String, val hasNext: Boolean)

data class HomeRow(val name: String, val items: List<SearchResponse>, val parts: List<RowPart>) {
    val hasNext: Boolean get() = parts.any { it.hasNext }
}

private val FRESH = setOf(
    "latest", "new", "newest", "recent", "recently", "added", "updated", "updates", "last", "just", "احدث", "اخر", "جديد", "جديده", "جدد",
    "مضاف", "مضافه", "اضيف", "اضيفت", "حديثا", "موخرا", "dernier", "derniers", "derniere", "dernieres", "nouveau", "nouveaux", "nouvelle",
    "nouvelles", "ajoute", "ajoutes", "ajouts"
)
private val LIKED = setOf(
    "trending", "popular", "top", "hot", "most", "watched", "viewed", "رايج", "رايجه", "رائج", "رائجه", "شائع", "شائعه", "اشهر", "اكثر",
    "مشاهده", "شعبيه", "tendance", "tendances", "populaire", "populaires"
)
private val KINDS = mapOf(
    "movies" to setOf("movie", "movies", "film", "films", "فيلم", "افلام"),
    "series" to setOf("series", "serie", "tv", "show", "shows", "مسلسل", "مسلسلات"),
    "anime" to setOf("anime", "animes", "انمي", "انميات", "انيمي"),
    "episodes" to setOf("episode", "episodes", "حلقه", "حلقات"),
)
private val FILLER = setOf("the", "of", "now", "all", "in", "de", "des", "les", "la", "le", "كل", "جميع", "من", "في", "الان")

/**
 * What a row is about, the same in Arabic, English and French, so "Latest movies" of one source and "أحدث الأفلام" of
 * another become one row. A row with any other word in its name is only like a row with the very same name.
 */
fun rowTopic(name: String): String {
    val plain = plainKey(name)
    val about = sortedSetOf<String>()
    for (written in plain.split(" ")) {
        val word = if (written.length > 4) written.removePrefix("ال") else written
        val kind = KINDS.entries.firstOrNull { word in it.value }?.key
        when {
            kind != null -> about += kind
            word in FRESH -> about += "+new"
            word in LIKED -> about += "+liked"
            word in FILLER -> Unit
            else -> return plain
        }
    }
    return if (about.isEmpty()) plain else about.joinToString(" ")
}

/** Makes one home out of the rows of several sources. A title that two of them have shows once. */
fun mixRows(sources: List<List<HomeRow>>): List<HomeRow> {
    val filled = sources.filter { it.isNotEmpty() }
    if (filled.size < 2) return filled.firstOrNull().orEmpty()
    val byTopic = LinkedHashMap<String, MutableList<HomeRow>>()
    for (index in 0 until filled.maxOf { it.size }) {
        filled.forEach { rows -> rows.getOrNull(index)?.let { byTopic.getOrPut(rowTopic(it.name)) { mutableListOf() } += it } }
    }
    return byTopic.values.map { same ->
        if (same.size == 1) same.first() else {
            val merger = TitleMerger()
            for (index in 0 until same.maxOf { it.items.size }) same.forEach { row -> row.items.getOrNull(index)?.let(merger::add) }
            // The name of the first source stays when the others come later, so nothing jumps
            val name = filled.firstNotNullOf { rows -> rows.firstOrNull { row -> same.any { it === row } } }.name
            HomeRow(name, merger.list.map { group ->
                if (group.sourceCount > 1) KnownSources.remember(group)
                group.best
            }, same.flatMap { it.parts })
        }
    }
}

/** The sources that show on the home screen next to the main one. Each profile has its own. */
object HomeSources {
    /** With the main one. More would make the start slow, because all of them are asked. */
    const val MOST = 3
    private val key get() = "${DataStoreHelper.currentAccount}/yz_home_extra"

    var extra: List<String>
        get() = getKey<String>(key)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        set(value) = if (value.isEmpty()) removeKey(key) else setKey(key, value.take(MOST - 1).joinToString("\n"))
}

/** Loads the home page of the extra sources. The main one stays with the engine. */
class HomeMix : ViewModel() {
    data class Source(
        val name: String,
        val loading: Boolean = true,
        val rows: List<HomeRow> = emptyList(),
        val previews: List<LoadResponse> = emptyList(),
    )

    private val state = MutableStateFlow<List<Source>>(emptyList())
    val sources: StateFlow<List<Source>> get() = state

    /** What was on the screen last, and from which sources. */
    var shown: Pair<List<String?>, List<HomeRow>> = emptyList<String?>() to emptyList()

    private val jobs = HashMap<String, Job>()
    private val pages = HashMap<Pair<String, String>, Int>()
    private val expanding = HashSet<Pair<String, String>>()

    private fun pluginsLoaded(@Suppress("UNUSED_PARAMETER") force: Boolean) = reload(force = false)
    private fun homeChanged(@Suppress("UNUSED_PARAMETER") unused: Boolean) = reload(force = true)

    init {
        MainActivity.afterPluginsLoadedEvent += ::pluginsLoaded
        MainActivity.reloadHomeEvent += ::homeChanged
        reload(force = false)
    }

    override fun onCleared() {
        MainActivity.afterPluginsLoadedEvent -= ::pluginsLoaded
        MainActivity.reloadHomeEvent -= ::homeChanged
        super.onCleared()
    }

    fun choose(names: List<String>) {
        HomeSources.extra = names
        reload(force = false)
    }

    /** Without [force] only what is not there yet is loaded. */
    fun reload(force: Boolean) {
        viewModelScope.launchSafe {
            val names = HomeSources.extra
            (jobs.keys - names.toSet()).forEach { jobs.remove(it)?.cancel() }
            state.update { before -> names.map { name -> before.firstOrNull { it.name == name } ?: Source(name) } }
            for (name in names) {
                val known = state.value.first { it.name == name }
                if (!force && (jobs[name]?.isActive == true || known.rows.isNotEmpty())) continue
                jobs.remove(name)?.cancel()
                // Not installed, or its plugin was not loaded yet and we are called again after that
                val api = getApiFromNameNull(name)?.takeIf { it.hasMainPage }
                if (api == null) {
                    change(name) { it.copy(loading = false) }
                    continue
                }
                jobs[name] = viewModelScope.launchSafe { load(APIRepository(api)) }
            }
        }
    }

    private fun change(name: String, how: (Source) -> Source) =
        state.update { all -> all.map { if (it.name == name) how(it) else it } }

    private suspend fun load(source: APIRepository) {
        val name = source.name
        change(name) { it.copy(loading = true) }
        val answer = withContext(Dispatchers.IO) { source.getMainPage(1, null) }
        val rows = (answer as? Resource.Success)?.value.orEmpty().filterNotNull().flatMap { page ->
            page.items.map { list ->
                val shown = CloudStreamApp.context?.filterHomePageListByFilmQuality(list) ?: list
                pages[name to list.name] = 1
                HomeRow(list.name, shown.list.distinctBy { it.url }, listOf(RowPart(name, list.name, page.hasNext)))
            }
        }.filter { it.items.isNotEmpty() }.distinctBy { it.name }
        change(name) { it.copy(loading = false, rows = rows, previews = emptyList()) }

        val picked = rows.flatMap { it.items }.distinctBy { it.url }.shuffled().take(2)
        val previews = withContext(Dispatchers.IO) { picked.mapNotNull { (source.load(it.url) as? Resource.Success)?.value } }
        change(name) { it.copy(previews = previews) }
    }

    fun expand(part: RowPart) {
        val name = part.source ?: return
        val place = name to part.row
        if (!part.hasNext || !expanding.add(place)) return
        viewModelScope.launchSafe {
            try {
                val source = APIRepository(getApiFromNameNull(name) ?: return@launchSafe)
                val next = (pages[place] ?: 1) + 1
                val answer = withContext(Dispatchers.IO) {
                    source.waitForHomeDelay()
                    source.getMainPage(next, source.mainPage.indexOfFirst { it.name == part.row })
                }
                val page = (answer as? Resource.Success)?.value.orEmpty().filterNotNull()
                    .firstOrNull { found -> found.items.any { it.name == part.row } }
                val more = page?.items?.first { it.name == part.row }?.list.orEmpty()
                pages[place] = next
                change(name) { old ->
                    old.copy(rows = old.rows.map { row ->
                        if (row.name != part.row) row else {
                            val items = (row.items + more).distinctBy { it.url }
                            // A page without anything new is the end, whatever the source says
                            HomeRow(row.name, items, listOf(part.copy(hasNext = page?.hasNext == true && items.size > row.items.size)))
                        }
                    })
                }
            } finally {
                expanding -= place
            }
        }
    }
}
