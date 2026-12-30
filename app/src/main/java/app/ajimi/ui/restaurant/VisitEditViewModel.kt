package app.ajimi.ui.restaurant

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.ajimi.data.DishWishRepository
import app.ajimi.data.PersonRepository
import app.ajimi.data.VisitRepository
import app.ajimi.data.local.DishWishEntity
import app.ajimi.data.local.MemberDao
import app.ajimi.data.receipt.ReceiptReader
import app.ajimi.domain.person.PersonName
import app.ajimi.domain.receipt.ReceiptReading
import app.ajimi.domain.visit.Bill
import app.ajimi.domain.visit.Criterion
import app.ajimi.domain.visit.VisitDate
import app.ajimi.domain.visit.VisitDraft
import app.ajimi.domain.visit.VisitError
import app.ajimi.domain.visit.VisitForm
import app.ajimi.ui.components.FormDraft
import app.ajimi.ui.components.SaveFailure
import app.ajimi.ui.components.Shown
import app.ajimi.ui.components.launchSave
import app.ajimi.ui.navigation.VisitEditRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.inject.Inject

data class VisitEditState(
    val loaded: Boolean = false,
    val draft: VisitDraft = VisitDraft(today()),
    /** Ma note, donnée en même temps que la visite ; on peut aussi la donner plus tard depuis la fiche. */
    val score: Int? = null,
    val criteria: Map<Criterion, Int> = emptyMap(),
    /** « Avec qui » : des noms ; les personnes nouvelles sont créées à l'enregistrement. */
    val people: List<String> = emptyList(),
    val peopleQuery: String = "",
    val receipt: ReceiptState = ReceiptState.None,
    val errors: Set<VisitError> = emptySet(),
    val busy: Boolean = false,
    /** Le dernier enregistrement a échoué : la saisie est gardée. */
    val failed: SaveFailure? = null,
    /** La visite modifiée est « en cours » (AJI-99) : on peut la terminer ou la garder ainsi. */
    val inProgress: Boolean = false,
    /** Le commentaire commun d'avant les avis (AJI-164) : on peut le modifier, pas en commencer un. */
    val hasComment: Boolean = false,
    /** Les membres du carnet, qui peuvent avoir invité. */
    val members: List<TableMember> = emptyList(),
    val inviter: Inviter? = null,
    /** Combien à table, si on l'a dit ; sinon [tableSize] le propose. */
    val party: Int? = null,
) {
    /** Sans réponse : tous les membres du carnet et les personnes présentes. */
    val tableSize: Int get() = (party ?: (members.size + people.size)).coerceIn(Bill.partySizes)
}

/** Le ticket de caisse photographié pour préremplir le prix. */
sealed interface ReceiptState {
    data object None : ReceiptState
    data object Reading : ReceiptState
    data object Unreadable : ReceiptState
    data class Read(val reading: ReceiptReading) : ReceiptState
}

/** Ce qui est déjà saisi, gardé si Android ferme l'app pendant qu'on est dans l'appareil photo. */
@Serializable
private data class SavedVisit(
    val day: Long,
    val price: String,
    val comment: String,
    val score: Int?,
    val criteria: Map<Criterion, Int>,
    val people: List<String>,
    val peopleQuery: String,
    /** Sans elle, « garder en cours » disparaissait au retour de l'appareil photo. */
    val inProgress: Boolean = false,
    val opinion: String = "",
    val inviter: Inviter? = null,
    val party: Int? = null,
    val currency: String = "",
    val rate: String = "",
    val year: Int? = null,
)

@HiltViewModel
class VisitEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: VisitRepository,
    private val persons: PersonRepository,
    private val receipts: ReceiptReader,
    dishWishes: DishWishRepository,
    private val memberDao: MemberDao,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<VisitEditRoute>()
    val isNew = route.visitId == null

    /** Ce qu'on s'était promis de goûter ici, rappelé en tête d'une nouvelle visite (AJI-98). */
    val wishes: StateFlow<List<DishWishEntity>> = (if (isNew) dishWishes.observe(route.restaurantId) else flowOf(emptyList()))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val mutable = MutableStateFlow(
        // Le jour d'une sortie passée (AJI-96), sinon aujourd'hui.
        VisitEditState(loaded = isNew, draft = VisitDraft(route.dateEpochDay?.coerceAtMost(today()) ?: today())),
    )
    val state: StateFlow<VisitEditState> = mutable.asStateFlow()

    /** Les noms du carnet de personnes, pour l'autocomplétion. */
    val knownPeople: StateFlow<List<String>> = persons.observeAll()
        .map { list -> list.map { it.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val form = FormDraft(savedStateHandle, SavedVisit.serializer()) { mutable.value.takeIf { it.loaded }?.let(::saved) }

    /** Il y a une saisie à perdre. */
    val changed: Boolean get() = form.changed

    init {
        val saved = form.restored
        if (saved != null) {
            mutable.value = VisitEditState(
                loaded = true,
                draft = VisitDraft(saved.day, saved.price, saved.comment, saved.opinion, saved.currency, saved.rate, saved.year),
                score = saved.score,
                criteria = saved.criteria,
                people = saved.people,
                peopleQuery = saved.peopleQuery,
                inProgress = saved.inProgress,
                hasComment = saved.comment.isNotEmpty(),
                inviter = saved.inviter,
                party = saved.party,
            )
        } else {
            if (isNew) form.initial = saved(mutable.value)
            load()
        }
        viewModelScope.launch {
            val me = repository.me()
            val members = memberDao.observeActive().first().map { TableMember(it.id, it.name, mine = it.id == me) }
            mutable.update { it.copy(members = members) }
        }
    }

    private fun saved(state: VisitEditState) = SavedVisit(
        day = state.draft.dateEpochDay,
        price = state.draft.price,
        comment = state.draft.comment,
        score = state.score,
        criteria = state.criteria,
        people = state.people,
        peopleQuery = state.peopleQuery,
        inProgress = state.inProgress,
        opinion = state.draft.opinion,
        inviter = state.inviter,
        party = state.party,
        currency = state.draft.currency,
        rate = state.draft.rate,
        year = state.draft.year,
    )

    private fun load() {
        route.visitId?.let { id ->
            viewModelScope.launch {
                val visit = repository.get(id)
                val draft = visit?.let {
                    val foreign = it.foreign
                    VisitDraft(
                        it.dateEpochDay,
                        Shown.moneyInput(foreign?.localCents ?: it.pricePaidCents),
                        it.comment,
                        repository.myOpinion(id),
                        currency = foreign?.currency.orEmpty(),
                        rate = foreign?.let { f -> Shown.rateInput(f.perEuro) }.orEmpty(),
                        year = it.visitYear.takeUnless { _ -> VisitDate.isKnown(it.dateEpochDay) },
                    )
                }
                val people = persons.peopleForVisit(id)
                // Seulement ce que la visite dit : le ticket et les membres arrivent de leur côté.
                val fill = { state: VisitEditState ->
                    state.copy(
                        loaded = true,
                        draft = draft ?: state.draft,
                        people = people.map { p -> p.name },
                        inviter = inviterOf(visit?.invitedBy.orEmpty(), people.associate { p -> p.id to p.name }),
                        party = visit?.partySize,
                        inProgress = visit?.inProgress == true,
                        hasComment = visit?.comment?.isNotEmpty() == true,
                    )
                }
                form.initial = saved(fill(mutable.value))
                mutable.update(fill)
            }
        }
    }

    fun edit(change: (VisitDraft) -> VisitDraft) = mutable.update { it.copy(draft = change(it.draft), errors = emptySet()) }

    /** Lit le ticket et préremplit le prix ; [onDone] est appelé quand la photo ne sert plus. */
    fun readReceipt(photo: Uri, onDone: () -> Unit) {
        if (mutable.value.receipt == ReceiptState.Reading) return
        mutable.update { it.copy(receipt = ReceiptState.Reading) }
        viewModelScope.launch {
            val reading = try {
                receipts.read(photo)
            } finally {
                onDone()
            }
            // Après un retour de l'appareil photo, la visite modifiée peut être encore en chargement.
            state.first { it.loaded }
            mutable.update { it.copy(receipt = reading?.let(ReceiptState::Read) ?: ReceiptState.Unreadable) }
            reading?.totalCents?.let(::price)
        }
    }

    fun price(cents: Long) = edit { it.copy(price = Shown.moneyInput(cents)) }

    /** Change la devise du prix (AJI-161) ; le taux de la dernière visite payée ainsi est repris, à corriger s'il a bougé. */
    fun currency(code: String) {
        if (code == mutable.value.draft.currency) return
        edit { it.copy(currency = code, rate = "") }
        if (code.isEmpty()) return
        viewModelScope.launch {
            val rate = repository.lastRate(code) ?: return@launch
            edit { if (it.currency == code && it.rate.isEmpty()) it.copy(rate = Shown.rateInput(rate)) else it }
        }
    }

    fun score(score: Int?) = mutable.update { it.copy(score = score) }

    fun score(criterion: Criterion, score: Int?) = mutable.update {
        it.copy(criteria = if (score == null) it.criteria - criterion else it.criteria + (criterion to score))
    }

    fun peopleQuery(query: String) = mutable.update { it.copy(peopleQuery = query) }

    fun addPerson(name: String) = mutable.update { state ->
        val clean = PersonName.clean(name) ?: return@update state
        val already = state.people.any { PersonName.key(it) == PersonName.key(clean) }
        if (already) return@update state.copy(peopleQuery = "")
        state.copy(people = state.people + clean, peopleQuery = "", party = state.party?.plus(1)?.coerceIn(Bill.partySizes))
    }

    fun removePerson(name: String) = mutable.update { state ->
        state.copy(
            people = state.people - name,
            party = state.party?.minus(1)?.coerceIn(Bill.partySizes),
            inviter = state.inviter?.takeIf { it.person != name },
        )
    }

    fun inviter(inviter: Inviter?) = mutable.update { it.copy(inviter = inviter) }

    fun party(size: Int) = mutable.update { it.copy(party = size.coerceIn(Bill.partySizes)) }

    /**
     * Enregistre la visite. [inProgress] : vrai pour la garder « en cours » et la compléter plus tard (AJI-99), faux pour
     * la terminer. Une visite déjà terminée le reste.
     * @param onInvalid la première erreur, de haut en bas de l'écran, quand la saisie est refusée.
     */
    fun save(onSaved: () -> Unit, inProgress: Boolean = false, onInvalid: (VisitError) -> Unit = {}) {
        val current = mutable.value
        if (current.busy || !current.loaded) return
        when (val result = VisitForm.validate(current.draft, today())) {
            is VisitForm.Result.Invalid -> {
                mutable.update { it.copy(errors = result.errors) }
                onInvalid(result.errors.min())
            }
            is VisitForm.Result.Valid -> {
                mutable.update { it.copy(busy = true, failed = null) }
                launchSave(onFailed = { why -> mutable.update { it.copy(busy = false, failed = why) } }) {
                    val keep = if (isNew || current.inProgress) inProgress else null
                    // Une seule transaction (AJI-92) : quitter l'écran au milieu ne laisse pas une visite sans ses notes.
                    withContext(NonCancellable) {
                        repository.together {
                            val personIds = current.people.mapNotNull { name -> persons.findOrCreate(name)?.let { name to it } }.toMap()
                            val fields = result.fields.copy(
                                partySize = current.party
                                    ?: current.tableSize.takeIf { result.fields.pricePaidCents != null && current.members.isNotEmpty() },
                                invitedBy = current.inviter?.let { it.id.ifEmpty { personIds[it.person] } }.orEmpty(),
                            )
                            val id = repository.save(route.visitId, route.restaurantId, fields, keep)
                            persons.setVisitPeople(id, personIds.values.toSet())
                            repository.giveOpinion(id, result.fields.opinion)
                            if (isNew) {
                                if (current.score != null) repository.rate(id, current.score)
                                current.criteria.forEach { (criterion, score) -> repository.rate(id, criterion, score) }
                            }
                        }
                    }
                    onSaved()
                }
            }
        }
    }
}
