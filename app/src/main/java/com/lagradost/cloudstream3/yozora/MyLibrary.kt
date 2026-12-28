package com.lagradost.cloudstream3.yozora

import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.syncproviders.SyncAPI
import com.lagradost.cloudstream3.ui.WatchType
import com.lagradost.cloudstream3.ui.library.ListSorting
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.ui.player.ExtractorUri
import com.lagradost.cloudstream3.utils.DOWNLOAD_HEADER_CACHE
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import com.lagradost.cloudstream3.mvvm.logError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar

/** Enough of a title to show it and to open it again. */
@Serializable
data class SavedTitle(
    val name: String, val url: String, val source: String, val type: String? = null, val poster: String? = null,
    val posterHeaders: Map<String, String>? = null, val year: Int? = null, val time: Long = 0,
) {
    fun toItem() = SyncAPI.LibraryItem(
        name, url, url, null, null, null, time, source, TvType.entries.firstOrNull { it.name == type }, poster, posterHeaders, null,
        year?.let { GregorianCalendar(it, Calendar.JANUARY, 1).time }
    )
}

fun SearchResponse.toSaved(now: Long = System.currentTimeMillis()) = SavedTitle(
    name, url, apiName, type?.name, posterUrl, posterHeaders,
    (this as? SyncAPI.LibraryItem)?.releaseDate?.year() ?: releaseYear, now
)

fun LoadResponse.toSaved(now: Long = System.currentTimeMillis()) =
    SavedTitle(name, url, apiName, type.name, posterUrl, posterHeaders, year, now)

fun Date.year(): Int = Calendar.getInstance().also { it.time = this }.get(Calendar.YEAR)

/** A list the user made, like "for the weekend". */
@Serializable
data class TitleCollection(val id: Long, val name: String, val titles: List<SavedTitle> = emptyList()) {
    operator fun contains(url: String) = titles.any { it.url == url }
}

@Serializable
data class HistoryEntry(val title: SavedTitle, val season: Int? = null, val episode: Int? = null)

/** The newest first, and every title only once, also when it was watched in another source before. */
fun addToHistory(old: List<HistoryEntry>, new: HistoryEntry, keep: Int = 200): List<HistoryEntry> {
    val key = titleKey(new.title.name)
    fun SavedTitle.isSame() = url == new.title.url ||
            (titleKey(name) == key && (year == null || new.title.year == null || year == new.title.year))
    return (listOf(new) + old.filterNot { it.title.isSame() }).take(keep)
}

/** A list kept for each profile, that screens can follow. */
class ProfileList<T>(private val key: String, item: KSerializer<T>) {
    private val format = ListSerializer(item)
    private val json = Json { ignoreUnknownKeys = true }
    private val state = MutableStateFlow<List<T>>(emptyList())
    private var profile: String? = null

    /** Has to be read again after the profile changed or a backup was restored. */
    @Synchronized
    fun reload() {
        profile = currentAccount
        state.value = getKey<String>("$currentAccount/$key")?.let { text ->
            runCatching { json.decodeFromString(format, text) }.onFailure(::logError).getOrNull()
        }.orEmpty()
    }

    val flow: StateFlow<List<T>> get() = state

    @Synchronized
    fun change(edit: (List<T>) -> List<T>) {
        if (profile != currentAccount) reload()
        val new = edit(state.value)
        state.value = new
        setKey("$currentAccount/$key", json.encodeToString(format, new))
    }
}

object MyLibrary {
    val collections = ProfileList("yz_collections", TitleCollection.serializer())
    val history = ProfileList("yz_history", HistoryEntry.serializer())

    fun reload() {
        collections.reload()
        history.reload()
    }

    /** Returns the new collection, or null if the name is empty. */
    fun create(name: String, first: SavedTitle? = null): TitleCollection? {
        val new = TitleCollection(System.currentTimeMillis(), name.trim().ifEmpty { return null }, listOfNotNull(first))
        collections.change { it + new }
        return new
    }

    fun rename(id: Long, name: String) {
        if (name.isNotBlank()) collections.change { all -> all.map { if (it.id == id) it.copy(name = name.trim()) else it } }
    }

    fun delete(id: Long) = collections.change { all -> all.filter { it.id != id } }

    /** Puts a title in, or takes it out when it is already there. */
    fun toggle(id: Long, title: SavedTitle) = collections.change { all ->
        all.map { one ->
            when {
                one.id != id -> one
                title.url in one -> one.copy(titles = one.titles.filter { it.url != title.url })
                else -> one.copy(titles = listOf(title) + one.titles)
            }
        }
    }

    /** Called while something is playing. Downloads do not have their page open, but it was noted when they were made. */
    fun watched(page: LoadResponse?, video: Any?) {
        if (YozoraPrefs.incognito.isOn) return
        val parent = when (video) {
            is ResultEpisode -> video.parentId
            is ExtractorUri -> video.parentId
            else -> null
        }
        val title = page?.toSaved() ?: parent?.let {
            getKey<DownloadObjects.DownloadHeaderCached>(DOWNLOAD_HEADER_CACHE, "$it")
        }?.let { SavedTitle(it.name, it.url, it.apiName, it.type.name, it.poster, time = System.currentTimeMillis()) } ?: return
        val (season, episode) = when (video) {
            is ResultEpisode -> video.season to video.episode.takeIf { video.tvType.isSeriesLike() }
            is ExtractorUri -> video.season to video.episode.takeIf { video.tvType.isSeriesLike() }
            else -> null to null
        }
        history.change { addToHistory(it, HistoryEntry(title, season, episode)) }
    }

    private fun TvType?.isSeriesLike() = toKind() == TitleKind.Series || this == TvType.Anime || this == TvType.OVA

    private fun changed() {
        MainActivity.bookmarksUpdatedEvent(true)
        MainActivity.reloadLibraryEvent(true)
    }

    /** Moves a title to another shelf of this phone, or off all of them. */
    fun move(item: SyncAPI.LibraryItem, to: WatchType) {
        val id = item.id ?: return
        if (to != WatchType.NONE && DataStoreHelper.getBookmarkedData(id) == null) {
            val now = System.currentTimeMillis()
            DataStoreHelper.setBookmarkedData(
                id, DataStoreHelper.BookmarkedData(
                    now, id, now, item.name, item.url, item.apiName, item.type, item.posterUrl, item.releaseDate?.year(),
                    posterHeaders = item.posterHeaders, plot = item.plot, score = item.score, tags = item.tags
                )
            )
        }
        DataStoreHelper.setResultWatchState(id, to.internalId)
        // The list does not notice a new state by itself
        com.lagradost.cloudstream3.syncproviders.AccountManager.localListApi.requireLibraryRefresh = true
        changed()
    }

    fun setFavorite(item: SyncAPI.LibraryItem, on: Boolean) {
        val id = item.id ?: return
        if (on) {
            val now = System.currentTimeMillis()
            DataStoreHelper.setFavoritesData(
                id, DataStoreHelper.FavoritesData(
                    now, id, now, item.name, item.url, item.apiName, item.type, item.posterUrl, item.releaseDate?.year(),
                    posterHeaders = item.posterHeaders, plot = item.plot, score = item.score, tags = item.tags
                )
            )
        } else DataStoreHelper.removeFavoritesData(id)
        changed()
    }

    fun unfollow(item: SyncAPI.LibraryItem) {
        DataStoreHelper.removeSubscribedData(item.id)
        changed()
    }
}

fun sortTitles(items: List<SyncAPI.LibraryItem>, by: ListSorting): List<SyncAPI.LibraryItem> {
    // By the name that is shown, not by "film ..." of a source
    fun name(item: SyncAPI.LibraryItem) = OneName.now(item.name, item.type).lowercase()
    return when (by) {
        ListSorting.AlphabeticalA -> items.sortedBy(::name)
        ListSorting.AlphabeticalZ -> items.sortedByDescending(::name)
        ListSorting.UpdatedNew -> items.sortedByDescending { it.lastUpdatedUnixTime ?: 0 }
        ListSorting.UpdatedOld -> items.sortedBy { it.lastUpdatedUnixTime ?: 0 }
        ListSorting.ReleaseDateNew -> items.sortedByDescending { it.releaseDate?.time ?: Long.MIN_VALUE }
        ListSorting.ReleaseDateOld -> items.sortedBy { it.releaseDate?.time ?: Long.MAX_VALUE }
        ListSorting.RatingHigh -> items.sortedByDescending { it.personalRating?.toInt(100) ?: 0 }
        ListSorting.RatingLow -> items.sortedBy { it.personalRating?.toInt(100) ?: 0 }
        ListSorting.Query -> items
    }
}
