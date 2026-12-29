package com.lagradost.cloudstream3.yozora

import android.content.Context
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.services.DownloadQueueService.Companion.downloadInstances
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadQueueWrapper
import com.lagradost.cloudstream3.utils.downloader.DownloadQueueManager
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadActionType
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Less than this is a download that was cut off. */
const val COMPLETE = 0.98f

/** Everything that can be done with downloads that are not finished. */
object DownloadControl {
    private val held = MutableStateFlow(false)

    /** Everything is paused, also what did not begin yet. */
    val onHold: StateFlow<Boolean> get() = held

    private val failures = MutableStateFlow<List<DownloadQueueWrapper>>(emptyList())

    /** What could not be downloaded since the app was opened. */
    val failed: StateFlow<List<DownloadQueueWrapper>> get() = failures

    init {
        VideoDownloadManager.downloadStatusEvent += { (id, type) ->
            // It was still looking for a link when everything was paused
            if (held.value && type == DownloadType.IsDownloading) ioSafe { send(id, DownloadActionType.Pause) }
        }
    }

    private fun send(id: Int, action: DownloadActionType) = VideoDownloadManager.downloadEvent.invoke(id to action)
    private fun running() = downloadInstances.value.map { it.downloadQueueWrapper.id }

    fun pause(id: Int) {
        send(id, DownloadActionType.Pause)
        // The next one takes its place
        DownloadQueueManager.forceRefreshQueue()
    }

    fun resume(id: Int) {
        release()
        send(id, DownloadActionType.Resume)
    }

    fun pauseAll() {
        held.value = true
        running().filter { VideoDownloadManager.downloadStatus[it] == DownloadType.IsDownloading }.forEach { send(it, DownloadActionType.Pause) }
    }

    fun resumeAll() {
        release()
        running().filter { VideoDownloadManager.downloadStatus[it] == DownloadType.IsPaused }.forEach { send(it, DownloadActionType.Resume) }
    }

    /** What waits may begin again, what was paused stays paused. */
    fun release() {
        if (!held.value) return
        held.value = false
        DownloadQueueManager.forceRefreshQueue()
    }

    /** Stops them and throws away the parts that were already downloaded. */
    fun cancel(context: Context, ids: Set<Int>) {
        failures.update { all -> all.filter { it.id !in ids } }
        val app = context.applicationContext
        ioSafe {
            // First the ones that wait, or they would begin as soon as a running one stops
            val running = running().toSet()
            ids.filter { it !in running }.forEach(DownloadQueueManager::cancelDownload)
            ids.forEach { removeKey(VideoDownloadManager.KEY_RESUME_PACKAGES, "$it") }
            ids.filter { it in running }.forEach {
                send(it, DownloadActionType.Stop)
                DownloadQueueManager.cancelDownload(it)
            }
            if (downloadInstances.value.isEmpty() && DownloadQueueManager.queue.value.isEmpty()) held.value = false

            // The download removes its own file when it stops. This is for the parts from an earlier time
            delay(2_000)
            val again = running() + DownloadQueueManager.queue.value.map { it.id }
            val left = ids.filter { id ->
                id !in again && VideoDownloadManager.getDownloadFileInfo(app, id)?.let { it.totalBytes <= 0 || it.fileLength < it.totalBytes * COMPLETE } == true
            }
            if (left.isNotEmpty()) delete(app, left.toSet(), this)
        }
    }

    /** Downloads this one before all the others that wait. */
    fun first(item: DownloadQueueWrapper) {
        DownloadQueueManager.reorderItem(item, 0)
        release()
    }

    fun retry(items: List<DownloadQueueWrapper>) {
        failures.update { all -> all - items.toSet() }
        release()
        items.forEach(DownloadQueueManager::addToQueue)
    }

    /** Continues a file that was cut off. False when it is not known anymore where it came from. */
    fun complete(context: Context, id: Int): Boolean {
        val rest = VideoDownloadManager.getDownloadResumePackage(context, id) ?: return false
        release()
        DownloadQueueManager.addToQueue(rest.toWrapper())
        return true
    }

    fun onFailed(item: DownloadQueueWrapper) {
        // Without the app open nobody sees the list
        if (CloudStreamApp.context == null) return
        failures.update { all -> all.filter { it.id != item.id } + item }
    }

    fun onStarted(id: Int) = failures.update { all -> if (all.any { it.id == id }) all.filter { it.id != id } else all }

    fun delete(context: Context, ids: Set<Int>, scope: CoroutineScope, onDone: (Set<Int>) -> Unit = {}) {
        failures.update { all -> all.filter { it.id !in ids } }
        VideoDownloadManager.deleteFilesAndUpdateSettings(context, ids, scope, onDone)
    }
}

/** The downloads of one title, in the order they come. */
data class QueueGroup(val parent: Int, val running: List<DownloadQueueWrapper>, val waiting: List<DownloadQueueWrapper>) {
    val all: List<DownloadQueueWrapper> get() = running + waiting
}

/** Puts the episodes of a title together, so a long queue stays easy to read. */
fun groupQueue(running: List<DownloadQueueWrapper>, waiting: List<DownloadQueueWrapper>): List<QueueGroup> {
    val busy = running.map { it.id }.toSet()
    val rest = waiting.filter { it.id !in busy }.distinctBy { it.id }
    val current = running.distinctBy { it.id }
    return (current + rest).map { it.parentId }.distinct().map { parent ->
        QueueGroup(parent, current.filter { it.parentId == parent }, rest.filter { it.parentId == parent })
    }
}
