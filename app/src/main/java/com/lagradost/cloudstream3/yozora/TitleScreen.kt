package com.lagradost.cloudstream3.yozora

import android.content.Intent
import android.view.ContextThemeWrapper
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import coil3.compose.AsyncImage
import com.google.android.gms.cast.framework.CastButtonFactory
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.services.SubscriptionWorkManager
import com.lagradost.cloudstream3.ui.WatchType
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_ACTION_DELETE_FILE
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_ACTION_PLAY_FILE
import com.lagradost.cloudstream3.ui.download.DownloadButtonSetup.handleDownloadClick
import com.lagradost.cloudstream3.ui.download.DownloadClickEvent
import com.lagradost.cloudstream3.ui.player.BasicLink
import com.lagradost.cloudstream3.ui.player.GeneratorPlayer
import com.lagradost.cloudstream3.ui.player.LinkGenerator
import com.lagradost.cloudstream3.ui.result.ACTION_CLICK_DEFAULT
import com.lagradost.cloudstream3.ui.result.ACTION_DOWNLOAD_EPISODE
import com.lagradost.cloudstream3.ui.result.ACTION_DOWNLOAD_MIRROR
import com.lagradost.cloudstream3.ui.result.ACTION_MARK_AS_WATCHED
import com.lagradost.cloudstream3.ui.result.ACTION_MARK_WATCHED_UP_TO_THIS_EPISODE
import com.lagradost.cloudstream3.ui.result.ACTION_SHOW_OPTIONS
import com.lagradost.cloudstream3.ui.result.EpisodeClickEvent
import com.lagradost.cloudstream3.ui.result.ResultData
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.ui.result.ResultViewModel2
import com.lagradost.cloudstream3.ui.result.SyncViewModel
import com.lagradost.cloudstream3.ui.result.VideoWatchState
import com.lagradost.cloudstream3.ui.result.callback
import com.lagradost.cloudstream3.ui.result.getDisplayPosition
import com.lagradost.cloudstream3.ui.result.getOptions
import com.lagradost.cloudstream3.ui.result.getTitle
import com.lagradost.cloudstream3.utils.AppContextUtils.isCastApiAvailable
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.AppContextUtils.openBrowser
import com.lagradost.cloudstream3.utils.BatteryOptimizationChecker.openBatteryOptimizationSettings
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadType
import com.lagradost.cloudstream3.utils.txt

private enum class TitleSheet { List, Collection, Download, Source, More }

val ResultEpisode.isWatched: Boolean
    get() = videoWatchState == VideoWatchState.Watched || (duration > 0 && getDisplayPosition() >= duration)

/** Played for a while but not to the end. */
val ResultEpisode.isStarted: Boolean get() = !isWatched && duration > 0 && getDisplayPosition() > 0

/** Same shape the download screens use, so pausing, playing and deleting go through one place. */
private fun ResultEpisode.asDownload() = DownloadObjects.DownloadEpisodeCached(
    name = name, poster = poster, episode = episode, season = season, parentId = parentId, score = score,
    description = description, cacheTime = System.currentTimeMillis(), id = id,
)

@Composable
fun TitleScreen(
    name: String,
    url: String,
    model: ResultViewModel2,
    sync: SyncViewModel,
    onRetry: () -> Unit,
    onDownload: (Int, List<ResultEpisode>) -> Unit,
) {
    val activity = LocalActivity.current
    val context = LocalContext.current

    val page by model.page.watch()
    val episodes by model.episodes.watch<_, List<ResultEpisode>?>(null) { (it as? Resource.Success)?.value?.toList() }
    val movie by model.movie.watch<_, ResultEpisode?>(null) { (it as? Resource.Success)?.value?.second }
    val resume by model.resumeWatching.watch()
    val watchStatus by model.watchStatus.watch()
    val subscribed by model.subscribeStatus.watch()
    val favorite by model.favoriteStatus.watch()
    val trailers by model.trailers.watch(emptyList()) { list -> list.orEmpty().flatMap { it.mirros } }
    val related by model.recommendations.watch(emptyList()) { it.orEmpty().toList() }
    val countText by model.episodesCountText.watch()

    var sheet by remember { mutableStateOf<TitleSheet?>(null) }
    var held by remember { mutableStateOf<ResultEpisode?>(null) }
    var picking by remember { mutableStateOf<List<ResultEpisode>?>(null) }
    var askDelete by remember { mutableStateOf<ResultEpisode?>(null) }

    fun play(episode: ResultEpisode) = model.handleAction(EpisodeClickEvent(ACTION_CLICK_DEFAULT, episode))
    fun tapDownload(episode: ResultEpisode, state: DownloadState) = when (state.type) {
        DownloadType.IsDone -> askDelete = episode
        DownloadType.IsPaused -> when {
            VideoDownloadManager.downloadStatus[episode.id] == DownloadType.IsPaused -> DownloadControl.resume(episode.id)
            // Cut off some other day
            DownloadControl.complete(context, episode.id) -> Unit
            else -> onDownload(ACTION_DOWNLOAD_EPISODE, listOf(episode))
        }
        DownloadType.IsDownloading -> DownloadControl.pause(episode.id)
        // It did not begin yet, so nothing is lost
        DownloadType.IsPending -> DownloadControl.cancel(context, setOf(episode.id))
        else -> onDownload(ACTION_DOWNLOAD_EPISODE, listOf(episode))
    }

    Page {
        val current = page
        when (current) {
            is Resource.Success -> {
                val data = current.value
                val shown = episodes.orEmpty()
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
                    item(key = "top") { TitleTop(data, shown.size.takeIf { movie == null }, countText.text()) }

                    item(key = "play") {
                        val started = resume?.result?.let { last -> shown.firstOrNull { it.id == last.id } ?: last }
                        val next = movie ?: started?.takeIf { !it.isWatched } ?: shown.firstOrNull { !it.isWatched } ?: shown.firstOrNull()
                        val label = when {
                            data.comingSoon -> stringResource(R.string.coming_soon)
                            next == null && episodes == null -> stringResource(R.string.loading)
                            next == null -> stringResource(R.string.no_episodes_found)
                            movie != null -> stringResource(if (next.isStarted) R.string.yz_continue else R.string.yz_watch)
                            next.isStarted || resume != null -> stringResource(R.string.yz_continue_episode, next.episode)
                            else -> stringResource(R.string.yz_watch_episode, next.episode)
                        }
                        Column(Modifier.padding(horizontal = ScreenPadding)) {
                            MainButton(
                                label, Modifier.fillMaxWidth(), enabled = next != null && !data.comingSoon,
                                icon = if (next == null || data.comingSoon) null else R.drawable.yz_play
                            ) { next?.let { play(it) } }
                            if (next != null && next.isStarted) {
                                LinearProgressIndicator(
                                    { next.getDisplayPosition().toFloat() / next.duration },
                                    Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp).clip(CircleShape),
                                    trackColor = panelColor, drawStopIndicator = {}
                                )
                                Text(
                                    stringResource(R.string.yz_minutes_left, minutesLeft(next)),
                                    Modifier.padding(top = 6.dp), fontSize = 13.sp, color = mutedColor
                                )
                            }
                        }
                    }

                    item(key = "actions") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                            val inList = watchStatus != null && watchStatus != WatchType.NONE
                            ActionButton(
                                if (inList) R.drawable.yz_check else R.drawable.yz_plus,
                                stringResource(R.string.yz_my_list), Modifier.weight(1f), inList
                            ) { sheet = TitleSheet.List }

                            val film = movie
                            if (film != null) {
                                val state by downloadState(film.id)
                                ActionButton(
                                    if (state.type == DownloadType.IsDone) R.drawable.yz_check else R.drawable.yz_download,
                                    when (state.type) {
                                        DownloadType.IsPending -> stringResource(R.string.yz_waiting)
                                        DownloadType.IsDownloading, DownloadType.IsPaused ->
                                            "${(state.progress * 100).toInt()}%"
                                        else -> stringResource(R.string.download)
                                    }, Modifier.weight(1f), state.type != null
                                ) { if (state.type == null) sheet = TitleSheet.Download else tapDownload(film, state) }
                            } else {
                                ActionButton(R.drawable.yz_download, stringResource(R.string.download), Modifier.weight(1f)) {
                                    if (shown.isNotEmpty()) sheet = TitleSheet.Download
                                }
                            }

                            if (subscribed != null) ActionButton(
                                if (subscribed == true) R.drawable.yz_bell_on else R.drawable.yz_bell,
                                stringResource(R.string.yz_notify), Modifier.weight(1f), subscribed == true
                            ) {
                                model.toggleSubscriptionStatus(context) { now ->
                                    if (now == null) return@toggleSubscriptionStatus
                                    if (now) {
                                        SubscriptionWorkManager.enqueuePeriodicWork(context)
                                        openBatteryOptimizationSettings(context)
                                    }
                                    showToast(
                                        txt(if (now) R.string.yz_notify_on else R.string.yz_notify_off), Toast.LENGTH_SHORT
                                    )
                                }
                            }
                            ActionButton(R.drawable.yz_list, stringResource(R.string.yz_source), Modifier.weight(1f)) {
                                sheet = TitleSheet.Source
                            }
                            ActionButton(R.drawable.yz_more, stringResource(R.string.yz_more), Modifier.weight(1f)) {
                                sheet = TitleSheet.More
                            }
                        }
                    }

                    item(key = "plot") { Plot(data) }

                    if (movie == null) {
                        item(key = "choices") { EpisodeChoices(model) }
                        if (episodes == null) item(key = "eploading") {
                            Column(Modifier.padding(ScreenPadding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                repeat(4) { Skeleton(Modifier.fillMaxWidth().height(72.dp)) }
                            }
                        }
                        items(shown, key = { it.id }) { episode ->
                            EpisodeRow(episode, onPlay = { play(episode) }, onHold = { held = episode }) {
                                tapDownload(episode, it)
                            }
                        }
                    }

                    if (!data.actors.isNullOrEmpty()) item(key = "cast") {
                        SectionTitle(stringResource(R.string.yz_cast))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = ScreenPadding),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            itemsIndexed(data.actors) { _, person ->
                                Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(Modifier.size(68.dp).clip(CircleShape).background(panelColor), Alignment.Center) {
                                        YzIcon(R.drawable.yz_me, tint = mutedColor)
                                        AsyncImage(
                                            person.actor.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                                        )
                                    }
                                    Text(
                                        person.actor.name, Modifier.padding(top = 6.dp), fontSize = 12.sp, maxLines = 2,
                                        textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                            }
                        }
                    }

                    if (related.isNotEmpty()) item(key = "related") {
                        SectionTitle(stringResource(R.string.yz_similar))
                        PosterRow(related)
                    }
                }
            }

            is Resource.Failure -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                val missing = APIHolder.getApiFromNameNull(model.currentRepo?.name) == null
                Notice(
                    R.drawable.yz_cloud, oneName(name),
                    stringResource(if (missing) R.string.yz_source_missing else R.string.yz_page_failed),
                    button = stringResource(R.string.yz_try_again), onClick = onRetry
                )
                Choice(
                    stringResource(R.string.yz_find_elsewhere), false,
                    Modifier.align(Alignment.BottomCenter).bottomInset().padding(bottom = 40.dp)
                ) { activity.searchFor(name) }
            }

            else -> Column {
                Skeleton(Modifier.fillMaxWidth().height(topHeight()))
                Column(Modifier.padding(ScreenPadding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        oneName(name), fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Skeleton(Modifier.fillMaxWidth().height(50.dp))
                    repeat(3) { Skeleton(Modifier.fillMaxWidth().height(16.dp)) }
                }
            }
        }

        RoundButton(
            R.drawable.yz_back, stringResource(R.string.go_back_img_des),
            Modifier.topInset().padding(horizontal = 16.dp, vertical = 10.dp)
        ) { activity.goBack() }
        CastButton(Modifier.align(Alignment.TopEnd).topInset().padding(horizontal = 16.dp, vertical = 10.dp))
        picking?.let { all ->
            EpisodePicker(all, episodes?.firstOrNull()?.season, { picking = null }) { chosen ->
                picking = null
                onDownload(ACTION_DOWNLOAD_EPISODE, chosen)
            }
        }
    }

    val data = (page as? Resource.Success)?.value
    if (data != null) when (sheet) {
        TitleSheet.List -> Sheet(stringResource(R.string.yz_my_list), { sheet = null }) {
            val options = listOf(
                WatchType.WATCHING, WatchType.PLANTOWATCH, WatchType.COMPLETED, WatchType.ONHOLD, WatchType.DROPPED
            )
            options.forEach { type ->
                SheetRow(stringResource(type.stringRes), selected = type == watchStatus) {
                    sheet = null
                    model.updateWatchStatus(type, context)
                    // Also tell AniList and the others, if an account is connected
                    if (sync.synced.value.orEmpty().any { it.isSynced && it.hasAccount }) {
                        sync.setStatus(type.internalId)
                        sync.publishUserData()
                    }
                }
            }
            if (favorite != null) SheetRow(
                stringResource(if (favorite == true) R.string.yz_unfavorite else R.string.yz_favorite),
                icon = if (favorite == true) R.drawable.yz_heart_on else R.drawable.yz_heart
            ) {
                sheet = null
                model.toggleFavoriteStatus(context)
            }
            SheetRow(stringResource(R.string.yz_add_to_collection), icon = R.drawable.yz_folder) { sheet = TitleSheet.Collection }
            if (watchStatus != null && watchStatus != WatchType.NONE) SheetRow(
                stringResource(R.string.yz_remove_from_list), icon = R.drawable.yz_trash
            ) {
                sheet = null
                model.updateWatchStatus(WatchType.NONE, context)
            }
        }

        TitleSheet.Collection -> CollectionSheet(
            SavedTitle(
                data.title, data.url, data.apiName.asString(context), model.currentType?.name, data.posterImage, data.posterHeaders,
                data.yearText.text()?.toIntOrNull(), remember { System.currentTimeMillis() }
            )
        ) { sheet = null }

        TitleSheet.Download -> Sheet(stringResource(R.string.download), { sheet = null }) {
            val film = movie
            if (film != null) {
                SheetRow(stringResource(R.string.yz_download_best), icon = R.drawable.yz_download) {
                    sheet = null
                    onDownload(ACTION_DOWNLOAD_EPISODE, listOf(film))
                }
                SheetRow(stringResource(R.string.yz_choose_quality), icon = R.drawable.yz_quality) {
                    sheet = null
                    onDownload(ACTION_DOWNLOAD_MIRROR, listOf(film))
                }
            } else {
                val shown = episodes.orEmpty()
                SheetRow(
                    stringResource(R.string.yz_pick_episodes), icon = R.drawable.yz_list, detail = stringResource(R.string.yz_pick_episodes_text)
                ) {
                    sheet = null
                    picking = model.allEpisodes().ifEmpty { shown }
                }
                SheetRow(
                    stringResource(R.string.yz_download_all, shown.size), icon = R.drawable.yz_download,
                    detail = stringResource(R.string.yz_download_all_hint)
                ) {
                    sheet = null
                    onDownload(ACTION_DOWNLOAD_EPISODE, shown)
                }
            }
        }

        TitleSheet.Source -> Sheet(stringResource(R.string.yz_source), { sheet = null }) {
            SheetRow(data.apiName.asString(context), selected = true) { sheet = null }
            remember(url) { KnownSources.of(url) }.filter { it.url != url }.forEach { other ->
                SheetRow(other.apiName, detail = other.name) {
                    sheet = null
                    activity.loadSearchResult(other)
                }
            }
            SheetRow(stringResource(R.string.yz_find_elsewhere), icon = R.drawable.yz_search) {
                sheet = null
                activity.searchFor(data.title)
            }
        }

        TitleSheet.More -> Sheet(oneName(data.title), { sheet = null }) {
            trailers.firstOrNull()?.let { (_, original) ->
                SheetRow(stringResource(R.string.yz_trailer), icon = R.drawable.yz_film) {
                    sheet = null
                    activity.navigate(
                        R.id.global_to_navigation_player, GeneratorPlayer.newInstance(
                            LinkGenerator(listOf(BasicLink(original, data.title)), extract = true, id = null), 0
                        )
                    )
                }
            }
            SheetRow(stringResource(R.string.yz_share), icon = R.drawable.yz_share) {
                sheet = null
                try {
                    val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, data.title)
                        .putExtra(Intent.EXTRA_TEXT, listOf(data.title, data.url).joinToString("\n"))
                    context.startActivity(Intent.createChooser(intent, data.title))
                } catch (e: Exception) {
                    logError(e)
                }
            }
            if (data.url.startsWith("http")) SheetRow(
                stringResource(R.string.yz_open_site), icon = R.drawable.yz_globe
            ) {
                sheet = null
                context.openBrowser(data.url)
            }
            SheetRow(stringResource(R.string.yz_refresh), icon = R.drawable.yz_replay) {
                sheet = null
                onRetry()
            }
        }

        null -> Unit
    }

    held?.let { episode ->
        Sheet(episodeName(episode), { held = null }) {
            fun act(action: Int) {
                held = null
                model.handleAction(EpisodeClickEvent(action, episode))
            }
            if (!episode.description.isNullOrBlank()) Text(
                episode.description, Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp),
                fontSize = 14.sp, color = mutedColor
            )
            SheetRow(stringResource(R.string.yz_watch), icon = R.drawable.yz_play) { act(ACTION_CLICK_DEFAULT) }
            SheetRow(
                stringResource(if (episode.isWatched) R.string.yz_mark_unwatched else R.string.yz_mark_watched),
                icon = R.drawable.yz_check
            ) { act(ACTION_MARK_AS_WATCHED) }
            SheetRow(stringResource(R.string.yz_mark_up_to), icon = R.drawable.yz_list) {
                act(ACTION_MARK_WATCHED_UP_TO_THIS_EPISODE)
            }
            SheetRow(stringResource(R.string.yz_download_choose), icon = R.drawable.yz_download) {
                held = null
                onDownload(ACTION_DOWNLOAD_MIRROR, listOf(episode))
            }
            SheetRow(stringResource(R.string.yz_more_options), icon = R.drawable.yz_more) { act(ACTION_SHOW_OPTIONS) }
        }
    }

    askDelete?.let { episode ->
        Sheet(episodeName(episode), { askDelete = null }) {
            SheetRow(stringResource(R.string.yz_watch_file), icon = R.drawable.yz_play) {
                askDelete = null
                handleDownloadClick(DownloadClickEvent(DOWNLOAD_ACTION_PLAY_FILE, episode.asDownload()))
            }
            SheetRow(stringResource(R.string.yz_delete_file), icon = R.drawable.yz_trash) {
                askDelete = null
                handleDownloadClick(DownloadClickEvent(DOWNLOAD_ACTION_DELETE_FILE, episode.asDownload()))
            }
        }
    }

    EnginePopups(model)
}

/** Only shows when there is a TV or a speaker to send the video to. */
@Composable
private fun CastButton(modifier: Modifier) {
    val activity = LocalActivity.current ?: return
    if (remember { !activity.isCastApiAvailable() }) return
    AndroidView({ context ->
        MediaRouteButton(ContextThemeWrapper(context, R.style.AppTheme)).apply {
            setAlwaysVisible(false)
            try {
                CastButtonFactory.setUpMediaRouteButton(activity, this)
            } catch (t: Throwable) {
                logError(t)
            }
        }
    }, modifier.size(46.dp))
}

/** The choices and the waiting message that the engine asks to show. */
@Composable
fun EnginePopups(model: ResultViewModel2) {
    val context = LocalContext.current
    val popup by model.selectPopup.watch()
    val links by model.loadedLinks.watch()

    popup?.let { current ->
        Sheet(current.getTitle(context), { current.callback(null) }) {
            current.getOptions(context).forEachIndexed { index, option ->
                SheetRow(option) { current.callback(index) }
            }
        }
    }

    links?.let { progress ->
        Sheet(stringResource(R.string.yz_looking_for_links), { model.cancelLinks() }) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape), trackColor = panelColor)
                Text(stringResource(R.string.yz_links_found, progress.linksLoaded), color = mutedColor, fontSize = 14.sp)
                if (progress.linksLoaded > 0) MainButton(
                    stringResource(R.string.yz_enough), Modifier.fillMaxWidth(), icon = null
                ) { model.skipLoading() }
            }
        }
    }
}

@Composable
private fun topHeight() = LocalConfiguration.current.let { minOf(it.screenHeightDp * 0.5f, it.screenWidthDp * 0.95f).dp }

@Composable
private fun TitleTop(data: ResultData, episodeCount: Int?, countText: String?) {
    val context = LocalContext.current
    Box(Modifier.fillMaxWidth().height(topHeight())) {
        AsyncImage(
            posterRequest(context, data.posterBackgroundImage, data.posterHeaders), null,
            Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter
        )
        Box(Modifier.fillMaxSize().background(fadeInto(MaterialTheme.colorScheme.background)))
        Column(
            Modifier.align(Alignment.BottomStart).padding(horizontal = ScreenPadding, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                oneName(data.title, null, data.yearText.text()?.toIntOrNull()), fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, maxLines = 3,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground
            )
            val facts = listOfNotNull(
                data.typeText.text(), data.yearText.text(), data.durationText.text(),
                countText?.takeIf { (episodeCount ?: 0) > 0 }, data.ratingText.text()?.substringBefore("/")?.let { "★ $it" }, data.contentRatingText.text()
            )
            Text(
                facts.joinToString(" · "), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun Plot(data: ResultData) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clickable(interactionSource = null, indication = null) { open = !open }
            .animateContentSize().padding(horizontal = ScreenPadding, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val airing = listOfNotNull(data.nextAiringEpisode.text(), data.nextAiringDate.text())
        if (airing.isNotEmpty()) Text(
            airing.joinToString(" "), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = accentText
        )
        Text(
            data.plotText.text().orEmpty(), Modifier.fillMaxWidth(), fontSize = 15.sp, lineHeight = 23.sp,
            textAlign = readingSide(data.plotText.text().orEmpty()),
            maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f)
        )
        if (data.tags.isNotEmpty()) Text(
            data.tags.joinToString(" · "), fontSize = 13.sp, color = mutedColor,
            maxLines = if (open) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis
        )
        if (open) data.actorsText.text()?.let { Text(it, fontSize = 13.sp, color = mutedColor) }
    }
}

/** Seasons, dubbed or subbed, and ranges. Each one only shows when there is something to choose. */
@Composable
private fun EpisodeChoices(model: ResultViewModel2) {
    val seasons by model.seasonSelections.watch(emptyList()) { it.orEmpty().toList() }
    val season by model.selectedSeasonIndex.watch()
    val dubs by model.dubSubSelections.watch(emptyList()) { it.orEmpty().toList() }
    val dub by model.selectedDubStatusIndex.watch()
    val ranges by model.rangeSelections.watch(emptyList()) { it.orEmpty().toList() }
    val range by model.selectedRangeIndex.watch()
    val seasonName by model.selectedSeason.watch()
    val sorts by model.sortSelections.watch(emptyList()) { it.orEmpty().toList() }
    val sort by model.selectedSortingIndex.watch()
    var sorting by remember { mutableStateOf(false) }

    Column(Modifier.padding(top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                seasonName.text() ?: stringResource(R.string.episodes), Modifier.weight(1f).padding(horizontal = ScreenPadding, vertical = 12.dp),
                fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground
            )
            if (sorts.size > 1) RoundButton(
                R.drawable.yz_tune, stringResource(R.string.yz_sort), Modifier.padding(end = 12.dp),
                background = Color.Transparent, tint = mutedColor
            ) { sorting = true }
        }
        ChoiceRow(seasons.map { it.first.text().orEmpty() }, season ?: 0) { model.changeSeason(seasons[it].second) }
        ChoiceRow(dubs.map { it.first.text().orEmpty() }, dub ?: 0) { model.changeDubStatus(dubs[it].second) }
        ChoiceRow(ranges.map { it.first.text().orEmpty() }, range ?: 0) { model.changeRange(ranges[it].second) }
    }

    if (sorting) Sheet(stringResource(R.string.yz_sort), { sorting = false }) {
        sorts.forEachIndexed { index, (text, type) ->
            SheetRow(text.text().orEmpty(), selected = index == sort) {
                sorting = false
                model.setSort(type)
            }
        }
    }
}

@Composable
fun ChoiceRow(names: List<String>, selected: Int, onPick: (Int) -> Unit) {
    if (names.size < 2) return
    LazyRow(
        Modifier.padding(bottom = 10.dp), contentPadding = PaddingValues(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(names) { index, name -> Choice(name, index == selected) { onPick(index) } }
    }
}

fun minutesLeft(episode: ResultEpisode) = maxOf(1, ((episode.duration - episode.getDisplayPosition()) / 60_000).toInt())

@Composable
fun episodeName(episode: ResultEpisode): String {
    val name = episode.name?.takeIf { it.isNotBlank() }
    return when {
        episode.tvType == com.lagradost.cloudstream3.TvType.Movie -> name ?: episode.headerName
        name == null -> stringResource(R.string.yz_episode_number, episode.episode)
        else -> "${episode.episode}. $name"
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRow(episode: ResultEpisode, onPlay: () -> Unit, onHold: () -> Unit, onDownload: (DownloadState) -> Unit) {
    val state by downloadState(episode.id)
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onHold, onClick = onPlay)
            .padding(start = ScreenPadding, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (episode.poster.isNullOrBlank()) {
            Box(Modifier.size(52.dp).clip(CardShape).background(panelColor), Alignment.Center) {
                Text(
                    "${episode.episode}", fontWeight = FontWeight.Bold, fontSize = 17.sp,
                    color = if (episode.isWatched) mutedColor else MaterialTheme.colorScheme.onBackground
                )
                if (episode.isStarted) WatchedBar(episode.getDisplayPosition().toFloat() / episode.duration)
            }
        } else {
            Poster(episode.poster, null, "", Modifier.width(124.dp).aspectRatio(16f / 9f), showName = false) {
                if (episode.isStarted) WatchedBar(episode.getDisplayPosition().toFloat() / episode.duration)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                episodeName(episode), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (episode.isWatched) mutedColor else MaterialTheme.colorScheme.onBackground
            )
            val detail = when {
                episode.isWatched -> stringResource(R.string.yz_watched)
                episode.isStarted -> stringResource(R.string.yz_minutes_left, minutesLeft(episode))
                (episode.runTime ?: 0) > 0 -> stringResource(R.string.yz_minutes, episode.runTime ?: 0)
                else -> null
            }
            if (detail != null) Text(detail, fontSize = 13.sp, color = mutedColor)
        }
        DownloadButton(state, stringResource(R.string.download)) { onDownload(state) }
    }
}
