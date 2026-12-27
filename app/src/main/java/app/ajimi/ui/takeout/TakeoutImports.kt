package app.ajimi.ui.takeout

import app.ajimi.data.takeout.TakeoutImporter
import app.ajimi.domain.takeout.ListDestination
import app.ajimi.domain.takeout.SavedList
import app.ajimi.domain.takeout.TakeoutImportPlanner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * L'import en cours, gardé hors de l'écran (AJI-132) : quitter l'écran ne le coupe pas, et y revenir montre où il en est.
 */
@Singleton
class TakeoutImports(private val importer: TakeoutImporter, dispatcher: CoroutineDispatcher) {
    @Inject constructor(importer: TakeoutImporter) : this(importer, Dispatchers.Default)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    val state = MutableStateFlow<TakeoutImportState>(TakeoutImportState.Pick())

    /** @param expected le nombre de lieux annoncé à l'écran, montré le temps de refaire le plan. */
    fun start(lists: List<Pair<SavedList, ListDestination>>, answers: Map<String, Boolean>, expected: Int) {
        if (state.value is TakeoutImportState.Importing) return
        // Tout de suite : un second appui, ou un départ immédiat, trouve l'import déjà commencé.
        state.value = TakeoutImportState.Importing(0, expected)
        scope.launch {
            state.value = runCatching {
                // On repart du carnet tel qu'il est maintenant : l'autre téléphone a pu ajouter des restos entre-temps.
                val plan = TakeoutImportPlanner.plan(lists, importer.notebook(), answers)
                importer.apply(plan) { done, total -> state.value = TakeoutImportState.Importing(done, total) }
                plan
            }.fold({ TakeoutImportState.Done(it) }, { TakeoutImportState.Failed })
        }
    }

    /** L'écran se ferme : ce qu'il montrait est oublié, sauf un import en cours. */
    fun leave() {
        if (state.value !is TakeoutImportState.Importing) state.value = TakeoutImportState.Pick()
    }
}
