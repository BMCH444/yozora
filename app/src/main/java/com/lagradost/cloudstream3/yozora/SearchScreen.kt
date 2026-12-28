package com.lagradost.cloudstream3.yozora

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.AppContextUtils.filterProviderByPreferredMedia
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.utils.UIHelper.navigate

@Composable
fun SearchScreen(model: TitleSearch, takeQuery: () -> String?) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val focus = LocalFocusManager.current

    val typed = model.typed
    val searched = model.searched
    val loading = model.loading
    var filter by rememberSaveable(searched) { mutableStateOf<Category?>(null) }
    val browse = viewModel<BrowseModel>(activity as ComponentActivity)
    var browsing by rememberSaveable { mutableStateOf<String?>(null) }
    val sources = remember { context.filterProviderByPreferredMedia(hasHomePageIsRequired = false) }
    val hasSources = sources.isNotEmpty()

    fun search(text: String) {
        if (text.isBlank()) return
        browsing = null
        focus.clearFocus()
        model.search(context, text)
    }

    fun clear() = model.clear()

    LaunchedEffect(Unit) {
        browse.forgetEmpty()
        model.reloadHistory()
        takeQuery()?.let { search(it) }
    }
    LaunchedEffect(Unit) {
        YozoraNav.again.collect {
            browsing = null
            clear()
        }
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
                    model::type,
                    Modifier.weight(1f).fillMaxHeight(), singleLine = true,
                    textStyle = TextStyle(MaterialTheme.colorScheme.onBackground, 16.sp),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search(typed) }),
                    decorationBox = { field ->
                        Box(Modifier.fillMaxSize(), Alignment.CenterStart) {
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

                typed != searched && typed.isNotBlank() -> LazyColumn(Modifier.padding(top = 8.dp), contentPadding = listPadding) {
                    item(key = "typed") { TextRow(stringResource(R.string.yz_search_for, typed.trim()), R.drawable.yz_search) { search(typed) } }
                    items(model.suggestions) { SuggestionRow(it) { search(it.name) } }
                }

                searched.isEmpty() -> LazyColumn(Modifier.padding(top = 8.dp), contentPadding = listPadding) {
                    if (model.history.isNotEmpty()) item(key = "recent") { Recent(model, ::search) }
                    browseCards(sources) {
                        focus.clearFocus()
                        browsing = it.key
                    }
                }

                else -> {
                    val page = model.page
                    val counts = page.counts
                    val kinds = Category.entries.filter { it in counts }
                    // A kind can disappear while more sources answer
                    val chosen = filter?.takeIf { it in counts }
                    Spacer(Modifier.height(12.dp))
                    if (kinds.size > 1) ChoiceRow(
                        listOf(stringResource(R.string.yz_all)) + kinds.map { stringResource(it.title) + "  " + counts[it] },
                        kinds.indexOf(chosen) + 1
                    ) { filter = kinds.getOrNull(it - 1) }
                    if (loading) LinearProgressIndicator(
                        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).height(3.dp), trackColor = Color.Transparent
                    )
                    Results(page, chosen, loading, searched, { filter = it }) { group ->
                        KnownSources.remember(group)
                        activity.loadSearchResult(group.best)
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

/** What was searched before, small enough to leave room for the rest. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Recent(model: TitleSearch, search: (String) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.yz_recent), Modifier.weight(1f))
            Text(
                stringResource(R.string.yz_clear_all),
                Modifier.padding(end = 8.dp).clip(CardShape).clickable { model.forgetAll() }.padding(12.dp),
                color = accentText, fontSize = 14.sp
            )
        }
        FlowRow(
            Modifier.padding(horizontal = ScreenPadding).padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            model.history.take(8).forEach { item ->
                Row(
                    Modifier.clip(CardShape).background(panelColor).clickable { search(item.searchText) }.padding(start = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        item.searchText, Modifier.widthIn(max = 190.dp), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    val label = stringResource(R.string.yz_clear) + " " + item.searchText
                    Box(
                        Modifier.size(42.dp).clickable(role = Role.Button) { model.forget(item) }.semantics { contentDescription = label },
                        Alignment.Center
                    ) { YzIcon(R.drawable.yz_close, size = 16.dp, tint = mutedColor) }
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(suggestion: Suggestion, onClick: () -> Unit) {
    if (suggestion.poster == null) return TextRow(suggestion.name, R.drawable.yz_search, onClick = onClick)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = ScreenPadding, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Poster(suggestion.poster, null, "", Modifier.width(42.dp).aspectRatio(2f / 3f), showName = false)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                suggestion.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                listOfNotNull(suggestion.kind?.let { kindName(it) }, suggestion.year?.toString()).joinToString(" · "),
                fontSize = 13.sp, color = mutedColor
            )
        }
        YzIcon(R.drawable.yz_search, size = 18.dp, tint = mutedColor)
    }
}

/** How many columns fit, the same everywhere in the results. */
@Composable
private fun columns() = maxOf(3, (LocalConfiguration.current.screenWidthDp - 28) / 124)

@Composable
private fun Results(
    page: SearchPage, chosen: Category?, loading: Boolean, searched: String,
    onChoose: (Category) -> Unit, open: (TitleGroup) -> Unit,
) {
    val columns = columns()
    var showOthers by rememberSaveable(searched) { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp)) {
        if (page.isEmpty) {
            if (loading) item { LoadingResults(columns) }
            else item {
                Notice(
                    R.drawable.yz_search, stringResource(R.string.yz_nothing_found, searched), stringResource(R.string.yz_nothing_found_text)
                )
            }
            return@LazyColumn
        }
        if (chosen != null) {
            posterRows(page.of(chosen), columns, open)
            return@LazyColumn
        }
        page.top?.let { top -> item(key = "top") { TopResult(top, open) } }
        page.sections.forEach { section ->
            // A few are enough here, the rest is one tap away
            val hasMore = section.category != null && section.titles.size > columns * 2
            item(key = "title ${section.category}") {
                SectionTitle(
                    section.category?.let { stringResource(it.title) } ?: stringResource(R.string.yz_other_kinds),
                    Modifier.padding(top = 6.dp), onMore = if (hasMore) ({ onChoose(section.category!!) }) else null
                )
            }
            posterRows(if (hasMore) section.titles.take(columns * 2) else section.titles, columns, open)
        }
        if (page.others.isNotEmpty()) {
            item(key = "others") {
                Row(
                    Modifier.padding(horizontal = ScreenPadding, vertical = 14.dp).fillMaxWidth().clip(CardShape).background(panelColor)
                        .clickable(role = Role.Button) { showOthers = !showOthers }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.yz_less_related) + "  " + page.others.size, Modifier.weight(1f),
                        fontSize = 14.sp, color = MaterialTheme.colorScheme.onBackground
                    )
                    YzIcon(R.drawable.yz_down, Modifier.rotate(if (showOthers) 180f else 0f), 20.dp, mutedColor)
                }
            }
            if (showOthers) posterRows(page.others, columns, open)
        }
    }
}

private fun LazyListScope.posterRows(titles: List<SearchTitle>, columns: Int, open: (TitleGroup) -> Unit) = items(titles.chunked(columns)) { row ->
    Row(
        Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        row.forEach { ResultCard(it, Modifier.weight(1f), open) }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun sourcesText(group: TitleGroup) =
    if (group.sourceCount > 1) pluralStringResource(R.plurals.yz_sources, group.sourceCount, group.sourceCount) else group.best.apiName

@Composable
private fun nameOf(group: TitleGroup) =
    listOfNotNull(oneName(group.name, group.best.type, group.year), seasonText(group.season, group.episode)).joinToString(" · ")

@Composable
private fun ResultCard(title: SearchTitle, modifier: Modifier, open: (TitleGroup) -> Unit) {
    val group = title.main
    val name = nameOf(group)
    Column(modifier.clip(CardShape).clickable { open(group) }) {
        Poster(group.best.posterUrl, group.best.posterHeaders, name, Modifier.posterShape())
        Text(
            name, Modifier.fillMaxWidth().padding(top = 6.dp), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground, textAlign = readingSide(name)
        )
        Text(
            listOfNotNull(group.year?.toString(), sourcesText(group)).joinToString(" · "), Modifier.padding(bottom = 4.dp),
            fontSize = 12.sp, color = mutedColor, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/** The title that was surely meant, with its seasons in one place. */
@Composable
private fun TopResult(title: SearchTitle, open: (TitleGroup) -> Unit) {
    val group = title.main
    Column(
        Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp).fillMaxWidth().clip(PanelShape)
            .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.34f), panelColor)))
    ) {
        Row(Modifier.fillMaxWidth().clickable { open(group) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Poster(group.best.posterUrl, group.best.posterHeaders, "", Modifier.width(108.dp).aspectRatio(2f / 3f), showName = false)
            Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(stringResource(R.string.yz_top_result), fontSize = 12.sp, color = accentText, fontWeight = FontWeight.Bold)
                Text(
                    nameOf(group), fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, maxLines = 3,
                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    listOfNotNull(kindName(group.kind), group.year?.toString()).joinToString(" · "), fontSize = 13.sp, color = mutedColor
                )
                Text(sourcesText(group), fontSize = 13.sp, color = mutedColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                MainButton(stringResource(R.string.yz_open_title), Modifier.padding(top = 5.dp)) { open(group) }
            }
        }
        if (title.parts.isNotEmpty()) Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            title.sortedParts.forEach { part ->
                Choice(seasonText(part.season, part.episode).orEmpty(), false) { open(part) }
            }
        }
    }
}

@Composable
private fun LoadingResults(columns: Int) {
    Column(Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Skeleton(Modifier.fillMaxWidth().height(190.dp))
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(columns) { Skeleton(Modifier.weight(1f).aspectRatio(2f / 3f)) }
            }
        }
    }
}
