package app.ajimi.ui.achievement

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.ajimi.R
import app.ajimi.data.achievement.AchievementRepository
import app.ajimi.data.achievement.NotebookProgress
import app.ajimi.domain.achievement.Progress
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class AchievementsViewModel @Inject constructor(repository: AchievementRepository) : ViewModel() {
    val state: StateFlow<NotebookProgress?> = repository.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** Les succès obtenus et à venir, pour le carnet ou pour un membre. */
@Composable
fun AchievementsScreen(viewModel: AchievementsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val current = state ?: return
    // Id du membre choisi ; `null` : le carnet.
    var memberId by rememberSaveable { mutableStateOf<String?>(null) }
    val members = listOfNotNull(current.me) + current.others
    val progress = members.firstOrNull { it.id == memberId }?.progress ?: current.notebook
    val obtained = progress.filter { it.obtained.isNotEmpty() }
    val upcoming = progress.filter { it.next != null }.sortedByDescending { it.value.toFloat() / it.next!! }

    Column {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = members.none { it.id == memberId },
                onClick = { memberId = null },
                label = { Text(stringResource(R.string.achievements_notebook)) },
            )
            members.forEach { member ->
                FilterChip(
                    selected = member.id == memberId,
                    onClick = { memberId = member.id },
                    label = { Text(if (member.id == current.me?.id) stringResource(R.string.settings_you) else member.name) },
                )
            }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            header("obtained") {
                stringResource(
                    R.string.achievements_obtained,
                    progress.sumOf {
                        it.obtained.size
                    },
                    progress.sumOf { it.trophy.levels.size },
                )
            }
            if (obtained.isEmpty()) {
                item("none") { Text(stringResource(R.string.achievements_none), Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            }
            items(obtained, key = { "obtained-${it.trophy.name}" }) { ObtainedRow(it) }
            if (upcoming.isNotEmpty()) header("upcoming") { stringResource(R.string.achievements_upcoming) }
            items(upcoming, key = { "upcoming-${it.trophy.name}" }) { UpcomingRow(it) }
        }
    }
}

private fun LazyListScope.header(key: String, text: @Composable () -> String) = item(key) {
    Text(text(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
}

/** Une famille et son plus haut palier atteint. */
@Composable
private fun ObtainedRow(progress: Progress) {
    val trophy = progress.trophy
    ListItem(
        leadingContent = { TrophyIcon(trophy.icon) },
        supportingContent = { Text(trophy.goal(LocalResources.current, progress.obtained.last())) },
        trailingContent = {
            Text(
                stringResource(R.string.achievements_level, progress.obtained.size, trophy.levels.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        },
    ) { Text(stringResource(trophy.titleRes)) }
}

/** Le prochain palier d'une famille, et le chemin parcouru. */
@Composable
private fun UpcomingRow(progress: Progress) {
    val trophy = progress.trophy
    val next = progress.next ?: return
    ListItem(
        leadingContent = { TrophyIcon(trophy.icon, Modifier.alpha(0.4f)) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(trophy.goal(LocalResources.current, next))
                LinearProgressIndicator(
                    progress = { progress.value.toFloat() / next },
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                )
            }
        },
        trailingContent = { Text(stringResource(R.string.achievements_progress, progress.value, next)) },
    ) { Text(stringResource(trophy.titleRes)) }
}

/** Décorative : le titre dit déjà de quel succès il s'agit. */
@Composable
private fun TrophyIcon(icon: String, modifier: Modifier = Modifier) {
    Text(icon, style = MaterialTheme.typography.headlineMedium, modifier = modifier.clearAndSetSemantics {})
}
