package com.aimemefactory.ui.ai

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aimemefactory.domain.ai.ModelLifecycleState
import com.aimemefactory.domain.ai.ModelQuantization

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelManagerScreen(
    viewModel: ModelManagerViewModel,
    onNavigateBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val status = state.status
    val snackbarHostState = remember { SnackbarHostState() }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        viewModel.startDownload(status.selectedQuantization)
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeStatusMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("On-Device AI Model Manager") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::refresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh RAM & Storage")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Device RAM & Storage Card
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Memory, contentDescription = null)
                        Text("Device Resources", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Free RAM: ${status.deviceResources.availableRamMb} MB / ${status.deviceResources.totalRamMb} MB",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Free Internal Storage: ${status.deviceResources.availableStorageMb} MB",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Native llama.cpp backend: ${if (status.isCompiledWithLlama) "Compiled & Ready" else "Source not bundled yet (uses Offline Fallback)"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (status.isCompiledWithLlama) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                    if (!status.deviceResources.canSafelyLoad(status.selectedQuantization)) {
                        Text(
                            "Low-memory notice: Available RAM is below recommended ${status.selectedQuantization.minRecommendedFreeRamMb} MB. Consider Q2_K or Offline Smart Fallback.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            // Vision vs Text capability honesty notice
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Offline Vision (VLM) vs Text-Only Models (Apache-2.0)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Vision models (SmolVLM-500M / Qwen2-VL-2B) include a multimodal projector so the AI actually sees your photo offline. Text-only Qwen2.5-1.5B only sees OCR & coarse tags. Compact models remain weaker at Hindi/Hinglish grammar than Gemini Online.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            Text("Select Offline Model", style = MaterialTheme.typography.titleMedium)

            ModelQuantization.entries.forEach { quant ->
                val isSelected = status.selectedQuantization == quant
                val isDownloaded = quant in status.downloadedQuantizations
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { viewModel.selectQuantization(quant) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { viewModel.selectQuantization(quant) },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(quant.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(quant.summary, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "SHA-256: ${quant.sha256.take(16)}…",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isDownloaded) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = "Downloaded & Verified",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            IconButton(onClick = { viewModel.deleteModel(quant) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Model")
                            }
                        }
                    }
                }
            }

            // Active Lifecycle / Progress Controls
            if (status.lifecycleState == ModelLifecycleState.DOWNLOADING ||
                status.lifecycleState == ModelLifecycleState.VERIFYING
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val label = if (status.lifecycleState == ModelLifecycleState.VERIFYING) {
                        "Verifying SHA-256 checksum..."
                    } else {
                        val dlMb = status.downloadedBytes / (1024 * 1024)
                        val totMb = status.totalBytes / (1024 * 1024)
                        "Downloading: ${status.downloadProgressPercent}% ($dlMb / $totMb MB)"
                    }
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(
                        progress = { status.downloadProgressPercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = viewModel::cancelDownload,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Cancel, contentDescription = null)
                        Spacer(Modifier.height(0.dp))
                        Text(" Pause / Cancel Download")
                    }
                }
            } else {
                val selectedDownloaded = status.selectedQuantization in status.downloadedQuantizations
                if (!selectedDownloaded) {
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.startDownload(status.selectedQuantization)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Text(" Download ${status.selectedQuantization.displayName}")
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val isLoaded = status.lifecycleState == ModelLifecycleState.LOADED
                        Button(
                            onClick = {
                                if (isLoaded) viewModel.unloadModel() else viewModel.loadSelectedModel()
                            },
                            enabled = status.lifecycleState != ModelLifecycleState.LOADING && status.isCompiledWithLlama,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                when {
                                    status.lifecycleState == ModelLifecycleState.LOADING -> "Loading..."
                                    isLoaded -> "Unload from RAM"
                                    else -> "Load Model to RAM"
                                },
                            )
                        }
                    }
                }
            }

            status.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
