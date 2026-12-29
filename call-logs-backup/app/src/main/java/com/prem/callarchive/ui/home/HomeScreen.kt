package com.prem.callarchive.ui.home

import android.provider.CallLog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.prem.callarchive.data.db.CallLogEntity
import com.prem.callarchive.data.model.CallFilter
import com.prem.callarchive.ui.detail.CallDetailSheet
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val duplicateIds by viewModel.possibleDuplicateIds.collectAsStateWithLifecycle()
    val lazyItems = viewModel.items.collectAsLazyPagingItems()
    var selectedCallId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refreshFromDevice()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Call Archive") },
                actions = {
                    TextButton(onClick = { viewModel.refreshFromDevice() }) {
                        Text("Refresh")
                    }
                    TextButton(onClick = onOpenSettings) {
                        Text("Settings")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::onQuery,
                placeholder = { Text("Search name, number, notes, tags…") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (chip in CallFilter.entries) {
                    FilterChip(
                        selected = filter == chip,
                        onClick = { viewModel.onFilter(chip) },
                        label = { Text(chip.label()) }
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(
                    count = lazyItems.itemCount,
                    key = { idx ->
                        when (val item = lazyItems.peek(idx)) {
                            is HomeItem.Header -> "h_${item.label}_$idx"
                            is HomeItem.Entry -> "c_${item.call.id}"
                            null -> "p_$idx"
                        }
                    }
                ) { idx ->
                    when (val item = lazyItems[idx]) {
                        is HomeItem.Header -> DateHeaderRow(item.label)
                        is HomeItem.Entry -> CallLogRow(
                            call = item.call,
                            isPossibleDuplicate = item.call.id in duplicateIds,
                            onClick = { selectedCallId = item.call.id }
                        )
                        null -> Unit
                    }
                }
            }
        }
    }

    selectedCallId?.let { id ->
        CallDetailSheet(
            callId = id,
            isPossibleDuplicate = id in duplicateIds,
            onDismiss = { selectedCallId = null }
        )
    }
}

@Composable
private fun DateHeaderRow(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
private fun CallLogRow(call: CallLogEntity, isPossibleDuplicate: Boolean, onClick: () -> Unit) {
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("MMM d, h:mm a").withZone(ZoneId.systemDefault())
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = call.contactName ?: call.phoneNumber.ifBlank { "Private / Unknown" },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = callTypeLabel(call.callType),
                style = MaterialTheme.typography.labelMedium,
                color = if (call.callType == CallLog.Calls.MISSED_TYPE) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = buildString {
                    append(timeFormatter.format(Instant.ofEpochMilli(call.timestampMs)))
                    append(" · ")
                    append(formatDuration(call.durationSec))
                    if (!call.simSlot.isNullOrBlank()) append(" · SIM")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val hasNote = !call.userNote.isNullOrBlank() || !call.tags.isNullOrBlank()
            if (hasNote || isPossibleDuplicate) {
                Text(
                    text = when {
                        hasNote && isPossibleDuplicate -> "Has note · Possible duplicate"
                        isPossibleDuplicate -> "Possible duplicate"
                        else -> "Has note"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
    HorizontalDivider()
}

private fun CallFilter.label(): String = when (this) {
    CallFilter.ALL -> "All"
    CallFilter.MISSED -> "Missed"
    CallFilter.INCOMING -> "Incoming"
    CallFilter.OUTGOING -> "Outgoing"
    CallFilter.HAS_NOTES -> "Has Notes"
}

private fun callTypeLabel(type: Int): String = when (type) {
    CallLog.Calls.INCOMING_TYPE -> "Incoming"
    CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
    CallLog.Calls.MISSED_TYPE -> "Missed"
    CallLog.Calls.REJECTED_TYPE -> "Rejected"
    else -> "Call"
}

private fun formatDuration(sec: Long): String {
    if (sec <= 0L) return "0s"
    val m = sec / 60
    val s = sec % 60
    return if (m > 0) "${m}m ${s}s" else "${s}s"
}
