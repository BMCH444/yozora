package com.lagradost.cloudstream3.yozora

import android.app.Activity
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.utils.AppContextUtils.filterProviderByPreferredMedia
import com.lagradost.cloudstream3.utils.AppContextUtils.loadSearchResult
import com.lagradost.cloudstream3.ui.search.SearchFragment
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** A list that grows while it is scrolled. [load] can hand over a page in several parts. */
class GrowingList<T>(private val model: ViewModel, private val load: suspend (page: Int, add: (List<T>) -> Boolean) -> Unit) {
    val items = mutableStateListOf<T>()
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var page = 0
    private var finished = false

    /** Loads the next page, or the same one again after it failed. */
    fun more() {
        if (loading || finished) return
        loading = true
        failed = false
        model.viewModelScope.launch {
            var grew = false
            try {
                load(page + 1) { part ->
                    items += part
                    grew = grew || part.isNotEmpty()
                    part.isNotEmpty()
                }
                page++
                finished = !grew
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                logError(t)
                failed = true
            } finally {
                loading = false
            }
        }
    }
}

/** Keeps the lists while a title from them is open. */
class BrowseModel : ViewModel() {
    private val lists = HashMap<String, GrowingList<*>>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> list(key: String, load: suspend (Int, (List<T>) -> Boolean) -> Unit): GrowingList<T> =
        lists.getOrPut(key) { GrowingList(this, load) } as GrowingList<T>

    /** Forgets what failed or stayed empty, a new source may have been added since. */
    fun forgetEmpty() {
        lists.values.removeAll { it.items.isEmpty() && !it.loading }
    }

    fun genre(genre: Genre, isMovie: Boolean): GrowingList<KnownTitle> {
        val seen = HashSet<Int>()
        return list("genre $genre $isMovie") { page, add -> add(TmdbBrowse.genre(genre, isMovie, page).filter { seen.add(it.id) }) }
    }

    /** One section of one source. */
    fun section(source: String, index: Int): GrowingList<SearchResponse> {
        val seen = HashSet<String>()
        return list("section $source $index") { page, add ->
            val api = getApiFromNameNull(source) ?: throw IllegalStateException("No source $source")
            when (val answer = withContext(Dispatchers.IO) { APIRepository(api).getMainPage(page, index) }) {
                is Resource.Success -> add(answer.value.flatMap { it?.items.orEmpty() }.flatMap { it.list }.filter { seen.add(it.url) })
                is Resource.Failure -> throw IllegalStateException(answer.errorString)
                else -> Unit
            }
        }
    }

    /** What all the sources have of one kind. */
    fun category(context: Context, category: Category): GrowingList<TitleGroup> {
        val app = context.applicationContext
        val seen = TitleMerger()
        var shown = 0
        return list("category $category") { page, add ->
            val sources = app.filterProviderByPreferredMedia().mapNotNull { api ->
                val sections = sectionsFor(category, api)
                if (sections != null && sections.isEmpty()) null else api to sections
            }
            coroutineScope {
                sources.forEach { (api, sections) ->
                    launch {
                        for (index in sections ?: listOf(null)) {
                            val found = titlesOf(api, category, page, index)
                            found.forEach(seen::add)
                            val all = seen.list
                            add(all.drop(shown))
                            shown = all.size
                        }
                    }
                }
            }
        }
    }

    private suspend fun titlesOf(api: MainAPI, category: Category, page: Int, index: Int?): List<SearchResponse> =
        withContext(Dispatchers.IO) {
            val rows = (APIRepository(api).getMainPage(page, index) as? Resource.Success)?.value.orEmpty().flatMap { it?.items.orEmpty() }
            rows.flatMap { row -> row.list.filter { belongsTo(category, it.type, row.name, api.supportedTypes) } }
        }
}

/** Which page is open. It is kept as text so it survives leaving the screen. */
@JvmInline
value class BrowsePage(val key: String) {
    companion object {
        fun of(category: Category) = BrowsePage("category\n$category")
        fun of(genre: Genre) = BrowsePage("genre\n$genre")
        fun section(source: String, index: Int) = BrowsePage("section\n$source\n$index")
    }
}

@Composable
fun BrowsePageScreen(page: BrowsePage, model: BrowseModel, onBack: () -> Unit, onSearch: (String) -> Unit) {
    val parts = page.key.split("\n")
    BackHandler(onBack = onBack)
    // Takes the touches, so nothing under this page reacts
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .clickable(interactionSource = null, indication = null) {}
    ) {
        when (parts[0]) {
            "category" -> CategoryPage(Category.valueOf(parts[1]), model, onBack)
            "genre" -> GenrePage(Genre.valueOf(parts[1]), model, onBack, onSearch)
            "section" -> SectionPage(parts[1], parts[2].toInt(), model, onBack)
        }
    }
}

@Composable
private fun CategoryPage(category: Category, model: BrowseModel, onBack: () -> Unit) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    PageHeader(stringResource(category.title), onBack)
    GrowingGrid(
        model.category(context, category), stringResource(R.string.yz_category_empty), stringResource(R.string.yz_category_empty_text)
    ) { group ->
        PosterCard(group.best) {
            KnownSources.remember(group)
            activity.loadSearchResult(group.best)
        }
    }
}

@Composable
private fun SectionPage(source: String, index: Int, model: BrowseModel, onBack: () -> Unit) {
    val activity = LocalActivity.current
    PageHeader(getApiFromNameNull(source)?.mainPage?.getOrNull(index)?.name ?: source, onBack)
    GrowingGrid(model.section(source, index), stringResource(R.string.yz_source_empty), null) { item ->
        PosterCard(item) { activity.loadSearchResult(item) }
    }
}

@Composable
private fun GenrePage(genre: Genre, model: BrowseModel, onBack: () -> Unit, onSearch: (String) -> Unit) {
    var movies by rememberSaveable(genre) { mutableStateOf(true) }
    var wanted by remember { mutableStateOf<KnownTitle?>(null) }

    PageHeader(stringResource(genre.title), onBack)
    if (genre.seriesId != null) ChoiceRow(
        listOf(stringResource(R.string.movies), stringResource(R.string.yz_series)), if (movies) 0 else 1
    ) { movies = it == 0 }
    GrowingGrid(
        model.genre(genre, movies), stringResource(R.string.yz_no_connection), stringResource(R.string.yz_no_connection_text),
        note = stringResource(R.string.yz_tmdb_note)
    ) { title ->
        Column(Modifier.clip(CardShape).clickable { wanted = title }) {
            Poster(title.poster, null, title.name, Modifier.posterShape()) {
                if (title.rating != null) Text(
                    "★ " + String.format(Locale.US, "%.1f", title.rating),
                    Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold
                )
            }
            Text(
                title.name, Modifier.padding(top = 6.dp), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(title.year?.toString().orEmpty(), Modifier.padding(bottom = 2.dp), fontSize = 12.sp, color = mutedColor)
        }
    }
    wanted?.let { title -> FindSheet(title, { wanted = null }, onSearch) }
}

/** Looks for a known title in the user's sources and opens it, or says clearly that nobody has it. */
@Composable
private fun FindSheet(title: KnownTitle, onClose: () -> Unit, onSearch: (String) -> Unit) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    var similar by remember(title.id) { mutableStateOf<List<TitleGroup>?>(null) }

    fun open(group: TitleGroup) {
        onClose()
        KnownSources.remember(group)
        activity.loadSearchResult(group.best)
    }

    LaunchedEffect(title.id) {
        val (match, all) = OtherSources.find(context, title.names, title.kind, title.year)
        if (match != null) open(match) else similar = all
    }

    Sheet(title.name, onClose) {
        val found = similar
        if (found == null) {
            Text(
                stringResource(R.string.yz_finding), Modifier.padding(horizontal = 24.dp), color = mutedColor, fontSize = 14.sp
            )
            LinearProgressIndicator(Modifier.padding(24.dp).fillMaxWidth().clip(CardShape), trackColor = panelColor)
            return@Sheet
        }
        Text(
            stringResource(R.string.yz_not_in_sources), Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
            color = mutedColor, fontSize = 14.sp
        )
        if (found.isNotEmpty()) Text(
            stringResource(R.string.yz_similar_names), Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
            fontSize = 16.sp, fontWeight = FontWeight.Bold
        )
        found.take(5).forEach { group ->
            SheetRow(
                group.name, icon = R.drawable.yz_film,
                detail = listOfNotNull(group.year?.toString(), group.best.apiName).joinToString(" · ")
            ) { open(group) }
        }
        SheetRow(stringResource(R.string.yz_search_by_hand), icon = R.drawable.yz_search) {
            onClose()
            onSearch(title.name)
        }
    }
}

@Composable
private fun <T> GrowingGrid(
    list: GrowingList<T>, emptyTitle: String, emptyText: String?, note: String? = null, card: @Composable (T) -> Unit
) {
    LaunchedEffect(list) { if (list.items.isEmpty()) list.more() }
    if (list.loading && list.items.isNotEmpty()) LinearProgressIndicator(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).height(3.dp), trackColor = Color.Transparent
    )
    LazyVerticalGrid(
        GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(ScreenPadding, 8.dp, ScreenPadding, 28.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        itemsIndexed(list.items) { index, item ->
            if (index >= list.items.size - 4) LaunchedEffect(list.items.size, list.loading) { if (!list.failed) list.more() }
            card(item)
        }
        if (list.items.isEmpty()) {
            if (list.loading) items(9) { Skeleton(Modifier.posterShape()) }
            else item(span = { GridItemSpan(maxLineSpan) }) {
                Notice(
                    if (list.failed) R.drawable.yz_cloud else R.drawable.yz_film,
                    if (list.failed) stringResource(R.string.yz_no_connection) else emptyTitle,
                    if (list.failed) stringResource(R.string.yz_no_connection_text) else emptyText,
                    button = stringResource(R.string.yz_try_again).takeIf { list.failed }
                ) { list.more() }
            }
        } else if (note != null) item(span = { GridItemSpan(maxLineSpan) }) {
            Text(note, Modifier.padding(top = 12.dp), fontSize = 12.sp, color = mutedColor)
        }
    }
}

/** What to show before anything is typed: the kinds, the genres and the sections of the sources. */
fun LazyListScope.browseCards(sources: List<MainAPI>, onOpen: (BrowsePage) -> Unit) {
    item(key = "kinds") {
        SectionTitle(stringResource(R.string.yz_browse))
        CardGrid(Category.entries) { category, modifier ->
            ColorCard(stringResource(category.title), category.color, modifier.aspectRatio(2.1f), category.icon) { onOpen(BrowsePage.of(category)) }
        }
    }
    item(key = "genres") {
        SectionTitle(stringResource(R.string.yz_genres), Modifier.padding(top = 10.dp))
        CardGrid(Genre.entries, 3) { genre, modifier ->
            ColorCard(stringResource(genre.title), genre.color, modifier.height(52.dp)) { onOpen(BrowsePage.of(genre)) }
        }
    }
    val withSections = sources.map { api -> api to api.mainPage.withIndex().filter { it.value.name.isNotBlank() } }.filter { it.second.isNotEmpty() }
    if (withSections.isNotEmpty()) item(key = "sections") {
        SectionTitle(stringResource(R.string.yz_source_sections), Modifier.padding(top = 10.dp))
    }
    items(withSections, key = { "sections " + it.first.name }) { (api, sections) ->
        Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(api.name, Modifier.padding(horizontal = ScreenPadding), fontSize = 14.sp, color = mutedColor)
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sections.forEach { (index, section) -> Choice(section.name, false) { onOpen(BrowsePage.section(api.name, index)) } }
            }
        }
    }
}

@Composable
private fun <T> CardGrid(items: List<T>, columns: Int = 2, card: @Composable (T, Modifier) -> Unit) {
    Column(Modifier.padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { card(it, Modifier.weight(1f)) }
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ColorCard(text: String, color: Color, modifier: Modifier, icon: Int? = null, onClick: () -> Unit) {
    Box(
        modifier.clip(CardShape).background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.72f).compositeOverNight())))
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        if (icon != null) YzIcon(icon, Modifier.align(Alignment.BottomEnd).padding(10.dp), 34.dp, Color.White.copy(alpha = 0.35f))
        Text(
            text, Modifier.align(if (icon != null) Alignment.TopStart else Alignment.Center).padding(horizontal = if (icon != null) 14.dp else 6.dp, vertical = 12.dp),
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (icon != null) 16.sp else 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}

/** The darker end of a card. It stays dark on the light look too, because the text is white. */
private fun Color.compositeOverNight() = Color(red * alpha, green * alpha, blue * alpha)

/** The kinds in one line over the picture of the home screen. */
@Composable
fun KindChips(modifier: Modifier = Modifier, onOpen: (BrowsePage) -> Unit) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Category.entries.forEach { category ->
            Text(
                stringResource(category.title),
                Modifier.clip(CardShape).background(Color.Black.copy(alpha = 0.45f))
                    .clickable(role = Role.Button) { onOpen(BrowsePage.of(category)) }.padding(horizontal = 14.dp, vertical = 9.dp),
                color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1
            )
        }
    }
}

fun Activity?.searchFor(text: String) = navigate(R.id.navigation_search, SearchFragment.newInstance(cleanTitle(text).name))
