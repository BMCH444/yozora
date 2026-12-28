package com.lagradost.cloudstream3.yozora

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentFactory
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.download.DownloadChildFragment
import com.lagradost.cloudstream3.ui.download.DownloadFragment
import com.lagradost.cloudstream3.ui.download.DownloadViewModel
import com.lagradost.cloudstream3.ui.home.HomeFragment
import com.lagradost.cloudstream3.ui.home.HomeViewModel
import com.lagradost.cloudstream3.ui.library.LibraryFragment
import com.lagradost.cloudstream3.ui.library.LibraryViewModel
import com.lagradost.cloudstream3.ui.result.ResultTrailerPlayer
import com.lagradost.cloudstream3.ui.result.ResultViewModel2
import com.lagradost.cloudstream3.ui.search.SearchFragment
import com.lagradost.cloudstream3.ui.search.SearchViewModel
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.ui.settings.SettingsFragment2
import com.lagradost.cloudstream3.ui.settings.SettingsFragmentScreen
import com.lagradost.cloudstream3.utils.BaseComposeFragment
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.UIHelper.setNavigationBarColorCompat
import com.lagradost.cloudstream4.compose.Screen
import com.lagradost.cloudstream4.compose.createComposeView

/** Everyone expects these from a player, so they are on until the user turns them off. */
fun usefulGesturesOnByDefault(context: Context) {
    val settings = PreferenceManager.getDefaultSharedPreferences(context)
    settings.edit {
        listOf(R.string.double_tap_enabled_key, R.string.speedup_key).map(context::getString)
            .filter { !settings.contains(it) }.forEach { putBoolean(it, true) }
    }
}

/** A screen that draws under the status bar, each one leaves the room it needs. */
abstract class YozoraFragment : Fragment(), Screen {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        createComposeView(inflater, container, savedInstanceState)

    override fun onResume() {
        super.onResume()
        activity?.setNavigationBarColorCompat(
            if (YozoraNav.isTab(this)) R.attr.primaryGrayBackground else R.attr.primaryBlackBackground
        )
    }
}

class YozoraHomeFragment : YozoraFragment() {
    private val model: HomeViewModel by activityViewModels()
    private val results: ResultViewModel2 by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        model.loadAndCancel(DataStoreHelper.currentHomePage, forceReload = false)
    }

    override fun onResume() {
        super.onResume()
        model.reloadStored()
    }

    @Composable
    override fun Content() = HomeScreen(model, results)
}

class YozoraSearchFragment : YozoraFragment() {
    private val model: SearchViewModel by viewModels()

    /** Asked for by another screen or by a link from outside the app. */
    private fun takeQuery(): String? {
        val query = arguments?.getString(SearchFragment.SEARCH_QUERY)?.ifBlank { null } ?: MainActivity.nextSearchQuery
        arguments?.remove(SearchFragment.SEARCH_QUERY)
        MainActivity.nextSearchQuery = null
        return query
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        model.reloadRepos()
        model.updateHistory()
    }

    @Composable
    override fun Content() = SearchScreen(model, ::takeQuery)
}

class YozoraLibraryFragment : YozoraFragment() {
    private val model: LibraryViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        model.reloadPages(false)
    }

    @Composable
    override fun Content() = LibraryScreen(model)
}

class YozoraMeFragment : YozoraFragment() {
    @Composable
    override fun Content() = MeScreen()
}

class YozoraDownloadsFragment : YozoraFragment() {
    private val model: DownloadViewModel by activityViewModels()

    override fun onResume() {
        super.onResume()
        context?.let { model.updateHeaderList(it) }
    }

    @Composable
    override fun Content() = DownloadsScreen(model)
}

class YozoraDownloadedEpisodesFragment : YozoraFragment() {
    private val model: DownloadViewModel by activityViewModels()

    override fun onResume() {
        super.onResume()
        val folder = arguments?.getString("folder") ?: return
        context?.let { model.updateChildList(it, folder) }
    }

    override fun onDestroyView() {
        model.clearChildren()
        super.onDestroyView()
    }

    @Composable
    override fun Content() = DownloadedEpisodesScreen(arguments?.getString("name").orEmpty(), model)
}

/** Every option the engine has, for those who want them. */
class AdvancedSettingsFragment : BaseComposeFragment(), Screen by SettingsFragmentScreen

/**
 * On a phone these screens take the place of the old ones. The TV keeps the old ones, because
 * they are made for a remote control.
 */
class YozoraFragmentFactory : FragmentFactory() {
    private val phoneScreens = mapOf<String, () -> Fragment>(
        HomeFragment::class.java.name to ::YozoraHomeFragment,
        SearchFragment::class.java.name to ::YozoraSearchFragment,
        LibraryFragment::class.java.name to ::YozoraLibraryFragment,
        SettingsFragment2::class.java.name to ::YozoraMeFragment,
        DownloadFragment::class.java.name to ::YozoraDownloadsFragment,
        DownloadChildFragment::class.java.name to ::YozoraDownloadedEpisodesFragment,
        ResultTrailerPlayer::class.java.name to ::TitleFragment,
    )

    override fun instantiate(classLoader: ClassLoader, className: String): Fragment =
        phoneScreens[className]?.takeIf { isLayout(PHONE) }?.invoke() ?: super.instantiate(classLoader, className)
}
