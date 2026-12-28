package com.lagradost.cloudstream3.yozora

import android.content.Context
import android.view.OrientationEventListener
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchResponse

/** What stands under the video while the phone is held upright. */
data class UprightInfo(
    val title: String,
    val details: String,
    val facts: String,
    val plot: String,
    val episodes: List<UprightEpisode>,
    val playing: Int,
    val hasNext: Boolean,
    val similar: List<SearchResponse>,
)

data class UprightEpisode(
    val name: String?, val number: Int?, val season: Int?, val poster: String?, val progress: Float, val watched: Boolean
)

class UprightActions(
    val quality: () -> Unit, val subtitles: () -> Unit, val more: () -> Unit, val next: () -> Unit, val play: (Int) -> Unit
)

/** The height of the video over the page: at least the usual wide shape, at most a bit more than half the screen. */
fun uprightVideoHeight(screenWidth: Int, screenHeight: Int, videoWidth: Int, videoHeight: Int): Int {
    val wide = screenWidth * 9 / 16
    if (videoWidth <= 0 || videoHeight <= 0) return wide
    val wanted = (screenWidth.toLong() * videoHeight / videoWidth).toInt()
    return wanted.coerceIn(wide, maxOf(wide, screenHeight * 55 / 100))
}

/** Tells when the user really turned the phone, also while the screen is kept in one direction. */
class PhoneTurned(context: Context, private val onTurned: (sideways: Boolean) -> Unit) : OrientationEventListener(context) {
    override fun onOrientationChanged(degrees: Int) {
        when (degrees) {
            in 75..105, in 255..285 -> onTurned(true)
            in 0..15, in 345..359 -> onTurned(false)
        }
    }
}

@Composable
fun UprightPage(info: UprightInfo?, actions: UprightActions) = Page {
    if (info == null) {
        Column(Modifier.padding(ScreenPadding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Skeleton(Modifier.width(220.dp).height(24.dp))
            Skeleton(Modifier.width(140.dp).height(16.dp))
            repeat(4) { Skeleton(Modifier.fillMaxWidth().height(70.dp)) }
        }
        return@Page
    }

    val list = rememberLazyListState()
    // Three things come before the episodes. The playing one should be in sight
    LaunchedEffect(info.playing, info.title) { if (info.playing > 1) list.scrollToItem(3 + info.playing - 1) }

    LazyColumn(Modifier.fillMaxSize().bottomInset(), list, contentPadding = listPadding) {
        item(key = "title") {
            Column(Modifier.padding(horizontal = ScreenPadding).padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    info.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (info.details.isNotEmpty()) Text(info.details, fontSize = 14.sp, color = accentText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (info.plot.isNotEmpty() || info.facts.isNotEmpty()) About(info)
            }
        }
        item(key = "actions") {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth()) {
                ActionButton(R.drawable.yz_quality, stringResource(R.string.yz_quality), Modifier.weight(1f), onClick = actions.quality)
                ActionButton(R.drawable.yz_subs, stringResource(R.string.yz_subtitles), Modifier.weight(1f), onClick = actions.subtitles)
                if (info.hasNext) ActionButton(
                    R.drawable.yz_next, stringResource(R.string.yz_next_episode), Modifier.weight(1f), onClick = actions.next
                )
                ActionButton(R.drawable.yz_more, stringResource(R.string.yz_more), Modifier.weight(1f), onClick = actions.more)
            }
        }
        item(key = "heading") {
            if (info.episodes.size > 1) SectionTitle(stringResource(R.string.yz_episodes)) else Spacer(Modifier.height(1.dp))
        }
        if (info.episodes.size > 1) itemsIndexed(info.episodes, key = { index, _ -> index }) { index, episode ->
            EpisodeLine(episode, index == info.playing, showSeason = info.episodes.first().season != info.episodes.last().season) {
                if (index != info.playing) actions.play(index)
            }
        }
        if (info.similar.isNotEmpty()) item(key = "similar") {
            SectionTitle(stringResource(R.string.yz_similar))
            PosterRow(info.similar)
        }
    }
}

@Composable
private fun About(info: UprightInfo) {
    var open by rememberSaveable(info.title) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clickable(interactionSource = null, indication = null) { open = !open }.animateContentSize()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (info.facts.isNotEmpty()) Text(info.facts, fontSize = 13.sp, color = mutedColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (info.plot.isNotEmpty()) Text(
            info.plot, Modifier.fillMaxWidth(), textAlign = readingSide(info.plot), fontSize = 14.sp, lineHeight = 21.sp, maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f)
        )
    }
}

@Composable
private fun EpisodeLine(episode: UprightEpisode, playing: Boolean, showSeason: Boolean, onClick: () -> Unit) {
    val number = episode.number?.let { stringResource(R.string.yz_episode_number, it) }
    Row(
        Modifier.fillMaxWidth().background(if (playing) panelColor else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = ScreenPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (episode.poster.isNullOrBlank()) Box(Modifier.size(52.dp).clip(CardShape).background(panelColor), Alignment.Center) {
            Text("${episode.number ?: "·"}", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onBackground)
            WatchedBar(episode.progress)
        } else Poster(episode.poster, null, "", Modifier.width(116.dp).aspectRatio(16f / 9f), showName = false) { WatchedBar(episode.progress) }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                episode.name?.takeIf { it.isNotBlank() } ?: number.orEmpty(), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (playing) accentText else if (episode.watched) mutedColor else MaterialTheme.colorScheme.onBackground
            )
            val detail = listOfNotNull(
                episode.season?.takeIf { showSeason }?.let { "${stringResource(R.string.season)} $it" },
                number.takeIf { !episode.name.isNullOrBlank() },
                stringResource(R.string.yz_watched).takeIf { episode.watched }
            )
            if (detail.isNotEmpty()) Text(detail.joinToString(" · "), fontSize = 13.sp, color = mutedColor, maxLines = 1)
        }
        if (playing) YzIcon(R.drawable.yz_play, size = 18.dp, tint = accentText)
    }
}
