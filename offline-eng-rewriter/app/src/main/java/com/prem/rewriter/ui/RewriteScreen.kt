package com.prem.rewriter.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prem.rewriter.model.FeatureAvailability
import com.prem.rewriter.model.RewriteCandidate
import com.prem.rewriter.model.RewriteStyle
import com.prem.rewriter.model.RewriteUiState
import com.prem.rewriter.util.DebugLogCollector
import com.prem.rewriter.util.WordCounter
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RewriteScreen(
    viewModel: RewriteViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showDebugDialog by remember { mutableStateOf(false) }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importLocalModel(uri)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.checkFeatureStatus()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Offline English Rewriter")
                        Text(
                            text = uiState.activeEngineLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showDebugDialog = true }) {
                        Icon(
                            imageVector = Icons.Outlined.BugReport,
                            contentDescription = "Debug logs",
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        RewriteScreenContent(
            uiState = uiState,
            onDraftChanged = viewModel::onDraftChanged,
            onClearDraft = viewModel::onClearDraft,
            onPasteDraft = {
                val pasted = readClipboardText(context)
                if (pasted.isNullOrBlank()) {
                    scope.launch { snackbarHostState.showSnackbar("Clipboard is empty") }
                } else {
                    viewModel.onPasteDraft(pasted)
                }
            },
            onStyleSelected = viewModel::onStyleSelected,
            onRefreshStatus = viewModel::checkFeatureStatus,
            onDownloadFeature = viewModel::downloadFeature,
            onImportLocalModel = { modelPickerLauncher.launch(arrayOf("*/*")) },
            onRewrite = viewModel::rewrite,
            onDismissError = viewModel::dismissError,
            onCopyCandidate = { text ->
                copyToClipboard(context, text)
                scope.launch { snackbarHostState.showSnackbar("Copied to clipboard") }
            },
            onShareCandidate = { text ->
                shareText(context, text)
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        )
    }

    if (showDebugDialog) {
        DebugInfoDialog(
            engineLabel = uiState.activeEngineLabel,
            onCopy = { report ->
                copyToClipboard(context, report)
                scope.launch { snackbarHostState.showSnackbar("Debug logs copied") }
            },
            onShare = { report ->
                shareText(context, report)
            },
            onDismiss = { showDebugDialog = false },
        )
    }
}

@Composable
fun RewriteScreenContent(
    uiState: RewriteUiState,
    onDraftChanged: (String) -> Unit,
    onClearDraft: () -> Unit,
    onPasteDraft: () -> Unit,
    onStyleSelected: (RewriteStyle) -> Unit,
    onRefreshStatus: () -> Unit,
    onDownloadFeature: () -> Unit,
    onImportLocalModel: () -> Unit,
    onRewrite: () -> Unit,
    onDismissError: () -> Unit,
    onCopyCandidate: (String) -> Unit,
    onShareCandidate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OfflineStatusBanner(
            availability = uiState.featureAvailability,
            engineLabel = uiState.activeEngineLabel,
            onDownload = onDownloadFeature,
            onImportLocalModel = onImportLocalModel,
            onRefresh = onRefreshStatus,
        )

        DraftInputCard(
            draft = uiState.draft,
            wordCount = uiState.wordCount,
            isSoftWarning = uiState.isSoftWarning,
            isOverLimit = uiState.isOverLimit,
            onDraftChanged = onDraftChanged,
            onClearDraft = onClearDraft,
            onPasteDraft = onPasteDraft,
        )

        StyleSelectorRow(
            selectedStyle = uiState.selectedStyle,
            onStyleSelected = onStyleSelected,
        )

        Button(
            onClick = onRewrite,
            enabled = uiState.canRewrite,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            if (uiState.isRewriting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Rewriting...")
            } else {
                Icon(
                    imageVector = Icons.Outlined.AutoFixHigh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Rewrite")
            }
        }

        uiState.retryStatusMessage?.let { retryMsg ->
            StatusMessageCard(
                message = retryMsg,
                isError = false,
                onDismiss = null,
            )
        }

        uiState.errorMessage?.let { errorMsg ->
            StatusMessageCard(
                message = errorMsg,
                isError = true,
                onDismiss = onDismissError,
            )
        }

        if (uiState.isRewriting && uiState.streamingText.isNotBlank()) {
            StreamingPreviewCard(text = uiState.streamingText)
        }

        if (uiState.candidates.isNotEmpty()) {
            CandidatesSection(
                candidates = uiState.candidates,
                onCopy = onCopyCandidate,
                onShare = onShareCandidate,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun OfflineStatusBanner(
    availability: FeatureAvailability,
    engineLabel: String,
    onDownload: () -> Unit,
    onImportLocalModel: () -> Unit,
    onRefresh: () -> Unit,
) {
    val containerColor = when (availability) {
        FeatureAvailability.Available -> MaterialTheme.colorScheme.secondaryContainer
        FeatureAvailability.Checking,
        FeatureAvailability.Downloadable,
        is FeatureAvailability.Downloading,
        is FeatureAvailability.NeedsLocalModel,
        -> MaterialTheme.colorScheme.surfaceVariant
        is FeatureAvailability.Unavailable -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (availability) {
        FeatureAvailability.Available -> MaterialTheme.colorScheme.onSecondaryContainer
        FeatureAvailability.Checking,
        FeatureAvailability.Downloadable,
        is FeatureAvailability.Downloading,
        is FeatureAvailability.NeedsLocalModel,
        -> MaterialTheme.colorScheme.onSurfaceVariant
        is FeatureAvailability.Unavailable -> MaterialTheme.colorScheme.onErrorContainer
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                when (availability) {
                    FeatureAvailability.Checking -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = contentColor,
                        )
                        Text(
                            text = "Checking on-device model status...",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    FeatureAvailability.Available -> {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Ready offline — $engineLabel",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    FeatureAvailability.Downloadable -> {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "On-device model needs to be downloaded before offline use.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDownload) {
                            Text("Download")
                        }
                    }

                    is FeatureAvailability.Downloading -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = contentColor,
                        )
                        val progressLabel = formatDownloadProgress(
                            bytesDownloaded = availability.bytesDownloaded,
                            totalBytes = availability.totalBytes,
                        )
                        Text(
                            text = progressLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    is FeatureAvailability.NeedsLocalModel -> {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = availability.message,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = onImportLocalModel) {
                                    Text("Import .litertlm")
                                }
                                TextButton(onClick = onRefresh) {
                                    Text("Rescan")
                                }
                            }
                        }
                    }

                    is FeatureAvailability.Unavailable -> {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = availability.message,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onRefresh) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Recheck status",
                            )
                        }
                    }
                }
            }

            if (availability is FeatureAvailability.Downloading) {
                val fraction = availability.progressFraction
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun DraftInputCard(
    draft: String,
    wordCount: Int,
    isSoftWarning: Boolean,
    isOverLimit: Boolean,
    onDraftChanged: (String) -> Unit,
    onClearDraft: () -> Unit,
    onPasteDraft: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Your Draft",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row {
                    TextButton(onClick = onPasteDraft) {
                        Icon(
                            imageVector = Icons.Outlined.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Paste")
                    }
                    TextButton(
                        onClick = onClearDraft,
                        enabled = draft.isNotEmpty(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Clear,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Clear")
                    }
                }
            }

            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChanged,
                placeholder = {
                    Text("Write or paste 4–5 sentences in English...")
                },
                minLines = 5,
                maxLines = 10,
                isError = isOverLimit,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val helperText = when {
                    isOverLimit -> "Exceeds ${WordCounter.MAX_WORDS}-word limit. Trim your draft to rewrite."
                    isSoftWarning -> "Approaching ~256-token limit — shorter drafts rewrite more reliably."
                    else -> "Best for short drafts (4–5 sentences)."
                }
                val helperColor = when {
                    isOverLimit -> MaterialTheme.colorScheme.error
                    isSoftWarning -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (isSoftWarning || isOverLimit) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = helperColor,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = helperText,
                        style = MaterialTheme.typography.bodySmall,
                        color = helperColor,
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = "$wordCount / ${WordCounter.MAX_WORDS} words",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = helperColor,
                )
            }
        }
    }
}

@Composable
private fun StyleSelectorRow(
    selectedStyle: RewriteStyle,
    onStyleSelected: (RewriteStyle) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Style",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RewriteStyle.entries.forEach { style ->
                FilterChip(
                    selected = style == selectedStyle,
                    onClick = { onStyleSelected(style) },
                    label = { Text(style.label) },
                )
            }
        }
    }
}

@Composable
private fun StatusMessageCard(
    message: String,
    isError: Boolean,
    onDismiss: (() -> Unit)?,
) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            if (onDismiss != null) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Dismiss",
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamingPreviewCard(text: String) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Generating...",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun CandidatesSection(
    candidates: List<RewriteCandidate>,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val primary = candidates.first()
        ElevatedCard(
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            CandidateCardBody(
                title = "Suggested Rewrite",
                text = primary.text,
                onCopy = { onCopy(primary.text) },
                onShare = { onShare(primary.text) },
            )
        }

        val alternatives = candidates.drop(1)
        if (alternatives.isNotEmpty()) {
            Text(
                text = "Alternatives",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            alternatives.forEachIndexed { index, candidate ->
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    CandidateCardBody(
                        title = "Option ${index + 2}",
                        text = candidate.text,
                        onCopy = { onCopy(candidate.text) },
                        onShare = { onShare(candidate.text) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CandidateCardBody(
    title: String,
    text: String,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(
            horizontalArrangement = Arrangement.End,
            modifier = Modifier.fillMaxWidth(),
        ) {
            TextButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Copy")
            }
            TextButton(onClick = onShare) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Share")
            }
        }
    }
}

@Composable
private fun DebugInfoDialog(
    engineLabel: String,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf("Collecting diagnostics...") }
    var isLoading by remember { mutableStateOf(true) }

    fun reload() {
        isLoading = true
        scope.launch {
            report = DebugLogCollector.shared.collectReport(context, engineLabel)
            isLoading = false
        }
    }

    LaunchedEffect(engineLabel) {
        reload()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Debug Info")
                IconButton(onClick = { reload() }, enabled = !isLoading) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh logs",
                    )
                }
            }
        },
        text = {
            if (isLoading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Collecting device & engine logs...")
                }
            } else {
                SelectionContainer {
                    Text(
                        text = report,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = { onCopy(report) },
                    enabled = !isLoading,
                ) {
                    Text("Copy")
                }
                TextButton(
                    onClick = { onShare(report) },
                    enabled = !isLoading,
                ) {
                    Text("Share")
                }
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        },
    )
}

private fun formatDownloadProgress(bytesDownloaded: Long, totalBytes: Long?): String {
    if (totalBytes != null && totalBytes > 0L) {
        val percent = ((bytesDownloaded * 100L) / totalBytes).coerceIn(0L, 100L)
        val downloadedMb = bytesDownloaded / (1024.0 * 1024.0)
        val totalMb = totalBytes / (1024.0 * 1024.0)
        return String.format(
            Locale.US,
            "Downloading on-device model... %d%% (%.1f / %.1f MB)",
            percent,
            downloadedMb,
            totalMb,
        )
    }
    if (bytesDownloaded > 0L) {
        val downloadedMb = bytesDownloaded / (1024.0 * 1024.0)
        return String.format(Locale.US, "Downloading on-device model... %.1f MB", downloadedMb)
    }
    return "Downloading on-device model..."
}

private fun readClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return null
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Rewritten English", text))
}

private fun shareText(context: Context, text: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(sendIntent, "Share rewrite"))
}
