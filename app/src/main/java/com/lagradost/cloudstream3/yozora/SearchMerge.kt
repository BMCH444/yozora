package com.lagradost.cloudstream3.yozora

import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.TvType
import java.text.Normalizer

/** One title, found in one or more sources. */
data class TitleGroup(
    val name: String,
    val year: Int?,
    val kind: TitleKind,
    val results: List<SearchResponse>,
) {
    val best: SearchResponse get() = results.firstOrNull { !it.posterUrl.isNullOrBlank() } ?: results.first()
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
private val MARKS = Regex("""\p{Mn}+""")
private val TAGS = Regex("""[(\[]\s*(dub|sub|dubbed|subbed|مترجم|مدبلج)[^)\]]*[)\]]""")
private val LEADING = Regex("""^(فيلم|مسلسل|انمي|برنامج)\s+""")
private val TRAILING = Regex("""\s+(مترجم|مترجمه|مدبلج|مدبلجه|اون لاين|كامل)$""")
private val NOT_TEXT = Regex("""[^\p{L}\p{N}]+""")

/** The same title is written differently by each source, so compare a cleaned up version of it. */
fun titleKey(name: String): String {
    var text = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
        .replace(Regex("[أإآٱ]"), "ا").replace('ة', 'ه').replace('ى', 'ي').replace("ـ", "")
        .replace(TAGS, " ").replace(YEAR, " ").replace("&", " and ")
        .replace(NOT_TEXT, " ").trim()
    text = text.replace(LEADING, "")
    while (true) {
        val shorter = text.replace(TRAILING, "")
        if (shorter == text) break
        text = shorter
    }
    return text.trim().ifEmpty { name.lowercase().trim() }
}

private fun sameKind(a: TitleKind, b: TitleKind) = a == b || a == TitleKind.Other || b == TitleKind.Other
private fun sameYear(a: Int?, b: Int?) = a == null || b == null || kotlin.math.abs(a - b) <= 1

/** Collects titles one by one and joins the ones that are the same. The order never changes. */
class TitleMerger {
    private val groups = ArrayList<TitleGroup>()
    private val places = HashMap<String, MutableList<Int>>()

    val list: List<TitleGroup> get() = groups.toList()

    fun add(item: SearchResponse) {
        val sameName = places.getOrPut(titleKey(item.name)) { mutableListOf() }
        val kind = item.type.toKind()
        val year = item.releaseYear
        val at = sameName.firstOrNull { sameKind(groups[it].kind, kind) && sameYear(groups[it].year, year) }
        if (at == null) {
            sameName += groups.size
            groups += TitleGroup(item.name, year, kind, listOf(item))
            return
        }
        val old = groups[at]
        if (old.results.any { it.apiName == item.apiName && it.url == item.url }) return
        groups[at] = old.copy(
            year = old.year ?: year,
            kind = if (old.kind == TitleKind.Other) kind else old.kind,
            results = old.results + item
        )
    }
}

/**
 * Joins the results of all the sources into one list without repeated titles.
 * Titles closest to the [query] come first, then the order each source gave.
 */
fun mergeResults(query: String, perSource: Collection<List<SearchResponse>>): List<TitleGroup> {
    val merger = TitleMerger()
    for (index in 0 until (perSource.maxOfOrNull { it.size } ?: 0)) {
        perSource.forEach { source -> source.getOrNull(index)?.let(merger::add) }
    }

    val wanted = titleKey(query)
    return merger.list.sortedBy {
        val key = titleKey(it.name)
        when {
            key == wanted -> 0
            key.startsWith(wanted) -> 1
            key.contains(wanted) -> 2
            else -> 3
        }
    }
}

/** The one that is really the title we look for, not only a similar name. */
fun findMatch(groups: List<TitleGroup>, names: List<String>, kind: TitleKind, year: Int?): TitleGroup? {
    val keys = names.map(::titleKey).toSet()
    val same = groups.filter {
        titleKey(it.name) in keys && looseKind(it.kind, kind) && sameYear(it.year, year)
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
