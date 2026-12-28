package com.lagradost.cloudstream3.yozora

import com.lagradost.cloudstream3.utils.downloader.DownloadQueueManager
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import android.text.format.Formatter
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_ACTION_PAUSE_DOWNLOAD
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_ACTION_PLAY_FILE
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_ACTION_RESUME_DOWNLOAD
import com.lagradost.cloudstream3.ui.download.DownloadButtonSetup.handleDownloadClick
import com.lagradost.cloudstream3.ui.download.DownloadChildFragment
import com.lagradost.cloudstream3.ui.download.DownloadClickEvent
import com.lagradost.cloudstream3.ui.download.DownloadViewModel
import com.lagradost.cloudstream3.ui.download.VisualDownloadCached
import com.lagradost.cloudstream3.ui.download.queue.DownloadQueueViewModel
import com.lagradost.cloudstream3.utils.DOWNLOAD_EPISODE_CACHE
import com.lagradost.cloudstream3.utils.DataStore.getFolderName
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadType

@Composable
fun DownloadsScreen(model: DownloadViewModel) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val headers by model.headerCards.watch<_, List<VisualDownloadCached.Header>?>(null) {
        (it as? Resource.Success)?.value?.toList()
    }
    val used by model.downloadBytes.watch()
    val free by model.availableBytes.watch()
    val queueModel = viewModel<DownloadQueueViewModel>()
    var choosing by remember { mutableStateOf(false) }
    val running by queueModel.childCards.watch(emptyList()) {
        (it?.currentDownloads.orEmpty() + it?.queue.orEmpty()).distinctBy { item -> item.id }
    }

    Page {
        Column {
            PageHeader(stringResource(R.string.title_downloads), { activity.goBack() }) {
                RoundButton(
                    R.drawable.yz_tune, stringResource(R.string.yz_smart_downloads), background = Color.Transparent,
                    tint = MaterialTheme.colorScheme.onBackground
                ) { choosing = true }
            }
            val wifiOnly by YozoraPrefs.downloadOnWifiOnly.flow.collectAsState()
            if (running.isNotEmpty() && wifiOnly && !SmartDownloads.mayStart(context)) Text(
                stringResource(R.string.yz_waiting_wifi), Modifier.padding(ScreenPadding, 6.dp), fontSize = 14.sp, color = accentText
            )
            LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
                val usedBytes = used ?: 0
                val freeBytes = free ?: 0
                if (usedBytes > 0) item(key = "storage") {
                    Column(
                        Modifier.padding(ScreenPadding, 8.dp).fillMaxWidth().clip(PanelShape).background(panelColor).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            stringResource(
                                R.string.yz_storage, Formatter.formatShortFileSize(context, usedBytes),
                                Formatter.formatShortFileSize(context, freeBytes)
                            ), fontSize = 14.sp, color = MaterialTheme.colorScheme.onBackground
                        )
                        LinearProgressIndicator(
                            { usedBytes.toFloat() / (usedBytes + freeBytes).coerceAtLeast(1) },
                            Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), trackColor = panelColor, drawStopIndicator = {}
                        )
                    }
                }

                if (running.isNotEmpty()) {
                    item(key = "running") { SectionTitle(stringResource(R.string.yz_downloading)) }
                    items(running, key = { "queue ${it.id}" }) { QueueRow(it) }
                }

                val list = headers.orEmpty()
                if (list.isNotEmpty()) item(key = "ready") { SectionTitle(stringResource(R.string.yz_on_phone)) }
                items(list, key = { it.data.id }) { header ->
                    // A film is one file, a series opens the list of its episodes
                    val single = header.child
                    val size = Formatter.formatShortFileSize(context, header.totalBytes)
                    MediaRow(
                        oneName(header.data.name, header.data.type), header.data.poster, 2f / 3f,
                        if (single != null) size
                        else pluralStringResource(R.plurals.yz_episodes, header.totalDownloads, header.totalDownloads) + " · " + size,
                        end = {
                            if (single != null) {
                                val state by downloadState(single.id)
                                if (state.type != DownloadType.IsDone) DownloadButton(state, stringResource(R.string.download)) {
                                    toggle(single, state)
                                }
                            } else YzIcon(R.drawable.yz_chevron, Modifier.padding(12.dp), 20.dp, mutedColor)
                        },
                        onHold = { model.handleSingleDelete(context, header.data.id) }
                    ) {
                        if (single != null) handleDownloadClick(DownloadClickEvent(DOWNLOAD_ACTION_PLAY_FILE, single))
                        else activity.navigate(
                            R.id.action_navigation_downloads_to_navigation_download_child,
                            DownloadChildFragment.newInstance(
                                header.data.name, getFolderName(DOWNLOAD_EPISODE_CACHE, header.data.id.toString())
                            )
                        )
                    }
                }
                if (list.isNotEmpty()) item(key = "hint") { HoldHint() }
                if (headers != null && list.isEmpty() && running.isEmpty()) item(key = "empty") {
                    Notice(
                        R.drawable.yz_download, stringResource(R.string.yz_no_downloads), stringResource(R.string.yz_no_downloads_text)
                    )
                }
            }
        }
    }
    if (choosing) SmartSheet {
        choosing = false
        // A queue that was waiting for the Wi-Fi may go on now
        DownloadQueueManager.forceRefreshQueue()
    }
}

/** What downloads may do without being asked. */
@Composable
private fun SmartSheet(onClose: () -> Unit) = Sheet(stringResource(R.string.yz_smart_downloads), onClose) {
    SwitchRow(YozoraPrefs.downloadOnWifiOnly, R.string.yz_wifi_only, R.string.yz_wifi_only_text)
    SwitchRow(YozoraPrefs.downloadNext, R.string.yz_download_next, R.string.yz_download_next_text)
    SwitchRow(YozoraPrefs.deleteWatched, R.string.yz_delete_watched, R.string.yz_delete_watched_text)
}

private fun toggle(episode: DownloadObjects.DownloadEpisodeCached, state: DownloadState) = handleDownloadClick(
    DownloadClickEvent(
        if (state.type == DownloadType.IsDownloading) DOWNLOAD_ACTION_PAUSE_DOWNLOAD else DOWNLOAD_ACTION_RESUME_DOWNLOAD, episode
    )
)

@Composable
private fun HoldHint() = Text(
    stringResource(R.string.yz_hold_to_delete), Modifier.padding(ScreenPadding), fontSize = 13.sp, color = mutedColor
)

@Composable
private fun QueueRow(item: DownloadObjects.DownloadQueueWrapper) {
    val state by downloadState(item.id)
    val episode = item.downloadItem?.episode
    val saved = item.resumePackage?.item?.ep
    val number = episode?.episode ?: saved?.episode
    val isMovie = item.downloadItem?.isMovie ?: (number == null)
    MediaRow(
        oneName(item.downloadItem?.resultName ?: saved?.mainName.orEmpty()), item.downloadItem?.resultPoster ?: saved?.poster, 2f / 3f,
        listOfNotNull(
            number?.takeIf { !isMovie }?.let { stringResource(R.string.yz_episode_number, it) },
            if (state.progress > 0f) "${(state.progress * 100).toInt()}%" else stringResource(R.string.yz_waiting)
        ).joinToString(" · "),
        end = {
            DownloadButton(state, stringResource(R.string.yz_pause)) {
                toggle(
                    DownloadObjects.DownloadEpisodeCached(
                        name = null, poster = null, episode = number ?: 0, season = null, parentId = item.parentId,
                        description = null, cacheTime = 0, id = item.id
                    ), state
                )
            }
        }
    ) {}
}

@Composable
fun DownloadedEpisodesScreen(name: String, model: DownloadViewModel) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val episodes by model.childCards.watch<_, List<VisualDownloadCached.Child>?>(null) {
        (it as? Resource.Success)?.value?.sortedBy { child -> (child.data.season ?: 0) * 10_000 + child.data.episode }
    }

    Page {
        Column {
            PageHeader(oneName(name), { activity.goBack() })
            LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
                val list = episodes.orEmpty()
                items(list, key = { it.data.id }) { child ->
                    val episode = child.data
                    val state by downloadState(episode.id)
                    val watched = DataStoreHelper.getViewPos(episode.id)?.takeIf { it.duration > 0 }
                    MediaRow(
                        episode.name?.takeIf { it.isNotBlank() }?.let { "${episode.episode}. $it" }
                            ?: stringResource(R.string.yz_episode_number, episode.episode),
                        episode.poster, 16f / 9f, Formatter.formatShortFileSize(context, child.totalBytes),
                        progress = watched?.let { it.position.toFloat() / it.duration } ?: 0f,
                        end = {
                            if (state.type != DownloadType.IsDone) DownloadButton(state, stringResource(R.string.download)) {
                                toggle(episode, state)
                            }
                        },
                        onHold = { model.handleSingleDelete(context, episode.id) }
                    ) { handleDownloadClick(DownloadClickEvent(DOWNLOAD_ACTION_PLAY_FILE, episode)) }
                }
                if (list.isNotEmpty()) item(key = "hint") { HoldHint() }
                if (episodes != null && list.isEmpty()) item(key = "empty") {
                    Notice(R.drawable.yz_download, stringResource(R.string.yz_no_downloads), null)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaRow(
    title: String,
    poster: String?,
    shape: Float,
    detail: String,
    progress: Float = 0f,
    end: @Composable () -> Unit = {},
    onHold: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onHold, onClick = onClick)
            .padding(start = ScreenPadding, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Poster(poster, null, "", Modifier.width(if (shape > 1f) 120.dp else 60.dp).aspectRatio(shape), showName = false) {
            WatchedBar(progress)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(detail, fontSize = 13.sp, color = mutedColor, maxLines = 1)
        }
        end()
    }
}
