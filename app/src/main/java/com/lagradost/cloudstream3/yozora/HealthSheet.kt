package com.lagradost.cloudstream3.yozora

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.AppContextUtils.filterProviderByPreferredMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val Health.color: Color
    @Composable get() = when (this) {
        Health.Works -> Color(0xFF35B57C)
        Health.Down -> Color(0xFFE5574A)
        Health.Unknown -> mutedColor
    }

@Composable
private fun Dot(health: Health) = Box(Modifier.size(10.dp).clip(CircleShape).background(health.color))

/** One line that says how many sources answer, and opens the list. */
@Composable
fun HealthRow() {
    val context = LocalContext.current
    val failures by SourceHealth.failures.collectAsState()
    val sources = context.filterProviderByPreferredMedia(hasHomePageIsRequired = false).map { it.name }.distinct()
    if (sources.isEmpty()) return
    var open by remember { mutableStateOf(false) }

    val down = sources.count { healthOf(failures[it]) == Health.Down }
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).clickable { open = true }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Dot(if (down > 0) Health.Down else Health.Works)
        Text(
            if (down > 0) stringResource(R.string.yz_health_some_down, down) else stringResource(R.string.yz_health_fine),
            Modifier.weight(1f)
        )
        YzIcon(R.drawable.yz_chevron)
    }
    if (open) HealthSheet { open = false }
}

@Composable
private fun HealthSheet(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val failures by SourceHealth.failures.collectAsState()
    val sources = remember {
        context.filterProviderByPreferredMedia(hasHomePageIsRequired = false).distinctBy { it.name }
            .sortedWith(compareBy({ SourceHealth.of(it.name) != Health.Down }, { it.name.lowercase() }))
    }
    val checking = remember { mutableStateSetOf<String>() }

    fun check() {
        if (checking.isNotEmpty()) return
        if (!context.isOnline()) {
            showToast(R.string.yz_no_connection)
            return
        }
        checking += sources.map { it.name }
        val few = Semaphore(4)
        sources.forEach { source ->
            scope.launch {
                few.withPermit {
                    val answered = withContext(Dispatchers.IO) { withTimeoutOrNull(25_000) { SourceHealth.check(source) } }
                    if (answered == null) repeat(2) { SourceHealth.record(source.name, false) }
                }
                checking -= source.name
            }
        }
    }

    Sheet(stringResource(R.string.yz_health), onClose) {
        SheetRow(stringResource(R.string.yz_health_check), icon = R.drawable.yz_replay) { check() }
        sources.forEach { source ->
            val health = healthOf(failures[source.name])
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (source.name in checking) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp) else Dot(health)
                Text(source.name, Modifier.weight(1f), fontSize = 16.sp)
                Text(
                    stringResource(
                        when (health) {
                            Health.Works -> R.string.yz_health_works
                            Health.Down -> R.string.yz_health_down
                            Health.Unknown -> R.string.yz_health_unknown
                        }
                    ), fontSize = 13.sp, color = mutedColor
                )
            }
        }
    }
}
