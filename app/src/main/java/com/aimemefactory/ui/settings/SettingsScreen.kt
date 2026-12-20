package com.aimemefactory.ui.settings

import android.net.Uri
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aimemefactory.domain.ai.ImageGenBackend
import com.aimemefactory.domain.model.BackupConflictResolution
import com.aimemefactory.domain.model.ExportFormat
import com.aimemefactory.domain.model.ThemeMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenModelManager: () -> Unit = {},
    onOpenImageGenerator: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var apiKeyInput by remember { mutableStateOf("") }
    var modelIdInput by remember(state.geminiPreferences.modelId) {
        mutableStateOf(state.geminiPreferences.modelId)
    }
    var sdTokenInput by remember { mutableStateOf("") }
    var sdModelInput by remember(state.imageGenPreferences.modelId) {
        mutableStateOf(state.imageGenPreferences.modelId)
    }
    var sdUrlInput by remember(state.imageGenPreferences.customBaseUrl) {
        mutableStateOf(state.imageGenPreferences.customBaseUrl)
    }

    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri: Uri? ->
        if (uri != null) viewModel.exportBackup(uri)
    }

    val importZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) viewModel.requestRestore(uri)
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeStatusMessage()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Settings") }) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Appearance", style = MaterialTheme.typography.titleMedium)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.preferences.themeMode == mode,
                        onClick = { viewModel.setThemeMode(mode) },
                        label = { Text(mode.label) },
                    )
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Dynamic Material You Colors", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Match app palette to device wallpaper (Android 12+)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.preferences.useDynamicColor,
                        onCheckedChange = viewModel::setUseDynamicColor,
                    )
                }
            }

            HorizontalDivider()

            Text("Default Export Format", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportFormat.entries.forEach { fmt ->
                    FilterChip(
                        selected = state.preferences.defaultExportFormat == fmt,
                        onClick = { viewModel.setDefaultExportFormat(fmt) },
                        label = { Text(fmt.label) },
                    )
                }
            }

            HorizontalDivider()

            Text("Offline Storage & Backup", style = MaterialTheme.typography.titleMedium)
            Text(
                "Private app media used: ${state.storageUsedMb}\nAll images remain on-device unless you explicitly export or share.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                        exportZipLauncher.launch("AIMemeFactory_Backup_$stamp.zip")
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Backup ZIP")
                }
                OutlinedButton(
                    onClick = {
                        importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed"))
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Restore ZIP")
                }
            }

            HorizontalDivider()

            Text("On-Device AI (Phase 2)", style = MaterialTheme.typography.titleMedium)
            Text(
                "Manage Qwen2.5-1.5B GGUF quantization, checksum verification, and RAM usage.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onOpenModelManager) {
                Text("Open AI Model Manager")
            }

            HorizontalDivider()

            Text("Gemini Flash Vision (Opt-In Cloud AI)", style = MaterialTheme.typography.titleMedium)
            Text(
                "Optional: Enter your own Google AI Studio API key (stored encrypted via Android Keystore AES-256-GCM). Images are never uploaded unless you explicitly opt in and trigger Gemini Vision.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Enable Cloud Vision Opt-In", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = state.geminiPreferences.isCloudOptedIn,
                    onCheckedChange = viewModel::setGeminiCloudOptIn,
                )
            }
            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it },
                label = {
                    Text(
                        if (state.geminiPreferences.hasApiKey) "Gemini API Key (Saved & Encrypted)"
                        else "Enter Gemini API Key",
                    )
                },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        viewModel.saveGeminiApiKey(apiKeyInput)
                        apiKeyInput = ""
                    },
                    enabled = apiKeyInput.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Save Encrypted Key")
                }
                if (state.geminiPreferences.hasApiKey) {
                    OutlinedButton(
                        onClick = viewModel::clearGeminiApiKey,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Clear Key")
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = modelIdInput,
                    onValueChange = { modelIdInput = it },
                    label = { Text("Gemini Model ID") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { viewModel.setGeminiModelId(modelIdInput) }) {
                    Text("Apply")
                }
            }

            HorizontalDivider()

            Text("Experimental: Stable Diffusion (Phase 4)", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Enable Stable Diffusion Generator", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Remote/Self-Hosted API behind feature toggle to preserve 8 GB RAM stability.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.imageGenPreferences.isFeatureEnabled,
                    onCheckedChange = viewModel::setSdFeatureEnabled,
                )
            }

            if (state.imageGenPreferences.isFeatureEnabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ImageGenBackend.entries.forEach { backend ->
                        FilterChip(
                            selected = state.imageGenPreferences.backend == backend,
                            onClick = { viewModel.setSdBackend(backend) },
                            label = {
                                Text(
                                    if (backend == ImageGenBackend.HUGGING_FACE_ROUTER) "HF Cloud"
                                    else "Local WebUI",
                                )
                            },
                        )
                    }
                }

                if (state.imageGenPreferences.backend == ImageGenBackend.HUGGING_FACE_ROUTER) {
                    OutlinedTextField(
                        value = sdTokenInput,
                        onValueChange = { sdTokenInput = it },
                        label = {
                            Text(
                                if (state.imageGenPreferences.hasApiToken) "HF Token (Saved & Encrypted)"
                                else "Hugging Face Token (hf_...)",
                            )
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                viewModel.saveSdToken(sdTokenInput)
                                sdTokenInput = ""
                            },
                            enabled = sdTokenInput.isNotBlank(),
                            modifier = Modifier.weight(1f),
                        ) { Text("Save Token") }
                        if (state.imageGenPreferences.hasApiToken) {
                            OutlinedButton(
                                onClick = viewModel::clearSdToken,
                                modifier = Modifier.weight(1f),
                            ) { Text("Clear") }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = sdModelInput,
                            onValueChange = { sdModelInput = it },
                            label = { Text("HF Model ID") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = { viewModel.setSdModelId(sdModelInput) }) { Text("Apply") }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = sdUrlInput,
                            onValueChange = { sdUrlInput = it },
                            label = { Text("Automatic1111 / Forge URL") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = { viewModel.setSdBaseUrl(sdUrlInput) }) { Text("Apply") }
                    }
                }

                OutlinedButton(onClick = onOpenImageGenerator) {
                    Text("Open Stable Diffusion Generator")
                }
            }

            HorizontalDivider()

            Text("Open Source & Privacy", style = MaterialTheme.typography.titleMedium)
            Text(
                "AI Meme Factory is Apache-2.0 licensed. Everything runs offline except user-initiated model downloads.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { showLicensesDialog = true }) {
                Text("View Font & Third-Party Licenses")
            }
        }
    }

    if (state.pendingRestoreUri != null) {
        AlertDialog(
            onDismissRequest = viewModel::cancelRestore,
            title = { Text("Restore Backup ZIP") },
            text = { Text("Choose how to handle existing project IDs:") },
            confirmButton = {
                Column {
                    TextButton(onClick = { viewModel.confirmRestore(BackupConflictResolution.KEEP_BOTH) }) {
                        Text("Keep Both")
                    }
                    TextButton(onClick = { viewModel.confirmRestore(BackupConflictResolution.OVERWRITE) }) {
                        Text("Overwrite")
                    }
                    TextButton(onClick = { viewModel.confirmRestore(BackupConflictResolution.SKIP) }) {
                        Text("Skip Existing")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelRestore) { Text("Cancel") }
            },
        )
    }

    if (showLicensesDialog) {
        val summaryText = remember(context) {
            buildString {
                appendLine("App License: Apache License 2.0")
                appendLine("Bundled Templates & Stickers: CC0-1.0 (AI Meme Factory Original)")
                appendLine()
                appendLine("Bundled Fonts (SIL Open Font License 1.1):")
                appendLine("• Mukta (Ek Type) - fonts/Mukta-ExtraBold.ttf, Mukta-Regular.ttf")
                appendLine("• Poppins (Indian Type Foundry) - fonts/Poppins-ExtraBold.ttf")
                appendLine("• Kalam (Indian Type Foundry) - fonts/Kalam-Bold.ttf")
                appendLine("• Hind (Indian Type Foundry) - fonts/Hind-Bold.ttf")
                appendLine("• Rozha One (Indian Type Foundry) - fonts/RozhaOne-Regular.ttf")
                appendLine("• Anton (Vernon Adams) - fonts/Anton-Regular.ttf")
                appendLine()
                appendLine("Android & AI Libraries:")
                appendLine("• Jetpack Compose, Material 3, Room, DataStore, WorkManager, Navigation (Apache-2.0)")
                appendLine("• Coil 3 (Apache-2.0)")
                appendLine("• Kotlinx Serialization & Coroutines (Apache-2.0)")
                appendLine("• llama.cpp / ggml (MIT License)")
                appendLine("• Qwen2.5-1.5B-Instruct GGUF (Apache-2.0)")
                appendLine("• Google ML Kit Text Recognition & Object Detection (Google APIs Terms)")
            }
        }
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            title = { Text("Licenses & Notices") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(summaryText, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }) { Text("Close") }
            },
        )
    }
}
