package com.aimemefactory.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aimemefactory.domain.ai.ImageGenAspect
import com.aimemefactory.domain.ai.ImageGenBackend
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageGenScreen(
    viewModel: ImageGenViewModel,
    onNavigateBack: () -> Unit,
    onProjectCreated: (String) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeStatusMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Stable Diffusion Meme Art") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.isGenerating) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Backend: ${state.preferences.backend.label}", style = MaterialTheme.typography.titleMedium)
                    val target = if (state.preferences.backend == ImageGenBackend.HUGGING_FACE_ROUTER) {
                        "Model: ${state.preferences.modelId}"
                    } else {
                        "Server: ${state.preferences.customBaseUrl}"
                    }
                    Text(target, style = MaterialTheme.typography.bodyMedium)
                }
            }

            OutlinedTextField(
                value = state.request.prompt,
                onValueChange = viewModel::setPrompt,
                label = { Text("Meme Scene Prompt (English works best)") },
                placeholder = { Text("Dramatic cat wearing sunglasses in front of a burning laptop, cinematic lighting") },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = state.request.negativePrompt,
                onValueChange = viewModel::setNegativePrompt,
                label = { Text("Negative Prompt") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Aspect Ratio", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ImageGenAspect.entries.forEach { aspect ->
                    FilterChip(
                        selected = state.request.aspect == aspect,
                        onClick = { viewModel.setAspect(aspect) },
                        label = { Text(aspect.label) },
                    )
                }
            }

            Text("Steps: ${state.request.steps}", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = state.request.steps.toFloat(),
                onValueChange = { viewModel.setSteps(it.roundToInt()) },
                valueRange = 8f..36f,
            )

            Text(
                "Guidance Scale: ${String.format(java.util.Locale.US, "%.1f", state.request.guidanceScale)}",
                style = MaterialTheme.typography.labelMedium,
            )
            Slider(
                value = state.request.guidanceScale,
                onValueChange = viewModel::setGuidance,
                valueRange = 2f..12f,
            )

            Button(
                onClick = { viewModel.requestGenerate(onProjectCreated) },
                enabled = !state.isGenerating,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.AutoFixHigh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (state.isGenerating) "Generating Image..." else "Generate & Open in Editor")
            }
        }
    }

    if (state.showConsentDialog) {
        var tokenDraft by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = viewModel::dismissConsentDialog,
            title = { Text("Hugging Face Inference (Opt-In)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Privacy Notice: Your text prompt will be sent over HTTPS to router.huggingface.co (${state.preferences.modelId}) using your personal Hugging Face token, stored encrypted with Android Keystore.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!state.preferences.hasApiToken) {
                        OutlinedTextField(
                            value = tokenDraft,
                            onValueChange = { tokenDraft = it },
                            label = { Text("Hugging Face Token (hf_...)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.acceptConsentAndGenerate(tokenDraft, onProjectCreated) },
                    enabled = state.preferences.hasApiToken || tokenDraft.isNotBlank(),
                ) {
                    Text("Opt In & Generate")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissConsentDialog) { Text("Cancel") }
            },
        )
    }
}
