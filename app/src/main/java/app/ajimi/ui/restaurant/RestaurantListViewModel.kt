package app.ajimi.ui.restaurant

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.CuisineRepository
import app.ajimi.data.PersonRepository
import app.ajimi.data.RestaurantLists
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.local.PersonSummary
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.data.local.SearchTextRow
import app.ajimi.domain.cuisine.Cuisine
import app.ajimi.domain.cuisine.Cuisines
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

data class RestaurantListState(
    val lists: RestaurantLists,
    /** Les personnes avec qui on a déjà fait au moins une visite : les choix du filtre. */
    val people: List<PersonSummary>,
    val withPerson: PersonSummary?,
    /** Au moins un resto dans le carnet, testé ou non : il y a de quoi chercher. */
    val hasRestaurants: Boolean,
    /** Seulement les restos sans type de cuisine, pour les remplir petit à petit (AJI-69). */
    val withoutCuisine: Boolean = false,
)

/** Garde seulement les restos sans type de cuisine. */
internal fun filterWithoutCuisine(lists: RestaurantLists, on: Boolean): RestaurantLists = if (!on) {
    lists
} else {
    RestaurantLists(
        lists.toTry.filter {
            it.restaurant.cuisine.isEmpty()
        },
        lists.tried.filter { it.restaurant.cuisine.isEmpty() },
    )
}

/** La sélection de plusieurs restos, pour leur donner un type de cuisine d'un coup (AJI-69). */
data class Selection(val ids: Set<String> = emptySet(), val busy: Boolean = false) {
    val active: Boolean get() = ids.isNotEmpty()
}

/** Garde seulement les restos testés où on est allés avec la personne choisie. */
internal fun filterTried(lists: RestaurantLists, restaurantIds: Set<String>?): RestaurantLists =
    if (restaurantIds == null) lists else lists.copy(tried = lists.tried.filter { it.restaurant.id in restaurantIds })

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
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val withPersonId = MutableStateFlow<String?>(null)
    private val withoutCuisine = MutableStateFlow(false)
    private val mutableSelection = MutableStateFlow(Selection())

    val selection: StateFlow<Selection> = mutableSelection

    /** Combien de restos le dernier choix de type a modifiés ; remis à `null` une fois affiché. */
    val assigned = MutableStateFlow<Int?>(null)

    val cuisines: StateFlow<List<Cuisine>> = cuisineRepository.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Le type de chaque resto du carnet, pour prévenir avant d'en remplacer un. */
    private val cuisineOf = repository.observeLists().map { lists ->
        (lists.toTry + lists.tried).associate {
            it.restaurant.id to
                it.restaurant.cuisine
        }
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val filterIds = withPersonId.flatMapLatest { id ->
        if (id == null) flowOf(null) else persons.observeRestaurantIds(id)
    }

    /** `null` tant que la base n'a pas répondu, pour ne pas afficher « vide » une fraction de seconde. */
    val state: StateFlow<RestaurantListState?> = combine(
        repository.observeLists(),
        persons.observeAll(),
        withPersonId,
        filterIds,
        withoutCuisine,
    ) { lists, people, personId, ids, noCuisine ->
        val withPeople = people.filter { it.visitCount > 0 }
        RestaurantListState(
            lists = filterWithoutCuisine(filterTried(lists, ids?.toSet()), noCuisine),
            people = withPeople,
            withPerson = people.firstOrNull { it.id == personId },
            hasRestaurants = lists.toTry.isNotEmpty() || lists.tried.isNotEmpty(),
            withoutCuisine = noCuisine,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val query: StateFlow<String> = saved.getStateFlow(QUERY, "")

    /**
     * Les résultats, dans tout le carnet : testés ou non, sans le filtre « avec qui ». `null` sans recherche en cours.
     * L'index n'est construit que pendant une recherche, et refait seulement quand le carnet change.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val results: StateFlow<SearchResults?> = query.map { it.isNotBlank() }.distinctUntilChanged().flatMapLatest { searching ->
        if (!searching) return@flatMapLatest flowOf(null)
        val notebook = combine(repository.observeLists(), repository.observeSearchTexts()) { lists, texts ->
            val summaries = lists.toTry + lists.tried
            summaries.associateBy { it.restaurant.id } to searchIndex(summaries.map { it.restaurant }, texts)
        }
        combine(query, notebook) { text, (summaries, index) ->
            SearchResults(text, index.find(text).mapNotNull { hit -> summaries[hit.restaurantId]?.let { SearchResult(it, hit.excerpt) } })
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun search(text: String) {
        saved[QUERY] = text.take(NotebookSearch.QUERY_MAX)
    }

    fun filterWith(personId: String?) {
        withPersonId.value = personId
    }

    fun filterWithoutCuisine(on: Boolean) {
        withoutCuisine.value = on
    }

    /** Coche ou décoche un resto ; le premier lance la sélection. */
    fun toggle(id: String) = mutableSelection.update { if (it.busy) it else it.copy(ids = if (id in it.ids) it.ids - id else it.ids + id) }

    /** Coche tous les restos affichés, ou les décoche s'ils l'étaient déjà tous. */
    fun selectAll(ids: List<String>) = mutableSelection.update {
        if (it.busy) it else it.copy(ids = if (it.ids.containsAll(ids)) it.ids - ids.toSet() else it.ids + ids)
    }

    fun clearSelection() = mutableSelection.update { if (it.busy) it else Selection() }

    /** Les restos cochés qui ont déjà un autre type que [name]. */
    fun replaced(name: String): Int = Cuisines.replaced(selection.value.ids.associateWith { cuisineOf.value[it].orEmpty() }, name)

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
    }
}
