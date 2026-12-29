package com.lagradost.cloudstream3.yozora

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.fragment.app.viewModels
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.MainActivity.Companion.afterPluginsLoadedEvent
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.launchSafe
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.ui.result.EpisodeClickEvent
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.ui.result.ResultFragment.StoredData
import com.lagradost.cloudstream3.ui.result.ResultFragment.getStoredData
import com.lagradost.cloudstream3.ui.result.ResultFragment.updateUIEvent
import com.lagradost.cloudstream3.ui.result.ResultViewModel2
import com.lagradost.cloudstream3.ui.result.SyncViewModel
import com.lagradost.cloudstream3.ui.settings.SettingsGeneral.Companion.pickDownloadPath
import com.lagradost.cloudstream3.ui.settings.utils.getChooseFolderLauncher
import com.lagradost.cloudstream3.utils.AppContextUtils.loadCache
import com.lagradost.cloudstream3.utils.AppContextUtils.updateHasTrailers
import com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.getBasePath

/** The page of one movie or series. */
class TitleFragment : YozoraFragment() {
    private val model: ResultViewModel2 by viewModels()
    private val sync: SyncViewModel by viewModels()

    /** Kept because reading the arguments again gives an empty start action. */
    private var stored: StoredData? = null
    private val title = mutableStateOf("")

    private val waitingForFolder = ArrayDeque<EpisodeClickEvent>()
    private val folderPicker = getChooseFolderLauncher { uri, path ->
        if (uri == null) {
            if (waitingForFolder.isNotEmpty()) showToast(R.string.download_canceled)
            waitingForFolder.clear()
        } else {
            pickDownloadPath(uri, path)
            startWaiting()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateUIEvent += ::updateUi
    }

    override fun onDestroy() {
        updateUIEvent -= ::updateUi
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        afterPluginsLoadedEvent += ::reload
        // The watched time changed if the player was open
        if (model.hasLoaded()) model.reloadEpisodes()
    }

    override fun onStop() {
        afterPluginsLoadedEvent -= ::reload
        super.onStop()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val data = getStoredData() ?: return
        if (stored?.url != data.url) stored = data
        title.value = data.name
        activity?.loadCache()
        context?.updateHasTrailers()
        if (data.restart || !model.hasLoaded()) load()
        sync.addFromUrl(data.url)

        model.page.observe(viewLifecycleOwner) { page ->
            val loaded = (page as? Resource.Success)?.value ?: return@observe
            title.value = loaded.title
            if (sync.addSyncs(loaded.syncData)) {
                sync.updateMetaAndUser()
                sync.updateSynced()
            } else {
                sync.addFromUrl(loaded.url)
            }
        }
        sync.metadata.observe(viewLifecycleOwner) { meta ->
            if (meta is Resource.Success) model.setMeta(meta.value, sync.getSyncs())
        }
    }

    private fun load() {
        val data = stored ?: return
        model.load(activity, data.url, data.apiName, data.showFillers, data.dubStatus, data.start)
    }

    private fun reload(force: Boolean) {
        if (force || !model.hasLoaded()) load()
    }

    @Suppress("UNUSED_PARAMETER")
    private fun updateUi(id: Int?) {
        sync.updateUserData()
        model.reloadEpisodes()
    }

    /** Files can only be saved after a folder was chosen, so the first download asks for it. */
    private fun download(action: Int, episodes: List<ResultEpisode>) {
        DownloadControl.release()
        waitingForFolder += episodes.map { EpisodeClickEvent(action, it) }
        if (context?.getBasePath()?.second != null) return startWaiting()
        try {
            showToast(R.string.download_path_pref, Toast.LENGTH_LONG)
            folderPicker.launch(Uri.EMPTY)
        } catch (t: Throwable) {
            logError(t)
            startWaiting()
        }
    }

    private fun startWaiting() {
        val clicks = waitingForFolder.toList()
        waitingForFolder.clear()
        // One after the other, a hundred at once would flood the source
        model.viewModelScope.launchSafe { clicks.forEach { model.handleAction(it).join() } }
    }

    @Composable
    override fun Content() {
        val name by title
        TitleScreen(name, stored?.url.orEmpty(), model, sync, onRetry = ::load, onDownload = ::download)
    }
}
