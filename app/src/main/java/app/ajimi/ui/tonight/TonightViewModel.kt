package app.ajimi.ui.tonight

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.BudgetRepository
import app.ajimi.data.PersonRepository
import app.ajimi.data.RestaurantLists
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.TonightRadiusStore
import app.ajimi.data.TonightVoteRepository
import app.ajimi.data.VisitRepository
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.local.MemberDao
import app.ajimi.data.local.PersonSummary
import app.ajimi.data.local.RestaurantPerson
import app.ajimi.data.toCandidate
import app.ajimi.domain.geo.LatLng
import app.ajimi.domain.lists.ThemeList
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.domain.restaurant.Memberships
import app.ajimi.domain.stats.MonthlyCap
import app.ajimi.domain.tonight.Candidate
import app.ajimi.domain.tonight.Status
import app.ajimi.domain.tonight.Tonight
import app.ajimi.domain.tonight.TonightFilter
import app.ajimi.domain.tonight.TonightReach
import app.ajimi.domain.tonight.TonightVotes
import app.ajimi.domain.tonight.Vote
import app.ajimi.domain.visit.Criterion
import app.ajimi.ui.Today
import app.ajimi.ui.nearby.Locating
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TonightState(
    val filter: TonightFilter = TonightFilter(),
    val districts: List<String> = emptyList(),
    val cuisines: List<String> = emptyList(),
    val people: List<PersonSummary> = emptyList(),
    /** Les personnes qui ont un régime : elles seules changent ce qui est proposé (AJI-163). */
    val guests: List<PersonSummary> = emptyList(),
    /** Combien de restos sont écartés parce qu'ils ne sont pas marqués pour les régimes choisis. */
    val unmarked: Int = 0,
    /** Les listes thématiques qui rangent au moins un resto (AJI-100). */
    val lists: List<ThemeList> = emptyList(),
    /** Les critères notés au moins une fois dans le carnet. */
    val criteria: List<Criterion> = emptyList(),
    val results: List<Candidate> = emptyList(),
    val total: Int = 0,
    /** Le resto tiré au sort, s'il fait toujours partie des résultats. */
    val picked: Candidate? = null,
    val reach: ReachState = ReachState(),
)

/** Où l'on cherche : autour de la position du téléphone, ou partout. */
data class Around(val radiusKm: Int? = Tonight.DEFAULT_RADIUS_KM, val here: LatLng? = null, val locating: Locating = Locating.WAITING) {
    /** Tant qu'on ne sait pas où l'on est, rien n'est proposé : le hasard tomberait à l'autre bout du monde. */
    val searching: Boolean get() = radiusKm != null && here == null && (locating == Locating.WAITING || locating == Locating.IN_PROGRESS)
}

/** Ce que la distance a changé : [farther] et [withoutPosition] comptent les restos écartés. */
data class ReachState(val around: Around = Around(), val farther: Int = 0, val withoutPosition: Int = 0)

internal fun tonightState(
    all: List<Candidate>,
    around: Around,
    f: TonightFilter,
    people: List<PersonSummary> = emptyList(),
    lists: List<ThemeList> = emptyList(),
    picked: String? = null,
): TonightState {
    val reach = if (around.searching) TonightReach(emptyList()) else Tonight.reach(all, around.here, around.radiusKm)
    val matching = Tonight.filter(reach.near, f)
    val guests = people.filter { it.diets.isNotEmpty() }
    val results = Tonight.suitable(matching, guests.filter { it.id in f.guests }.flatMap { it.diets }.toSet())
    return TonightState(
        filter = f,
        // Ceux des restos proches ; un choix déjà fait reste visible, pour pouvoir l'enlever.
        districts = Tonight.choices(reach.near.map { it.district } + f.districts),
        cuisines = Tonight.choices(reach.near.map { it.cuisine } + f.cuisines),
        people = people.filter { it.visitCount > 0 },
        guests = guests,
        unmarked = matching.size - results.size,
        lists = lists.filter { it.count > 0 || it.id in f.lists },
        criteria = Criterion.entries.filter { c -> c in f.criteria || reach.near.any { c in it.criteria } },
        results = results,
        total = all.size,
        picked = results.firstOrNull { it.id == picked },
        reach = ReachState(around, reach.farther, reach.withoutPosition),
    )
}

internal fun candidates(
    lists: RestaurantLists,
    links: List<RestaurantPerson>,
    criteria: Map<String, Map<Criterion, Double>> = emptyMap(),
    themes: Memberships = emptyMap(),
): List<Candidate> {
    val people = links.groupBy({ it.restaurantId }, { it.personId })
    return (lists.toTry + lists.tried).map { s ->
        s.toCandidate(
            personIds = people[s.id].orEmpty().toSet(),
            criteria = criteria[s.id].orEmpty(),
            listIds = themes[s.id].orEmpty().map { it.listId }.toSet(),
        )
    }
}

/** Un resto choisi ce soir (AJI-103) : par qui (`null` : moi ; vide : prénom pas encore arrivé), et s'il est commun. */
data class VoteUi(val restaurantId: String, val name: String, val voters: List<String?>, val common: Boolean, val mine: Boolean)

/** Les votes de la soirée : [mine] mes choix (au plus 3), [tally] tous les restos choisis, les communs d'abord. */
data class VotesState(val mine: Set<String> = emptySet(), val tally: List<VoteUi> = emptyList()) {
    val full: Boolean get() = mine.size >= TonightVotes.MAX_PICKS
}

/** [names] : membre → prénom. */
internal fun votesState(votes: List<Vote>, candidates: List<Candidate>, names: Map<String, String>, me: String?): VotesState {
    val byId = candidates.associateBy { it.id }
    val tally = TonightVotes.tally(votes, me).mapNotNull { voted ->
        // Un resto supprimé depuis le vote disparaît des choix.
        val candidate = byId[voted.restaurantId] ?: return@mapNotNull null
        VoteUi(
            candidate.id,
            candidate.name,
            voted.voters.map { if (it == me) null else names[it].orEmpty().trim() },
            voted.common,
            me in voted.voters,
        )
    }
    return VotesState(votes.firstOrNull { it.memberId == me }?.restaurantIds.orEmpty().toSet(), tally)
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TonightViewModel @Inject constructor(
    restaurants: RestaurantRepository,
    persons: PersonRepository,
    visits: VisitRepository,
    themeLists: ThemeListRepository,
    private val votes: TonightVoteRepository,
    memberDao: MemberDao,
    observeNotebookStatus: ObserveNotebookStatus,
    private val today: Today,
    private val location: CurrentLocation,
    private val radius: TonightRadiusStore,
    budget: BudgetRepository,
) : ViewModel() {
    /** Ce qu'il reste du plafond du mois (AJI-162) ; `null` sans plafond. */
    val cap: StateFlow<MonthlyCap?> = budget.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val here = MutableStateFlow(location.last())
    private val locating = MutableStateFlow(Locating.WAITING)
    private val around = combine(radius.radiusKm, here, locating, ::Around)

    /** Quand la position a été trouvée, pour ne pas la relire à chaque retour d'une fiche. */
    private var locatedAt = 0L
    private val filter = MutableStateFlow(TonightFilter())
    private val pickedId = MutableStateFlow<String?>(null)

    private val all = combine(
        restaurants.observeLists(),
        persons.observeRestaurantPeople(),
        visits.observeCriterionAverages(),
        themeLists.observeMemberships(),
        ::candidates,
    ).flowOn(Dispatchers.Default) // les horaires de chaque resto sont analysés ici (AJI-94)

    /** `null` le temps de la première lecture : le carnet n'est pas vide pour autant. */
    val state: StateFlow<TonightState?> = combine(
        combine(all, around, ::Pair),
        persons.observeAll(),
        filter,
        pickedId,
        themeLists.observeLists(),
    ) { (all, around), people, f, picked, lists ->
        tonightState(all, around, f, people, lists, picked)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Les votes de ce soir (AJI-103) : la soirée court jusqu'à 6 h, puis laisse la place à la suivante (AJI-131). */
    val votesState: StateFlow<VotesState> = combine(
        today.observe(TonightVotes::evening).flatMapLatest(votes::observe),
        all,
        memberDao.observeActive(),
        observeNotebookStatus(),
    ) { list, candidates, members, status ->
        val me = (status as? NotebookStatus.Configured)?.memberId
        votesState(list, candidates, members.associate { it.id to it.name }, me)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VotesState())

    /** Ajoute ou retire mon vote ; [onFull] si j'ai déjà mes 3 choix. */
    fun vote(restaurantId: String, onFull: () -> Unit) {
        viewModelScope.launch { if (!votes.toggle(restaurantId, today.now())) onFull() }
    }

    fun hasPermission(): Boolean = location.hasPermission()

    fun shouldAsk(): Boolean = radius.radiusKm.value != null && location.shouldAskTonight()

    fun denied() {
        here.value = null
        locating.value = Locating.DENIED
    }

    /** À l'ouverture de l'écran : relit la position, sauf en cherchant partout ou si elle vient d'être lue. */
    fun locateIfNeeded() {
        val recent = locating.value == Locating.FOUND && SystemClock.elapsedRealtime() - locatedAt < FRESH_MILLIS
        if (radius.radiusKm.value != null && !recent) locate()
    }

    /** Lit la position une fois ; la dernière connue sert en attendant, et si elle est introuvable. */
    fun locate() {
        if (locating.value == Locating.IN_PROGRESS) return
        if (!hasPermission()) return denied()
        locating.value = Locating.IN_PROGRESS
        viewModelScope.launch {
            val found = location.get()?.let { (lat, lon) -> LatLng.of(lat, lon) }
            if (found != null) {
                here.value = found
                locatedAt = SystemClock.elapsedRealtime()
            }
            locating.value = if (found != null) Locating.FOUND else Locating.UNAVAILABLE
        }
    }

    /** [km] à la ronde ; `null` : partout. */
    fun setRadius(km: Int?) {
        radius.set(km)
        pickedId.value = null
    }

    private fun change(block: (TonightFilter) -> TonightFilter) {
        filter.update(block)
        pickedId.value = null
    }

    fun toggleDistrict(value: String) = change { f -> f.copy(districts = f.districts.toggle(value)) }
    fun toggleCuisine(value: String) = change { f -> f.copy(cuisines = f.cuisines.toggle(value)) }
    fun maxPrice(value: Int?) = change { it.copy(maxPrice = value) }
    fun status(value: Status) = change { it.copy(status = value) }
    fun withPerson(id: String?) = change { it.copy(withPerson = id) }
    fun toggleGuest(id: String) = change { f -> f.copy(guests = f.guests.toggle(id)) }
    fun toggleOpenNow() = change { it.copy(openNow = !it.openNow) }
    fun toggleList(id: String) = change { f -> f.copy(lists = f.lists.toggle(id)) }
    fun toggleCriterion(value: Criterion) = change { f -> f.copy(criteria = f.criteria.toggle(value)) }
    fun reset() = change { TonightFilter() }

    /** « Au hasard » : un autre resto à chaque appui, tant qu'il y a le choix. */
    fun pick() {
        pickedId.value = Tonight.pick(state.value?.results.orEmpty(), previous = pickedId.value)?.id
    }

    private fun <T> Set<T>.toggle(value: T) = if (value in this) this - value else this + value

    private companion object {
        const val FRESH_MILLIS = 5 * 60_000L
    }
}
