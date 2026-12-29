package app.ajimi.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.BuildConfig
import app.ajimi.data.NotebookSetup
import app.ajimi.data.achievement.AchievementNotifier
import app.ajimi.data.local.MemberDao
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.notify.ChangeNotifier
import app.ajimi.data.notify.LongTimeReminders
import app.ajimi.data.notify.YearsAgoReminders
import app.ajimi.data.outing.OutingFollowUps
import app.ajimi.domain.notebook.Invitation
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val notebookConfigured: Boolean = false,
    val myName: String = "",
    val otherMembers: List<String> = emptyList(),
    val invitationLink: String? = null,
    val versionName: String = BuildConfig.VERSION_NAME,
)

internal fun settingsState(status: NotebookStatus, members: List<MemberEntity>): SettingsUiState {
    val configured = status as? NotebookStatus.Configured
    return SettingsUiState(
        notebookConfigured = configured != null,
        myName = members.firstOrNull { it.id == configured?.memberId }?.name.orEmpty(),
        otherMembers = members.filter { it.id != configured?.memberId }.map { it.name },
        invitationLink = configured?.let { Invitation(it.notebookId).link() },
    )
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    observeNotebookStatus: ObserveNotebookStatus,
    memberDao: MemberDao,
    private val setup: NotebookSetup,
    private val changeNotifier: ChangeNotifier,
    private val longTimeReminders: LongTimeReminders,
    private val yearsAgoReminders: YearsAgoReminders,
    private val achievementNotifier: AchievementNotifier,
    private val outingFollowUps: OutingFollowUps,
) : ViewModel() {

    val notifyChanges: StateFlow<Boolean> = changeNotifier.enabled
    fun setNotifyChanges(value: Boolean) = changeNotifier.setEnabled(value)

    val longTime: StateFlow<Boolean> = longTimeReminders.enabled
    fun setLongTime(value: Boolean) = longTimeReminders.setEnabled(value)

    val yearsAgo: StateFlow<Boolean> = yearsAgoReminders.enabled
    fun setYearsAgo(value: Boolean) = yearsAgoReminders.setEnabled(value)

    val followUp: StateFlow<Boolean> = outingFollowUps.enabled
    fun setFollowUp(value: Boolean) = outingFollowUps.setEnabled(value)

    val notifyAchievements: StateFlow<Boolean> = achievementNotifier.enabled
    fun setNotifyAchievements(value: Boolean) = achievementNotifier.setEnabled(value)

    val state: StateFlow<SettingsUiState> = combine(observeNotebookStatus(), memberDao.observeActive(), ::settingsState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /** @param onDone reçoit faux si le nom est invalide. */
    fun rename(name: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(setup.rename(name)) }
    }
}
