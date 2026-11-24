package com.bplogger.app.update

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UpdateDialog {
    data class Available(val info: VersionInfo) : UpdateDialog
}

data class UpdateUiState(
    val dialog: UpdateDialog? = null,
    val checking: Boolean = false,
    /** Result of the last manual check, shown on the Profile card. */
    val manualResult: ManualResult? = null
)

enum class ManualResult { UpToDate, Failed }

/** Owned by MainActivity. The download itself runs in [UpdateService]; its progress is in [UpdateState]. */
class UpdateViewModel(
    private val app: Context,
    private val checker: UpdateChecker = UpdateChecker(app)
) : ViewModel() {

    class Factory(private val app: Context) : androidx.lifecycle.ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = UpdateViewModel(app.applicationContext) as T
    }

    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    val download: StateFlow<UpdateSnapshot> = UpdateState.state
    val autoCheck: StateFlow<Boolean> = checker.autoCheckEnabled

    val installedVersionName: String get() = checker.installedVersionName()
    val installedVersionCode: Long get() = checker.installedVersionCode()

    /** On start: throttled to once every 10 minutes, silent on any error. */
    fun autoCheck() = check(manual = false)

    fun manualCheck() = check(manual = true)

    private fun check(manual: Boolean) {
        if (_state.value.checking || _state.value.dialog != null) return
        viewModelScope.launch {
            // Downloading: its dialog / card already show it. Waiting to install: restoreReadyState and
            // the finished download raise the "Update ready" dialog themselves, once per process, with no network.
            val phase = UpdateState.state.value.phase
            if (phase == UpdatePhase.DOWNLOADING) return@launch
            if (!manual) {
                if (phase == UpdatePhase.READY) return@launch
                if (!checker.autoCheckEnabled.value || !checker.shouldAutoCheck()) return@launch
            }
            _state.update { it.copy(checking = true, manualResult = null) }
            val info = checker.fetch()
            if (info == null) {
                _state.update { it.copy(checking = false, manualResult = if (manual) ManualResult.Failed else null) }
                return@launch
            }
            val installed = checker.installedVersionCode().toInt()
            val ready = withContext(Dispatchers.IO) { UpdateFiles.verifiedReady(app) }
            when (UpdateLogic.decide(info.versionCode, installed, ready?.versionCode)) {
                UpdateAction.NONE ->
                    _state.update { it.copy(checking = false, manualResult = if (manual) ManualResult.UpToDate else null) }
                UpdateAction.OFFER_DOWNLOAD ->
                    _state.update { it.copy(checking = false, dialog = UpdateDialog.Available(info)) }
                UpdateAction.OFFER_INSTALL -> {
                    UpdateState.ready(ready ?: info)
                    _state.update { it.copy(checking = false) }
                }
                UpdateAction.DISCARD_READY_THEN_OFFER_DOWNLOAD -> {
                    withContext(Dispatchers.IO) {
                        UpdateFiles.clearReady(app)
                        UpdateFiles.cleanApks(app, keepCode = null)
                    }
                    UpdateState.cancelled()
                    _state.update { it.copy(checking = false, dialog = UpdateDialog.Available(info)) }
                }
            }
        }
    }

    fun later() = _state.update { it.copy(dialog = null) }

    /** Closes the dialog and starts the background download. */
    fun startUpdate(info: VersionInfo) {
        _state.update { it.copy(dialog = null) }
        UpdateService.start(app, info)
    }

    fun retry() {
        UpdateState.state.value.info?.let { UpdateService.start(app, it) }
    }

    fun cancelDownload() = UpdateService.cancel(app)

    /** Install update on the Profile card: goes through the "Installing update…" dialog. */
    fun install() = UpdateInstaller.beginInstall(app)

    fun setAutoCheck(enabled: Boolean) = checker.setAutoCheck(enabled)

    fun dismissManualResult() = _state.update { it.copy(manualResult = null) }
}
