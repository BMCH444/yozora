package com.lagradost.cloudstream3.yozora

import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.TvType

/** One title, found in one or more sources. */
data class TitleGroup(
    val name: String,
    val year: Int?,
    val kind: TitleKind,
    val results: List<SearchResponse>,
    val season: Int? = null,
    val episode: Int? = null,
) {
    /** The whole series before one that only has a season of it. */
    val best: SearchResponse
        get() = results.sortedBy { cleanTitle(it.name).season != null }.let { all -> all.firstOrNull { !it.posterUrl.isNullOrBlank() } ?: all.first() }
    internal val key: String get() = keyOf(name, season, episode)
    val sourceCount: Int get() = results.distinctBy { it.apiName }.size
    val categories: Set<Category> get() = results.mapNotNull { Category.of(it.type) }.toSet()
}

enum class TitleKind { Movie, Series, Anime, Other }

fun TvType?.toKind(): TitleKind = when (this) {
    TvType.Movie, TvType.Documentary -> TitleKind.Movie
    TvType.TvSeries, TvType.AsianDrama, TvType.Cartoon -> TitleKind.Series
    TvType.Anime, TvType.AnimeMovie, TvType.OVA -> TitleKind.Anime
    else -> TitleKind.Other
}

val SearchResponse.releaseYear: Int?
    get() = when (this) {
        is MovieSearchResponse -> year
        is TvSeriesSearchResponse -> year
        is AnimeSearchResponse -> year
        else -> null
    } ?: YEAR.find(name)?.value?.trim('(', ')', '[', ']')?.toIntOrNull()

private val YEAR = Regex("""[(\[](19|20)\d{2}[)\]]""")

/** The same title is written differently by each source, so compare a cleaned up version of it. */
fun titleKey(name: String): String = cleanTitle(name).let { keyOf(it.name, it.season, it.episode) }

/** The first season is often written just like the whole series. */
internal fun keyOf(name: String, season: Int?, episode: Int?) =
    plainKey(name) + (if (season != null && season != 1) " s$season" else "") + (if (episode != null) " e$episode" else "")

/** An anime is a series too, and many sources only say that. */
internal fun sameKind(a: TitleKind, b: TitleKind) = a == b || a == TitleKind.Other || b == TitleKind.Other ||
        setOf(a, b) == setOf(TitleKind.Anime, TitleKind.Series)
private fun sameYear(a: Int?, b: Int?) = a == null || b == null || kotlin.math.abs(a - b) <= 1

/** Collects titles one by one and joins the ones that are the same. The order never changes. */
class TitleMerger(private val work: Work? = null) {
    private val groups = ArrayList<TitleGroup>()
    private val places = HashMap<String, MutableList<Int>>()

    val list: List<TitleGroup> get() = groups.toList()

    fun add(item: SearchResponse) {
        val clean = cleanTitle(item.name)
        val kind = item.type.toKind()
        val year = item.releaseYear ?: clean.year
        // The year of a later season is not the one the series began
        val name = work?.takeIf { it.isCalled(item.name) && it.fits(kind) && (it.kind != TitleKind.Movie || sameYear(it.year, year)) }?.name
            ?: OneName.known(clean, kind, year) ?: clean.name
        val sameName = places.getOrPut(keyOf(name, clean.season, clean.episode)) { mutableListOf() }
        val at = sameName.firstOrNull { sameKind(groups[it].kind, kind) && sameYear(groups[it].year, year) }
        if (at == null) {
            sameName += groups.size
            groups += TitleGroup(name, year, kind, listOf(item), clean.season, clean.episode)
            return
        }
        val old = groups[at]
        if (old.results.any { it.apiName == item.apiName && it.url == item.url }) return
        groups[at] = old.copy(
            year = old.year ?: year,
            kind = if (old.kind == TitleKind.Other || kind == TitleKind.Anime) kind else old.kind,
            results = old.results + item
        )
    }
}

/**
 * Joins the results of all the sources into one list without repeated titles.
 * Titles closest to the [query] come first, then the order each source gave.
 */
fun mergeResults(query: String, perSource: Collection<List<SearchResponse>>, work: Work? = null): List<TitleGroup> {
    val merger = TitleMerger(work)
    for (index in 0 until (perSource.maxOfOrNull { it.size } ?: 0)) {
        perSource.forEach { source -> source.getOrNull(index)?.let(merger::add) }
    }

    return merger.list.sortedBy { closeness(query, it, work) }
}

internal const val SAME = 0
internal const val FAR = 3

/** How close a title is to what was typed. The smaller the closer. */
internal fun closeness(query: String, group: TitleGroup, work: Work?): Int {
    val wanted = titleKey(query)
    val key = titleKey(group.name)
    // "it" is not in "kitty", but "عمالقة" is in "العمالقة"
    fun String.has(part: String) = part.isNotEmpty() && (if (part.length < 4) " $this ".contains(" $part") else contains(part))
    return when {
        work != null && group.name == work.name -> if (group.season == null || group.season == 1) -2 else -1
        key == wanted -> SAME
        key.startsWith(wanted) -> 1
        key.has(wanted) || (work != null && key.has(plainKey(work.name))) -> 2
        else -> FAR
    }
}

/** The one that is really the title we look for, not only a similar name. */
fun findMatch(groups: List<TitleGroup>, names: List<String>, kind: TitleKind, year: Int?): TitleGroup? {
    val keys = names.map(::titleKey).toSet()
    val same = groups.filter {
        it.key in keys && looseKind(it.kind, kind) && sameYear(it.year, year)
    }
    // The year is the only thing that tells remakes apart
    return same.firstOrNull { year != null && it.year == year } ?: same.firstOrNull()
}

/** Sources often call an anime a film or a series. */
private fun looseKind(a: TitleKind, b: TitleKind) = sameKind(a, b) || a == TitleKind.Anime || b == TitleKind.Anime

/** Remembers which sources have a title, so its page can offer them. */
object KnownSources {
    private val groups = LinkedHashMap<String, List<SearchResponse>>()

    @Synchronized
    fun remember(group: TitleGroup) {
        group.results.forEach { groups[it.url] = group.results }
        while (groups.size > 200) groups.remove(groups.keys.first())
    }

    @Synchronized
    fun of(url: String): List<SearchResponse> = groups[url].orEmpty()
}
