package com.prem.callarchive.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prem.callarchive.data.drive.SyncStatus
import com.prem.callarchive.data.model.DateRange
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class RestorePreset(val label: String) {
    LAST_30("Last 30 days"),
    LAST_90("Last 90 days"),
    ALL("All archived")
}

private enum class RestoreStep { NONE, PICK_RANGE, CONFIRM_1, CONFIRM_2 }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val account by viewModel.account.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()
    val totalCalls by viewModel.totalCalls.collectAsStateWithLifecycle()
    val lastSyncMs by viewModel.lastSyncMs.collectAsStateWithLifecycle()
    val autoSync by viewModel.autoSync.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var restoreStep by remember { mutableStateOf(RestoreStep.NONE) }
    var selectedPreset by remember { mutableStateOf(RestorePreset.LAST_30) }
    var pendingRange by remember { mutableStateOf(DateRange.last(30)) }
    var pendingCount by remember { mutableIntStateOf(0) }
    var confirmWord by remember { mutableStateOf("") }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res -> viewModel.onConsentResult(res.data) }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> if (uri != null) viewModel.exportCsv(uri) }

    val writePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.restoreToPhone(pendingRange)
    }

    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a").withZone(ZoneId.systemDefault())
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("Back") }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Google Drive Sync", style = MaterialTheme.typography.titleMedium)
            Text("Total archived calls: $totalCalls", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "Last synced: ${lastSyncMs?.let { timeFormatter.format(Instant.ofEpochMilli(it)) } ?: "Never"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (syncStatus is SyncStatus.Running) {
                Text("Syncing…", color = MaterialTheme.colorScheme.primary)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (account == null) {
                    Button(onClick = {
                        viewModel.connectDrive { pi ->
                            consentLauncher.launch(IntentSenderRequest.Builder(pi).build())
                        }
                    }) { Text("Connect Drive") }
                } else {
                    OutlinedButton(onClick = viewModel::disconnectDrive) { Text("Disconnect") }
                    Button(onClick = viewModel::syncNow) { Text("Sync Now") }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Auto-sync in background", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = autoSync.enabled,
                    onCheckedChange = { viewModel.updateAutoSync(it, autoSync.intervalHours) }
                )
            }

            if (autoSync.enabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (hours in listOf(6L, 12L, 24L)) {
                        FilterChip(
                            selected = autoSync.intervalHours == hours,
                            onClick = { viewModel.updateAutoSync(true, hours) },
                            label = { Text("Every ${hours}h") }
                        )
                    }
                }
            }

            HorizontalDivider()

            Text("Export", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                onClick = { csvLauncher.launch("call-archive.csv") },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Export All Calls to CSV")
            }

            HorizontalDivider()

            Text("Restore to Phone", style = MaterialTheme.typography.titleMedium)
            Text(
                "Writes archived calls back to Android's native dialer. Android caps its call log at ~500 recent entries, so older restored calls may be trimmed by the system.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = {
                    selectedPreset = RestorePreset.LAST_30
                    restoreStep = RestoreStep.PICK_RANGE
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Restore to Phone…")
            }

            if (!message.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(message!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }

    when (restoreStep) {
        RestoreStep.NONE -> Unit
        RestoreStep.PICK_RANGE -> {
            AlertDialog(
                onDismissRequest = { restoreStep = RestoreStep.NONE },
                title = { Text("Select Date Range") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (preset in RestorePreset.entries) {
                            FilterChip(
                                selected = selectedPreset == preset,
                                onClick = { selectedPreset = preset },
                                label = { Text(preset.label) }
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val range = when (selectedPreset) {
                            RestorePreset.LAST_30 -> DateRange.last(30)
                            RestorePreset.LAST_90 -> DateRange.last(90)
                            RestorePreset.ALL -> DateRange.ALL
                        }
                        pendingRange = range
                        scope.launch {
                            pendingCount = viewModel.countInRange(range)
                            restoreStep = RestoreStep.CONFIRM_1
                        }
                    }) { Text("Next") }
                },
                dismissButton = {
                    TextButton(onClick = { restoreStep = RestoreStep.NONE }) { Text("Cancel") }
                }
            )
        }
        RestoreStep.CONFIRM_1 -> {
            AlertDialog(
                onDismissRequest = { restoreStep = RestoreStep.NONE },
                title = { Text("Confirm Restore") },
                text = {
                    Text(
                        "You are about to write $pendingCount call(s) (${selectedPreset.label}) to your phone's call log. Existing entries will be skipped. Note: Android trims its native call log to ~500 recent rows."
                    )
                },
                confirmButton = {
                    Button(
                        enabled = pendingCount > 0,
                        onClick = {
                            confirmWord = ""
                            restoreStep = RestoreStep.CONFIRM_2
                        }
                    ) { Text("Continue") }
                },
                dismissButton = {
                    TextButton(onClick = { restoreStep = RestoreStep.NONE }) { Text("Cancel") }
                }
            )
        }
        RestoreStep.CONFIRM_2 -> {
            AlertDialog(
                onDismissRequest = { restoreStep = RestoreStep.NONE },
                title = { Text("Final Confirmation") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Type Restore below to write $pendingCount call(s) to your phone's call history.")
                        OutlinedTextField(
                            value = confirmWord,
                            onValueChange = { confirmWord = it },
                            placeholder = { Text("Restore") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = confirmWord.trim() == "Restore",
                        onClick = {
                            restoreStep = RestoreStep.NONE
                            writePermissionLauncher.launch(Manifest.permission.WRITE_CALL_LOG)
                        }
                    ) { Text("Restore Now") }
                },
                dismissButton = {
                    TextButton(onClick = { restoreStep = RestoreStep.NONE }) { Text("Cancel") }
                }
            )
        }
    }
}
