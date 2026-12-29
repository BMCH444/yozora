package com.lagradost.cloudstream3.yozora

import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.WatchType
import com.lagradost.cloudstream3.ui.home.HomeViewModel
import com.lagradost.cloudstream3.ui.result.ResultViewModel2
import com.lagradost.cloudstream3.ui.result.START_ACTION_RESUME_LATEST
import com.lagradost.cloudstream3.ui.result.getId
import com.lagradost.cloudstream3.ui.search.SEARCH_ACTION_PLAY_FILE
import com.lagradost.cloudstream3.ui.search.SearchClickCallback
import com.lagradost.cloudstream3.ui.search.SearchHelper
import com.lagradost.cloudstream3.utils.AppContextUtils.filterProviderByPreferredMedia
import com.lagradost.cloudstream3.utils.AppContextUtils.loadResult
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.SubtitleHelper.getNameNextToFlagEmoji
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import kotlinx.coroutines.delay
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.pluralStringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface HomeState {
    data object Loading : HomeState
    data class Failed(val reason: String) : HomeState
    data class Ready(val rows: List<HomeRow>) : HomeState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(model: HomeViewModel, results: ResultViewModel2) {
    val context = LocalContext.current
    val activity = LocalActivity.current

    val loaded by model.page.watch<_, HomeState>(HomeState.Loading) { page ->
        when (page) {
            is Resource.Success -> HomeState.Ready(page.value.values.map {
                HomeRow(it.list.name, it.list.list.distinctBy { item -> item.url }, listOf(RowPart(null, it.list.name, it.hasNext)))
            }.filter { it.items.isNotEmpty() })

            is Resource.Failure -> HomeState.Failed(page.errorString)
            else -> HomeState.Loading
        }
    }
    val mix = viewModel<HomeMix>(activity as ComponentActivity)
    val allExtras by mix.sources.collectAsState()
    val mainPreviews by model.preview.watch<_, List<LoadResponse>?>(null) { preview ->
        when (preview) {
            is Resource.Success -> preview.value.second.toList()
            is Resource.Failure -> emptyList()
            else -> null
        }
    }
    val resume by model.resumeWatching.watch(emptyList()) { list ->
        list.orEmpty().filterIsInstance<DataStoreHelper.ResumeWatchingResult>()
    }
    val sourceName by model.apiName.watch()

    var pickingSource by remember { mutableStateOf(false) }
    var openRow by rememberSaveable { mutableStateOf<String?>(null) }
    var held by remember { mutableStateOf<DataStoreHelper.ResumeWatchingResult?>(null) }
    val browse = viewModel<BrowseModel>(activity)
    var browsing by rememberSaveable { mutableStateOf<String?>(null) }
    val incognito by YozoraPrefs.incognito.flow.collectAsState()
    LaunchedEffect(Unit) { browse.forgetEmpty() }
    val open = { page: BrowsePage -> browsing = page.key }
    val hasSources = sourceName?.let { APIHolder.getApiFromNameNull(it)?.hasMainPage } == true

    // The main source could be one of the others after it was changed somewhere else
    val extras = remember(allExtras, sourceName) { allExtras.filter { it.name != sourceName } }
    val previews = mainPreviews?.let { main -> (main + extras.flatMap { it.previews }).distinctBy { it.name } }

    // A new user should not have to pick a source by hand after adding the first one
    val firstSource = remember(loaded, sourceName) {
        if ((loaded as? HomeState.Ready)?.rows?.isEmpty() == true &&
            APIHolder.getApiFromNameNull(DataStoreHelper.currentHomePage)?.hasMainPage != true
        ) context.filterProviderByPreferredMedia().map { it.name }.let { all -> HomeSources.extra.firstOrNull { it in all } ?: all.firstOrNull() } else null
    }
    LaunchedEffect(firstSource) {
        firstSource?.let { model.loadAndCancel(it, forceReload = true, fromUI = true) }
    }
    val main = if (firstSource != null) HomeState.Loading else loaded
    // Comparing all the titles takes too long for the thread that draws
    val from = listOf(sourceName) + extras.map { it.name }
    val mixed by produceState(if (mix.shown.first == from) mix.shown.second else emptyList(), main, extras) {
        // The first source answers a moment later each time this opens, and the rows should not jump until then
        val before = mix.shown.second.takeIf { main is HomeState.Loading && mix.shown.first == from && it.isNotEmpty() }
        value = when {
            extras.isEmpty() -> emptyList()
            before != null -> before
            else -> withContext(Dispatchers.Default) {
                mixRows(listOf((main as? HomeState.Ready)?.rows.orEmpty()) + extras.map { it.rows })
            }.also { if (main is HomeState.Ready) mix.shown = from to it }
        }
    }
    val state = when {
        extras.isEmpty() -> main
        mixed.isNotEmpty() -> HomeState.Ready(mixed)
        extras.any { it.loading || it.rows.isNotEmpty() } -> HomeState.Loading
        else -> main
    }
    val expand = { row: HomeRow ->
        row.parts.filter { it.hasNext }.forEach { if (it.source == null) model.expand(it.row) else mix.expand(it) }
    }

    Page {
        val refresh = { model.loadAndCancel(DataStoreHelper.currentHomePage, forceReload = true); mix.reload(force = true); model.reloadStored() }
        PullToRefreshBox(isRefreshing = false, onRefresh = { refresh() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
                item(key = "hero") {
                    val current = state
                    if (current is HomeState.Loading || (current is HomeState.Ready && current.rows.isNotEmpty() && previews == null)) {
                        Skeleton(Modifier.fillMaxWidth().height(heroHeight()))
                    } else if (current is HomeState.Ready && !previews.isNullOrEmpty()) {
                        Box {
                            Hero(previews.orEmpty(), results)
                            KindChips(Modifier.topInset().padding(top = 62.dp), open)
                        }
                    } else {
                        Column {
                            Spacer(Modifier.topInset().height(68.dp))
                            if (hasSources) KindChips(onOpen = open)
                        }
                    }
                }

                if (resume.isNotEmpty()) item(key = "resume") {
                    SectionTitle(stringResource(R.string.continue_watching))
                    LazyRow(
                        state = rowThatShowsTheNewest(resume.first().parentId),
                        contentPadding = PaddingValues(horizontal = ScreenPadding),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(resume, key = { "${it.parentId}" }) { item ->
                            ResumeCard(item, onHold = { held = item })
                        }
                    }
                }

                when (val current = state) {
                    HomeState.Loading -> item(key = "loading") {
                        Column(Modifier.padding(ScreenPadding), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            repeat(2) {
                                Skeleton(Modifier.width(140.dp).height(22.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    repeat(3) { Skeleton(Modifier.weight(1f).aspectRatio(2f / 3f)) }
                                }
                            }
                        }
                    }

                    is HomeState.Failed -> item(key = "failed") {
                        Notice(
                            R.drawable.yz_cloud, stringResource(R.string.yz_source_down),
                            stringResource(R.string.yz_source_down_text),
                            button = stringResource(R.string.yz_try_again), onClick = { refresh() }
                        )
                        Choice(
                            stringResource(R.string.yz_change_source), false,
                            Modifier.padding(start = 36.dp)
                        ) { pickingSource = true }
                    }

                    is HomeState.Ready -> if (current.rows.isEmpty()) item(key = "empty") {
                        if (context.filterProviderByPreferredMedia().isEmpty()) {
                            Notice(
                                R.drawable.yz_extension, stringResource(R.string.yz_no_sources),
                                stringResource(R.string.yz_no_sources_text),
                                button = stringResource(R.string.yz_add_source)
                            ) { activity.navigate(R.id.navigation_settings_extensions) }
                        } else {
                            Notice(
                                R.drawable.yz_film, stringResource(R.string.yz_source_empty), null,
                                button = stringResource(R.string.yz_change_source)
                            ) { pickingSource = true }
                        }
                    } else items(current.rows, key = { "row " + it.name }) { row ->
                        SectionTitle(row.name) { openRow = row.name }
                        PosterRow(row.items, onEnd = { expand(row) })
                    }
                }
            }
        }

        // The name of the source stays reachable over the picture
        Row(
            Modifier.topInset().padding(horizontal = ScreenPadding, vertical = 10.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val name = sourceName?.takeIf { APIHolder.getApiFromNameNull(it)?.hasMainPage == true }
            if (name != null) {
                Row(
                    Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))
                        .clickable { pickingSource = true }.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val names = listOf(name) + extras.map { it.name }
                    Text(
                        if (names.size > 2) pluralStringResource(R.plurals.yz_sources, names.size, names.size) else names.joinToString(" + "),
                        Modifier.widthIn(max = 220.dp), color = Color.White, fontSize = 14.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    YzIcon(R.drawable.yz_down, size = 18.dp, tint = Color.White)
                }
            } else Spacer(Modifier)
            if (incognito) Row(
                Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                    .clickable { YozoraPrefs.incognito.isOn = false }.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(stringResource(R.string.yz_incognito), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                YzIcon(R.drawable.yz_close, size = 18.dp, tint = Color.White)
            }
        }

        val row = (state as? HomeState.Ready)?.rows?.firstOrNull { it.name == openRow }
        if (row != null) {
            BackHandler { openRow = null }
            PosterGridPage(row.name, row.items, onBack = { openRow = null }) { expand(row) }
        }
        browsing?.let { BrowsePageScreen(BrowsePage(it), browse, { browsing = null }, { text -> activity.searchFor(text) }) }
    }

    if (pickingSource) SourcePicker(listOfNotNull(sourceName) + extras.map { it.name }, onClose = { pickingSource = false }) { picked ->
        pickingSource = false
        // What is already on the screen does not have to load again
        val first = sourceName?.takeIf { it in picked && picked.size > 1 } ?: picked.first()
        mix.choose(picked - first)
        if (first != sourceName || picked.size == 1) model.loadAndCancel(first, forceReload = true, fromUI = true)
    }

    held?.let { item ->
        Sheet(item.oneName(), { held = null }) {
            SheetRow(stringResource(R.string.yz_details), icon = R.drawable.yz_film) {
                held = null
                activity.loadSearchResult(item)
            }
            SheetRow(stringResource(R.string.yz_remove_from_here), icon = R.drawable.yz_trash) {
                held = null
                DataStoreHelper.removeLastWatched(item.parentId)
                model.reloadStored()
            }
        }
    }
}

@Composable
private fun heroHeight() = LocalConfiguration.current.let { minOf((it.screenHeightDp * 0.62f), it.screenWidthDp * 1.25f).dp }

@Composable
private fun Hero(items: List<LoadResponse>, results: ResultViewModel2) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val pager = rememberPagerState { items.size }
    val background = MaterialTheme.colorScheme.background

    LaunchedEffect(pager, items.size) {
        while (items.size > 1) {
            delay(7000)
            if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % items.size)
        }
    }

    Box(Modifier.fillMaxWidth().height(heroHeight())) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { index ->
            val item = items.getOrNull(index) ?: return@HorizontalPager
            var saved by remember(item.url) {
                mutableStateOf(DataStoreHelper.getResultWatchState(item.getId()) != WatchType.NONE)
            }
            Box(Modifier.fillMaxSize().clickable { loadResult(item.url, item.apiName, item.name) }) {
                AsyncImage(
                    posterRequest(context, item.posterUrl ?: item.backgroundPosterUrl, item.posterHeaders), null,
                    Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter
                )
                Box(Modifier.fillMaxSize().background(fadeInto(background)))
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(horizontal = ScreenPadding).padding(bottom = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        oneName(item.name, item.type, item.year), fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    val facts = listOfNotNull(item.year?.toString(), item.tags?.take(2)?.joinToString(" · ")?.ifBlank { null })
                    if (facts.isNotEmpty()) Text(
                        facts.joinToString(" · "), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
                    )
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MainButton(stringResource(R.string.yz_watch)) {
                            loadResult(item.url, item.apiName, item.name, START_ACTION_RESUME_LATEST)
                        }
                        Box(
                            Modifier.size(50.dp).clip(CardShape).background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.15f))
                                .clickable(onClickLabel = stringResource(R.string.yz_my_list)) {
                                    val next = if (saved) WatchType.NONE else WatchType.PLANTOWATCH
                                    results.updateWatchStatus(next, context, item) { if (it) saved = !saved }
                                },
                            contentAlignment = Alignment.Center
                        ) { YzIcon(if (saved) R.drawable.yz_check else R.drawable.yz_plus) }
                    }
                }
            }
        }
        if (items.size > 1) Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            repeat(items.size) {
                Box(
                    Modifier.size(if (it == pager.currentPage) 18.dp else 6.dp, 6.dp).clip(CircleShape).background(
                        if (it == pager.currentPage) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f)
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ResumeCard(item: DataStoreHelper.ResumeWatchingResult, modifier: Modifier = Modifier.width(230.dp), onHold: () -> Unit) {
    val view = LocalView.current
    val watched = item.watchPos?.takeIf { it.duration > 0 }
    Column(
        modifier.clip(CardWithTextShape).combinedClickable(onLongClick = onHold) {
            SearchHelper.handleSearchClickCallback(SearchClickCallback(SEARCH_ACTION_PLAY_FILE, view, -1, item))
        }
    ) {
        Poster(item.posterUrl, item.posterHeaders, item.name, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            Box(
                Modifier.align(Alignment.Center).size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) { YzIcon(R.drawable.yz_play, size = 22.dp, tint = Color.White) }
            if (watched != null) WatchedBar(watched.position.toFloat() / watched.duration)
        }
        Text(
            item.oneName(), Modifier.padding(top = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground
        )
        val left = watched?.let { ((it.duration - it.position) / 60_000).toInt() }?.takeIf { it > 0 }
        val facts = listOfNotNull(
            item.episode?.takeIf { it > 0 }?.let { stringResource(R.string.yz_episode_number, it) },
            left?.let { stringResource(R.string.yz_minutes_left, it) }
        )
        Text(facts.joinToString(" · "), fontSize = 12.sp, color = mutedColor, maxLines = 1)
    }
}

/** Round only around the picture, or the corners would cut the text under it. */
private val CardWithTextShape = CardShape.copy(bottomStart = CornerSize(4.dp), bottomEnd = CornerSize(4.dp))

@Composable
fun PosterRow(items: List<SearchResponse>, onEnd: () -> Unit = {}) {
    val activity = LocalActivity.current
    val list = rememberLazyListState()
    val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
    val nearEnd = items.isNotEmpty() && last >= items.size - 3
    LaunchedEffect(nearEnd, items.size) { if (nearEnd && list.canScrollBackward) onEnd() }

    LazyRow(
        state = list,
        contentPadding = PaddingValues(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        itemsIndexed(items, key = { index, item -> "$index ${item.url}" }) { _, item ->
            PosterCard(item, Modifier.width(118.dp)) { activity.loadSearchResult(item) }
        }
    }
}

/** A row stays at the item that was seen first, so a new one before it would be hidden. */
@Composable
fun rowThatShowsTheNewest(first: Any?): LazyListState {
    val state = rememberLazyListState()
    LaunchedEffect(first) { state.scrollToItem(0) }
    return state
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(item: SearchResponse, modifier: Modifier = Modifier, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    val name = item.oneName()
    Column(modifier.clip(CardWithTextShape).combinedClickable(onLongClick = onHold, onClick = onClick)) {
        Poster(item.posterUrl, item.posterHeaders, name, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
        Text(
            name, Modifier.padding(top = 6.dp, bottom = 2.dp), fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
fun PageHeader(title: String, onBack: () -> Unit, end: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().topInset().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RoundButton(
            R.drawable.yz_back, stringResource(R.string.go_back_img_des), background = Color.Transparent,
            tint = MaterialTheme.colorScheme.onBackground, onClick = onBack
        )
        Text(
            title, Modifier.weight(1f).padding(horizontal = 6.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground
        )
        end()
    }
}

@Composable
fun PosterGridPage(title: String, items: List<SearchResponse>, onBack: () -> Unit, onEnd: () -> Unit = {}) {
    val activity = LocalActivity.current
    // Takes the touches, so nothing under this page reacts
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .clickable(interactionSource = null, indication = null) {}
    ) {
        PageHeader(title, onBack)
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(ScreenPadding, 8.dp, ScreenPadding, 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(items, key = { index, item -> "$index ${item.url}" }) { index, item ->
                if (index == items.size - 1) LaunchedEffect(items.size) { onEnd() }
                PosterCard(item) { activity.loadSearchResult(item) }
            }
        }
    }
}

/** One source, or a few that show as if they were one. */
@Composable
private fun SourcePicker(current: List<String>, onClose: () -> Unit, onPick: (List<String>) -> Unit) {
    val context = LocalContext.current
    // The ones that do not answer are still there, only at the end
    val sources = remember {
        context.filterProviderByPreferredMedia().sortedWith(
            compareBy({ SourceHealth.of(it.name) == Health.Down }, { it.name.lowercase() })
        )
    }
    var several by remember { mutableStateOf(current.size > 1) }
    var picked by remember { mutableStateOf(current.filter { name -> sources.any { it.name == name } }) }
    val full = picked.size >= HomeSources.MOST

    Sheet(stringResource(R.string.yz_choose_source), onClose, bottom = {
        if (several) MainButton(
            if (picked.isEmpty()) stringResource(R.string.yz_pick_sources, HomeSources.MOST)
            else pluralStringResource(R.plurals.yz_show_sources, picked.size, picked.size),
            Modifier.fillMaxWidth().padding(24.dp, 12.dp), icon = null, enabled = picked.isNotEmpty()
        ) { onPick(picked) }
    }) {
        if (sources.size > 1) Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(stringResource(R.string.yz_one_source), !several) { several = false }
            Choice(stringResource(R.string.yz_several_sources), several) { several = true }
        }
        if (several) Text(
            stringResource(R.string.yz_several_sources_text, HomeSources.MOST), Modifier.padding(24.dp, 10.dp, 24.dp, 4.dp),
            fontSize = 13.sp, color = mutedColor
        )
        sources.forEach { source ->
            val chosen = if (several) source.name in picked else current.size == 1 && source.name == current.first()
            SheetRow(
                source.name, Modifier.alpha(if (several && full && !chosen) 0.4f else 1f), detail = listOfNotNull(
                    getNameNextToFlagEmoji(source.lang),
                    stringResource(R.string.yz_health_down).takeIf { SourceHealth.of(source.name) == Health.Down }
                ).joinToString(" · "), selected = chosen
            ) {
                if (!several) onPick(listOf(source.name))
                else if (chosen) picked = picked - source.name
                else if (!full) picked = picked + source.name
            }
        }
    }
}
