package com.lagradost.cloudstream3.yozora

import android.content.Context
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.player.RepoLinkGenerator
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.ui.result.ResultViewModel2
import com.lagradost.cloudstream3.ui.result.getId
import com.lagradost.cloudstream3.utils.AppContextUtils.filterProviderByPreferredMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The lists of episodes that belong together: one for each dub, over all the seasons. */
fun episodeLists(page: LoadResponse): List<List<ResultEpisode>> =
    ResultViewModel2.buildEpisodes(page, page.getId()).entries.groupBy({ it.key.dubStatus }, { it.value })
        .values.map { seasons -> seasons.flatten().sortedWith(compareBy({ it.season ?: 1 }, { it.episode })) }

/** Where the same episode is in another list. Sources without seasons count as the first one. */
fun samePlace(wanted: Pair<Int?, Int>, list: List<Pair<Int?, Int>>): Int? =
    list.indexOfFirst { (it.first ?: 1) == (wanted.first ?: 1) && it.second == wanted.second }.takeIf { it >= 0 }

private fun ResultEpisode.place() = season to episode

object OtherSources {
    private const val SEARCH_TIME = 20_000L

    /** After the first good answer the others only get this long. */
    private const val GRACE = 2_500L

    /**
     * Searches all the sources for a title. Returns the good match when there is one, and
     * everything that was found.
     */
    suspend fun find(
        context: Context, names: List<String>, kind: TitleKind, year: Int?, except: Set<String> = emptySet()
    ): Pair<TitleGroup?, List<TitleGroup>> {
        val sources = context.filterProviderByPreferredMedia(hasHomePageIsRequired = false).filter { it.name !in except }
        // It may stand under its Arabic or Japanese name in another source
        val work = withTimeoutOrNull(8_000) { OneName.work(names.first()) }?.takeIf { work -> names.any(work::isCalled) && work.fits(kind) }
        val season = cleanTitle(names.first()).season
        val merger = TitleMerger(work)
        val called = if (work == null) names else names + if (season == null) work.name else "${work.name} Season $season"
        fun match() = findMatch(synchronized(merger) { merger.list }, called, kind, year)

        // The code of a source may not stop when asked, so it does not run in our own scope
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            for (name in (names.map { cleanTitle(it).name } + work?.searchNames.orEmpty()).distinctBy(::plainKey)) {
                val jobs = sources.map { api ->
                    scope.launch {
                        val found = withTimeoutOrNull(SEARCH_TIME) { APIRepository(api).search(name, 1) }
                        if (found is Resource.Success) synchronized(merger) { found.value.items.forEach(merger::add) }
                    }
                }
                val end = System.currentTimeMillis() + SEARCH_TIME
                var foundAt: Long? = null
                while (jobs.any { it.isActive } && System.currentTimeMillis() < end) {
                    delay(150)
                    val now = System.currentTimeMillis()
                    if (foundAt == null && match() != null) foundAt = now
                    if (foundAt != null && now - foundAt > GRACE) break
                }
                match()?.let { return it to synchronized(merger) { merger.list } }
            }
        } finally {
            scope.cancel()
        }
        return null to synchronized(merger) { merger.list }
    }

    class Found(val source: String, val page: LoadResponse, val generator: RepoLinkGenerator, val index: Int)

    /** The same episode or film in a source that was not tried yet. */
    suspend fun sameEpisode(context: Context, page: LoadResponse, episode: ResultEpisode, tried: MutableSet<String>): Found? = withContext(Dispatchers.IO) {
        val year = page.year
        var candidates = KnownSources.of(page.url).filter { it.apiName !in tried }
        if (candidates.isEmpty()) candidates = find(context, listOf(page.name), page.type.toKind(), year, tried.toSet())
            .first?.results.orEmpty()

        for (candidate in candidates.distinctBy { it.apiName }.take(5)) {
            tried += candidate.apiName
            try {
                val api = getApiFromNameNull(candidate.apiName) ?: continue
                val other = (withTimeoutOrNull(SEARCH_TIME) { APIRepository(api).load(candidate.url) } as? Resource.Success)?.value
                    ?: continue
                for (list in episodeLists(other)) {
                    val index = if (list.size == 1 && page.type.toKind() == TitleKind.Movie) 0
                    else samePlace(episode.place(), list.map { it.place() }) ?: continue
                    return@withContext Found(api.name, other, RepoLinkGenerator(list, other), index)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // A page that cannot be read is the same as one that is not there
            }
        }
        null
    }
}
