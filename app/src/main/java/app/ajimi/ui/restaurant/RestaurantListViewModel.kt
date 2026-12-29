package app.ajimi.ui.restaurant

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.CuisineRepository
import app.ajimi.data.ListSortStore
import app.ajimi.data.PersonRepository
import app.ajimi.data.RestaurantLists
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.local.PersonSummary
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.data.local.SearchTextRow
import app.ajimi.domain.cuisine.Cuisine
import app.ajimi.domain.cuisine.Cuisines
import app.ajimi.domain.restaurant.FilterField
import app.ajimi.domain.restaurant.FilterValue
import app.ajimi.domain.restaurant.Memberships
import app.ajimi.domain.restaurant.RestaurantFilter
import app.ajimi.domain.restaurant.RestaurantSort
import app.ajimi.domain.restaurant.sortRestaurants
import app.ajimi.domain.search.NotebookSearch
import app.ajimi.domain.search.SearchExcerpt
import app.ajimi.domain.search.SearchField
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** La liste affichée : ses restos triés et filtrés, et de quoi filtrer. */
data class TabView(
    val items: List<RestaurantSummary>,
    /** Les restos de la liste avant les filtres (AJI-68), mais après « À tester », « Testés » et « avec qui ». */
    val total: Int,
    /** Les valeurs présentes dans la liste, par champ : seules celles-là sont proposées. */
    val options: Map<FilterField, List<FilterValue>>,
    val sort: RestaurantSort,
)

data class RestaurantListState(
    /** « Testés », « À tester », ou `null` pour tout le carnet (AJI-169). */
    val tried: Boolean?,
    val tab: TabView,
    /** Les personnes avec qui on a déjà fait au moins une visite : les choix du filtre. */
    val people: List<PersonSummary>,
    val withPerson: PersonSummary?,
    /** Au moins un resto dans le carnet, testé ou non : il y a de quoi chercher. */
    val hasRestaurants: Boolean,
    val filter: RestaurantFilter = RestaurantFilter(),
    /** Le type de chaque resto du carnet, pour prévenir avant d'en remplacer un. */
    val cuisineOf: Map<String, String> = emptyMap(),
)

internal fun tabView(items: List<RestaurantSummary>, filter: RestaurantFilter, sort: RestaurantSort, lists: Memberships = emptyMap()) =
    TabView(
        items = sortRestaurants(items.filter { filter.matches(it, lists) }, sort),
        total = items.size,
        options = FilterField.entries.associateWith { RestaurantFilter.options(items, it, lists) }.filterValues { it.isNotEmpty() },
        sort = sort,
    )

/** La sélection de plusieurs restos, pour leur donner un type de cuisine d'un coup (AJI-69). */
data class Selection(val ids: Set<String> = emptySet(), val busy: Boolean = false) {
    val active: Boolean get() = ids.isNotEmpty()
}

/** Les restos de la liste [tried] ; [restaurantIds], ceux où on est allés avec quelqu'un, ne compte que pour les testés. */
internal fun listed(lists: RestaurantLists, tried: Boolean?, restaurantIds: Set<String>?): List<RestaurantSummary> = when (tried) {
    null -> lists.toTry + lists.tried
    false -> lists.toTry
    true -> if (restaurantIds == null) lists.tried else lists.tried.filter { it.restaurant.id in restaurantIds }
}

/** Un resto trouvé, et l'extrait qui explique pourquoi. */
data class SearchResult(val summary: RestaurantSummary, val excerpt: SearchExcerpt?)

/** Les résultats de [query], qui peut être en retard d'une lettre sur le champ de saisie. */
data class SearchResults(val query: String, val items: List<SearchResult>)

internal fun searchIndex(restaurants: List<RestaurantEntity>, texts: List<SearchTextRow>): NotebookSearch {
    val byRestaurant = texts.groupBy { it.restaurantId }
    return NotebookSearch.index(
        restaurants.associate { r ->
            r.id to listOf(
                SearchField.NAME to r.name,
                SearchField.CUISINE to r.cuisine,
                SearchField.DISTRICT to r.district,
                SearchField.ADDRESS to r.address,
                SearchField.TAGS to r.tags.joinToString(", "),
                SearchField.RECOMMENDED_BY to r.recommendedBy,
                SearchField.NOTE to r.note,
            ) + byRestaurant[r.id].orEmpty().flatMap {
                listOf(
                    SearchField.DISH to it.dish,
                    SearchField.DISH_COMMENT to it.dishComment,
                    SearchField.OPINION to it.opinion,
                    SearchField.VISIT_COMMENT to it.visitComment,
                )
            }
        },
    )
}

@HiltViewModel
class RestaurantListViewModel @Inject constructor(
    repository: RestaurantRepository,
    persons: PersonRepository,
    private val cuisineRepository: CuisineRepository,
    themeLists: ThemeListRepository,
    private val sortStore: ListSortStore,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val withPersonId = MutableStateFlow<String?>(null)
    private val filter = MutableStateFlow(RestaurantFilter())

    /** Gardé quand on ouvre une fiche ou un autre onglet, et si Android ferme l'app. */
    private val status = saved.getStateFlow<Boolean?>(TRIED, null)
    private val mutableSelection = MutableStateFlow(Selection())

    val selection: StateFlow<Selection> = mutableSelection

    /** Combien de restos le dernier choix de type a modifiés ; remis à `null` une fois affiché. */
    val assigned = MutableStateFlow<Int?>(null)

    val cuisines: StateFlow<List<Cuisine>> = cuisineRepository.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val filterIds = withPersonId.flatMapLatest { id ->
        if (id == null) flowOf(null) else persons.observeRestaurantIds(id)
    }

    /** `null` tant que la base n'a pas répondu, pour ne pas afficher « vide » une fraction de seconde. */
    val state: StateFlow<RestaurantListState?> = combine(
        combine(repository.observeLists(), filterIds, themeLists.observeMemberships(), ::Triple),
        persons.observeAll(),
        withPersonId,
        combine(status, filter, ::Pair),
        sortStore.sorts,
    ) { (lists, ids, themes), people, personId, (tried, chosen), sorts ->
        val withPeople = people.filter { it.visitCount > 0 }
        RestaurantListState(
            tried = tried,
            tab = tabView(listed(lists, tried, ids?.toSet()), chosen, sorts.getValue(tried), themes),
            people = withPeople,
            withPerson = people.firstOrNull { it.id == personId },
            hasRestaurants = lists.toTry.isNotEmpty() || lists.tried.isNotEmpty(),
            filter = chosen,
            cuisineOf = (lists.toTry + lists.tried).associate { it.restaurant.id to it.restaurant.cuisine },
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val query: StateFlow<String> = saved.getStateFlow(QUERY, "")

    /**
     * Les résultats, plats et commentaires compris, sans le filtre « avec qui ». `null` sans recherche en cours.
     * L'index n'est construit que pendant une recherche, et refait seulement quand le carnet change.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val results: StateFlow<SearchResults?> = query.map { it.isNotBlank() }.distinctUntilChanged().flatMapLatest { searching ->
        if (!searching) return@flatMapLatest flowOf(null)
        val notebook = combine(repository.observeLists(), repository.observeSearchTexts()) { lists, texts ->
            val summaries = lists.toTry + lists.tried
            summaries.associateBy { it.restaurant.id } to searchIndex(summaries.map { it.restaurant }, texts)
        }
        // Les filtres valent aussi pour la recherche (AJI-68), « À tester » et « Testés » compris : on les voit cochés.
        val filters = combine(status, filter, ::Pair)
        combine(query, notebook, filters, themeLists.observeMemberships()) { text, (summaries, index), (tried, chosen), themes ->
            val found = index.find(text).mapNotNull { hit -> summaries[hit.restaurantId]?.let { SearchResult(it, hit.excerpt) } }
            SearchResults(
                text,
                found.filter { (tried == null || (it.summary.visitCount > 0) == tried) && chosen.matches(it.summary, themes) },
            )
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun search(text: String) {
        saved[QUERY] = text.take(NotebookSearch.QUERY_MAX)
    }

    /** « À tester » (`false`) ou « Testés » (`true`) ; le retoucher l'enlève. */
    fun toggleTried(tried: Boolean) {
        saved[TRIED] = if (status.value == tried) null else tried
    }

    fun filterWith(personId: String?) {
        withPersonId.value = personId
    }

    fun toggleFilter(field: FilterField, key: String) = filter.update { it.toggle(field, key) }

    fun clearFilter(field: FilterField) = filter.update { it.clear(field) }

    fun clearFilters() {
        filter.value = RestaurantFilter()
    }

    fun sort(tried: Boolean?, sort: RestaurantSort) = sortStore.set(tried, sort)

    /** Coche ou décoche un resto ; le premier lance la sélection. */
    fun toggle(id: String) = mutableSelection.update { if (it.busy) it else it.copy(ids = if (id in it.ids) it.ids - id else it.ids + id) }

    /** Coche tous les restos affichés, ou les décoche s'ils l'étaient déjà tous. */
    fun selectAll(ids: List<String>) = mutableSelection.update {
        if (it.busy) it else it.copy(ids = if (it.ids.containsAll(ids)) it.ids - ids.toSet() else it.ids + ids)
    }

    fun clearSelection() = mutableSelection.update { if (it.busy) it else Selection() }

    /** Les restos cochés qui ont déjà un autre type que [name]. Ils viennent de la liste affichée : elle est donc lue. */
    fun replaced(name: String): Int {
        val cuisineOf = state.value?.cuisineOf.orEmpty()
        return Cuisines.replaced(selection.value.ids.associateWith { cuisineOf[it].orEmpty() }, name)
    }

    /** Donne le type [name] aux restos cochés ; avec [keepExisting], ceux qui en ont déjà un le gardent. */
    fun assign(name: String, keepExisting: Boolean) {
        val ids = selection.value.ids.takeIf { it.isNotEmpty() && !selection.value.busy } ?: return
        mutableSelection.update { it.copy(busy = true) }
        viewModelScope.launch {
            val changed = try {
                cuisineRepository.assign(ids, name, keepExisting)
            } finally {
                mutableSelection.value = Selection()
            }
            assigned.value = changed
        }
    }

    private companion object {
        const val QUERY = "query"
        const val TRIED = "tried"
    }
}
