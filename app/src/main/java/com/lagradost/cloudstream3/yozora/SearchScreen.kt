package com.lagradost.cloudstream3.yozora

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.search.SearchViewModel
import com.lagradost.cloudstream3.utils.AppContextUtils.filterProviderByPreferredMedia
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.UIHelper.navigate

@Composable
fun SearchScreen(model: SearchViewModel, takeQuery: () -> String?) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val focus = LocalFocusManager.current

    val history by model.currentHistory.watch(emptyList()) { it.orEmpty().toList() }
    val suggestions by model.searchSuggestions.watch(emptyList()) { it.orEmpty().toList() }
    val loading by model.searchResponse.watch(false) { it is Resource.Loading }

    var typed by rememberSaveable { mutableStateOf("") }
    var searched by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<Category?>(null) }
    val browse = viewModel<BrowseModel>(activity as ComponentActivity)
    var browsing by rememberSaveable { mutableStateOf<String?>(null) }

    val groups by model.currentSearch.watch(emptyList()) { bySource ->
        mergeResults(model.lastQuery.orEmpty(), bySource.orEmpty().values.map { it.list.toList() })
    }
    val sources = remember { context.filterProviderByPreferredMedia(hasHomePageIsRequired = false) }
    val hasSources = sources.isNotEmpty()

    fun search(text: String) {
        val query = text.trim()
        if (query.isEmpty()) return
        typed = query
        browsing = null
        searched = query
        filter = null
        focus.clearFocus()
        model.clearSuggestions()
        model.searchAndCancel(
            query, context.filterProviderByPreferredMedia(hasHomePageIsRequired = false).map { it.name }.toSet()
        )
    }

    fun clear() {
        typed = ""
        searched = ""
        model.clearSearch()
        model.clearSuggestions()
        model.updateHistory()
    }

    LaunchedEffect(Unit) {
        browse.forgetEmpty()
        takeQuery()?.let { search(it) }
    }
    BackHandler(searched.isNotEmpty() || typed.isNotEmpty()) { clear() }

    Page {
        Column(Modifier.fillMaxSize().topInset()) {
            ScreenTitle(stringResource(R.string.yz_tab_search))
            Row(
                Modifier.padding(horizontal = ScreenPadding).fillMaxWidth().height(52.dp).clip(CardShape).background(panelColor),
                verticalAlignment = Alignment.CenterVertically
            ) {
                YzIcon(R.drawable.yz_search, Modifier.padding(start = 16.dp, end = 12.dp), 22.dp, mutedColor)
                BasicTextField(
                    typed,
                    { typed = it; model.fetchSuggestions(it) },
                    Modifier.weight(1f), singleLine = true,
                    textStyle = TextStyle(MaterialTheme.colorScheme.onBackground, 16.sp),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search(typed) }),
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (typed.isEmpty()) Text(
                                stringResource(R.string.yz_search_hint), color = mutedColor, fontSize = 16.sp, maxLines = 1
                            )
                            field()
                        }
                    }
                )
                if (typed.isNotEmpty()) RoundButton(
                    R.drawable.yz_close, stringResource(R.string.yz_clear), background = Color.Transparent, tint = mutedColor
                ) { clear() }
            }

            when {
                !hasSources -> Notice(
                    R.drawable.yz_extension, stringResource(R.string.yz_no_sources), stringResource(R.string.yz_no_sources_text),
                    button = stringResource(R.string.yz_add_source)
                ) { activity.navigate(R.id.navigation_settings_extensions) }

                typed != searched && typed.isNotBlank() -> LazyColumn(Modifier.padding(top = 8.dp)) {
                    items(suggestions) { TextRow(it, R.drawable.yz_search) { search(it) } }
                }

                searched.isEmpty() -> LazyColumn(Modifier.padding(top = 8.dp), contentPadding = listPadding) {
                    if (history.isNotEmpty()) item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle(stringResource(R.string.yz_recent), Modifier.weight(1f))
                            Text(
                                stringResource(R.string.yz_clear_all),
                                Modifier.padding(end = 8.dp).clip(CardShape).clickable {
                                    history.forEach { removeKey(it.key) }
                                    model.updateHistory()
                                }.padding(12.dp),
                                color = accentText, fontSize = 14.sp
                            )
                        }
                    }
                    items(history.take(5), key = { it.key }) { item ->
                        TextRow(item.searchText, R.drawable.yz_clock, onRemove = {
                            removeKey(item.key)
                            model.updateHistory()
                        }) { search(item.searchText) }
                    }
                    browseCards(sources) {
                        focus.clearFocus()
                        browsing = it.key
                    }
                }

                else -> {
                    // Only the kinds that were found, so no button leads to an empty list
                    val kinds = Category.entries.filter { kind -> groups.any { kind in it.categories } }
                    val shown = groups.filter { filter == null || filter in it.categories }
                    Spacer(Modifier.height(12.dp))
                    if (kinds.size > 1) ChoiceRow(
                        listOf(stringResource(R.string.yz_all)) + kinds.map { stringResource(it.title) }, kinds.indexOf(filter) + 1
                    ) { filter = kinds.getOrNull(it - 1) }
                    if (loading) LinearProgressIndicator(
                        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).height(3.dp), trackColor = Color.Transparent
                    )
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)) {
                        itemsIndexed(shown, key = { index, group -> "$index ${group.best.url}" }) { _, group ->
                            ResultRow(group) {
                                KnownSources.remember(group)
                                activity.loadSearchResult(group.best)
                            }
                        }
                        if (shown.isEmpty()) {
                            if (loading) items(5) {
                                Row(
                                    Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Skeleton(Modifier.width(66.dp).aspectRatio(2f / 3f))
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Skeleton(Modifier.width(180.dp).height(18.dp))
                                        Skeleton(Modifier.width(110.dp).height(14.dp))
                                    }
                                }
                            } else item {
                                Notice(
                                    R.drawable.yz_search, stringResource(R.string.yz_nothing_found, searched),
                                    stringResource(R.string.yz_nothing_found_text)
                                )
                            }
                        }
                    }
                }
            }
        }
        browsing?.let { page -> BrowsePageScreen(BrowsePage(page), browse, { browsing = null }) { search(it) } }
    }
}

@Composable
private fun TextRow(text: String, icon: Int, onRemove: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = ScreenPadding, end = 10.dp).height(50.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        YzIcon(icon, size = 20.dp, tint = mutedColor)
        Text(
            text, Modifier.weight(1f).padding(horizontal = 14.dp), fontSize = 16.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground
        )
        if (onRemove != null) RoundButton(
            R.drawable.yz_close, stringResource(R.string.yz_clear), background = Color.Transparent, tint = mutedColor,
            onClick = onRemove
        )
    }
}

@Composable
fun kindName(kind: TitleKind): String? = when (kind) {
    TitleKind.Movie -> stringResource(R.string.yz_movie)
    TitleKind.Series -> stringResource(R.string.yz_one_series)
    TitleKind.Anime -> stringResource(R.string.anime)
    TitleKind.Other -> null
}

@Composable
private fun ResultRow(group: TitleGroup, onClick: () -> Unit) {
    val best = group.best
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = ScreenPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Poster(best.posterUrl, best.posterHeaders, "", Modifier.width(66.dp).aspectRatio(2f / 3f), showName = false)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                group.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                listOfNotNull(kindName(group.kind), group.year?.toString()).joinToString(" · "),
                fontSize = 13.sp, color = mutedColor
            )
            Text(
                if (group.sourceCount > 1) pluralStringResource(R.plurals.yz_sources, group.sourceCount, group.sourceCount)
                else best.apiName,
                fontSize = 13.sp, color = accentText, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        YzIcon(R.drawable.yz_chevron, size = 20.dp, tint = mutedColor)
    }
}
