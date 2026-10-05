package com.bplogger.app.ui.sync

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bplogger.app.R
import com.bplogger.app.data.repository.BpRepository
import com.bplogger.app.data.repository.SettingsRepository
import com.bplogger.app.data.sync.GoogleAuthManager
import com.bplogger.app.data.sync.GoogleSheetsManager
import com.bplogger.app.data.sync.SyncStatusManager
import com.google.api.client.googleapis.extensions.android.gms.auth.UserRecoverableAuthIOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

sealed class SyncStatus {
    object Idle : SyncStatus()
    data class Syncing(val message: String) : SyncStatus()
    data class Success(val message: String) : SyncStatus()
    data class Error(val message: String) : SyncStatus()
}

class SyncViewModel(
    /** Application context — held only to resolve user-facing strings. */
    private val appContext: Context,
    private val bpRepository: BpRepository,
    private val settingsRepository: SettingsRepository,
    private val googleSheetsManager: GoogleSheetsManager
) : ViewModel() {

    val settings = settingsRepository.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null
    )

    private val _syncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus

    private val syncStatusManager = SyncStatusManager(
        bpRepository, settingsRepository, googleSheetsManager
    )

    /**
     * The signed-in Google address, or null. This is read straight from settings, so an account
     * saved by the old GoogleSignIn flow carries over across the upgrade without a new sign-in.
     */
    val googleAccount: StateFlow<String?> = settingsRepository.settings
        .map { it.googleAccountEmail }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Set when only the user can restore Sheets access — see [SettingsRepository]. */
    val needsReauth: StateFlow<Boolean> = settingsRepository.settings
        .map { it.syncNeedsReauth }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** Non-null while a Google consent screen is waiting to be launched. */
    private val _consentRequest = MutableStateFlow<PendingIntent?>(null)
    val consentRequest: StateFlow<PendingIntent?> = _consentRequest

    /**
     * Signs in and authorizes Sheets in one go. [activityContext] must be an Activity context:
     * both steps can show UI.
     */
    fun signIn(activityContext: Context) {
        viewModelScope.launch {
            when (val result = GoogleAuthManager.signIn(activityContext)) {
                is GoogleAuthManager.SignInResult.Success ->
                    authorize(activityContext, result.accountName)

                GoogleAuthManager.SignInResult.Cancelled -> Unit

                GoogleAuthManager.SignInResult.NotConfigured ->
                    _syncStatus.value =
                        SyncStatus.Error(appContext.getString(R.string.sync_error_not_configured))

                is GoogleAuthManager.SignInResult.Failure ->
                    _syncStatus.value = SyncStatus.Error(result.message)
            }
        }
    }

    private suspend fun authorize(context: Context, accountName: String) {
        when (val auth = GoogleAuthManager.authorizeSheets(context, accountName)) {
            is GoogleAuthManager.AuthorizationResult.Granted -> onAuthorized(accountName)

            is GoogleAuthManager.AuthorizationResult.ConsentRequired -> {
                pendingAccountName = accountName
                _consentRequest.value = auth.pendingIntent
            }

            is GoogleAuthManager.AuthorizationResult.Failure ->
                _syncStatus.value = SyncStatus.Error(auth.message)
        }
    }

    /** The account waiting on the consent screen launched from [consentRequest]. */
    private var pendingAccountName: String? = null

    fun onConsentLaunched() {
        _consentRequest.value = null
    }

    fun onConsentResult(context: Context, data: Intent?) {
        val accountName = pendingAccountName ?: return
        pendingAccountName = null
        viewModelScope.launch {
            if (GoogleAuthManager.authorizationResultFromIntent(context, data)) {
                onAuthorized(accountName)
            } else {
                _syncStatus.value =
                    SyncStatus.Error(appContext.getString(R.string.sync_error_scope_denied))
            }
        }
    }

    private suspend fun onAuthorized(accountName: String) {
        settingsRepository.updateGoogleAccount(accountName, settings.value?.googleSpreadsheetId)
        settingsRepository.updateSyncNeedsReauth(false)
        _syncStatus.value = SyncStatus.Idle
    }

    fun signOut(context: Context) {
        viewModelScope.launch {
            GoogleAuthManager.signOut(context)
            settingsRepository.updateGoogleAccount(null, null)
            settingsRepository.updateSyncNeedsReauth(false)
            _syncStatus.value = SyncStatus.Idle
        }
    }

    fun manualSync() {
        val accountName = googleAccount.value
        if (accountName.isNullOrBlank()) {
            _syncStatus.value =
                SyncStatus.Error(appContext.getString(R.string.sync_error_sign_in_first))
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            if (syncStatusManager.isSyncInProgress()) {
                _syncStatus.value =
                    SyncStatus.Syncing(appContext.getString(R.string.sync_status_in_progress))
                return@launch
            }

            _syncStatus.value =
                SyncStatus.Syncing(appContext.getString(R.string.sync_status_starting))

            try {
                syncStatusManager.startInlineSync(accountName) { message ->
                    _syncStatus.value = SyncStatus.Syncing(message)
                }
                settingsRepository.updateSyncNeedsReauth(false)
                _syncStatus.value =
                    SyncStatus.Success(appContext.getString(R.string.sync_status_complete))
            } catch (e: UserRecoverableAuthIOException) {
                settingsRepository.updateSyncNeedsReauth(true)
                _syncStatus.value =
                    SyncStatus.Error(appContext.getString(R.string.sync_error_expired))
            } catch (e: Exception) {
                _syncStatus.value = SyncStatus.Error(
                    appContext.getString(R.string.sync_error_failed, e.message.orEmpty())
                )
            }
        }
    }

    fun restoreFromSheet() {
        val accountName = googleAccount.value
        if (accountName.isNullOrBlank()) {
            _syncStatus.value =
                SyncStatus.Error(appContext.getString(R.string.sync_error_sign_in_first))
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            _syncStatus.value =
                SyncStatus.Syncing(appContext.getString(R.string.sync_status_restoring))
            try {
                val (newCount, skippedCount) = syncStatusManager.restoreFromSheet(accountName) { message ->
                    _syncStatus.value = SyncStatus.Syncing(message)
                }
                _syncStatus.value = SyncStatus.Success(
                    appContext.resources.getQuantityString(
                        R.plurals.sync_restore_result, newCount, newCount, skippedCount
                    )
                )
            } catch (e: UserRecoverableAuthIOException) {
                settingsRepository.updateSyncNeedsReauth(true)
                _syncStatus.value =
                    SyncStatus.Error(appContext.getString(R.string.sync_error_expired))
            } catch (e: Exception) {
                _syncStatus.value = SyncStatus.Error(
                    appContext.getString(R.string.sync_error_restore_failed, e.message.orEmpty())
                )
            }
        }
    }

    fun clearStatus() {
        _syncStatus.value = SyncStatus.Idle
    }
}
