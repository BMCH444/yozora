package com.lagradost.cloudstream3.yozora

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.lagradost.cloudstream3.mvvm.logError
import kotlinx.coroutines.flow.MutableSharedFlow
import com.lagradost.cloudstream3.R

enum class YozoraTab(val id: Int, @StringRes val title: Int, @DrawableRes val icon: Int) {
    Home(R.id.navigation_home, R.string.yz_tab_home, R.drawable.yz_home),
    Search(R.id.navigation_search, R.string.yz_tab_search, R.drawable.yz_search),
    Library(R.id.navigation_library, R.string.yz_tab_library, R.drawable.yz_library),
    Me(R.id.navigation_settings, R.string.yz_tab_me, R.drawable.yz_me),
}

object YozoraNav {
    private var destination by mutableIntStateOf(R.id.navigation_home)

    /** The downloads belong to the library, and all the settings to the last tab. */
    val current: YozoraTab
        get() = YozoraTab.entries.firstOrNull { it.id == destination } ?: if (destination in library) YozoraTab.Library else YozoraTab.Me

    private val library = setOf(R.id.navigation_downloads, R.id.navigation_download_child, R.id.navigation_download_queue)

    /** The tab that is already open was tapped, so it goes back to its first page. */
    val again = MutableSharedFlow<YozoraTab>(extraBufferCapacity = 1)

    /**
     * A tab always opens its own first page. Bringing back the pages that were open in it, like the TV layout does,
     * can bring back a page of another tab, and then there is no way to leave it.
     */
    fun open(controller: NavController, tab: YozoraTab) {
        if (controller.currentDestination?.id == tab.id) {
            again.tryEmit(tab)
            return
        }
        try {
            if (tab == YozoraTab.Home && controller.popBackStack(tab.id, false)) return
            controller.navigate(
                tab.id, null, NavOptions.Builder().setLaunchSingleTop(true)
                    .setPopUpTo(YozoraTab.Home.id, inclusive = false, saveState = false)
                    .setEnterAnim(R.anim.enter_anim).setExitAnim(R.anim.exit_anim)
                    .setPopEnterAnim(R.anim.pop_enter).setPopExitAnim(R.anim.pop_exit).build()
            )
        } catch (e: IllegalArgumentException) {
            logError(e)
        } catch (e: IllegalStateException) {
            // The app is being closed or put away at this moment
            logError(e)
        }
    }

    fun onDestination(id: Int) {
        destination = id
    }

    fun isTab(fragment: Fragment): Boolean =
        try {
            YozoraTab.entries.any { it.id == fragment.findNavController().currentDestination?.id }
        } catch (_: IllegalStateException) {
            false
        }
}

@Composable
fun YozoraNavBar(onOpen: (YozoraTab) -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).bottomInset()
    ) {
        Row(
            Modifier.fillMaxWidth().height(66.dp).selectableGroup(),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
        ) {
            YozoraTab.entries.forEach { tab ->
                val selected = tab == YozoraNav.current
                val color = if (selected) accentText else mutedColor
                Column(
                    Modifier.weight(1f).height(66.dp).selectable(selected, role = Role.Tab) { onOpen(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        Modifier.size(54.dp, 30.dp).clip(CircleShape).background(
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.Transparent
                        ), Alignment.Center
                    ) { YzIcon(tab.icon, size = 23.dp, tint = color) }
                    Text(
                        stringResource(tab.title), Modifier.padding(top = 3.dp), fontSize = 12.sp, color = color,
                        maxLines = 1, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
    }
}
