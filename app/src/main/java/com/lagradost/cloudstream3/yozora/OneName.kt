package com.lagradost.cloudstream3.yozora

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mvvm.logError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@Serializable
private data class KitsuPage(@JsonProperty("data") @SerialName("data") val data: List<KitsuAnime>? = null)

@Serializable
private data class KitsuAnime(@JsonProperty("attributes") @SerialName("attributes") val about: KitsuNames? = null)

@Serializable
private data class KitsuNames(
    @JsonProperty("titles") @SerialName("titles") val titles: Map<String, String?>? = null,
    @JsonProperty("abbreviatedTitles") @SerialName("abbreviatedTitles") val short: List<String?>? = null,
) {
    val all: List<String> get() = (titles.orEmpty().values + short.orEmpty()).filterNotNull().filter { it.isNotBlank() }
    val english: String? get() = titles?.get("en")?.ifBlank { null } ?: titles?.get("en_us")?.ifBlank { null }
}

/** What was found for a name. An empty name means that nobody knows it. */
@Serializable
private data class Answer(@SerialName("n") val name: String, @SerialName("t") val time: Long)

/**
 * Finds the real name of a title. Sources write it in Arabic, in Japanese or with other words
 * around it, and the lists of films and anime know all of those names.
 */
object OneName {
    /** Only another one in tests. */
    internal var kitsu = "https://kitsu.io/api/edge"

    private const val KEEP = 4000
    private const val ASK_AGAIN = 7 * 24 * 60 * 60 * 1000L
    private val json = Json { ignoreUnknownKeys = true }
    private val format = MapSerializer(String.serializer(), Answer.serializer())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val answers = ConcurrentHashMap<String, Answer>()
    private val asking = ConcurrentHashMap<String, Deferred<String?>>()
    private val works = ConcurrentHashMap<String, Work>()
    private val fewAtOnce = Semaphore(4)
    private val file get() = CloudStreamApp.context?.let { File(it.filesDir, "yz_names.json") }

    @Volatile
    private var saving = false

    /** Reads what was found before. Has to be called once when the app starts. */
    fun load() {
        scope.launch {
            try {
                file?.takeIf { it.exists() }?.readText()?.let { json.decodeFromString(format, it) }
                    ?.forEach { (key, answer) -> answers.putIfAbsent(key, answer) }
            } catch (t: Throwable) {
                logError(t)
            }
        }
    }

    private fun save() {
        if (saving) return
        saving = true
        scope.launch {
            delay(3000)
            saving = false
            try {
                val target = file ?: return@launch
                val newest = answers.entries.sortedByDescending { it.value.time }.take(KEEP).associate { it.key to it.value }
                val fresh = File(target.path + ".new")
                fresh.writeText(json.encodeToString(format, newest))
                fresh.renameTo(target)
            } catch (t: Throwable) {
                logError(t)
            }
        }
    }

    private fun key(clean: CleanTitle, kind: TitleKind, year: Int?) = "${plainKey(clean.name)}|${kind.name.first()}|${year ?: ""}"

    private fun answer(clean: CleanTitle, kind: TitleKind, year: Int?): Answer? = answers[key(clean, kind, year)]
        // A place that does not know the kind can use what another one found
        ?: if (kind == TitleKind.Other) TitleKind.entries.firstNotNullOfOrNull { answers[key(clean, it, year)] } else null

    /** The real name, only if it was found before. */
    fun known(clean: CleanTitle, kind: TitleKind, year: Int?): String? =
        if (YozoraPrefs.oneName.isOn) answer(clean, kind, year)?.name?.ifEmpty { null } else null

    /** The best name that can be told right now, for places that cannot wait. */
    fun now(name: String, type: TvType? = null): String {
        if (!YozoraPrefs.oneName.isOn || !type.hasOneName()) return name
        val clean = cleanTitle(name)
        return known(clean, type.toKind(), clean.year) ?: clean.name
    }

    fun mustAsk(clean: CleanTitle, kind: TitleKind, year: Int?): Boolean {
        val old = answer(clean, kind, year) ?: return true
        return old.name.isEmpty() && System.currentTimeMillis() - old.time > ASK_AGAIN
    }

    /** Asks the lists for the real name. Without an answer the name stays as it is. */
    suspend fun find(clean: CleanTitle, kind: TitleKind, year: Int?): String? {
        if (!YozoraPrefs.oneName.isOn) return null
        if (!mustAsk(clean, kind, year)) return known(clean, kind, year)
        val key = key(clean, kind, year)
        return asking.getOrPut(key) {
            scope.async {
                try {
                    val found = fewAtOnce.withPermit { look(clean.name, kind, year) }
                    answers[key] = Answer(found.orEmpty(), System.currentTimeMillis())
                    if (!YozoraPrefs.incognito.isOn) save()
                    found
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // No internet is not an answer, it can be asked again later
                    null
                } finally {
                    asking.remove(key)
                }
            }
        }.await()
    }

    private fun TmdbItem.shown() = if (mediaType == "movie") title else name
    private fun TmdbItem.original() = if (mediaType == "movie") originalTitle else originalName
    private fun TmdbItem.year() = (if (mediaType == "movie") releaseDate else firstAirDate)?.take(4)?.toIntOrNull()

    /** An Arabic film keeps its Arabic name, the others are called the way they are known everywhere. */
    private fun TmdbItem.bestName(): String? {
        val original = original()?.ifBlank { null }
        return if (originalLanguage == "ar") original ?: shown() else shown()?.ifBlank { null } ?: original
    }

    private fun TmdbItem.fits(kind: TitleKind, year: Int?): Boolean {
        val isMovie = mediaType == "movie"
        val rightKind = when (kind) {
            TitleKind.Movie -> isMovie
            TitleKind.Series -> !isMovie
            else -> true
        }
        val own = year() ?: return rightKind
        // Sources often give the year of a season, so a series only has to be older
        return rightKind && (year == null || (if (isMovie) own in year - 1..year + 1 else own <= year + 1))
    }

    /** Anyone can add a title to the list, so the ones nobody rated come last. */
    private fun List<TmdbItem>.trusted() = sortedBy { !it.isRated() }

    private fun TmdbItem.isRated() = (voteCount ?: 0) >= 5

    private suspend fun look(name: String, kind: TitleKind, year: Int?): String? {
        lookItem(name, kind, year)?.let { return it.bestName() }
        if (kind == TitleKind.Anime || kind == TitleKind.Other) {
            val wanted = plainKey(name)
            kitsu(name).firstOrNull { anime -> anime.all.any { plainKey(it) == wanted } }?.let { return it.english ?: name }
        }
        return null
    }

    private suspend fun lookItem(name: String, kind: TitleKind, year: Int?): TmdbItem? {
        val wanted = plainKey(name)
        val found = TmdbBrowse.search(name).filter { it.fits(kind, year) }.trusted()
        val exact = found.filter { item -> listOfNotNull(item.shown(), item.original()).any { plainKey(it) == wanted } }
        exact.firstOrNull { it.isRated() }?.let { return it }
        // It has another name in the list. It only counts when this name is one of them
        for (item in found.take(3)) {
            if (namesOf(item).any { plainKey(it) == wanted }) return item
        }
        return exact.firstOrNull()
    }

    /** Titles that start like this or are called like this, while it is being typed. */
    suspend fun suggest(text: String): List<Suggestion> = TmdbBrowse.search(text).filter { it.posterPath != null }.trusted().take(6)
        .mapNotNull { item ->
            val isMovie = item.mediaType == "movie"
            val kind = if (isMovie) TitleKind.Movie else TitleKind.Series
            Suggestion(item.bestName() ?: return@mapNotNull null, item.toTitle(isMovie)?.poster, kind, item.year())
        }.distinctBy { plainKey(it.name) to it.year }

    /** The same title in the list, only when it is surely the same. */
    suspend fun inList(raw: String, isMovie: Boolean, year: Int?): TmdbItem? {
        val clean = cleanTitle(raw)
        val kind = if (isMovie) TitleKind.Movie else TitleKind.Series
        lookItem(clean.name, kind, year ?: clean.year)?.let { return it }
        val other = look(clean.name, TitleKind.Anime, null)?.takeIf { plainKey(it) != plainKey(clean.name) } ?: return null
        return lookItem(other, kind, year ?: clean.year)
    }

    private suspend fun namesOf(item: TmdbItem): List<String> {
        val more = TmdbBrowse.names(item.id, item.mediaType == "movie")
        return (listOf(item.shown(), item.original()) + romaji(more) + more.others?.titles.orEmpty().map { it.title } +
                more.others?.results.orEmpty().map { it.title } + more.translations?.list.orEmpty().map { it.data?.text })
            .filterNotNull().filter { it.isNotBlank() }.distinct()
    }

    /** How a Japanese or Korean name is written with Latin letters, many sources use only that. */
    private fun romaji(names: TmdbNames): String? = (names.others?.titles.orEmpty() + names.others?.results.orEmpty())
        .filter { it.country == "JP" || it.country == "KR" }.mapNotNull { it.title }.firstOrNull { isLatin(it) && it.length > 4 }

    private suspend fun kitsu(name: String): List<KitsuNames> = withContext(Dispatchers.IO) {
        app.get(
            "$kitsu/anime", params = mapOf("filter[text]" to name, "page[limit]" to "5"),
            headers = mapOf("Accept" to "application/vnd.api+json"), cacheTime = 60 * 24, timeout = 15
        ).parsed<KitsuPage>().data.orEmpty().mapNotNull { it.about }
    }

    /** What the user means by [typed], in any language and with small mistakes. Null when that is not clear. */
    suspend fun work(typed: String): Work? {
        if (!YozoraPrefs.oneName.isOn) return null
        val text = cleanTitle(typed).name
        if (text.length < 2) return null
        works[plainKey(text)]?.let { return it }
        val found = try {
            findWork(text)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return null
        if (works.size > 200) works.clear()
        works[plainKey(text)] = found
        return found
    }

    private suspend fun findWork(text: String): Work? {
        for (spelling in listOf(text) + arabicSpellings(text)) {
            val items = TmdbBrowse.search(spelling).trusted()
            workFrom(items, text)?.let { return it }
        }
        // This list forgives more mistakes, but it only has anime
        val anime = kitsu(text).firstOrNull { one -> one.all.any { isSimilar(text, it) } } ?: return null
        val name = anime.english ?: anime.all.firstOrNull() ?: return null
        val same = TmdbBrowse.search(name).trusted().firstOrNull { plainKey(it.shown().orEmpty()) == plainKey(name) }
        return if (same != null) workOf(same, namesOf(same) + anime.all)
        else Work(name, (anime.all + name).toSet(), (listOf(name) + anime.all.filter(::isLatin)).distinct().take(3), TitleKind.Anime, null)
    }

    private suspend fun workFrom(items: List<TmdbItem>, text: String): Work? {
        val wanted = plainKey(text)
        fun TmdbItem.isExact() = listOfNotNull(shown(), original()).any { plainKey(it) == wanted }
        val best = items.firstOrNull { it.isExact() && it.isRated() }
        val known = (listOfNotNull(best) + items).distinct().take(3).map { it to namesOf(it) }
        // The whole name first, then one that only starts like this or has a mistake
        val found = known.firstOrNull { it.first === best } ?: known.firstOrNull { (_, names) -> names.any { plainKey(it) == wanted } }
            ?: known.firstOrNull { (_, names) -> names.any { isSimilar(text, it) } } ?: return null
        return workOf(found.first, found.second)
    }

    private suspend fun workOf(item: TmdbItem, names: List<String>): Work? {
        val name = item.bestName() ?: return null
        val romaji = romaji(TmdbBrowse.names(item.id, item.mediaType == "movie"))
        val search = listOfNotNull(name, item.shown(), romaji, names.firstOrNull(::isArabic), item.original()?.takeIf(::isLatin))
        return Work(
            name, names.toSet() + name, search.distinctBy(::plainKey),
            if (item.mediaType == "movie") TitleKind.Movie else TitleKind.Series, item.year()
        )
    }
}

/** Channels are in no list, and adult titles are nobody else's business. */
fun TvType?.hasOneName() = this != TvType.NSFW && this != TvType.Live

@Composable
fun seasonText(season: Int?, episode: Int? = null): String? = listOfNotNull(
    when (season) {
        null -> null
        LAST_SEASON -> stringResource(R.string.yz_last_season)
        else -> stringResource(R.string.yz_season_number, season)
    },
    episode?.let { stringResource(R.string.yz_episode_number, it) }
).joinToString(" · ").ifEmpty { null }

/** The name to show for a title. It is cleaned at once and corrected as soon as the real name is known. */
@Composable
fun oneName(raw: String, type: TvType? = null, year: Int? = null): String {
    val on by YozoraPrefs.oneName.flow.collectAsState()
    if (!on || raw.isBlank() || !type.hasOneName()) return raw
    val clean = remember(raw) { cleanTitle(raw) }
    val kind = type.toKind()
    val when_ = year ?: clean.year
    var name by remember(raw, kind, when_) { mutableStateOf(OneName.known(clean, kind, when_)) }
    LaunchedEffect(raw, kind, when_) {
        if (name == null && OneName.mustAsk(clean, kind, when_)) {
            // Not for the ones that only pass by while scrolling
            delay(500)
            name = OneName.find(clean, kind, when_)
        }
    }
    return listOfNotNull(name ?: clean.name, seasonText(clean.season, clean.episode)).joinToString(" · ")
}

@Composable
fun SearchResponse.oneName(): String = oneName(name, type, releaseYear)
