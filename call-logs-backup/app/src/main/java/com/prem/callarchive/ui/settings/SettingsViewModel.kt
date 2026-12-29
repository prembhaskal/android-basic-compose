package com.prem.callarchive.ui.settings

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.prem.callarchive.data.auth.AuthResult
import com.prem.callarchive.data.auth.GoogleAuthManager
import com.prem.callarchive.data.db.CallLogDao
import com.prem.callarchive.data.db.SyncMetadataDao
import com.prem.callarchive.data.device.CallLogReader
import com.prem.callarchive.data.device.CallLogRestorer
import com.prem.callarchive.data.drive.DriveSyncManager
import com.prem.callarchive.data.drive.SyncStatus
import com.prem.callarchive.data.export.CsvExporter
import com.prem.callarchive.data.model.DateRange
import com.prem.callarchive.data.prefs.AutoSyncSettings
import com.prem.callarchive.data.prefs.UserPreferences
import com.prem.callarchive.work.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val auth: GoogleAuthManager,
    private val dao: CallLogDao,
    private val meta: SyncMetadataDao,
    private val reader: CallLogReader,
    private val restorer: CallLogRestorer,
    private val driveSync: DriveSyncManager,
    private val exporter: CsvExporter,
    private val prefs: UserPreferences,
    private val scheduler: SyncScheduler
) : ViewModel() {

    val account: StateFlow<String?> = auth.account
    val syncStatus: StateFlow<SyncStatus> = driveSync.status

    val totalCalls: StateFlow<Int> = dao.count()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val lastSyncMs: StateFlow<Long?> = meta.observe(DriveSyncManager.KEY_LAST_DRIVE_SYNC_MS)
        .map { it?.toLongOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val autoSync: StateFlow<AutoSyncSettings> = prefs.autoSync
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutoSyncSettings())

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun connectDrive(onNeedsConsent: (PendingIntent) -> Unit) {
        viewModelScope.launch {
            when (val res = auth.authorizeDrive()) {
                is AuthResult.Granted -> _message.value = "Google Drive connected"
                is AuthResult.NeedsConsent -> onNeedsConsent(res.intent)
                is AuthResult.Error -> _message.value = res.t.message ?: "Drive sign-in failed"
            }
        }
    }

    fun onConsentResult(data: Intent?) {
        when (val res = auth.handleAuthorizationResult(data)) {
            is AuthResult.Granted -> _message.value = "Google Drive connected"
            is AuthResult.Error -> _message.value = res.t.message ?: "Drive consent failed"
            is AuthResult.NeedsConsent -> Unit
        }
    }

    fun disconnectDrive() {
        viewModelScope.launch {
            auth.disconnect()
            _message.value = "Google Drive disconnected"
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            runCatching { reader.ingest() }
            val result = driveSync.sync()
            _message.value = if (result.error == null) {
                "Sync complete: pulled ${result.pulled}, pushed ${result.pushedMonths} month(s)"
            } else {
                "Sync failed: ${result.error}"
            }
        }
    }

    fun updateAutoSync(enabled: Boolean, intervalHours: Long) {
        viewModelScope.launch {
            prefs.setAutoSync(enabled, intervalHours)
            if (enabled) {
                scheduler.schedulePeriodic(intervalHours)
            } else {
                scheduler.cancelPeriodic()
            }
        }
    }

    fun exportCsv(uri: Uri) {
        viewModelScope.launch {
            val count = runCatching { exporter.export(uri, DateRange.ALL) }.getOrElse {
                _message.value = "Export failed: ${it.message}"
                return@launch
            }
            _message.value = "Exported $count calls to CSV"
        }
    }

    suspend fun countInRange(range: DateRange): Int = dao.inRange(range.fromMs, range.toMs).size

    fun restoreToPhone(range: DateRange) {
        viewModelScope.launch {
            val res = runCatching { restorer.restore(range) }.getOrElse {
                _message.value = "Restore failed: ${it.message}"
                return@launch
            }
            _message.value = "Restored ${res.inserted} calls (${res.skipped} already on phone)"
        }
    }
}
