package com.lagradost.cloudstream3.yozora

import androidx.preference.PreferenceManager
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.MainActivity.Companion.deleteFileOnExit
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.subtitles.AbstractSubtitleEntities.SubtitleSearch
import com.lagradost.cloudstream3.syncproviders.AccountManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

/** What subtitles are looked for. Without an [episode] it is a film. */
data class SubsWanted(
    val name: String,
    val language: String,
    val season: Int?,
    val episode: Int?,
    val year: Int?,
    val imdb: String? = null,
    val tmdb: Int? = null,
    /** What is known about the video file, its name often says which release it is. */
    val video: String = "",
)

/** A file as it came, before anyone looked inside. */
class SubFile(val name: String, val data: ByteArray)

class FoundSub(
    val release: String,
    val source: String,
    val season: Int? = null,
    val episode: Int? = null,
    val forDeaf: Boolean = false,
    val load: suspend () -> List<SubFile>,
)

/** Subtitles that were checked and saved, ready for the player. */
class ReadySub(val sub: FoundSub, val file: File)

@Serializable
private data class AddonAnswer(@JsonProperty("subtitles") @SerialName("subtitles") val list: List<AddonSub>? = null)

@Serializable
private data class AddonSub(
    @JsonProperty("url") @SerialName("url") val url: String? = null,
    @JsonProperty("lang") @SerialName("lang") val language: String? = null,
    @JsonProperty("subtitleFileName") @SerialName("subtitleFileName") val fileName: String? = null,
    @JsonProperty("movieReleaseName") @SerialName("movieReleaseName") val release: String? = null,
    @JsonProperty("releaseFormat") @SerialName("releaseFormat") val format: String? = null,
)

/**
 * Looks for subtitles in the language of the user and takes the ones that fit the video best.
 * The idea comes from autosub-ar by YasiiNeee: be strict about the episode, compare the release,
 * and look inside a file before trusting it.
 */
object SubFinder {
    /** Only other ones in tests. */
    internal var openSubtitles = "https://opensubtitles-v3.strem.io"

    private const val MAX_SIZE = 4 * 1024 * 1024
    private val codes = mapOf("ar" to "ara", "en" to "eng", "fr" to "fre", "es" to "spa", "tr" to "tur", "de" to "ger")
    val languages: Set<String> get() = codes.keys

    /** What to look for as long as the user did not choose: the language of the app. */
    fun appLanguage(): String {
        val context = CloudStreamApp.context
        val chosen = context?.let { PreferenceManager.getDefaultSharedPreferences(it).getString(it.getString(R.string.locale_key), null) }
        return (chosen ?: Locale.getDefault().language).take(2).takeIf { it in languages } ?: "en"
    }

    /** All that fit, the best first. */
    suspend fun find(wanted: SubsWanted): List<FoundSub> = withContext(Dispatchers.IO) {
        val known = withIds(wanted)
        coroutineScope {
            (listOf(async { quietly { fromOpenSubtitles(known) } }) + keyed().map { repo ->
                async { quietly { fromRepo(repo.idPrefix, known) } }
            }).awaitAll().flatten()
        }.filter { it.fits(known) }.distinctBy { it.release.lowercase() + it.source }.sortedByDescending { score(it, known) }
    }

    /** The services that the user gave a key or an account for. */
    private fun keyed() = AccountManager.subtitleProviders.filter { it.authUser() != null }

    private suspend fun quietly(block: suspend () -> List<FoundSub>): List<FoundSub> = try {
        withTimeoutOrNull(20_000) { block() }.orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        logError(t)
        emptyList()
    }

    /** Subtitles are filed under numbers, and most sources only know the name. */
    private suspend fun withIds(wanted: SubsWanted): SubsWanted {
        if (wanted.imdb != null) return wanted
        val isMovie = wanted.episode == null
        return try {
            val id = wanted.tmdb ?: OneName.inList(wanted.name, isMovie, wanted.year)?.id ?: return wanted
            wanted.copy(tmdb = id, imdb = TmdbBrowse.imdb(id, isMovie))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            logError(t)
            wanted
        }
    }

    private suspend fun fromOpenSubtitles(wanted: SubsWanted): List<FoundSub> {
        val imdb = wanted.imdb ?: return emptyList()
        val code = codes[wanted.language] ?: return emptyList()
        val path = if (wanted.episode == null) "movie/$imdb" else "series/$imdb:${wanted.season ?: 1}:${wanted.episode}"
        return app.get("$openSubtitles/subtitles/$path.json", cacheTime = 60, timeout = 15).parsed<AddonAnswer>().list.orEmpty()
            .filter { it.language == code }
            .mapNotNull { item ->
                val url = item.url ?: return@mapNotNull null
                val name = item.fileName ?: item.release ?: ""
                FoundSub(listOfNotNull(item.release ?: name, item.format).joinToString(" "), "OpenSubtitles", wanted.season, episodeOf(name).second ?: wanted.episode) {
                    listOf(SubFile(name, download(url)))
                }
            }
    }

    private suspend fun fromRepo(id: String, wanted: SubsWanted): List<FoundSub> {
        val repo = AccountManager.subtitleProviders.first { it.idPrefix == id }
        val query = SubtitleSearch(
            wanted.name, wanted.language, wanted.imdb, wanted.tmdb, epNumber = wanted.episode, seasonNumber = wanted.season, year = wanted.year
        )
        return repo.search(query).getOrThrow().map { item ->
            // The service repeats the episode that was asked for, but the name tells what is really inside
            val (season, episode) = episodeOf(item.name)
            FoundSub(item.name, repo.name, season ?: item.seasonNumber, episode, item.isHearingImpaired) {
                repo.resource(item).getOrThrow().getSubtitles().take(300).map { part ->
                    val local = part.url.takeIf { it.startsWith("file:") }?.let { File(URI(it)) }
                    SubFile(part.name.orEmpty(), if (local == null) download(part.url) else if (local.length() > MAX_SIZE) ByteArray(0) else local.readBytes())
                }
            }
        }
    }

    private suspend fun download(url: String): ByteArray = app.get(url, timeout = 20).okhttpResponse.body.use { body ->
        body.source().let { source ->
            if (source.request(MAX_SIZE + 1L)) throw IllegalStateException("Too large for subtitles")
            source.readByteArray()
        }
    }

    /** Loads one and looks inside. Null when it is not what it promised. */
    suspend fun prepare(sub: FoundSub, wanted: SubsWanted, videoLength: Long?): ReadySub? = withContext(Dispatchers.IO) {
        try {
            val files = withTimeoutOrNull(25_000) { sub.load() } ?: return@withContext null
            val text = filesFor(files, sub, wanted).firstNotNullOfOrNull { file ->
                decodeSubtitles(file.data, wanted.language).takeIf { isUsable(it, wanted.language, videoLength) }
            } ?: return@withContext null
            val folder = CloudStreamApp.context?.cacheDir ?: return@withContext null
            val file = File.createTempFile("yz-subs", if ("[Script Info]" in text) ".ass" else ".srt", folder)
            file.writeText(text)
            deleteFileOnExit(file)
            ReadySub(sub, file)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            logError(t)
            null
        }
    }
}

private val EPISODE = listOf(
    Regex("""(?i)(?<![a-z0-9])s(\d{1,2})[ ._-]*e(?:p)?[ ._-]*(\d{1,4})(?!\d)"""),
    Regex("""(?i)(?<![a-z0-9.])(\d{1,2})x(\d{2,3})(?!\d)"""),
)
private val EPISODE_ONLY = Regex("""(?i)(?<![a-z0-9])(?:e|ep|episode|الحلقة|حلقة)[ ._-]*(\d{1,4})(?!\d)""")
private val LAST_NUMBER = Regex("""(?i)(?:^|[ _\-/\[#])(\d{1,4})(?:v\d)?(?:[ _\]].*)?\.(?:srt|ass|ssa|vtt)$""")
private val SEASON_ONLY = Regex("""(?i)(?<![a-z0-9])(?:s|season[ ._-]*)(\d{1,2})(?![a-z0-9])""")

/** The season and the episode that a file name speaks of. */
fun episodeOf(name: String): Pair<Int?, Int?> {
    for (pattern in EPISODE) {
        val found = pattern.find(name) ?: continue
        val (season, episode) = found.destructured
        if (episode == "264" || episode == "265") continue
        return season.toInt() to episode.toInt()
    }
    val season = SEASON_ONLY.find(name)?.groupValues?.get(1)?.toInt()
    return season to (EPISODE_ONLY.find(name) ?: LAST_NUMBER.find(name))?.groupValues?.get(1)?.toInt()
}

/** Another episode is worse than no subtitles at all. */
fun FoundSub.fits(wanted: SubsWanted): Boolean {
    if (wanted.episode == null) return true
    return (episode == null || episode == wanted.episode) && (season == null || season == (wanted.season ?: 1))
}

/** The files of a pack that are for this episode. One without a number only counts when it came for this episode. */
fun filesFor(files: List<SubFile>, sub: FoundSub, wanted: SubsWanted): List<SubFile> {
    val useful = files.filter { it.data.isNotEmpty() && !it.name.startsWith("__MACOSX") }
    if (wanted.episode == null) return useful.sortedByDescending { it.data.size }
    if (useful.size == 1 && sub.episode == wanted.episode) return useful
    return useful.filter {
        val (season, episode) = episodeOf(it.name)
        episode == wanted.episode && (season == null || season == (wanted.season ?: 1))
    }
}

private val MADE_FROM = listOf(
    Regex("""web|amzn|\bnf\b|netflix|hmax|dsnp|crunchyroll|\bcr\b"""), Regex("""blu|bd ?rip|br ?rip|remux"""), Regex("""hdtv|pdtv"""), Regex("""dvd""")
)
private val BAD = Regex("""\b(forced|signs|songs|trailer|sample|cam|camrip|hdcam|telesync|hdts)\b""")

/** How well the subtitles fit the video, by what the names of both say. */
fun score(sub: FoundSub, wanted: SubsWanted): Int {
    val release = plainKey(sub.release)
    val video = plainKey(wanted.video)
    var points = 0
    if (wanted.episode != null && sub.episode == wanted.episode) points += 4
    val theirs = MADE_FROM.indexOfFirst { it.containsMatchIn(release) }
    val ours = MADE_FROM.indexOfFirst { it.containsMatchIn(video) }
    if (theirs >= 0 && ours >= 0) points += if (theirs == ours) 3 else -2
    // Streams are nearly always made from the web or the disc release
    if (ours < 0 && (theirs == 0 || theirs == 1)) points += 1
    if (Regex("""\d{3,4}p""").find(video)?.value?.let { it in release } == true) points += 1
    val group = sub.release.substringAfterLast('-', "").substringBefore(' ').substringBefore('.').lowercase()
    if (group.length >= 3 && " $video ".contains(" $group ")) points += 4
    if (plainKey(wanted.name) in release) points += 1
    if (BAD.containsMatchIn(release) && !BAD.containsMatchIn(video)) points -= 6
    if (sub.forDeaf) points -= 1
    return points
}

/** Old Arabic files are not in UTF-8, and most programs show them as strange signs. */
fun decodeSubtitles(data: ByteArray, language: String): String {
    fun starts(vararg bytes: Int) = data.size >= bytes.size && bytes.withIndex().all { data[it.index] == it.value.toByte() }
    return when {
        starts(0xFF, 0xFE) -> String(data, Charsets.UTF_16LE)
        starts(0xFE, 0xFF) -> String(data, Charsets.UTF_16BE)
        else -> try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(data)).toString()
        } catch (_: CharacterCodingException) {
            String(data, Charset.forName(if (language == "ar") "windows-1256" else if (language == "tr") "windows-1254" else "windows-1252"))
        }
    }.trimStart('\uFEFF')
}

private val CUE = Regex("""(?m)^\s*(?:Dialogue:[^,]*,)?(\d{1,2}):(\d{2}):(\d{2})[,.]\d{1,3}\s*(?:-->|,)""")

private val ASS_LINE = Regex("""^Dialogue:(?:[^,]*,){9}(.*)""")
private val STYLING = Regex("""\{[^}]*\}|<[^>]*>""")

/** Is it really in this language, and about as long as the video? */
fun isUsable(text: String, language: String, videoLength: Long?): Boolean {
    val times = CUE.findAll(text).map { it.destructured.let { (h, m, s) -> (h.toLong() * 3600 + m.toLong() * 60 + s.toLong()) * 1000 } }.toList()
    if (times.size < 10) return false
    if (language == "ar") {
        // The styles and the commands in some files are English in every language
        val spoken = if ("[Script Info]" in text) text.lineSequence().mapNotNull { ASS_LINE.find(it)?.groupValues?.get(1) }.joinToString("\n") else text
        val words = spoken.replace(STYLING, "")
        val arabic = words.count { it in '\u0621'..'\u064A' }
        if (arabic < 200 || arabic < words.count { it in 'a'..'z' }) return false
    }
    // A longer or a much shorter one was made for another cut or another episode
    if (videoLength == null || videoLength < 5 * 60_000) return true
    val end = times.sorted().let { it[(it.size * 98) / 100] }
    return end in (videoLength * 6 / 10)..(videoLength + 30_000)
}
