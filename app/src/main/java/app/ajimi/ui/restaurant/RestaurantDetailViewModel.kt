package app.ajimi.ui.restaurant

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.ajimi.AppShortcuts
import app.ajimi.data.DishRepository
import app.ajimi.data.DishWishRepository
import app.ajimi.data.DishWithRatings
import app.ajimi.data.PersonRepository
import app.ajimi.data.PhotoRepository
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.UndoInbox
import app.ajimi.data.VisitRepository
import app.ajimi.data.VisitWithRatings
import app.ajimi.data.local.DishEntity
import app.ajimi.data.local.DishWishEntity
import app.ajimi.data.local.MemberDao
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.PhotoEntity
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.VisitEntity
import app.ajimi.data.local.VisitPersonName
import app.ajimi.data.places.GoogleInfo
import app.ajimi.data.places.PlacesAccess
import app.ajimi.domain.dish.RecommendedDish
import app.ajimi.domain.dish.TastedDish
import app.ajimi.domain.dish.TastedDishes
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.lists.ThemeList
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.domain.photo.PhotoKind
import app.ajimi.domain.visit.Bill
import app.ajimi.domain.visit.Criterion
import app.ajimi.domain.visit.Score
import app.ajimi.ui.navigation.RestaurantRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/** La note d'un autre membre, avec son prénom. */
data class MemberScore(val name: String, val score: Int)

/** L'avis d'un autre membre, avec son prénom. */
data class MemberOpinion(val name: String, val text: String)

/** Un plat d'une visite, avec ma note, celles des autres et leur moyenne. */
data class DishUi(val dish: DishEntity, val myScore: Int?, val others: List<MemberScore>, val average: Double?)

/** Qui a invité : moi, ou quelqu'un d'autre ([name] vide s'il n'est plus dans le carnet). */
data class VisitInviter(val name: String, val mine: Boolean)

data class VisitUi(
    val visit: VisitEntity,
    val myScore: Int?,
    val others: List<MemberScore>,
    val average: Double?,
    /** « Avec qui ». */
    val people: List<String> = emptyList(),
    val dishes: List<DishUi> = emptyList(),
    val photos: List<PhotoEntity> = emptyList(),
    /** Mes notes par critère. */
    val myCriteria: Map<Criterion, Int> = emptyMap(),
    val criteria: Map<Criterion, Double> = emptyMap(),
    val myOpinion: String = "",
    val opinions: List<MemberOpinion> = emptyList(),
    val inviter: VisitInviter? = null,
) {
    /** Ce que chacun a payé, à parts égales (AJI-102). */
    val share: Long? get() = Bill.share(visit.pricePaidCents, visit.partySize, invited = inviter != null)
}

sealed interface RestaurantDetailState {
    data object Loading : RestaurantDetailState

    /** Supprimé, ici ou sur l'autre téléphone. */
    data object Gone : RestaurantDetailState
    data class Loaded(
        val restaurant: RestaurantEntity,
        val visits: List<VisitUi>,
        val average: Double?,
        val tastedDishes: List<TastedDish> = emptyList(),
        val recommended: List<RecommendedDish> = emptyList(),
        val criteria: Map<Criterion, Double> = emptyMap(),
    ) : RestaurantDetailState
}

internal fun detailState(
    restaurant: RestaurantEntity?,
    visits: List<VisitWithRatings>,
    members: List<MemberEntity>,
    me: String?,
    people: List<VisitPersonName> = emptyList(),
    dishes: List<DishWithRatings> = emptyList(),
    photos: List<PhotoEntity> = emptyList(),
): RestaurantDetailState {
    restaurant ?: return RestaurantDetailState.Gone
    val names = members.associate { it.id to it.name }

    // Un membre inconnu (pas encore synchronisé) garde sa note : on l'affiche sans prénom.
    fun others(scores: Map<String, Int>) =
        scores.filterKeys { it != me }.map { (id, score) -> MemberScore(names[id].orEmpty(), score) }.sortedBy { it.name.lowercase() }
    val peopleByVisit = people.groupBy({ it.visitId }, { it.name })
    val personNames = people.associate { it.personId to it.name }
    val dishesByVisit = dishes.groupBy { it.dish.visitId }
    val photosByVisit = photos.groupBy { it.visitId }
    val ui = visits.map { v ->
        VisitUi(
            visit = v.visit,
            myScore = me?.let { v.scores[it] },
            others = others(v.scores),
            average = v.average,
            people = peopleByVisit[v.visit.id].orEmpty(),
            dishes = dishesByVisit[v.visit.id].orEmpty().map { d ->
                DishUi(d.dish, me?.let { d.scores[it] }, others(d.scores), Score.average(d.scores.values))
            },
            photos = photosByVisit[v.visit.id].orEmpty(),
            myCriteria = v.criteria.mapNotNull { (criterion, scores) -> scores[me]?.let { criterion to it } }.toMap(),
            criteria = Criterion.averages(criterionScores(v)),
            myOpinion = v.opinions[me].orEmpty(),
            opinions = v.opinions.filterKeys { it != me }.map { (id, text) -> MemberOpinion(names[id].orEmpty(), text) }
                .sortedBy { it.name.lowercase() },
            inviter = v.visit.invitedBy.takeIf { it.isNotEmpty() }?.let { id ->
                VisitInviter(names[id] ?: personNames[id].orEmpty(), mine = id == me)
            },
        )
    }
    return RestaurantDetailState.Loaded(
        restaurant,
        ui,
        Score.average(visits.flatMap { it.scores.values }),
        TastedDishes.summarize(dishes.map { it.dish.name to it.scores.values }),
        TastedDishes.recommend(dishes.map { it.dish.name to it.scores }),
        Criterion.averages(visits.flatMap(::criterionScores)),
    )
}

private fun criterionScores(visit: VisitWithRatings): List<Pair<Criterion, Int>> =
    visit.criteria.flatMap { (criterion, scores) -> scores.values.map { criterion to it } }

/** [mine] : les listes où le resto est rangé. */
data class RestaurantListsState(val all: List<ThemeList> = emptyList(), val mine: Set<String> = emptySet())

@HiltViewModel
class RestaurantDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: RestaurantRepository,
    private val visits: VisitRepository,
    persons: PersonRepository,
    dishes: DishRepository,
    private val photos: PhotoRepository,
    memberDao: MemberDao,
    observeNotebookStatus: ObserveNotebookStatus,
    places: PlacesAccess,
    private val themeLists: ThemeListRepository,
    private val dishWishes: DishWishRepository,
    private val undo: UndoInbox,
    shortcuts: AppShortcuts,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<RestaurantRoute>()
    private val id = route.id

    /** La visite à montrer en ouvrant la fiche (AJI-159). */
    val openOn: String? = route.visitId

    init {
        shortcuts.opened(id)
    }

    /** Les photos de la fiche, sans visite (AJI-160). */
    val placePhotos: StateFlow<List<PhotoEntity>> = photos.observeOfPlace(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Demandé une fois à l'ouverture de l'écran (et si le Place ID change), jamais écrit en base (AJI-106). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val google: StateFlow<GoogleInfo> = repository.observe(id)
        .map { it?.placeId.orEmpty() }
        .distinctUntilChanged()
        .transformLatest { placeId ->
            if (placeId.isNotEmpty()) emit(GoogleInfo.Loading)
            emit(places.loader.load(placeId))
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, GoogleInfo.Hidden)

    private data class VisitParts(
        val visits: List<VisitWithRatings>,
        val people: List<VisitPersonName>,
        val dishes: List<DishWithRatings>,
        val photos: List<PhotoEntity>,
    )

    private val visitParts = combine(
        visits.observeForRestaurant(id),
        persons.observeForRestaurant(id),
        dishes.observeForRestaurant(id),
        photos.observeForRestaurant(id),
        ::VisitParts,
    )

    val state: StateFlow<RestaurantDetailState> = combine(
        repository.observe(id),
        visitParts,
        memberDao.observeActive(),
        observeNotebookStatus(),
    ) { restaurant, parts, members, status ->
        detailState(
            restaurant,
            parts.visits,
            members,
            (status as? NotebookStatus.Configured)?.memberId,
            parts.people,
            parts.dishes,
            parts.photos,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RestaurantDetailState.Loading)

    /** Les listes thématiques du carnet, et celles où ce resto est rangé (AJI-100). */
    val lists: StateFlow<RestaurantListsState> = combine(themeLists.observeLists(), themeLists.observeMemberships()) { all, byRestaurant ->
        RestaurantListsState(all, byRestaurant[id].orEmpty().map { it.listId }.toSet())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RestaurantListsState())

    /** Les plats à goûter la prochaine fois (AJI-98). */
    val wishes: StateFlow<List<DishWishEntity>> = dishWishes.observe(
        id,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addWish(name: String) {
        viewModelScope.launch { dishWishes.add(id, name) }
    }

    fun removeWish(wishId: String) {
        deleting(EntityType.DISH_WISH, wishId) { dishWishes.remove(wishId) }
    }

    fun setLists(listIds: Set<String>) {
        viewModelScope.launch { themeLists.setLists(id, listIds) }
    }

    /** Crée la liste (ou reprend celle qui porte déjà ce nom) ; [onCreated] reçoit son id, ou `null` si le nom est invalide. */
    fun createList(name: String, onCreated: (String?) -> Unit) {
        viewModelScope.launch { onCreated(themeLists.findOrCreate(name)) }
    }

    /** L'écran se ferme quand la fiche passe à [RestaurantDetailState.Gone], supprimée ici ou ailleurs : une seule sortie. */
    fun delete() {
        deleting(EntityType.RESTAURANT, id) { repository.delete(id) }
    }

    fun rate(visitId: String, score: Int?) {
        rating(visitId, null, score) { visits.rate(visitId, it) }
    }

    fun rate(visitId: String, criterion: Criterion, score: Int?) {
        rating(visitId, criterion, score) { visits.rate(visitId, criterion, it) }
    }

    /** @param onDone reçoit faux si l'image n'a pas pu être lue. */
    fun addPhoto(visitId: String, uri: Uri, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(photos.add(visitId, uri)) }
    }

    fun addPlacePhoto(kind: PhotoKind, uri: Uri, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(photos.addToPlace(id, kind, uri)) }
    }

    fun deletePhoto(photoId: String) {
        deleting(EntityType.PHOTO, photoId) { photos.delete(photoId) }
    }

    fun deleteVisit(visitId: String) {
        deleting(EntityType.VISIT, visitId) { visits.delete(visitId) }
    }

    /** Supprime, puis propose « Annuler » (AJI-155). */
    private fun deleting(type: EntityType, id: String, delete: suspend () -> Unit) {
        viewModelScope.launch { undo.deleting(type, id, delete) }
    }

    private fun rating(visitId: String, criterion: Criterion?, score: Int?, write: suspend (Int?) -> Unit) {
        viewModelScope.launch {
            val before = visits.myScore(visitId, criterion)
            if (before == score) return@launch
            undo.rating(removed = score == null, restore = { write(before) }) { write(score) }
        }
    }
}
