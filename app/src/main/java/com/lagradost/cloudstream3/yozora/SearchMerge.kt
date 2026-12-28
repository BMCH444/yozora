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

/**
 * Joins the results of all the sources into one list without repeated titles.
 * Titles closest to the [query] come first, then the order each source gave.
 */
fun mergeResults(query: String, perSource: Collection<List<SearchResponse>>): List<TitleGroup> {
    val groups = LinkedHashMap<String, MutableList<TitleGroup>>()
    val longest = perSource.maxOfOrNull { it.size } ?: 0

    for (index in 0 until longest) {
        for (source in perSource) {
            val item = source.getOrNull(index) ?: continue
            val sameName = groups.getOrPut(titleKey(item.name)) { mutableListOf() }
            val kind = item.type.toKind()
            val year = item.releaseYear
            val at = sameName.indexOfFirst { sameKind(it.kind, kind) && sameYear(it.year, year) }
            if (at < 0) {
                sameName += TitleGroup(item.name, year, kind, listOf(item))
            } else {
                val old = sameName[at]
                if (old.results.any { it.apiName == item.apiName && it.url == item.url }) continue
                sameName[at] = old.copy(
                    year = old.year ?: year,
                    kind = if (old.kind == TitleKind.Other) kind else old.kind,
                    results = old.results + item
                )
            }
        }
    }

    val wanted = titleKey(query)
    return groups.flatMap { (key, list) ->
        val rank = when {
            key == wanted -> 0
            key.startsWith(wanted) -> 1
            key.contains(wanted) -> 2
            else -> 3
        }
        list.map { rank to it }
    }.sortedBy { it.first }.map { it.second }
}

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
