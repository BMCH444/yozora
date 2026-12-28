package com.lagradost.cloudstream3.yozora

/** A title with its seasons and single episodes, which many sources list like titles of their own. */
data class SearchTitle(val main: TitleGroup, val parts: List<TitleGroup> = emptyList()) {
    val category: Category? get() = if (main.kind == TitleKind.Anime) Category.Anime else main.categories.firstOrNull()

    /** The seasons in order, then the episodes. */
    val sortedParts: List<TitleGroup> get() = parts.sortedWith(
        compareBy({ it.season == LAST_SEASON }, { it.season ?: 1 }, { it.episode ?: 0 })
    )
}

data class SearchSection(val category: Category?, val titles: List<SearchTitle>)

/** The results the way they are shown: what was meant, what is close to it by kind, and the rest out of the way. */
data class SearchPage(val top: SearchTitle?, val sections: List<SearchSection>, val others: List<SearchTitle>) {
    val isEmpty: Boolean get() = top == null && sections.isEmpty() && others.isEmpty()

    /** How many there are of each kind, for the buttons. */
    val counts: Map<Category, Int>
        get() = (listOfNotNull(top) + sections.flatMap { it.titles }).mapNotNull { it.category }.groupingBy { it }.eachCount()

    fun of(category: Category): List<SearchTitle> =
        listOfNotNull(top?.takeIf { it.category == category }) + sections.filter { it.category == category }.flatMap { it.titles }

    companion object {
        val Empty = SearchPage(null, emptyList(), emptyList())
    }
}

private fun TitleGroup.isPart() = (season != null && season != 1) || episode != null

private fun together(groups: List<TitleGroup>): List<SearchTitle> {
    val titles = ArrayList<SearchTitle>()
    val places = HashMap<String, MutableList<Int>>()
    for (group in groups) {
        val same = places.getOrPut(plainKey(group.name)) { mutableListOf() }
        // Two whole titles with one name are a film and its remake, they stay apart
        val at = same.firstOrNull {
            sameKind(titles[it].main.kind, group.kind) && (group.isPart() || titles[it].main.isPart())
        }
        if (at == null) {
            same += titles.size
            titles += SearchTitle(group)
            continue
        }
        val old = titles[at]
        titles[at] = if (group.isPart()) old.copy(parts = old.parts + group) else SearchTitle(group, old.parts + old.main)
    }
    return titles
}

/** [groups] are already sorted, the closest first. */
fun organise(query: String, groups: List<TitleGroup>, work: Work? = null): SearchPage {
    val titles = together(groups)
    val close = titles.filter { closeness(query, it.main, work) < FAR }
    val top = close.firstOrNull()?.takeIf { closeness(query, it.main, work) <= SAME }
    val shown = close.ifEmpty { titles } - setOfNotNull(top)
    return SearchPage(
        top,
        shown.groupBy { it.category }.map { (category, list) -> SearchSection(category, list) }.sortedBy { it.category == null },
        if (close.isEmpty()) emptyList() else titles - close.toSet()
    )
}
