package com.prem.callarchive.data.auth

import android.app.PendingIntent

sealed interface AuthResult {
    data class Granted(val token: String) : AuthResult
    data class NeedsConsent(val intent: PendingIntent) : AuthResult
    data class Error(val t: Throwable) : AuthResult
}
