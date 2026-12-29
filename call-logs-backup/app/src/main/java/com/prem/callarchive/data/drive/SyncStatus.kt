package com.prem.callarchive.data.drive

sealed interface SyncStatus {
    data object Idle : SyncStatus
    data object Running : SyncStatus
    data class Success(val atMs: Long) : SyncStatus
    data class Error(val msg: String) : SyncStatus
    data object NotSignedIn : SyncStatus
}

data class SyncResult(
    val pulled: Int,
    val pushedMonths: Int,
    val error: String? = null
)
