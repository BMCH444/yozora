package com.lagradost.cloudstream3.yozora

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.services.DownloadQueueService.Companion.downloadInstances
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.utils.downloader.DownloadQueueManager
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The first [count] after the last one that was watched. */
fun <T> comingNext(list: List<T>, count: Int, watched: (T) -> Boolean, taken: (T) -> Boolean): List<T> =
    list.drop(list.indexOfLast(watched) + 1).filterNot(taken).take(count)

/** "from 5 to 12", also when they were typed the other way around. An empty side has no limit. */
fun <T> inRange(list: List<T>, from: Int?, to: Int?, number: (T) -> Int): List<T> {
    if (from == null && to == null) return emptyList()
    val low = if (from != null && to != null) minOf(from, to) else from ?: Int.MIN_VALUE
    val high = if (from != null && to != null) maxOf(from, to) else to ?: Int.MAX_VALUE
    return list.filter { number(it) in low..high }
}

/** Choose exactly which episodes to download. [all] are those of every season. */
@Composable
fun EpisodePicker(all: List<ResultEpisode>, firstSeason: Int?, onClose: () -> Unit, onDownload: (List<ResultEpisode>) -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val seasons = remember(all) { all.map { it.season }.distinct().sortedBy { it ?: 0 } }
    var season by remember(all) { mutableStateOf(firstSeason.takeIf { it in seasons } ?: seasons.firstOrNull()) }
    val list = remember(all, season) { all.filter { it.season == season }.sortedBy { it.episode } }
    var picked by remember { mutableStateOf(emptySet<Int>()) }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }

    // What is on the phone or already waiting does not have to be chosen again
    val taken by produceState(emptySet<Int>(), all) {
        value = withContext(Dispatchers.IO) {
            val busy = downloadInstances.value.map { it.downloadQueueWrapper.id } + DownloadQueueManager.queue.value.map { it.id }
            busy.toSet() + all.map { it.id }.filter { id ->
                VideoDownloadManager.getDownloadFileInfo(context, id)?.let { it.fileLength > 1024 && it.fileLength >= it.totalBytes * COMPLETE } == true
            }
        }
    }
    val open = list.filter { it.id !in taken }
    // A quick choice is about the season on the screen, the others keep theirs
    fun choose(episodes: List<ResultEpisode>) {
        focus.clearFocus()
        picked = picked - list.map { it.id }.toSet() + episodes.filter { it.id !in taken }.map { it.id }
    }

    fun range(first: String, last: String) {
        from = first
        to = last
        picked = picked - list.map { it.id }.toSet() +
                inRange(open, first.toIntOrNull(), last.toIntOrNull()) { it.episode }.map { it.id }
    }

    Page {
        Column(Modifier.imePadding().bottomInset()) {
            PageHeader(stringResource(R.string.yz_pick_episodes), onClose)
            ChoiceRow(
                seasons.map { if (it == null || it == 0) stringResource(R.string.yz_other_episodes) else stringResource(R.string.yz_season_number, it) },
                seasons.indexOf(season)
            ) { focus.clearFocus(); season = seasons[it]; from = ""; to = "" }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val chosen = open.filter { it.id in picked }.map { it.id }
                @Composable
                fun Quick(text: String, episodes: List<ResultEpisode>) {
                    val active = episodes.isNotEmpty() && chosen == episodes.map { it.id }
                    Choice(text, active) { from = ""; to = ""; choose(if (active) emptyList() else episodes) }
                }
                Quick(stringResource(R.string.yz_all), open)
                val unwatched = open.filter { !it.isWatched }
                if (unwatched.size < open.size) Quick(stringResource(R.string.yz_unwatched), unwatched)
                for (count in listOf(3, 5, 10)) {
                    val next = comingNext(list, count, { it.isWatched }, { it.id in taken })
                    if (next.size == count && next.size < open.size) Quick(stringResource(R.string.yz_next_count, count), next)
                }
            }
            if (list.size > 5) Row(
                Modifier.padding(ScreenPadding, 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextBox(
                    from, { range(it.filter(Char::isDigit).take(5), to) }, stringResource(R.string.yz_from_episode), Modifier.weight(1f),
                    keyboard = KeyboardType.Number, onDone = { focus.clearFocus() }
                )
                TextBox(
                    to, { range(from, it.filter(Char::isDigit).take(5)) }, stringResource(R.string.yz_to_episode), Modifier.weight(1f),
                    keyboard = KeyboardType.Number, onDone = { focus.clearFocus() }
                )
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 6.dp)) {
                items(list, key = { it.id }) { episode ->
                    val has = episode.id in taken
                    val selected = episode.id in picked
                    Row(
                        Modifier.fillMaxWidth().alpha(if (has) 0.5f else 1f).clickable(!has, role = Role.Checkbox) {
                            focus.clearFocus()
                            from = ""
                            to = ""
                            picked = if (selected) picked - episode.id else picked + episode.id
                        }.padding(horizontal = ScreenPadding, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically
                    ) {
                        CheckMark(selected)
                        Text(
                            episodeName(episode), Modifier.weight(1f).padding(horizontal = 14.dp), fontSize = 16.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        val note = if (has) stringResource(R.string.yz_already_downloaded) else if (episode.isWatched) stringResource(R.string.yz_watched) else null
                        if (note != null) Text(note, fontSize = 13.sp, color = mutedColor)
                    }
                }
            }
            val chosen = all.filter { it.id in picked && it.id !in taken }.sortedWith(compareBy({ it.season ?: 0 }, { it.episode }))
            MainButton(
                if (chosen.isEmpty()) stringResource(R.string.yz_pick_episodes)
                else pluralStringResource(R.plurals.yz_download_count, chosen.size, chosen.size),
                Modifier.fillMaxWidth().padding(ScreenPadding, 10.dp), R.drawable.yz_download, chosen.isNotEmpty()
            ) { onDownload(chosen) }
        }
    }
}

@Composable
fun CheckMark(selected: Boolean) {
    val line = if (selected) MaterialTheme.colorScheme.primary else mutedColor
    Box(
        Modifier.size(24.dp).clip(CircleShape).background(if (selected) line else Color.Transparent).border(BorderStroke(2.dp, line), CircleShape),
        Alignment.Center
    ) { if (selected) YzIcon(R.drawable.yz_check, size = 16.dp, tint = Color.White) }
}
