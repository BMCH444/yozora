package com.lagradost.cloudstream3.yozora

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.player.ExtractorUri
import com.lagradost.cloudstream3.ui.result.getId
import com.lagradost.cloudstream3.utils.AppContextUtils.isUsingMobileData
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.DOWNLOAD_HEADER_CACHE
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import com.lagradost.cloudstream3.utils.downloader.DownloadQueueManager
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadActionType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Downloads that look after themselves. Every part is off until the user turns it on. */
object SmartDownloads {
    /** Titles whose next episode still has to be fetched, with the id of the episode that was watched. */
    private const val WAITING = "yz_next_download"
    private val fetching = Mutex()

    fun mayStart(context: Context) = !DownloadControl.onHold.value && hasRightNetwork(context)

    fun hasRightNetwork(context: Context) = !YozoraPrefs.downloadOnWifiOnly.isOn || !context.isUsingMobileData()

    /** Called once for a downloaded episode, when almost all of it was watched. */
    fun onWatched(context: Context, episode: ExtractorUri) {
        val id = episode.id ?: return
        val series = episode.parentId?.takeIf { it != id } ?: return
        if (!YozoraPrefs.downloadNext.isOn || YozoraPrefs.incognito.isOn || episode.episode == null) return
        setKey(WAITING, "$series", id)
        fetchWaiting(context)
    }

    /** Called when the player left a downloaded video that was watched. */
    fun onLeft(context: Context, id: Int) {
        if (YozoraPrefs.deleteWatched.isOn) ioSafe {
            VideoDownloadManager.deleteFilesAndUpdateSettings(context, setOf(id), this)
        }
    }

    /** Also called when the app starts, because the last episode may have been watched without internet. */
    fun fetchWaiting(context: Context) {
        ioSafe {
            fetching.withLock {
                if (!context.isOnline()) return@withLock
                getKeys(WAITING)?.mapNotNull { it.substringAfterLast('/').toIntOrNull() }?.forEach { series ->
                    val watched = getKey<Int>(WAITING, "$series") ?: return@forEach
                    try {
                        if (!YozoraPrefs.downloadNext.isOn || queueNext(series, watched)) removeKey(WAITING, "$series")
                    } catch (t: Throwable) {
                        logError(t)
                    }
                }
            }
        }
    }

    /** False when it has to be tried again another time. */
    private suspend fun queueNext(series: Int, watched: Int): Boolean {
        val header = getKey<DownloadObjects.DownloadHeaderCached>(DOWNLOAD_HEADER_CACHE, "$series") ?: return true
        val api = getApiFromNameNull(header.apiName) ?: return false
        val page = (APIRepository(api).load(header.url) as? Resource.Success)?.value ?: return false
        val list = episodeLists(page).firstOrNull { list -> list.any { it.id == watched } } ?: return true
        val next = list.getOrNull(list.indexOfFirst { it.id == watched } + 1) ?: return true
        DownloadQueueManager.addToQueue(
            DownloadObjects.DownloadQueueItem(
                next, false, page.name, page.type, page.posterUrl, page.apiName, page.getId(), page.url
            ).toWrapper()
        )
        return true
    }

    /** Pauses running downloads when the phone leaves the Wi-Fi, and goes on when it is back. */
    class WifiGuard(private val context: Context) : ConnectivityManager.NetworkCallback() {
        private val paused = mutableSetOf<Int>()
        private var allowed: Boolean? = null
        private val manager get() = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

        fun start() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) runCatching { manager?.registerDefaultNetworkCallback(this) }
        }

        fun stop() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) runCatching { manager?.unregisterNetworkCallback(this) }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = update()

        @Synchronized
        fun update() {
            val now = hasRightNetwork(context)
            // This is called for every change of the signal
            if (now && allowed == true) return
            allowed = now
            if (now) {
                paused.forEach { VideoDownloadManager.downloadEvent.invoke(it to DownloadActionType.Resume) }
                paused.clear()
                DownloadQueueManager.forceRefreshQueue()
            } else {
                VideoDownloadManager.currentDownloads.value.filter {
                    VideoDownloadManager.downloadStatus[it] == VideoDownloadManager.DownloadType.IsDownloading && it !in paused
                }.forEach {
                    paused += it
                    VideoDownloadManager.downloadEvent.invoke(it to DownloadActionType.Pause)
                }
            }
        }
    }
}
