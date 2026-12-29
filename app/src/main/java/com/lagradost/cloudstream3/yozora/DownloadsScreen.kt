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
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_ACTION_PLAY_FILE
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
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadType
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.ui.semantics.Role
import com.lagradost.cloudstream3.utils.DataStore.getKeys
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadQueueWrapper
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** More than this only makes the list long. */
private const val WAITING_SHOWN = 3

/** One file on the phone. It is not [complete] when the download was cut off. */
private data class SavedFile(val id: Int, val complete: Boolean, val bytes: Long)

private class Busy(val groups: List<QueueGroup>, val failed: List<DownloadQueueWrapper>) {
    val running = groups.flatMap { it.running }
    val waiting = groups.flatMap { it.waiting }
    val ids = (running + waiting + failed).map { it.id }.toSet()
}

/** What is downloading, waiting, or did not work. */
@Composable
private fun busyDownloads(): Busy {
    val queue by viewModel<DownloadQueueViewModel>().childCards.watch(emptyList<QueueGroup>()) {
        groupQueue(it?.currentDownloads.orEmpty(), it?.queue.orEmpty())
    }
    val failed by DownloadControl.failed.collectAsState()
    return remember(queue, failed) {
        val again = queue.flatMap { it.all }.map { it.id }.toSet()
        Busy(queue, failed.filter { it.id !in again })
    }
}

/** What is waiting for a yes. */
private class Question(val title: String, val text: String?, val button: String, val onYes: () -> Unit)

@Composable
fun DownloadsScreen(model: DownloadViewModel) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val headers by model.headerCards.watch<_, List<VisualDownloadCached.Header>?>(null) {
        (it as? Resource.Success)?.value?.toList()
    }
    val free by model.availableBytes.watch()
    val busy = busyDownloads()
    val onHold by DownloadControl.onHold.collectAsState()
    var choosing by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf<Question?>(null) }
    var opened by remember { mutableStateOf(emptySet<Int>()) }
    var selected by remember { mutableStateOf<Set<Int>?>(null) }

    // A download that ends moves to the other list
    LaunchedEffect(busy.ids) { model.updateHeaderList(context) }
    // What is still downloading is in the list above, so it does not belong to what can be watched
    val files by produceState<Map<Int, List<SavedFile>>?>(null, headers, busy.ids) {
        val all = headers ?: return@produceState
        value = withContext(Dispatchers.IO) {
            all.associate { header ->
                header.data.id to context.getKeys(getFolderName(DOWNLOAD_EPISODE_CACHE, "${header.data.id}")).mapNotNull { key ->
                    val id = key.substringAfterLast('/').toIntOrNull()?.takeIf { it !in busy.ids } ?: return@mapNotNull null
                    VideoDownloadManager.getDownloadFileInfo(context, id)?.takeIf { it.fileLength > 1 }
                        ?.let { SavedFile(id, it.fileLength >= it.totalBytes * COMPLETE, it.fileLength) }
                }
            }
        }
    }
    val saved = headers.orEmpty().filter { !files?.get(it.data.id).isNullOrEmpty() }

    fun askDelete(which: List<VisualDownloadCached.Header>, titles: List<String>) {
        val gone = which.flatMap { files?.get(it.data.id).orEmpty() }
        val count = gone.size
        question = Question(
            context.resources.getQuantityString(R.plurals.yz_delete_files, count, count),
            titles.take(5).joinToString("\n") + (if (titles.size > 5) "\n…" else "") + "\n\n" +
                    context.getString(R.string.yz_delete_frees, Formatter.formatShortFileSize(context, gone.sumOf { it.bytes })),
            context.getString(R.string.yz_delete)
        ) {
            selected = null
            model.deleteFiles(context, gone.map { it.id }.toSet()) { model.updateHeaderList(context) }
        }
    }

    Page {
        Column {
            val chosen = selected
            if (chosen != null) SelectHeader(chosen.size, onClose = { selected = null }) {
                selected = if (chosen.size == saved.size) emptySet() else saved.map { it.data.id }.toSet()
            } else PageHeader(stringResource(R.string.title_downloads), { activity.goBack() }) {
                if (saved.size > 1) RoundButton(
                    R.drawable.yz_list, stringResource(R.string.yz_select), background = Color.Transparent,
                    tint = MaterialTheme.colorScheme.onBackground
                ) { selected = emptySet() }
                RoundButton(
                    R.drawable.yz_tune, stringResource(R.string.yz_smart_downloads), background = Color.Transparent,
                    tint = MaterialTheme.colorScheme.onBackground
                ) { choosing = true }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = listPadding) {
                if (chosen == null) {
                    if (busy.groups.isNotEmpty()) item(key = "running") {
                        RunningPanel(busy, onHold) {
                            question = Question(
                                context.getString(R.string.yz_cancel_all_title), context.getString(R.string.yz_cancel_all_text),
                                context.getString(R.string.yz_cancel_all)
                            ) { DownloadControl.cancel(context, (busy.running + busy.waiting).map { it.id }.toSet()) }
                        }
                    }
                    busy.groups.forEach { group -> queueGroup(group, onHold, group.parent in opened, { opened += group.parent }) { question = it } }

                    if (busy.failed.isNotEmpty()) {
                        item(key = "failed") {
                            Row(Modifier.padding(top = 10.dp, end = ScreenPadding), verticalAlignment = Alignment.CenterVertically) {
                                SectionTitle(stringResource(R.string.yz_failed), Modifier.weight(1f))
                                if (busy.failed.size > 1) Choice(stringResource(R.string.yz_try_all_again), false) { DownloadControl.retry(busy.failed) }
                            }
                        }
                        items(busy.failed, key = { "failed ${it.id}" }) { item -> FailedRow(item) }
                    }
                }

                if (saved.isNotEmpty()) item(key = "ready") {
                    Column(Modifier.padding(top = 6.dp)) {
                        SectionTitle(stringResource(R.string.yz_on_phone))
                        Text(
                            stringResource(
                                R.string.yz_storage,
                                Formatter.formatShortFileSize(context, files.orEmpty().values.sumOf { all -> all.sumOf { it.bytes } }),
                                Formatter.formatShortFileSize(context, free ?: 0)
                            ), Modifier.padding(horizontal = ScreenPadding).padding(bottom = 8.dp), fontSize = 14.sp, color = mutedColor
                        )
                    }
                }
                items(saved, key = { it.data.id }) { header ->
                    // A film is one file, a series opens the list of its episodes
                    val single = header.child
                    val own = files?.get(header.data.id).orEmpty()
                    val name = oneName(header.data.name, header.data.type)
                    val size = Formatter.formatShortFileSize(context, own.sumOf { it.bytes })
                    val cut = own.count { !it.complete }
                    MediaRow(
                        name, header.data.poster, 2f / 3f,
                        listOfNotNull(
                            if (single == null) pluralStringResource(R.plurals.yz_episodes, own.size, own.size) else null, size,
                            if (cut == 0) null else if (single != null) stringResource(R.string.yz_not_complete)
                            else stringResource(R.string.yz_not_complete_count, cut)
                        ).joinToString(" · "),
                        selected = chosen?.contains(header.data.id),
                        end = {
                            if (single != null && cut > 0) ContinueButton(single.id)
                            RowButton(R.drawable.yz_trash, stringResource(R.string.yz_delete)) { askDelete(listOf(header), listOf(name)) }
                        },
                        onHold = { if (chosen == null) selected = setOf(header.data.id) }
                    ) {
                        if (chosen != null) selected = if (header.data.id in chosen) chosen - header.data.id else chosen + header.data.id
                        else if (single != null) handleDownloadClick(DownloadClickEvent(DOWNLOAD_ACTION_PLAY_FILE, single))
                        else activity.navigate(
                            R.id.action_navigation_downloads_to_navigation_download_child,
                            DownloadChildFragment.newInstance(
                                header.data.name, getFolderName(DOWNLOAD_EPISODE_CACHE, header.data.id.toString())
                            )
                        )
                    }
                }
                if (files != null && saved.isEmpty() && busy.ids.isEmpty()) item(key = "empty") {
                    Notice(
                        R.drawable.yz_download, stringResource(R.string.yz_no_downloads), stringResource(R.string.yz_no_downloads_text)
                    )
                }
            }
            if (chosen != null) {
                val which = saved.filter { it.data.id in chosen }
                val names = which.map { oneName(it.data.name, it.data.type) }
                DeleteBar(which.isNotEmpty()) { askDelete(which, names) }
            }
        }
    }
    question?.let { ask -> ConfirmSheet(ask.title, ask.text, ask.button, { question = null }, ask.onYes) }
    if (choosing) SmartSheet {
        choosing = false
        // A queue that was waiting for the Wi-Fi may go on now
        DownloadQueueManager.forceRefreshQueue()
    }
}

/** How it goes with all of them, and what can be done with all of them. */
@Composable
private fun RunningPanel(busy: Busy, onHold: Boolean, onCancel: () -> Unit) {
    val context = LocalContext.current
    val wifiOnly by YozoraPrefs.downloadOnWifiOnly.flow.collectAsState()
    val states = busy.running.map { downloadState(it.id).value }
    val paused = onHold || (states.isNotEmpty() && states.all { it.type == DownloadType.IsPaused })
    Column(
        Modifier.padding(ScreenPadding, 8.dp).fillMaxWidth().clip(PanelShape).background(panelColor).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            stringResource(if (paused) R.string.yz_all_paused else R.string.yz_downloading), fontSize = 18.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            stringResource(R.string.yz_queue_counts, busy.running.size, busy.waiting.size), fontSize = 14.sp, color = mutedColor
        )
        if (wifiOnly && !SmartDownloads.hasRightNetwork(context)) Text(
            stringResource(R.string.yz_waiting_wifi), fontSize = 14.sp, color = accentText
        )
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(stringResource(if (paused) R.string.yz_resume_all else R.string.yz_pause_all), true) {
                if (paused) DownloadControl.resumeAll() else DownloadControl.pauseAll()
            }
            Box(
                Modifier.clip(RoundedCornerShape(12.dp)).background(panelColor).clickable(role = Role.Button, onClick = onCancel)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) { Text(stringResource(R.string.yz_cancel_all), fontSize = 14.sp, maxLines = 1, color = MaterialTheme.colorScheme.error) }
        }
    }
}

private val DownloadQueueWrapper.title get() = downloadItem?.resultName ?: resumePackage?.item?.ep?.mainName.orEmpty()
private val DownloadQueueWrapper.poster get() = downloadItem?.resultPoster ?: resumePackage?.item?.ep?.poster

/** Null for a film. */
private val DownloadQueueWrapper.episodeNumber: Int?
    get() = if (downloadItem?.isMovie == true) null else downloadItem?.episode?.episode ?: resumePackage?.item?.ep?.episode
private val DownloadQueueWrapper.season get() = downloadItem?.episode?.season ?: resumePackage?.item?.ep?.season

@Composable
private fun queueName(item: DownloadQueueWrapper): String? {
    val number = stringResource(R.string.yz_episode_number, item.episodeNumber ?: return null)
    val season = item.season?.takeIf { it > 1 } ?: return number
    return stringResource(R.string.yz_season_number, season) + " · " + number
}

/** The name of the title once, and its episodes under it. */
private fun LazyListScope.queueGroup(
    group: QueueGroup, onHold: Boolean, open: Boolean, onOpen: () -> Unit, onAsk: (Question) -> Unit
) {
    val first = group.all.first()
    val film = group.all.size == 1 && first.episodeNumber == null
    item(key = "group ${group.parent}") {
        val context = LocalContext.current
        Row(
            Modifier.fillMaxWidth().padding(start = ScreenPadding, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Poster(first.poster, null, "", Modifier.width(44.dp).aspectRatio(2f / 3f), showName = false)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val name = oneName(first.title)
                Text(
                    name, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (!film) Text(
                    pluralStringResource(R.plurals.yz_episodes, group.all.size, group.all.size), fontSize = 13.sp, color = mutedColor
                )
            }
            if (group.all.size > 1) RowButton(R.drawable.yz_close, stringResource(R.string.yz_cancel_all)) {
                onAsk(
                    Question(
                        context.getString(R.string.yz_cancel_all_title),
                        context.resources.getQuantityString(R.plurals.yz_episodes, group.all.size, group.all.size) + " · " + first.title,
                        context.getString(R.string.yz_cancel_all)
                    ) { DownloadControl.cancel(context, group.all.map { it.id }.toSet()) }
                )
            }
        }
    }
    items(group.running, key = { "queue ${it.id}" }) { QueueRow(it, onHold, onAsk) }
    val shown = if (open || group.waiting.size <= WAITING_SHOWN + 1) group.waiting else group.waiting.take(WAITING_SHOWN)
    items(shown, key = { "queue ${it.id}" }) { WaitingRow(it, onHold) }
    val hidden = group.waiting.size - shown.size
    if (hidden > 0) item(key = "more ${group.parent}") {
        Text(
            pluralStringResource(R.plurals.yz_more_waiting, hidden, hidden),
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(ScreenPadding, 12.dp), fontSize = 14.sp, color = accentText
        )
    }
}

/** Running now: how far it is, with a button to pause it and one to cancel it. */
@Composable
private fun QueueRow(item: DownloadQueueWrapper, onHold: Boolean, onAsk: (Question) -> Unit) {
    val context = LocalContext.current
    val state by downloadState(item.id)
    val paused = state.type == DownloadType.IsPaused
    // Before the first bytes come it is still looking for the link
    val started = state.total > 0 && state.done > 0
    Row(
        Modifier.fillMaxWidth().padding(start = ScreenPadding, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            queueName(item)?.let { Text(it, fontSize = 15.sp, color = MaterialTheme.colorScheme.onBackground) }
            LinearProgressIndicator(
                { state.progress }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                color = if (paused) mutedColor else MaterialTheme.colorScheme.primary, trackColor = panelColor, drawStopIndicator = {}
            )
            Text(
                listOfNotNull(
                    if (paused) stringResource(R.string.yz_paused) else if (!started) stringResource(R.string.yz_preparing) else null,
                    if (started) "${(state.progress * 100).toInt()}%" else null,
                    if (started) stringResource(
                        R.string.yz_size_of, Formatter.formatShortFileSize(context, state.done), Formatter.formatShortFileSize(context, state.total)
                    ) else null
                ).joinToString(" · "), fontSize = 13.sp, color = mutedColor, maxLines = 1
            )
        }
        if (paused) RowButton(R.drawable.yz_play, stringResource(R.string.yz_resume)) { DownloadControl.resume(item.id) }
        else if (state.type == DownloadType.IsDownloading && !onHold) RowButton(R.drawable.yz_pause, stringResource(R.string.yz_pause_one)) {
            DownloadControl.pause(item.id)
        }
        RowButton(R.drawable.yz_close, stringResource(R.string.yz_cancel_one)) {
            // Only what was already downloaded is a loss
            if (state.progress < 0.05f) DownloadControl.cancel(context, setOf(item.id)) else onAsk(
                Question(
                    context.getString(R.string.yz_cancel_one_title), context.getString(R.string.yz_cancel_one_text, (state.progress * 100).toInt()),
                    context.getString(R.string.yz_cancel_one)
                ) { DownloadControl.cancel(context, setOf(item.id)) }
            )
        }
    }
}

@Composable
private fun WaitingRow(item: DownloadQueueWrapper, onHold: Boolean) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(start = ScreenPadding, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        YzIcon(R.drawable.yz_clock, size = 18.dp, tint = mutedColor)
        Text(
            listOfNotNull(queueName(item), stringResource(if (onHold) R.string.yz_paused else R.string.yz_waiting)).joinToString(" · "),
            Modifier.weight(1f).padding(horizontal = 10.dp), fontSize = 15.sp, color = mutedColor, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(
            stringResource(R.string.yz_first), Modifier.clip(CircleShape).clickable(role = Role.Button) { DownloadControl.first(item) }
                .padding(horizontal = 12.dp, vertical = 12.dp), fontSize = 14.sp, color = accentText
        )
        RowButton(R.drawable.yz_close, stringResource(R.string.yz_cancel_one)) { DownloadControl.cancel(context, setOf(item.id)) }
    }
}

@Composable
private fun FailedRow(item: DownloadQueueWrapper) {
    val context = LocalContext.current
    MediaRow(
        oneName(item.title), item.poster, 2f / 3f, listOfNotNull(queueName(item), stringResource(R.string.yz_failed_text)).joinToString(" · "),
        end = {
            RowButton(R.drawable.yz_replay, stringResource(R.string.yz_try_again), accentText) { DownloadControl.retry(listOf(item)) }
            RowButton(R.drawable.yz_close, stringResource(R.string.yz_cancel_one)) { DownloadControl.cancel(context, setOf(item.id)) }
        }
    ) { DownloadControl.retry(listOf(item)) }
}

@Composable
private fun RowButton(@DrawableRes icon: Int, label: String, tint: Color = mutedColor, onClick: () -> Unit) =
    RoundButton(icon, label, background = Color.Transparent, tint = tint, onClick = onClick)

/** For a file that was cut off, when it is still known where it came from. */
@Composable
private fun ContinueButton(id: Int) {
    val context = LocalContext.current
    val possible = remember(id) { VideoDownloadManager.getDownloadResumePackage(context, id) != null }
    if (possible) RowButton(R.drawable.yz_download, stringResource(R.string.yz_resume), accentText) { DownloadControl.complete(context, id) }
}

@Composable
private fun SelectHeader(count: Int, onClose: () -> Unit, onAll: () -> Unit) {
    BackHandler(onBack = onClose)
    Row(
        Modifier.fillMaxWidth().topInset().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        RowButton(R.drawable.yz_close, stringResource(R.string.yz_close), MaterialTheme.colorScheme.onBackground, onClose)
        Text(
            if (count == 0) stringResource(R.string.yz_select) else stringResource(R.string.yz_selected_count, count),
            Modifier.weight(1f).padding(horizontal = 6.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            color = MaterialTheme.colorScheme.onBackground
        )
        Choice(stringResource(R.string.yz_all), false, onClick = onAll)
    }
}

@Composable
private fun DeleteBar(enabled: Boolean, onDelete: () -> Unit) = MainButton(
    stringResource(R.string.yz_delete), Modifier.fillMaxWidth().padding(ScreenPadding, 10.dp).bottomInset(), R.drawable.yz_trash, enabled, onDelete
)

/** What downloads may do without being asked. */
@Composable
private fun SmartSheet(onClose: () -> Unit) = Sheet(stringResource(R.string.yz_smart_downloads), onClose) {
    SwitchRow(YozoraPrefs.downloadOnWifiOnly, R.string.yz_wifi_only, R.string.yz_wifi_only_text)
    SwitchRow(YozoraPrefs.downloadNext, R.string.yz_download_next, R.string.yz_download_next_text)
    SwitchRow(YozoraPrefs.deleteWatched, R.string.yz_delete_watched, R.string.yz_delete_watched_text)
}

@Composable
fun DownloadedEpisodesScreen(name: String, folder: String, model: DownloadViewModel) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val loaded by model.childCards.watch<_, List<VisualDownloadCached.Child>?>(null) {
        (it as? Resource.Success)?.value?.sortedBy { child -> (child.data.season ?: 0) * 10_000 + child.data.episode }
    }
    val busy = busyDownloads()
    // The list is loaded again after every change, and should not disappear meanwhile
    var last by remember { mutableStateOf<List<VisualDownloadCached.Child>?>(null) }
    LaunchedEffect(loaded) { loaded?.let { last = it } }
    LaunchedEffect(busy.ids) { if (last != null) model.updateChildList(context, folder) }
    val list = last.orEmpty().filter { it.data.id !in busy.ids }
    val seasons = list.map { it.data.season }.distinct().size
    val still = busy.groups.filter { group -> folder.endsWith("/${group.parent}") }.sumOf { it.all.size }

    var question by remember { mutableStateOf<Question?>(null) }
    var selected by remember { mutableStateOf<Set<Int>?>(null) }

    fun askDelete(which: List<VisualDownloadCached.Child>, title: String?) {
        question = Question(
            context.resources.getQuantityString(R.plurals.yz_delete_files, which.size, which.size),
            listOfNotNull(
                title, context.getString(R.string.yz_delete_frees, Formatter.formatShortFileSize(context, which.sumOf { it.currentBytes }))
            ).joinToString("\n\n"), context.getString(R.string.yz_delete)
        ) {
            selected = null
            model.deleteFiles(context, which.map { it.data.id }.toSet()) { model.updateChildList(context, folder) }
        }
    }

    Page {
        Column {
            val chosen = selected
            if (chosen != null) SelectHeader(chosen.size, onClose = { selected = null }) {
                selected = if (chosen.size == list.size) emptySet() else list.map { it.data.id }.toSet()
            } else PageHeader(oneName(name), { activity.goBack() }) {
                if (list.size > 1) RoundButton(
                    R.drawable.yz_list, stringResource(R.string.yz_select), background = Color.Transparent,
                    tint = MaterialTheme.colorScheme.onBackground
                ) { selected = emptySet() }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = listPadding) {
                if (still > 0 && chosen == null) item(key = "still") {
                    Text(
                        pluralStringResource(R.plurals.yz_still_downloading, still, still),
                        Modifier.fillMaxWidth().clickable { activity.goBack() }.padding(ScreenPadding, 10.dp), fontSize = 14.sp, color = accentText
                    )
                }
                items(list, key = { it.data.id }) { child ->
                    val episode = child.data
                    val watched = DataStoreHelper.getViewPos(episode.id)?.takeIf { it.duration > 0 }
                    val complete = child.currentBytes >= child.totalBytes * COMPLETE
                    val title = episode.name?.takeIf { it.isNotBlank() }?.let { "${episode.episode}. $it" }
                        ?: stringResource(R.string.yz_episode_number, episode.episode)
                    MediaRow(
                        title, episode.poster, 16f / 9f,
                        listOfNotNull(
                            episode.season?.takeIf { seasons > 1 }?.let { stringResource(R.string.yz_season_number, it) },
                            Formatter.formatShortFileSize(context, child.currentBytes),
                            if (complete) null else stringResource(R.string.yz_not_complete)
                        ).joinToString(" · "),
                        progress = watched?.let { it.position.toFloat() / it.duration } ?: 0f,
                        selected = chosen?.contains(episode.id),
                        end = {
                            if (!complete) ContinueButton(episode.id)
                            RowButton(R.drawable.yz_trash, stringResource(R.string.yz_delete)) { askDelete(listOf(child), title) }
                        },
                        onHold = { if (chosen == null) selected = setOf(episode.id) }
                    ) {
                        if (chosen != null) selected = if (episode.id in chosen) chosen - episode.id else chosen + episode.id
                        else handleDownloadClick(DownloadClickEvent(DOWNLOAD_ACTION_PLAY_FILE, episode))
                    }
                }
                if (last != null && list.isEmpty() && still == 0) item(key = "empty") {
                    Notice(R.drawable.yz_download, stringResource(R.string.yz_no_downloads), null)
                }
            }
            if (chosen != null) DeleteBar(chosen.isNotEmpty()) { askDelete(list.filter { it.data.id in chosen }, null) }
        }
    }
    question?.let { ask -> ConfirmSheet(ask.title, ask.text, ask.button, { question = null }, ask.onYes) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaRow(
    title: String,
    poster: String?,
    shape: Float,
    detail: String,
    progress: Float = 0f,
    /** Null when nothing is being chosen. */
    selected: Boolean? = null,
    end: @Composable () -> Unit = {},
    onHold: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onHold, onClick = onClick)
            .padding(start = ScreenPadding, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected != null) {
            CheckMark(selected)
            Spacer(Modifier.width(14.dp))
        }
        Poster(poster, null, "", Modifier.width(if (shape > 1f) 110.dp else 60.dp).aspectRatio(shape), showName = false) {
            WatchedBar(progress)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(detail, fontSize = 13.sp, color = mutedColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (selected == null) end()
    }
}
