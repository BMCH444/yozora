package com.lagradost.cloudstream3.yozora

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.ui.search.SearchSuggestionApi.TMDB_API_KEY
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A film or a series that everyone knows, not one that a source has. */
data class KnownTitle(
    val id: Int, val name: String, val original: String?, val isMovie: Boolean, val year: Int?, val poster: String?, val rating: Double?,
) {
    /** The names a source may use for it. */
    val names: List<String> get() = listOfNotNull(name, original?.takeIf { it.isNotBlank() }).distinct()
    val kind: TitleKind get() = if (isMovie) TitleKind.Movie else TitleKind.Series
}

@Serializable
data class TmdbPage(
    @JsonProperty("results") @SerialName("results") val results: List<TmdbItem>? = null,
    @JsonProperty("total_pages") @SerialName("total_pages") val totalPages: Int? = null,
)

@Serializable
data class TmdbItem(
    @JsonProperty("id") @SerialName("id") val id: Int,
    @JsonProperty("title") @SerialName("title") val title: String? = null,
    @JsonProperty("name") @SerialName("name") val name: String? = null,
    @JsonProperty("original_title") @SerialName("original_title") val originalTitle: String? = null,
    @JsonProperty("original_name") @SerialName("original_name") val originalName: String? = null,
    @JsonProperty("release_date") @SerialName("release_date") val releaseDate: String? = null,
    @JsonProperty("first_air_date") @SerialName("first_air_date") val firstAirDate: String? = null,
    @JsonProperty("poster_path") @SerialName("poster_path") val posterPath: String? = null,
    @JsonProperty("media_type") @SerialName("media_type") val mediaType: String? = null,
    @JsonProperty("original_language") @SerialName("original_language") val originalLanguage: String? = null,
    @JsonProperty("vote_count") @SerialName("vote_count") val voteCount: Int? = null,
    @JsonProperty("vote_average") @SerialName("vote_average") val voteAverage: Double? = null,
) {
    fun toTitle(isMovie: Boolean): KnownTitle? {
        val shown = (if (isMovie) title else name)?.takeIf { it.isNotBlank() } ?: return null
        return KnownTitle(
            id, shown, if (isMovie) originalTitle else originalName, isMovie,
            (if (isMovie) releaseDate else firstAirDate)?.take(4)?.toIntOrNull(),
            posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }, voteAverage?.takeIf { it > 0 }
        )
    }
}

@Serializable
data class TmdbIds(@JsonProperty("imdb_id") @SerialName("imdb_id") val imdb: String? = null)

/** All the names of a film or a series. */
@Serializable
data class TmdbNames(
    @JsonProperty("alternative_titles") @SerialName("alternative_titles") val others: Others? = null,
    @JsonProperty("translations") @SerialName("translations") val translations: Translations? = null,
) {
    /** Films keep them in "titles" and series in "results". */
    @Serializable
    data class Others(
        @JsonProperty("titles") @SerialName("titles") val titles: List<Other>? = null,
        @JsonProperty("results") @SerialName("results") val results: List<Other>? = null,
    )

    @Serializable
    data class Other(
        @JsonProperty("iso_3166_1") @SerialName("iso_3166_1") val country: String? = null,
        @JsonProperty("title") @SerialName("title") val title: String? = null,
    )

    @Serializable
    data class Translations(@JsonProperty("translations") @SerialName("translations") val list: List<Translation>? = null)

    @Serializable
    data class Translation(
        @JsonProperty("iso_639_1") @SerialName("iso_639_1") val language: String? = null,
        @JsonProperty("data") @SerialName("data") val data: Words? = null,
    )

    @Serializable
    data class Words(
        @JsonProperty("name") @SerialName("name") val name: String? = null,
        @JsonProperty("title") @SerialName("title") val title: String? = null,
    ) {
        val text: String? get() = listOf(name, title).firstOrNull { !it.isNullOrBlank() }
    }
}

object TmdbBrowse {
    internal var address = "https://api.themoviedb.org/3"

    /** The best known titles of a genre. The names are in English, because that is what sources search by. */
    suspend fun genre(genre: Genre, isMovie: Boolean, page: Int): List<KnownTitle> = withContext(Dispatchers.IO) {
        val id = (if (isMovie) genre.movieId else genre.seriesId) ?: return@withContext emptyList()
        val answer = app.get(
            "$address/discover/${if (isMovie) "movie" else "tv"}",
            params = mapOf(
                "api_key" to TMDB_API_KEY, "with_genres" to "$id", "sort_by" to "popularity.desc",
                "vote_count.gte" to "80", "include_adult" to "false", "language" to "en-US", "page" to "$page"
            ),
            cacheTime = 60 * 12
        ).parsed<TmdbPage>()
        if (page > (answer.totalPages ?: page)) return@withContext emptyList()
        answer.results.orEmpty().mapNotNull { it.toTitle(isMovie) }
    }

    /** Films and series with a name like this one, in any language. */
    suspend fun search(text: String): List<TmdbItem> = withContext(Dispatchers.IO) {
        app.get(
            "$address/search/multi",
            params = mapOf("api_key" to TMDB_API_KEY, "query" to text, "include_adult" to "false", "language" to "en-US"),
            cacheTime = 60 * 24, timeout = 15
        ).parsed<TmdbPage>().results.orEmpty().filter { it.mediaType == "movie" || it.mediaType == "tv" }
    }

    /** The number of a title in IMDb, where subtitles are filed under. */
    suspend fun imdb(id: Int, isMovie: Boolean): String? = withContext(Dispatchers.IO) {
        app.get(
            "$address/${if (isMovie) "movie" else "tv"}/$id/external_ids",
            params = mapOf("api_key" to TMDB_API_KEY), cacheTime = 60 * 24, timeout = 15
        ).parsed<TmdbIds>().imdb?.takeIf { it.startsWith("tt") }
    }

    suspend fun names(id: Int, isMovie: Boolean): TmdbNames = withContext(Dispatchers.IO) {
        app.get(
            "$address/${if (isMovie) "movie" else "tv"}/$id",
            params = mapOf("api_key" to TMDB_API_KEY, "language" to "en-US", "append_to_response" to "alternative_titles,translations"),
            cacheTime = 60 * 24, timeout = 15
        ).parsed<TmdbNames>()
    }
}
