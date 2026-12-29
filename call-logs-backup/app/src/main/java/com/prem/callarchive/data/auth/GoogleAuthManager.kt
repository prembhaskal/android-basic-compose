package com.prem.callarchive.data.auth

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
class GoogleAuthManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val client: AuthorizationClient = Identity.getAuthorizationClient(context)

    private val _account = MutableStateFlow<String?>(null)
    val account: StateFlow<String?> = _account.asStateFlow()

    private val scopes = listOf(Scope(SCOPE_DRIVE_APPDATA))

    suspend fun authorizeDrive(): AuthResult = try {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(scopes)
            .build()
        val result = client.authorize(request).await()
        if (result.hasResolution()) {
            val pi = result.pendingIntent
                ?: return AuthResult.Error(IllegalStateException("Missing consent PendingIntent"))
            AuthResult.NeedsConsent(pi)
        } else {
            val token = result.accessToken
                ?: return AuthResult.Error(IllegalStateException("No access token returned"))
            _account.value = result.toGoogleSignInAccount()?.email ?: CONNECTED_LABEL
            AuthResult.Granted(token)
        }
    } catch (t: Throwable) {
        AuthResult.Error(t)
    }

    fun handleAuthorizationResult(data: Intent?): AuthResult = try {
        val result = client.getAuthorizationResultFromIntent(data)
        val token = result.accessToken
            ?: return AuthResult.Error(IllegalStateException("Authorization did not return a token"))
        _account.value = result.toGoogleSignInAccount()?.email ?: CONNECTED_LABEL
        AuthResult.Granted(token)
    } catch (t: Throwable) {
        AuthResult.Error(t)
    }

    suspend fun accessTokenOrNull(): String? = when (val res = authorizeDrive()) {
        is AuthResult.Granted -> res.token
        else -> null
    }

    suspend fun disconnect() {
        runCatching {
            val req = RevokeAccessRequest.builder()
                .setScopes(scopes)
                .build()
            client.revokeAccess(req).await()
        }
        _account.value = null
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }

    companion object {
        const val SCOPE_DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
        private const val CONNECTED_LABEL = "Google Drive connected"
    }
}
