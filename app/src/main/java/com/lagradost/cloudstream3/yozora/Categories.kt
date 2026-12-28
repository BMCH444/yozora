package com.lagradost.cloudstream3.yozora

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.TvType

/** The kinds of titles people look for. */
enum class Category(
    @StringRes val title: Int, @DrawableRes val icon: Int, val color: Color, val types: Set<TvType>, words: String,
) {
    Movies(R.string.movies, R.drawable.yz_film, Color(0xFF4C6FFF), setOf(TvType.Movie), "movie|film|افلام|فيلم"),
    Series(
        R.string.yz_series, R.drawable.yz_episodes, Color(0xFF8A5CF6), setOf(TvType.TvSeries),
        "series|séries|tv ?show|مسلسل"
    ),
    Anime(
        R.string.anime, R.drawable.yz_moon, Color(0xFFE0559A), setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA),
        "anime|انمي"
    ),
    Asian(
        R.string.yz_asian, R.drawable.yz_heart, Color(0xFFE5603D), setOf(TvType.AsianDrama),
        "asian|asiat|korea|corée|k-?drama|chinese|كوري|اسيوي|صيني"
    ),
    Cartoon(R.string.yz_cartoon, R.drawable.yz_palette, Color(0xFF1FA97A), setOf(TvType.Cartoon), "cartoon|dessins? anim|animation|كرتون|كارتون|رسوم"),
    Documentary(
        R.string.yz_documentary, R.drawable.yz_globe, Color(0xFFB98518), setOf(TvType.Documentary), "documenta|وثائقي"
    );

    private val words = Regex(words)

    fun isIn(rowName: String) = words.containsMatchIn(plain(rowName))

    companion object {
        private fun plain(name: String) = name.lowercase().replace(Regex("[أإآ]"), "ا")

        fun of(type: TvType?): Category? = entries.firstOrNull { type in it.types }

        /** What the name of a section says. "Korean series" is Asian drama before it is series. */
        fun ofRow(name: String): Category? = (listOf(Asian, Anime, Cartoon, Documentary, Movies, Series)).firstOrNull { it.isIn(name) }
    }
}

/** Sources call Korean series just "series", so the section it came from counts more than its type. */
fun belongsTo(category: Category, type: TvType?, rowName: String, sourceTypes: Set<TvType>): Boolean {
    val row = Category.ofRow(rowName)
    if (row != null && row != Category.Movies && row != Category.Series) return row == category
    val own = Category.of(type) ?: row
    return if (own != null) own == category else sourceTypes.isNotEmpty() && category.types.containsAll(sourceTypes)
}

/** The sections of a source to ask for this category, null for all of them, empty for none. */
fun sectionsFor(category: Category, api: MainAPI): List<Int>? {
    if (!api.hasMainPage) return emptyList()
    val named = api.mainPage.withIndex().filter { Category.ofRow(it.value.name) == category }.map { it.index }
    return when {
        named.isNotEmpty() -> named
        api.supportedTypes.any { it in category.types } -> null
        else -> emptyList()
    }
}

/** What a film or a series is about. The numbers are the ones TMDB uses. */
enum class Genre(@StringRes val title: Int, val color: Color, val movieId: Int?, val seriesId: Int?) {
    Action(R.string.yz_genre_action, Color(0xFFD9483B), 28, 10759),
    Comedy(R.string.yz_genre_comedy, Color(0xFFC98A12), 35, 35),
    Horror(R.string.yz_genre_horror, Color(0xFF7A2E3A), 27, null),
    Romance(R.string.yz_genre_romance, Color(0xFFD94F8C), 10749, null),
    Drama(R.string.yz_genre_drama, Color(0xFF3F6FB5), 18, 18),
    Crime(R.string.yz_genre_crime, Color(0xFF55607A), 80, 80),
    SciFi(R.string.yz_genre_scifi, Color(0xFF2B8FA8), 878, 10765),
    Fantasy(R.string.yz_genre_fantasy, Color(0xFF7B55C7), 14, 10765),
    Thriller(R.string.yz_genre_thriller, Color(0xFF466257), 53, null),
    Mystery(R.string.yz_genre_mystery, Color(0xFF4B4A9E), 9648, 9648),
    Family(R.string.yz_genre_family, Color(0xFF2F9E62), 10751, 10751),
    History(R.string.yz_genre_history, Color(0xFF8B6B43), 36, null),
}
