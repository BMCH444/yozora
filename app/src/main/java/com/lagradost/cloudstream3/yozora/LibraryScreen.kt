package com.lagradost.cloudstream3.yozora

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.syncproviders.SyncAPI
import com.lagradost.cloudstream3.ui.library.LibraryViewModel
import com.lagradost.cloudstream3.ui.library.ListSorting
import com.lagradost.cloudstream3.ui.search.SearchFragment
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.UIHelper.navigate

private data class Shelf(val name: String, val items: List<SyncAPI.LibraryItem>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(model: LibraryViewModel) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val shelves by model.pages.watch<_, List<Shelf>?>(null) { pages ->
        when (pages) {
            // Empty lists only add noise
            is Resource.Success -> pages.value.map { Shelf(it.title.asString(context), it.items.toList()) }
                .filter { it.items.isNotEmpty() }
            is Resource.Failure -> emptyList()
            else -> null
        }
    }
    val account by model.currentApiName.watch()
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var sorting by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }

    Page {
        Column(Modifier.fillMaxSize().topInset()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScreenTitle(stringResource(R.string.yz_tab_library), Modifier.weight(1f))
                if (model.availableApiNames.size > 1) RoundButton(
                    R.drawable.yz_cloud, stringResource(R.string.yz_choose_list), background = Color.Transparent, tint = mutedColor
                ) { switching = true }
                RoundButton(
                    R.drawable.yz_tune, stringResource(R.string.yz_sort), Modifier.padding(end = 12.dp),
                    background = Color.Transparent, tint = mutedColor
                ) { sorting = true }
            }

            val current = shelves
            if (current == null) {
                LazyVerticalGrid(
                    GridCells.Adaptive(104.dp), contentPadding = PaddingValues(horizontal = ScreenPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                ) { items(9) { Skeleton(Modifier.posterShape()) } }
                return@Column
            }

            val index = selected.coerceIn(0, maxOf(0, current.size - 1))
            ChoiceRow(current.map { "${it.name}  ${it.items.size}" }, index) { selected = it }
            PullToRefreshBox(false, { model.reloadPages(true) }, Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    GridCells.Adaptive(104.dp), Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(ScreenPadding, 6.dp, ScreenPadding, 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val shelf = current.getOrNull(index)
                    if (shelf == null) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Notice(
                            R.drawable.yz_library, stringResource(R.string.yz_library_empty),
                            stringResource(R.string.yz_library_empty_text)
                        )
                    } else itemsIndexed(shelf.items, key = { i, item -> "$i ${item.syncId}" }) { _, item ->
                        PosterCard(item) {
                            // Lists from AniList and the like have no source of their own
                            if (APIHolder.getApiFromNameNull(item.apiName) != null) activity.loadSearchResult(item)
                            else activity.navigate(R.id.navigation_search, SearchFragment.newInstance(item.name))
                        }
                    }
                }
            }
        }
    }

    if (sorting) Sheet(stringResource(R.string.yz_sort), { sorting = false }) {
        model.sortingMethods.filter { it != ListSorting.Query }.forEach { method ->
            SheetRow(stringResource(method.stringRes), selected = method == model.currentSortingMethod) {
                sorting = false
                model.sort(method)
            }
        }
    }
    if (switching) Sheet(stringResource(R.string.yz_choose_list), { switching = false }) {
        model.availableApiNames.forEach { name ->
            SheetRow(name, selected = name == account) {
                switching = false
                model.switchList(name)
            }
        }
    }
}
