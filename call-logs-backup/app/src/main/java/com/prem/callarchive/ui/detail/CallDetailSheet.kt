package com.prem.callarchive.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallDetailSheet(
    callId: Long,
    isPossibleDuplicate: Boolean = false,
    onDismiss: () -> Unit,
    viewModel: CallDetailViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val call by viewModel.call.collectAsStateWithLifecycle()

    LaunchedEffect(callId) {
        viewModel.load(callId)
    }

    var noteText by remember(call?.id) { mutableStateOf(call?.userNote.orEmpty()) }
    var tagsText by remember(call?.id) { mutableStateOf(call?.tags.orEmpty()) }

    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("EEE, MMM d yyyy · h:mm a").withZone(ZoneId.systemDefault())
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        val current = call
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            if (current == null) {
                Text("Loading…")
            } else {
                Text(
                    text = current.contactName ?: current.phoneNumber.ifBlank { "Private / Unknown" },
                    style = MaterialTheme.typography.titleLarge
                )
                if (!current.contactName.isNullOrBlank() && current.phoneNumber.isNotBlank()) {
                    Text(current.phoneNumber, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${timeFormatter.format(Instant.ofEpochMilli(current.timestampMs))} · ${current.durationSec}s",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!current.simSlot.isNullOrBlank()) {
                    Text(
                        text = "SIM: ${current.simSlot}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isPossibleDuplicate) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Possible duplicate — this same call may also be saved under a similar entry.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Note") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = tagsText,
                    onValueChange = { tagsText = it },
                    label = { Text("Tags (comma-separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (current.phoneNumber.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val dial = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${current.phoneNumber}"))
                                context.startActivity(dial)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Call Back")
                        }
                    }
                    Button(
                        onClick = {
                            val tags = tagsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                            viewModel.save(noteText, tags, onSaved = onDismiss)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save")
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
