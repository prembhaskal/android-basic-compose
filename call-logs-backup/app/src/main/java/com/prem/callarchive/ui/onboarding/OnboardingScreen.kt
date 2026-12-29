package com.prem.callarchive.ui.onboarding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val account by viewModel.account.collectAsStateWithLifecycle()
    val authMessage by viewModel.authMessage.collectAsStateWithLifecycle()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var showDisclosure by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        permissionDenied = !granted
    }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        viewModel.onConsentResult(res.data)
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text("Unlimited Call History Archive", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            Text(
                "Android keeps only your recent ~500 calls. CallArchive saves your call history locally and backs it up to your personal Google Drive so you can search, add notes, and export anytime.",
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(24.dp))

            if (!hasPermission) {
                Button(
                    onClick = { showDisclosure = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Grant Call Log Access")
                }
                if (permissionDenied) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Call log access was denied. You can enable it in App Settings.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                            context.startActivity(intent)
                        }
                    ) {
                        Text("Open App Settings")
                    }
                }
            } else {
                Text("Call log permission granted.", color = MaterialTheme.colorScheme.primary)
            }

            Spacer(Modifier.height(16.dp))

            OutlinedButton(
                onClick = {
                    viewModel.authorizeDrive { pi ->
                        consentLauncher.launch(IntentSenderRequest.Builder(pi).build())
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (account != null) "Connected: $account" else "Connect Google Drive (Optional)")
            }

            if (!authMessage.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(authMessage!!, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(24.dp))

            Button(
                onClick = { viewModel.finishOnboarding(hasPermission, onFinished) },
                enabled = hasPermission,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Continue to Call History")
            }
        }
    }

    if (showDisclosure) {
        AlertDialog(
            onDismissRequest = { showDisclosure = false },
            title = { Text("Call Log Access Disclosure") },
            text = {
                Text(
                    "CallArchive reads your device call log to create an unlimited, searchable local archive and optionally back it up to your own private Google Drive appDataFolder. No data is ever sent to any third-party server."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showDisclosure = false
                    permissionLauncher.launch(Manifest.permission.READ_CALL_LOG)
                }) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisclosure = false }) {
                    Text("Not now")
                }
            }
        )
    }
}
