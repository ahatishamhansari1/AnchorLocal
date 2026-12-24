package com.anchorlocal.ui.models

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anchorlocal.data.RamFitRating
import com.anchorlocal.llm.DownloadState
import com.anchorlocal.llm.ModelRole
import com.anchorlocal.llm.Sha256Verifier
import com.anchorlocal.ui.components.formatBytes
import com.anchorlocal.ui.theme.AnchorAmber
import com.anchorlocal.ui.theme.AnchorGreen
import com.anchorlocal.ui.theme.AnchorRed

@Composable
fun ModelHubScreen(
    viewModel: ModelHubViewModel,
    onLoadedChatModel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val modelState by viewModel.modelState.collectAsStateWithLifecycle()
    val strictOffline by viewModel.strictOfflineEnabled.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var selectedImportRole by remember { mutableStateOf(ModelRole.CHAT) }

    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri
            selectedImportRole = ModelRole.CHAT
        }
    }

    pendingImportUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text("Import Local GGUF") },
            text = {
                Column {
                    Text(
                        "Choose how AnchorLocal should classify this model. Only one model is kept in RAM at a time.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    RoleOptionRow(
                        label = "Chat LLM (text generation)",
                        selected = selectedImportRole == ModelRole.CHAT,
                        onClick = { selectedImportRole = ModelRole.CHAT },
                    )
                    RoleOptionRow(
                        label = "Embedding model (Phase 3 RAG)",
                        selected = selectedImportRole == ModelRole.EMBEDDING,
                        onClick = { selectedImportRole = ModelRole.EMBEDDING },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.importLocalGguf(context.contentResolver, uri, selectedImportRole)
                        pendingImportUri = null
                    },
                ) {
                    Text("Import & Verify")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportUri = null }) { Text("Cancel") }
            },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Model Hub", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Curated GGUFs verified with SHA-256 or local import.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = { openDocLauncher.launch(arrayOf("*/*")) },
                    enabled = !uiState.isImporting,
                ) {
                    if (uiState.isImporting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Import .gguf")
                }
            }
        }

        if (strictOffline) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AnchorGreen.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "Strict Offline Mode is active. Outbound downloads are blocked.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::disableStrictOffline) {
                            Text("Allow DL")
                        }
                    }
                }
            }
        }

        uiState.bannerMessage?.let { msg ->
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (uiState.bannerIsError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (uiState.bannerIsError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = if (uiState.bannerIsError) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (uiState.bannerIsError) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = viewModel::clearBanner) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss")
                        }
                    }
                }
            }
        }

        items(uiState.models, key = { it.spec.id }) { card ->
            ModelCard(
                card = card,
                isTransitioning = modelState.isTransitioning,
                strictOffline = strictOffline,
                onDownload = { viewModel.startOrResumeDownload(card.spec) },
                onPause = { viewModel.pauseDownload(card.spec) },
                onLoad = {
                    viewModel.loadModel(card.spec)
                    if (card.spec.role == ModelRole.CHAT) {
                        onLoadedChatModel()
                    }
                },
                onUnload = viewModel::unloadCurrentModel,
                onDelete = { viewModel.deleteModel(card.spec) },
            )
        }
    }
}

@Composable
private fun RoleOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelCard(
    card: ModelCardUi,
    isTransitioning: Boolean,
    strictOffline: Boolean,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onDelete: () -> Unit,
) {
    val spec = card.spec
    val fitColor = when (card.ramFit.rating) {
        RamFitRating.OPTIMAL -> AnchorGreen
        RamFitRating.TIGHT -> AnchorAmber
        RamFitRating.UNSUPPORTED -> AnchorRed
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = spec.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (card.isLoaded) {
                    BadgePill(text = "ACTIVE", color = AnchorGreen)
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = spec.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BadgePill(text = spec.role.name, color = MaterialTheme.colorScheme.primary)
                BadgePill(text = spec.quantization, color = MaterialTheme.colorScheme.secondary)
                BadgePill(text = formatBytes(spec.sizeBytes), color = MaterialTheme.colorScheme.secondary)
                BadgePill(text = "RAM: ${card.ramFit.rating.label}", color = fitColor)
                BadgePill(text = spec.license, color = MaterialTheme.colorScheme.outline)
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = "${card.ramFit.summary}\nSHA-256: ${Sha256Verifier.shortFingerprint(spec.sha256)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            )

            // Download / verify status area
            when (val dl = card.downloadState) {
                is DownloadState.Downloading -> {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { dl.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${formatBytes(dl.bytesDownloaded)} / ${formatBytes(dl.totalBytes)}" +
                            if (dl.bytesPerSecond > 0L) " • ${formatBytes(dl.bytesPerSecond)}/s" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is DownloadState.Verifying -> {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Verifying SHA-256 checksum…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                is DownloadState.Paused -> {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Paused at ${formatBytes(dl.bytesDownloaded)} / ${formatBytes(dl.totalBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AnchorAmber,
                    )
                }
                is DownloadState.Failed -> {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = dl.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                else -> Unit
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    card.isInstalled -> {
                        if (card.isLoaded) {
                            OutlinedButton(
                                onClick = onUnload,
                                enabled = !isTransitioning,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Unload")
                            }
                        } else {
                            Button(
                                onClick = onLoad,
                                enabled = !isTransitioning,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (spec.role == ModelRole.CHAT) "Load Chat" else "Load Embed")
                            }
                        }
                        IconButton(onClick = onDelete, enabled = !isTransitioning) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "Delete ${spec.displayName}",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    card.downloadState is DownloadState.Downloading -> {
                        OutlinedButton(onClick = onPause, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pause")
                        }
                    }
                    card.downloadState is DownloadState.Verifying -> {
                        OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) {
                            Text("Verifying…")
                        }
                    }
                    spec.url != null -> {
                        Button(
                            onClick = onDownload,
                            enabled = !strictOffline,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    card.partialBytes > 0L -> "Resume (${formatBytes(card.partialBytes)})"
                                    card.downloadState is DownloadState.Failed -> "Retry Download"
                                    else -> "Download (${formatBytes(spec.sizeBytes)})"
                                },
                            )
                        }
                        if (card.partialBytes > 0L) {
                            IconButton(onClick = onDelete) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Discard partial download",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BadgePill(
    text: String,
    color: Color,
) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = color,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}
