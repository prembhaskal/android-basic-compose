package com.prem.callarchive.ui.onboarding

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.prem.callarchive.data.auth.AuthResult
import com.prem.callarchive.data.auth.GoogleAuthManager
import com.prem.callarchive.data.device.CallLogReader
import com.prem.callarchive.data.prefs.UserPreferences
import com.prem.callarchive.work.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val auth: GoogleAuthManager,
    private val reader: CallLogReader,
    private val prefs: UserPreferences,
    private val scheduler: SyncScheduler
) : ViewModel() {

    val account: StateFlow<String?> = auth.account

    private val _authMessage = MutableStateFlow<String?>(null)
    val authMessage: StateFlow<String?> = _authMessage.asStateFlow()

    fun authorizeDrive(onNeedsConsent: (android.app.PendingIntent) -> Unit) {
        viewModelScope.launch {
            when (val res = auth.authorizeDrive()) {
                is AuthResult.Granted -> _authMessage.value = "Google Drive connected"
                is AuthResult.NeedsConsent -> onNeedsConsent(res.intent)
                is AuthResult.Error -> _authMessage.value = res.t.message ?: "Drive sign-in failed"
            }
        }
    }

    fun onConsentResult(data: Intent?) {
        when (val res = auth.handleAuthorizationResult(data)) {
            is AuthResult.Granted -> _authMessage.value = "Google Drive connected"
            is AuthResult.Error -> _authMessage.value = res.t.message ?: "Drive consent failed"
            is AuthResult.NeedsConsent -> Unit
        }
    }

    fun finishOnboarding(hasCallLogPermission: Boolean, onDone: () -> Unit) {
        viewModelScope.launch {
            if (hasCallLogPermission) {
                runCatching { reader.ingest() }
            }
            scheduler.schedulePeriodic(12L)
            prefs.setOnboardingDone()
            onDone()
        }
    }
}
