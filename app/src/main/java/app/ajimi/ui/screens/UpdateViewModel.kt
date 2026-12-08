package app.ajimi.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.update.ApkInstaller
import app.ajimi.update.CheckResult
import app.ajimi.update.DownloadResult
import app.ajimi.update.InstallEvents
import app.ajimi.update.InstallStatus
import app.ajimi.update.UpdateChecker
import app.ajimi.update.UpdateManifest
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Named

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val manifest: UpdateManifest) : UpdateUiState
    data object NeedsPermission : UpdateUiState
    data class Downloading(val progress: Float) : UpdateUiState
    data object WaitingForUser : UpdateUiState
    data class Error(val reason: UpdateError) : UpdateUiState
}

enum class UpdateError { NETWORK, INVALID_MANIFEST, CHECKSUM, INSTALL }

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val checker: UpdateChecker,
    private val installer: ApkInstaller,
    @param:Named("updateDir") private val updateDir: File,
) : ViewModel() {

    private val mutable = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = mutable.asStateFlow()

    init {
        viewModelScope.launch {
            InstallEvents.status.collect { status ->
                when (status) {
                    InstallStatus.WaitingForUser -> mutable.value = UpdateUiState.WaitingForUser
                    is InstallStatus.Failed -> mutable.value = UpdateUiState.Error(UpdateError.INSTALL)
                    InstallStatus.Idle -> Unit
                }
            }
        }
    }

    fun check() {
        if (mutable.value is UpdateUiState.Checking || mutable.value is UpdateUiState.Downloading) return
        mutable.value = UpdateUiState.Checking
        viewModelScope.launch {
            mutable.value = when (val result = checker.check()) {
                CheckResult.UpToDate -> UpdateUiState.UpToDate
                is CheckResult.Available -> UpdateUiState.Available(result.manifest)
                CheckResult.NetworkError -> UpdateUiState.Error(UpdateError.NETWORK)
                CheckResult.InvalidManifest -> UpdateUiState.Error(UpdateError.INVALID_MANIFEST)
            }
        }
    }

    fun permissionIntent() = installer.permissionSettingsIntent()

    fun install(manifest: UpdateManifest) {
        if (!installer.canInstall()) {
            mutable.value = UpdateUiState.NeedsPermission
            return
        }
        mutable.value = UpdateUiState.Downloading(0f)
        viewModelScope.launch {
            val apk = File(updateDir, "ajimi-${manifest.version}.apk")
            when (val result = checker.download(manifest, apk) { mutable.value = UpdateUiState.Downloading(it) }) {
                DownloadResult.NetworkError -> mutable.value = UpdateUiState.Error(UpdateError.NETWORK)
                DownloadResult.ChecksumMismatch -> mutable.value = UpdateUiState.Error(UpdateError.CHECKSUM)
                is DownloadResult.Verified -> runCatching { installer.install(result.apk) }
                    .onFailure { mutable.value = UpdateUiState.Error(UpdateError.INSTALL) }
            }
        }
    }
}
