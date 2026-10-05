package com.bplogger.app.data.sync

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.bplogger.app.BuildConfig
import com.bplogger.app.R
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.api.services.sheets.v4.SheetsScopes
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Google authentication and authorization for the Sheets sync.
 *
 * Two separate steps, because Google split them when `GoogleSignIn` was retired:
 *
 *  - **Who** — Credential Manager returns the user's Google account. This needs an OAuth *Web*
 *    client ID ([BuildConfig.GOOGLE_WEB_CLIENT_ID]); the Android client alone is not enough.
 *  - **What** — [com.google.android.gms.auth.api.identity.AuthorizationClient] grants the
 *    Sheets scope. This one works off the Android OAuth client and, importantly, accepts a
 *    plain [Context], so the background worker can re-check it without an Activity.
 *
 * Only the account *name* is carried around afterwards: `GoogleAccountCredential` needs nothing
 * more, and it is what upgrading users already have stored from the old sign-in.
 */
object GoogleAuthManager {

    private const val TAG = "GoogleAuthManager"

    /** The Android account type every Google account uses. */
    private const val GOOGLE_ACCOUNT_TYPE = "com.google"

    private val sheetsScope = Scope(SheetsScopes.SPREADSHEETS)

    /** Outcome of the Credential Manager step. */
    sealed interface SignInResult {
        data class Success(val accountName: String) : SignInResult

        /** The user dismissed the sheet, or had no account to offer. */
        data object Cancelled : SignInResult

        /** [BuildConfig.GOOGLE_WEB_CLIENT_ID] is empty — a build-configuration problem. */
        data object NotConfigured : SignInResult

        data class Failure(val message: String) : SignInResult
    }

    /** Outcome of the Sheets authorization step. */
    sealed interface AuthorizationResult {
        data object Granted : AuthorizationResult

        /**
         * Google needs the user to approve the Sheets scope. Launch [pendingIntent] and feed
         * the result back through [authorizationResultFromIntent].
         */
        data class ConsentRequired(val pendingIntent: PendingIntent) : AuthorizationResult

        data class Failure(val message: String) : AuthorizationResult
    }

    fun isConfigured(): Boolean = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    /**
     * Shows the Google account chooser. [activityContext] must be an Activity context — the
     * Credential Manager sheet is UI.
     */
    suspend fun signIn(activityContext: Context): SignInResult {
        if (!isConfigured()) {
            Log.e(TAG, "GOOGLE_WEB_CLIENT_ID is not set; add it to local.properties")
            return SignInResult.NotConfigured
        }

        val request = GetCredentialRequest(
            listOf(GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build())
        )

        return try {
            val response = CredentialManager.create(activityContext)
                .getCredential(activityContext, request)
            val credential = response.credential
            if (credential !is CustomCredential || !credential.isGoogleIdToken()) {
                Log.e(TAG, "Unexpected credential type: ${credential.type}")
                return SignInResult.Failure(
                    activityContext.getString(R.string.sync_error_unexpected_credential)
                )
            }
            val accountName = GoogleIdTokenCredential.createFrom(credential.data).email
            if (accountName.isNullOrBlank()) {
                SignInResult.Failure(
                    activityContext.getString(R.string.sync_error_no_address)
                )
            } else {
                SignInResult.Success(accountName)
            }
        } catch (e: GetCredentialCancellationException) {
            SignInResult.Cancelled
        } catch (e: NoCredentialException) {
            SignInResult.Cancelled
        } catch (e: GetCredentialException) {
            Log.e(TAG, "Sign-in failed", e)
            SignInResult.Failure(
                e.errorMessage?.toString()
                    ?: activityContext.getString(R.string.sync_error_sign_in_generic)
            )
        }
    }

    /**
     * Requests the Sheets scope for [accountName].
     *
     * Safe to call with no UI available: if Google needs the user's consent it comes back as
     * [AuthorizationResult.ConsentRequired] rather than launching anything itself. The
     * background worker treats that as "ask the user", not as a retryable failure.
     */
    suspend fun authorizeSheets(context: Context, accountName: String): AuthorizationResult {
        val request = AuthorizationRequest.Builder()
            .setRequestedScopes(listOf(sheetsScope))
            .setAccount(Account(accountName, GOOGLE_ACCOUNT_TYPE))
            .build()

        return try {
            val result = Identity.getAuthorizationClient(context).authorize(request).awaitResult()
            val pendingIntent = result.pendingIntent
            if (result.hasResolution() && pendingIntent != null) {
                AuthorizationResult.ConsentRequired(pendingIntent)
            } else {
                AuthorizationResult.Granted
            }
        } catch (e: ApiException) {
            Log.e(TAG, "Sheets authorization failed (status ${e.statusCode})", e)
            AuthorizationResult.Failure(context.getString(R.string.sync_error_authorize))
        } catch (e: Exception) {
            Log.e(TAG, "Sheets authorization failed", e)
            AuthorizationResult.Failure(
                e.message ?: context.getString(R.string.sync_error_authorize)
            )
        }
    }

    /** Reads back the result of the consent screen launched from [AuthorizationResult.ConsentRequired]. */
    fun authorizationResultFromIntent(context: Context, data: Intent?): Boolean = try {
        data != null &&
                Identity.getAuthorizationClient(context)
                    .getAuthorizationResultFromIntent(data)
                    .grantedScopes
                    .contains(SheetsScopes.SPREADSHEETS)
    } catch (e: ApiException) {
        Log.e(TAG, "Consent screen returned an error (status ${e.statusCode})", e)
        false
    }

    /**
     * Forgets the account locally. This clears Credential Manager's "signed in" hint so the
     * next sign-in shows the chooser again; it deliberately does not revoke the Sheets grant,
     * which matches what the old `GoogleSignInClient.signOut()` did.
     */
    suspend fun signOut(context: Context) {
        try {
            CredentialManager.create(context)
                .clearCredentialState(ClearCredentialStateRequest())
        } catch (e: Exception) {
            // Nothing the user can do about it, and the stored account is cleared regardless.
            Log.w(TAG, "Could not clear the credential state", e)
        }
    }

    /**
     * Bridges a GMS [Task] to a coroutine. Small enough not to be worth pulling in
     * `kotlinx-coroutines-play-services` for the two call sites that need it.
     */
    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }

    private fun CustomCredential.isGoogleIdToken(): Boolean =
        type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL ||
                type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_SIWG_CREDENTIAL
}
