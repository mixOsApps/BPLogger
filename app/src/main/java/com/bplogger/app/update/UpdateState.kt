package com.bplogger.app.update

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class UpdatePhase { IDLE, DOWNLOADING, READY, FAILED }

data class UpdateSnapshot(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val info: VersionInfo? = null,
    val done: Long = 0,
    val total: Long = 0,
    val message: String = "",
)

/**
 * Progress of the app update, kept outside any screen: the download runs in [UpdateService] (so it
 * carries on in the background) and the screens (the dialogs in UpdateDialogs, the Profile card)
 * just observe this.
 */
object UpdateState {
    private val _state = MutableStateFlow(UpdateSnapshot())
    val state: StateFlow<UpdateSnapshot> = _state

    private val _progressHidden = MutableStateFlow(false)

    /** The owner pressed Background: the progress dialog stays hidden for the rest of this download. */
    val progressHidden: StateFlow<Boolean> = _progressHidden

    private val _readyPromptShown = MutableStateFlow(false)

    /** True once the "Update ready" dialog was answered in this process; a tap on the Ready notification clears it. */
    val readyPromptShown: StateFlow<Boolean> = _readyPromptShown

    private val _installing = MutableStateFlow(false)

    /** The "Installing update…" dialog is up (from the Install tap until the installer answers). */
    val installing: StateFlow<Boolean> = _installing

    private val _installError = MutableStateFlow(false)

    /** The install could not start or failed: the "Install failed" dialog (Retry / Close). */
    val installError: StateFlow<Boolean> = _installError

    /** How many of our screens are on show; the ready prompt becomes a notification when none is. */
    private val _visibleScreens = MutableStateFlow(0)

    /** Observable form of [visibleScreens]: the dialogs only compose while a screen is on show. */
    val visibleScreensFlow: StateFlow<Int> = _visibleScreens

    var visibleScreens: Int
        get() = _visibleScreens.value
        set(value) { _visibleScreens.value = value }

    fun started(info: VersionInfo) {
        _progressHidden.value = false
        _installError.value = false
        _state.value = UpdateSnapshot(UpdatePhase.DOWNLOADING, info)
    }

    fun progress(done: Long, total: Long) {
        _state.value = _state.value.copy(done = done, total = total)
    }

    /** A finished, verified APK is on disk. [prompt] true = show the "Update ready" dialog again. */
    fun ready(info: VersionInfo, prompt: Boolean = true) {
        if (prompt) _readyPromptShown.value = false
        _state.value = _state.value.copy(phase = UpdatePhase.READY, info = info, message = "")
    }

    fun failed(text: String) {
        _state.value = _state.value.copy(phase = UpdatePhase.FAILED, message = text)
    }

    /** Back to idle; the .part (if any) stays on disk so a later Update of the same version resumes it. */
    fun cancelled() {
        _state.value = _state.value.copy(phase = UpdatePhase.IDLE)
    }

    fun setProgressHidden(hidden: Boolean) { _progressHidden.value = hidden }
    fun setReadyPromptShown(shown: Boolean) { _readyPromptShown.value = shown }
    fun setInstalling(on: Boolean) { _installing.value = on }
    fun setInstallError(on: Boolean) { _installError.value = on }
}
