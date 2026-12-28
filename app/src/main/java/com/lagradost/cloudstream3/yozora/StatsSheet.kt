package com.lagradost.cloudstream3.yozora

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import com.lagradost.cloudstream3.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone
import java.util.concurrent.TimeUnit

@Composable
private fun timeText(seconds: Long): String {
    val minutes = seconds / 60
    return if (minutes < 60) stringResource(R.string.yz_minutes, minutes.toInt())
    else stringResource(R.string.yz_hours_minutes, (minutes / 60).toInt(), (minutes % 60).toInt())
}

/** How much was watched in the last seven days. */
@Composable
fun StatsSheet(onClose: () -> Unit) {
    var week by remember { mutableStateOf(WatchStats.week()) }
    val locale = LocalConfiguration.current.locales[0]
    // The days are counted without a time zone, so they are also written without one
    val dayName = remember(locale) { SimpleDateFormat("EEE", locale).apply { timeZone = TimeZone.getTimeZone("UTC") } }

    Sheet(stringResource(R.string.yz_stats), onClose) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            if (week.seconds < 60) {
                Text(stringResource(R.string.yz_stats_empty), Modifier.padding(vertical = 12.dp), color = mutedColor, fontSize = 15.sp)
                return@Column
            }
            Text(timeText(week.seconds), fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.yz_last_week) +
                        if (week.finished > 0) " · " + pluralStringResource(R.plurals.yz_finished, week.finished, week.finished) else "",
                fontSize = 14.sp, color = mutedColor
            )

            val most = week.days.maxOf { it.second.seconds }.coerceAtLeast(1)
            Row(
                Modifier.padding(top = 22.dp).fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                week.days.forEachIndexed { index, (day, watched) ->
                    val name = dayName.format(Date(TimeUnit.DAYS.toMillis(day)))
                    val time = timeText(watched.seconds)
                    Column(
                        Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) { contentDescription = "$name $time" },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.weight(1f).width(26.dp), Alignment.BottomCenter) {
                            Box(
                                Modifier.fillMaxWidth().fillMaxHeight(watched.seconds.toFloat() / most).heightIn(min = 4.dp)
                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                    .background(if (watched.seconds > 0) MaterialTheme.colorScheme.primary else panelColor)
                            )
                        }
                        Text(
                            name, Modifier.padding(top = 8.dp), fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center,
                            overflow = TextOverflow.Clip, softWrap = false,
                            color = if (index == week.days.lastIndex) MaterialTheme.colorScheme.onBackground else mutedColor
                        )
                    }
                }
            }

            Text(
                stringResource(R.string.yz_most_watched), Modifier.padding(top = 20.dp, bottom = 6.dp),
                fontSize = 16.sp, fontWeight = FontWeight.Bold
            )
            week.mostWatched.forEach { (title, seconds) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                    Text(oneName(title), Modifier.weight(1f).padding(end = 12.dp), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(timeText(seconds), fontSize = 14.sp, color = mutedColor)
                }
            }
        }
        if (week.seconds >= 60) SheetRow(stringResource(R.string.yz_stats_clear), icon = R.drawable.yz_trash) {
            WatchStats.clear()
            week = WatchStats.week()
        }
    }
}
