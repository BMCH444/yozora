package com.lagradost.cloudstream3.yozora

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import com.lagradost.cloudstream3.utils.downloader.DownloadQueueManager
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.syncproviders.AccountManager
import com.lagradost.cloudstream3.syncproviders.SyncAPI
import com.lagradost.cloudstream3.ui.WatchType
import com.lagradost.cloudstream3.ui.home.HomeViewModel
import com.lagradost.cloudstream3.ui.library.LibraryViewModel
import com.lagradost.cloudstream3.ui.library.ListSorting
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class Shelf(val key: String, val name: String, val items: List<SyncAPI.LibraryItem>, val look: ShelfLook)

private data class ShelfLook(val icon: Int, val color: Color)

/** In the order they are used most. The lists of an account have other names and get a plain look. */
private val looks = linkedMapOf(
    R.string.type_watching to ShelfLook(R.drawable.yz_play, Color(0xFF4C6FFF)),
    R.string.type_plan_to_watch to ShelfLook(R.drawable.yz_clock, Color(0xFF8A5CF6)),
    R.string.favorites_list_name to ShelfLook(R.drawable.yz_heart, Color(0xFFE0559A)),
    R.string.type_completed to ShelfLook(R.drawable.yz_check, Color(0xFF1FA97A)),
    R.string.subscription_list_name to ShelfLook(R.drawable.yz_bell, Color(0xFF2B8FA8)),
    R.string.type_on_hold to ShelfLook(R.drawable.yz_pause, Color(0xFFB98518)),
    R.string.type_dropped to ShelfLook(R.drawable.yz_close, Color(0xFF7A5560)),
)
private val plainLook = ShelfLook(R.drawable.yz_list, Color(0xFF3F6FB5))
private val collectionColors = listOf(0xFF7B55C7, 0xFF2F9E62, 0xFFE5603D, 0xFF3F6FB5, 0xFFD94F8C, 0xFF8B6B43).map { Color(it) }

private const val HISTORY = "history"
private const val ALL = "all"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(model: LibraryViewModel) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val order = remember { looks.keys.map { context.getString(it) } }
    val shelves by model.pages.watch<_, List<Shelf>?>(null) { pages ->
        when (pages) {
            is Resource.Success -> pages.value.map { page ->
                val name = page.title.asString(context)
                Shelf("shelf $name", name, page.items.toList(), looks.values.elementAtOrNull(order.indexOf(name)) ?: plainLook)
            }.sortedBy { order.indexOf(it.name).let { at -> if (at < 0) order.size else at } }
            is Resource.Failure -> emptyList()
            else -> null
        }
    }
    val account by model.currentApiName.watch()
    val collections by MyLibrary.collections.flow.collectAsState()
    val history by MyLibrary.history.flow.collectAsState()
    val profile by DataStoreHelper.selectedAccountNumberFlow.collectAsState()
    var resume by remember { mutableStateOf<List<DataStoreHelper.ResumeWatchingResult>>(emptyList()) }
    var week by remember { mutableStateOf(WeekWatched(emptyList())) }
    LaunchedEffect(profile) {
        withContext(Dispatchers.IO) { MyLibrary.reload() }
        resume = HomeViewModel.getResumeWatching().orEmpty()
        week = withContext(Dispatchers.IO) { WatchStats.week() }
    }

    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var switching by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { YozoraNav.again.collect { open = null } }
    var creating by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf<SyncAPI.LibraryItem?>(null) }
    var picked by remember { mutableStateOf<SyncAPI.LibraryItem?>(null) }

    val full = shelves.orEmpty().filter { it.items.isNotEmpty() }
    val everything = full.flatMap { it.items }.distinctBy { it.url.ifEmpty { it.name } }
    val waiting = full.filter { it.name == order[1] || it.name == order[0] }.flatMap { it.items }.distinctBy { it.url }

    Page {
        PullToRefreshBox(false, { model.reloadPages(true) }, Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().topInset(), contentPadding = listPadding) {
                item(key = "title") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ScreenTitle(stringResource(R.string.yz_tab_library), Modifier.weight(1f))
                        if (model.availableApiNames.size > 1) RoundButton(
                            R.drawable.yz_cloud, stringResource(R.string.yz_choose_list), background = Color.Transparent, tint = mutedColor
                        ) { switching = true }
                        if (everything.isNotEmpty()) RoundButton(
                            R.drawable.yz_search, stringResource(R.string.yz_search_library), Modifier.padding(end = 12.dp),
                            background = Color.Transparent, tint = mutedColor
                        ) { open = ALL }
                    }
                }

                item(key = "numbers") {
                    val hours = (week.seconds / 3600).toInt()
                    Row(
                        Modifier.padding(horizontal = ScreenPadding).padding(bottom = 6.dp).fillMaxWidth().clip(PanelShape)
                            .background(Brush.linearGradient(listOf(Color(0xFF26357F), Color(0xFF3A2670))))
                            .clickable(role = Role.Button) { stats = true }.padding(vertical = 16.dp)
                    ) {
                        Number("${everything.size}", stringResource(R.string.yz_titles), Modifier.weight(1f))
                        Number(
                            "${full.firstOrNull { it.name == order[3] }?.items?.size ?: 0}", stringResource(R.string.type_completed), Modifier.weight(1f)
                        )
                        Number(
                            if (hours > 0) stringResource(R.string.yz_hours, hours) else stringResource(R.string.yz_minutes, (week.seconds / 60).toInt()),
                            stringResource(R.string.yz_this_week), Modifier.weight(1f)
                        )
                    }
                }

                item(key = "places") {
                    val running by VideoDownloadManager.currentDownloads.collectAsState()
                    val queue by DownloadQueueManager.queue.collectAsState()
                    val downloads = (running + queue.map { it.id }).size
                    Row(Modifier.padding(horizontal = ScreenPadding).padding(top = 6.dp), Arrangement.spacedBy(12.dp)) {
                        Place(
                            R.drawable.yz_download, stringResource(R.string.title_downloads), downloads.takeIf { it > 0 }, Modifier.weight(1f)
                        ) { activity.navigate(R.id.navigation_downloads) }
                        Place(R.drawable.yz_clock, stringResource(R.string.yz_history), history.size.takeIf { it > 0 }, Modifier.weight(1f)) {
                            open = HISTORY
                        }
                    }
                }

                if (resume.isNotEmpty()) item(key = "resume") {
                    SectionTitle(stringResource(R.string.continue_watching))
                    LazyRow(
                        state = rowThatShowsTheNewest(resume.first().parentId),
                        contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(resume.take(12), key = { "${it.parentId}" }) { item ->
                            ResumeCard(item, Modifier.width(180.dp)) { activity.loadSearchResult(item) }
                        }
                    }
                }

                item(key = "shelves") {
                    SectionTitle(stringResource(R.string.yz_shelves), Modifier.padding(top = 6.dp))
                    when {
                        shelves == null -> Row(Modifier.padding(horizontal = ScreenPadding), Arrangement.spacedBy(12.dp)) {
                            repeat(2) { Skeleton(Modifier.weight(1f).height(118.dp)) }
                        }

                        full.isEmpty() -> Text(
                            stringResource(R.string.yz_library_empty_text), Modifier.padding(horizontal = ScreenPadding),
                            fontSize = 14.sp, color = mutedColor
                        )

                        else -> TwoColumns(full) { shelf, modifier ->
                            ShelfCard(shelf.name, shelf.items, shelf.look, modifier) { open = shelf.key }
                        }
                    }
                }

                if (waiting.size > 1) item(key = "pick") {
                    Row(
                        Modifier.padding(horizontal = ScreenPadding).padding(top = 12.dp).fillMaxWidth().clip(PanelShape).background(panelColor)
                            .clickable(role = Role.Button) { picked = waiting.random() }.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        YzIcon(R.drawable.yz_shuffle, tint = accentText)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(
                                stringResource(R.string.yz_pick), fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(stringResource(R.string.yz_pick_text), fontSize = 13.sp, color = mutedColor)
                        }
                    }
                }

                item(key = "collections") {
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(stringResource(R.string.yz_collections), Modifier.weight(1f))
                        Row(
                            Modifier.padding(end = 10.dp).clip(CardShape).clickable(role = Role.Button) { creating = true }.padding(10.dp),
                            Arrangement.spacedBy(4.dp), Alignment.CenterVertically
                        ) {
                            YzIcon(R.drawable.yz_plus, size = 18.dp, tint = accentText)
                            Text(stringResource(R.string.yz_new), color = accentText, fontSize = 14.sp)
                        }
                    }
                    if (collections.isEmpty()) Text(
                        stringResource(R.string.yz_collections_text), Modifier.padding(horizontal = ScreenPadding),
                        fontSize = 14.sp, color = mutedColor
                    ) else TwoColumns(collections) { one, modifier ->
                        ShelfCard(one.name, one.titles.map { it.toItem() }, one.look(), modifier) { open = "collection ${one.id}" }
                    }
                }

                val newest = sortTitles(everything, ListSorting.UpdatedNew).take(12)
                if (newest.size > 2) item(key = "newest") {
                    SectionTitle(stringResource(R.string.yz_recently_added), Modifier.padding(top = 6.dp))
                    LazyRow(
                        state = rowThatShowsTheNewest(newest.first().url),
                        contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(newest, key = { it.apiName + it.url + it.syncId }) { item ->
                            PosterCard(item, Modifier.width(118.dp), onHold = { held = item }) { activity.openSaved(item) }
                        }
                    }
                }
            }
        }

        val now = open
        val collection = collections.firstOrNull { now == "collection ${it.id}" }
        when {
            now == null -> Unit
            now == HISTORY -> HistoryPage(history) { open = null }
            collection != null -> ShelfPage(
                collection.name, collection.titles.map { it.toItem() }, listOf(ListSorting.UpdatedNew, ListSorting.AlphabeticalA, ListSorting.ReleaseDateNew),
                stringResource(R.string.yz_collection_empty), { open = null }, { held = it }, collection
            )

            now == ALL -> ShelfPage(
                stringResource(R.string.yz_search_library), everything, model.sortingMethods, stringResource(R.string.yz_library_empty),
                { open = null }, { held = it }, startSearching = true
            )

            else -> full.firstOrNull { it.key == now }?.let { shelf ->
                ShelfPage(shelf.name, shelf.items, model.sortingMethods, stringResource(R.string.yz_library_empty), { open = null }, { held = it })
            } ?: LaunchedEffect(now, shelves != null) { if (shelves != null) open = null }
        }
    }

    held?.let { item -> ManageSheet(item, isLocal = account == AccountManager.localListApi.name) { held = null } }
    picked?.let { item ->
        Sheet(stringResource(R.string.yz_pick), { picked = null }) {
            Row(Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Poster(item.posterUrl, item.posterHeaders, item.oneName(), Modifier.width(96.dp).aspectRatio(2f / 3f))
                Text(item.oneName(), Modifier.padding(start = 16.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 4)
            }
            MainButton(stringResource(R.string.yz_details), Modifier.padding(horizontal = 24.dp).fillMaxWidth()) {
                picked = null
                activity.openSaved(item)
            }
            SheetRow(stringResource(R.string.yz_another), icon = R.drawable.yz_shuffle) {
                picked = waiting.filter { it.url != item.url }.randomOrNull() ?: item
            }
        }
    }
    if (stats) StatsSheet { stats = false }
    if (creating) NameSheet(stringResource(R.string.yz_new_collection), "", { creating = false }) { MyLibrary.create(it) }
    if (switching) Sheet(stringResource(R.string.yz_choose_list), { switching = false }) {
        model.availableApiNames.forEach { name ->
            SheetRow(
                if (name == AccountManager.localListApi.name) stringResource(R.string.yz_on_phone) else name, selected = name == account
            ) {
                switching = false
                model.switchList(name)
            }
        }
    }
}

/** Lists from AniList and the like have no source of their own, so the title is searched. */
private fun android.app.Activity?.openSaved(item: SyncAPI.LibraryItem) {
    if (APIHolder.getApiFromNameNull(item.apiName) != null) loadSearchResult(item) else searchFor(item.name)
}

private fun TitleCollection.look() = ShelfLook(R.drawable.yz_folder, collectionColors[(id % collectionColors.size).toInt()])

@Composable
private fun Number(value: String, label: String, modifier: Modifier) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
    Text(label, fontSize = 12.sp, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun <T> TwoColumns(items: List<T>, card: @Composable (T, Modifier) -> Unit) =
    Column(Modifier.padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { card(it, Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }

/** A list with the posters of its first titles, one over the other. */
@Composable
private fun ShelfCard(name: String, items: List<SyncAPI.LibraryItem>, look: ShelfLook, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(118.dp).clip(PanelShape)
            .background(Brush.linearGradient(listOf(look.color.copy(alpha = 0.55f), look.color.copy(alpha = 0.18f))))
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp).offset(y = 14.dp)) {
            items.take(3).withIndex().reversed().forEach { (index, item) ->
                Poster(
                    item.posterUrl, item.posterHeaders, "", Modifier.padding(end = (index * 20).dp, top = (index * 7).dp).size(50.dp, 75.dp).align(Alignment.TopEnd),
                    showName = false
                )
            }
        }
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                YzIcon(look.icon, size = 17.dp)
                Text(
                    name, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            Text(
                "${items.size}", Modifier.padding(top = 30.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

@Composable
private fun Place(icon: Int, name: String, count: Int?, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.clip(PanelShape).background(panelColor).clickable(role = Role.Button, onClick = onClick).padding(16.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically
) {
    YzIcon(icon, size = 22.dp, tint = accentText)
    Text(
        name, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        color = MaterialTheme.colorScheme.onBackground
    )
    if (count != null) Text("$count", fontSize = 14.sp, color = mutedColor)
}

/** Every title of one list, with a search, the kinds, the order and two ways to look at it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfPage(
    name: String, items: List<SyncAPI.LibraryItem>, sorts: List<ListSorting>, emptyText: String, onBack: () -> Unit,
    onHold: (SyncAPI.LibraryItem) -> Unit, collection: TitleCollection? = null, startSearching: Boolean = false,
) {
    val activity = LocalActivity.current
    var searching by rememberSaveable { mutableStateOf(startSearching) }
    var text by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf<Category?>(null) }
    var sort by rememberSaveable { mutableIntStateOf(if (collection == null) DataStoreHelper.librarySortingMode else ListSorting.UpdatedNew.ordinal) }
    val asRows by YozoraPrefs.libraryAsRows.flow.collectAsState()
    var sorting by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val onBackground = MaterialTheme.colorScheme.onBackground

    BackHandler { if (searching && !startSearching) { searching = false; text = "" } else onBack() }

    val order = ListSorting.entries[sort].takeIf { it in sorts } ?: ListSorting.UpdatedNew
    val kinds = Category.entries.filter { one -> items.any { Category.of(it.type) == one } }
    val shown = remember(items, order, kind, text) {
        val wanted = plainKey(text)
        sortTitles(items, order).filter { item ->
            (kind == null || Category.of(item.type) == kind) &&
                    (text.isBlank() || plainKey(item.name).contains(wanted) || plainKey(OneName.now(item.name, item.type)).contains(wanted))
        }
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).clickable(interactionSource = null, indication = null) {}
    ) {
        PageHeader(name, onBack) {
            if (!startSearching) RoundButton(
                if (searching) R.drawable.yz_close else R.drawable.yz_search, stringResource(R.string.yz_tab_search), background = Color.Transparent, tint = onBackground
            ) { searching = !searching; text = "" }
            RoundButton(
                if (asRows) R.drawable.yz_grid else R.drawable.yz_list, stringResource(R.string.yz_change_view), background = Color.Transparent, tint = onBackground
            ) { YozoraPrefs.libraryAsRows.isOn = !asRows }
            RoundButton(
                if (collection != null) R.drawable.yz_more else R.drawable.yz_tune, stringResource(R.string.yz_sort), background = Color.Transparent, tint = onBackground
            ) { sorting = true }
        }
        if (searching) TextBox(
            text, { text = it }, stringResource(R.string.yz_search_library), Modifier.padding(horizontal = ScreenPadding).padding(bottom = 12.dp), true
        )
        if (kinds.size > 1) ChoiceRow(
            listOf(stringResource(R.string.yz_all)) + kinds.map { stringResource(it.title) }, kinds.indexOf(kind) + 1
        ) { kind = kinds.getOrNull(it - 1) }

        LazyVerticalGrid(
            if (asRows) GridCells.Fixed(1) else GridCells.Adaptive(104.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(if (asRows) 0.dp else ScreenPadding, 6.dp, if (asRows) 0.dp else ScreenPadding, 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(if (asRows) 0.dp else 12.dp)
        ) {
            if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Notice(
                    R.drawable.yz_library, if (text.isBlank()) emptyText else stringResource(R.string.yz_nothing_found, text), null
                )
            }
            items(shown, key = { it.apiName + it.url + it.syncId }) { item ->
                if (asRows) TitleRow(
                    item, listOfNotNull(kindName(item.type.toKind()), item.releaseDate?.year()?.toString(), item.apiName).joinToString(" · "),
                    onHold = { onHold(item) }
                ) { activity.openSaved(item) }
                else PosterCard(item, onHold = { onHold(item) }) { activity.openSaved(item) }
            }
        }
    }

    if (sorting) Sheet(stringResource(R.string.yz_sort), { sorting = false }) {
        sorts.filter { it != ListSorting.Query }.forEach { one ->
            SheetRow(stringResource(one.stringRes), selected = one == order) {
                sorting = false
                sort = one.ordinal
                if (collection == null) DataStoreHelper.librarySortingMode = one.ordinal
            }
        }
        if (collection != null) {
            SheetRow(stringResource(R.string.yz_rename), icon = R.drawable.yz_tune) { sorting = false; renaming = true }
            SheetRow(stringResource(R.string.yz_delete_collection), icon = R.drawable.yz_trash) { sorting = false; editing = true }
        }
    }
    if (collection != null && renaming) NameSheet(stringResource(R.string.yz_rename), collection.name, { renaming = false }) {
        MyLibrary.rename(collection.id, it)
    }
    if (collection != null && editing) Sheet(stringResource(R.string.yz_delete_collection), { editing = false }) {
        Text(
            stringResource(R.string.yz_delete_collection_text, collection.name), Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
            fontSize = 14.sp, color = mutedColor
        )
        SheetRow(stringResource(R.string.yz_delete), icon = R.drawable.yz_trash) {
            editing = false
            onBack()
            MyLibrary.delete(collection.id)
        }
        SheetRow(stringResource(R.string.yz_keep), icon = R.drawable.yz_back) { editing = false }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TitleRow(item: SyncAPI.LibraryItem, detail: String, onHold: (() -> Unit)? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().combinedClickable(onLongClick = onHold, onClick = onClick).padding(horizontal = ScreenPadding, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    Poster(item.posterUrl, item.posterHeaders, "", Modifier.width(60.dp).aspectRatio(2f / 3f), showName = false)
    Column(Modifier.weight(1f).padding(horizontal = 14.dp), Arrangement.spacedBy(4.dp)) {
        Text(
            item.oneName(), fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(detail, fontSize = 13.sp, color = mutedColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Everything that was watched, by day. */
@Composable
private fun HistoryPage(history: List<HistoryEntry>, onBack: () -> Unit) {
    val activity = LocalActivity.current
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val dates = remember(locale) { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, locale) }
    val today = remember { dates.format(java.util.Date()) }
    var held by remember { mutableStateOf<HistoryEntry?>(null) }
    var clearing by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).clickable(interactionSource = null, indication = null) {}
    ) {
        PageHeader(stringResource(R.string.yz_history), onBack) {
            if (history.isNotEmpty()) RoundButton(
                R.drawable.yz_trash, stringResource(R.string.yz_clear_history), background = Color.Transparent,
                tint = MaterialTheme.colorScheme.onBackground
            ) { clearing = true }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
            if (history.isEmpty()) item {
                Notice(R.drawable.yz_clock, stringResource(R.string.yz_history_empty), stringResource(R.string.yz_history_empty_text))
            }
            history.groupBy { dates.format(java.util.Date(it.title.time)) }.forEach { (day, entries) ->
                item(key = "day $day") { SectionTitle(if (day == today) stringResource(R.string.yz_today) else day) }
                items(entries, key = { it.title.url }) { entry ->
                    TitleRow(
                        entry.title.toItem(), listOfNotNull(seasonText(entry.season, entry.episode), entry.title.source).joinToString(" · "),
                        onHold = { held = entry }
                    ) { activity.openSaved(entry.title.toItem()) }
                }
            }
        }
    }
    held?.let { entry ->
        Sheet(entry.title.toItem().oneName(), { held = null }) {
            SheetRow(stringResource(R.string.yz_forget), icon = R.drawable.yz_trash) {
                held = null
                MyLibrary.history.change { all -> all.filter { it.title.url != entry.title.url } }
            }
        }
    }
    if (clearing) Sheet(stringResource(R.string.yz_clear_history), { clearing = false }) {
        Text(
            stringResource(R.string.yz_clear_history_text), Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
            fontSize = 14.sp, color = mutedColor
        )
        SheetRow(stringResource(R.string.yz_delete), icon = R.drawable.yz_trash) {
            clearing = false
            MyLibrary.history.change { emptyList() }
        }
        SheetRow(stringResource(R.string.yz_keep), icon = R.drawable.yz_back) { clearing = false }
    }
}

/** What can be done with a title without opening it. */
@Composable
private fun ManageSheet(item: SyncAPI.LibraryItem, isLocal: Boolean, onClose: () -> Unit) {
    val activity = LocalActivity.current
    var collecting by remember { mutableStateOf(false) }
    if (collecting) return CollectionSheet(item.toSaved(), onClose)
    val id = item.id
    Sheet(item.oneName(), onClose) {
        SheetRow(stringResource(R.string.yz_details), icon = R.drawable.yz_film) { onClose(); activity.openSaved(item) }
        SheetRow(stringResource(R.string.yz_add_to_collection), icon = R.drawable.yz_folder) { collecting = true }
        if (!isLocal || id == null) return@Sheet

        val state = remember(id) { DataStoreHelper.getResultWatchState(id) }
        val favorite = remember(id) { DataStoreHelper.getFavoritesData(id) != null }
        val followed = remember(id) { DataStoreHelper.getSubscribedData(id) != null }
        SheetRow(
            stringResource(if (favorite) R.string.yz_unfavorite else R.string.yz_favorite),
            icon = if (favorite) R.drawable.yz_heart_on else R.drawable.yz_heart
        ) { onClose(); MyLibrary.setFavorite(item, !favorite) }
        if (followed) SheetRow(stringResource(R.string.yz_unfollow), icon = R.drawable.yz_bell_on) { onClose(); MyLibrary.unfollow(item) }
        Text(
            stringResource(R.string.yz_move_to), Modifier.padding(horizontal = 24.dp, vertical = 10.dp), fontSize = 14.sp, color = mutedColor
        )
        listOf(WatchType.WATCHING, WatchType.PLANTOWATCH, WatchType.COMPLETED, WatchType.ONHOLD, WatchType.DROPPED).forEach { type ->
            SheetRow(stringResource(type.stringRes), icon = looks[type.stringRes]?.icon, selected = type == state) {
                onClose()
                if (type != state) MyLibrary.move(item, type)
            }
        }
        if (state != WatchType.NONE) SheetRow(stringResource(R.string.yz_remove_from_list), icon = R.drawable.yz_trash) {
            onClose()
            MyLibrary.move(item, WatchType.NONE)
        }
    }
}

/** Which of the user's own lists a title is in. */
@Composable
fun CollectionSheet(title: SavedTitle, onClose: () -> Unit) {
    val collections by MyLibrary.collections.flow.collectAsState()
    var creating by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { MyLibrary.collections.reload() }
    if (creating) return NameSheet(stringResource(R.string.yz_new_collection), "", onClose) { MyLibrary.create(it, title) }
    Sheet(stringResource(R.string.yz_add_to_collection), onClose) {
        collections.forEach { one ->
            SheetRow(
                one.name, icon = R.drawable.yz_folder, selected = title.url in one,
                detail = pluralStringResource(R.plurals.yz_title_count, one.titles.size, one.titles.size)
            ) { MyLibrary.toggle(one.id, title) }
        }
        SheetRow(stringResource(R.string.yz_new_collection), icon = R.drawable.yz_plus) { creating = true }
    }
}

@Composable
private fun NameSheet(title: String, start: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    fun done() {
        if (name.isBlank()) return
        onDone(name)
        onClose()
    }
    Sheet(title, onClose) {
        TextBox(name, { name = it.take(40) }, stringResource(R.string.yz_collection_hint), Modifier.padding(horizontal = 24.dp), true, onDone = ::done)
        MainButton(
            stringResource(R.string.yz_save), Modifier.padding(horizontal = 24.dp, vertical = 16.dp).fillMaxWidth(), icon = null, enabled = name.isNotBlank()
        ) { done() }
    }
}

@Composable
fun TextBox(
    text: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, focus: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Unspecified, onDone: () -> Unit = {}
) {
    val focused = remember { FocusRequester() }
    BasicTextField(
        text, onChange, modifier.fillMaxWidth().height(50.dp).clip(CardShape).background(panelColor).focusRequester(focused), singleLine = true,
        textStyle = TextStyle(MaterialTheme.colorScheme.onBackground, 16.sp), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { field ->
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), Alignment.CenterStart) {
                if (text.isEmpty()) Text(hint, color = mutedColor, fontSize = 16.sp, maxLines = 1)
                field()
            }
        }
    )
    if (focus) LaunchedEffect(Unit) {
        // The sheet has to be on the screen first
        delay(300)
        runCatching { focused.requestFocus() }
    }
}
