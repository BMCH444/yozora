package com.lagradost.cloudstream3.yozora

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.CloudStreamApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** An on/off choice that screens can follow. */
class YozoraSwitch(private val key: String, private val default: Boolean) {
    private val settings get() = CloudStreamApp.context?.let { PreferenceManager.getDefaultSharedPreferences(it) }
    private val state by lazy { MutableStateFlow(settings?.getBoolean(key, default) ?: default) }

    val flow: StateFlow<Boolean> get() = state

    var isOn: Boolean
        get() = state.value
        set(value) {
            state.value = value
            settings?.edit { putBoolean(key, value) }
        }
}

object YozoraPrefs {
    /** While it is on, nothing that is watched or searched is written down. */
    val incognito = YozoraSwitch("yz_incognito", false)

    /** The same name for a title everywhere, whatever each source calls it. */
    val oneName = YozoraSwitch("yz_one_name", true)

    /** Looks for subtitles in the user's language when a video has none. */
    val findSubtitles = YozoraSwitch("yz_find_subtitles", true)
    val libraryAsRows = YozoraSwitch("yz_library_rows", false)
    val switchSlowLinks = YozoraSwitch("yz_switch_slow_links", true)
    val startFullscreen = YozoraSwitch("yz_start_fullscreen", false)
    val downloadOnWifiOnly = YozoraSwitch("yz_download_wifi_only", false)
    val downloadNext = YozoraSwitch("yz_download_next", false)
    val deleteWatched = YozoraSwitch("yz_delete_watched", false)
}

fun Context.isOnline(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    return manager.getNetworkCapabilities(manager.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
