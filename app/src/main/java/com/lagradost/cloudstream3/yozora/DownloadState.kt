package com.lagradost.cloudstream3.yozora

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [type] is null when there is no download. */
data class DownloadState(val type: DownloadType?, val progress: Float = 0f, val done: Long = 0, val total: Long = 0)

private fun fraction(done: Long, total: Long) = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)

/** Follows one download, also while it is running. */
@Composable
fun downloadState(id: Int): State<DownloadState> {
    val context = LocalContext.current
    val state = remember(id) { mutableStateOf(DownloadState(VideoDownloadManager.downloadStatus[id])) }

    LaunchedEffect(id) {
        val file = withContext(Dispatchers.IO) { VideoDownloadManager.getDownloadFileInfo(context, id) }
        if (file != null && file.fileLength > 1024) {
            val progress = fraction(file.fileLength, file.totalBytes)
            val type = VideoDownloadManager.downloadStatus[id]
                ?: if (progress >= COMPLETE) DownloadType.IsDone else DownloadType.IsPaused
            state.value = DownloadState(type, progress, file.fileLength, file.totalBytes)
        }
    }

    DisposableEffect(id) {
        // One object each, so the same function is removed that was added
        val onStatus: (Pair<Int, DownloadType>) -> Unit = { (which, type) ->
            if (which == id) state.value = when (type) {
                DownloadType.IsStopped, DownloadType.IsFailed -> DownloadState(null)
                else -> state.value.copy(type = type)
            }
        }
        val onProgress: (Triple<Int, Long, Long>) -> Unit = { (which, done, total) ->
            if (which == id) state.value = DownloadState(
                state.value.type ?: DownloadType.IsDownloading, fraction(done, total), done, total
            )
        }
        val onDelete: (Int) -> Unit = { if (it == id) state.value = DownloadState(null) }
        VideoDownloadManager.downloadStatusEvent += onStatus
        VideoDownloadManager.downloadProgressEvent += onProgress
        VideoDownloadManager.downloadDeleteEvent += onDelete
        onDispose {
            VideoDownloadManager.downloadStatusEvent -= onStatus
            VideoDownloadManager.downloadProgressEvent -= onProgress
            VideoDownloadManager.downloadDeleteEvent -= onDelete
        }
    }
    return state
}

/** An arrow, a ring that fills up, or a check mark. */
@Composable
fun DownloadButton(state: DownloadState, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        when (state.type) {
            null, DownloadType.IsFailed, DownloadType.IsStopped -> YzIcon(R.drawable.yz_download, tint = mutedColor)
            DownloadType.IsDone -> YzIcon(R.drawable.yz_check, tint = accentText)
            // It did not begin yet
            DownloadType.IsPending -> YzIcon(R.drawable.yz_clock, tint = accentText)
            else -> {
                if (state.progress <= 0f && state.type == DownloadType.IsDownloading) {
                    CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 2.5.dp)
                } else {
                    CircularProgressIndicator(
                        progress = { state.progress }, modifier = Modifier.size(30.dp), strokeWidth = 2.5.dp,
                        trackColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.15f)
                    )
                }
                YzIcon(
                    if (state.type == DownloadType.IsPaused) R.drawable.yz_play else R.drawable.yz_pause,
                    size = 14.dp
                )
            }
        }
    }
}
