package com.aimemefactory.ui.editor

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aimemefactory.data.local.storage.AssetCatalog
import com.aimemefactory.data.local.storage.PrivateMediaStorage
import com.aimemefactory.data.rendering.FontRegistry
import com.aimemefactory.domain.ai.CaptionLanguage
import com.aimemefactory.domain.ai.CaptionStyleMood
import com.aimemefactory.domain.ai.ModelLifecycleState
import com.aimemefactory.domain.model.MemeLayer
import com.aimemefactory.domain.model.MemeTextAlignment
import kotlin.math.roundToInt

private val SwatchColors = listOf(
    0xFFFFFFFFL,
    0xFF000000L,
    0xFFFFEB3BL,
    0xFFFF5722L,
    0xFFE53935L,
    0xFF4CAF50L,
    0xFF2196F3L,
    0xFF9C27B0L,
    0xFF181A20L,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    mediaStorage: PrivateMediaStorage,
    assetCatalog: AssetCatalog,
    fontRegistry: FontRegistry,
    onNavigateBack: () -> Unit,
    onNavigateExport: (String) -> Unit,
    onOpenModelManager: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val stickerImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) viewModel.importStickerImage(uri)
    }

    val baseImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) viewModel.replaceBaseImage(uri)
    }

    BackHandler {
        viewModel.flushSaveBeforeExit(onNavigateBack)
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
                title = {
                    Text(
                        text = state.projectTitle.ifEmpty { "Editor" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.flushSaveBeforeExit(onNavigateBack) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::undo, enabled = state.canUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(onClick = viewModel::redo, enabled = state.canRedo) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                    }
                    IconButton(onClick = { viewModel.saveSnapshotNow() }) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = "Save Revision Snapshot")
                    }
                    IconButton(
                        onClick = {
                            viewModel.flushSaveBeforeExit { onNavigateExport(state.projectId) }
                        },
                    ) {
                        Icon(Icons.Default.IosShare, contentDescription = "Export Meme")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Interactive Canvas Workspace
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.54f)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                MemeCanvasPreview(
                    document = state.document,
                    selectedLayerId = state.selectedLayerId,
                    showHorizontalCenterGuide = state.showHorizontalCenterGuide,
                    showVerticalCenterGuide = state.showVerticalCenterGuide,
                    mediaStorage = mediaStorage,
                    assetCatalog = assetCatalog,
                    fontRegistry = fontRegistry,
                    onSelectLayer = viewModel::selectLayer,
                    onBeginGesture = viewModel::beginTransformGesture,
                    onTransformLayer = viewModel::applyTransformDelta,
                    onEndGesture = viewModel::commitTransformGesture,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Tool Tabs & Control Dock
            Surface(
                tonalElevation = 3.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.46f),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    TabRow(selectedTabIndex = state.activeTab.ordinal) {
                        EditorToolTab.entries.forEach { tab ->
                            Tab(
                                selected = state.activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                text = { Text(tab.label, maxLines = 1) },
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        when (state.activeTab) {
                            EditorToolTab.TEXT -> TextToolPanel(
                                selectedTextLayer = state.selectedLayer as? MemeLayer.TextLayer,
                                fontRegistry = fontRegistry,
                                onAddTextLayer = { viewModel.addTextLayer() },
                                onTextChanged = viewModel::updateSelectedText,
                                onUpdateStyle = viewModel::updateSelectedTextStyle,
                                onApplyPreset = viewModel::applyQuickTextStylePreset,
                                onScaleChange = viewModel::updateSelectedLayerScale,
                                onRotationChange = viewModel::updateSelectedLayerRotation,
                                onCenterLayer = viewModel::centerSelectedLayer,
                            )

                            EditorToolTab.AI -> AiToolPanel(
                                state = state,
                                onScanImage = viewModel::runImageAnalysis,
                                onAutoPositionText = viewModel::autoPositionTextLayers,
                                onLanguageSelect = viewModel::setAiLanguage,
                                onMoodSelect = viewModel::setAiMood,
                                onTopicChange = viewModel::setAiTopicHint,
                                onGenerateBatch = { viewModel.generateBatchCaptions(preferFallback = false) },
                                onGenerateFallback = { viewModel.generateBatchCaptions(preferFallback = true) },
                                onCancelGeneration = viewModel::cancelCaptionGeneration,
                                onRequestGeminiVision = viewModel::requestGeminiVision,
                                onApplyCaption = viewModel::applyCaptionSuggestion,
                                onOpenModelManager = onOpenModelManager,
                            )

                            EditorToolTab.STICKERS -> StickersToolPanel(
                                selectedLayer = state.selectedLayer,
                                assetCatalog = assetCatalog,
                                onAddBundledSticker = viewModel::addBundledSticker,
                                onImportStickerClick = {
                                    stickerImagePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                onFlipSticker = viewModel::toggleSelectedStickerFlip,
                                onScaleChange = viewModel::updateSelectedLayerScale,
                                onRotationChange = viewModel::updateSelectedLayerRotation,
                                onOpacityChange = viewModel::updateSelectedLayerOpacity,
                            )

                            EditorToolTab.LAYERS -> LayersToolPanel(
                                layers = state.document.orderedLayers.reversed(),
                                selectedLayerId = state.selectedLayerId,
                                onSelectLayer = viewModel::selectLayer,
                                onMoveUp = viewModel::moveLayerUp,
                                onMoveDown = viewModel::moveLayerDown,
                                onToggleVisible = viewModel::toggleLayerVisibility,
                                onToggleLock = viewModel::toggleLayerLock,
                                onDuplicate = viewModel::duplicateLayer,
                                onDelete = viewModel::deleteLayer,
                            )

                            EditorToolTab.CANVAS -> CanvasToolPanel(
                                currentAspectRatio = state.document.canvasAspectRatio,
                                currentBgArgb = state.document.backgroundColorArgb,
                                onAspectChange = viewModel::setCanvasAspectRatio,
                                onBgChange = viewModel::setCanvasBackgroundColor,
                                onReplaceBaseImage = {
                                    baseImagePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.showGeminiConsentDialog) {
        var keyDraft by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = viewModel::dismissGeminiConsentDialog,
            title = { Text("Gemini Flash Vision (Opt-In)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Privacy Notice: Only the current canvas image (downscaled to 1024px JPEG) will be sent over HTTPS to Google's Gemini API (${state.geminiPreferences.modelId}) using your personal API key. Your key is stored encrypted with Android Keystore.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!state.geminiPreferences.hasApiKey) {
                        OutlinedTextField(
                            value = keyDraft,
                            onValueChange = { keyDraft = it },
                            label = { Text("Enter Google AI Studio API Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.acceptGeminiConsentAndRun(keyDraft) },
                    enabled = state.geminiPreferences.hasApiKey || keyDraft.isNotBlank(),
                ) {
                    Text("Opt In & Analyze")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissGeminiConsentDialog) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun TextToolPanel(
    selectedTextLayer: MemeLayer.TextLayer?,
    fontRegistry: FontRegistry,
    onAddTextLayer: () -> Unit,
    onTextChanged: (String) -> Unit,
    onUpdateStyle: ((com.aimemefactory.domain.model.TextStyleSpec) -> com.aimemefactory.domain.model.TextStyleSpec) -> Unit,
    onApplyPreset: (String) -> Unit,
    onScaleChange: (Float) -> Unit,
    onRotationChange: (Float) -> Unit,
    onCenterLayer: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = onAddTextLayer) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Text")
            }
            if (selectedTextLayer != null) {
                OutlinedButton(onClick = onCenterLayer) {
                    Icon(Icons.Default.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Center")
                }
            }
        }

        if (selectedTextLayer == null) {
            Text(
                "Tap a text layer on the canvas or press \"Add Text\" to add unlimited Hindi, Hinglish, or English captions.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return
        }

        OutlinedTextField(
            value = selectedTextLayer.text,
            onValueChange = onTextChanged,
            label = { Text("Caption (Hindi / Hinglish / English)") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )

        // Quick style presets
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                "hindi_bold" to "Hindi Bold",
                "classic" to "Classic Caps",
                "desi_yellow" to "Desi Yellow",
                "dark_pill" to "Dark Pill",
                "breaking_red" to "Breaking Red",
            ).forEach { (id, label) ->
                FilterChip(
                    selected = false,
                    onClick = { onApplyPreset(id) },
                    label = { Text(label) },
                )
            }
        }

        // Font selector
        Text("Font (with Devanagari support)", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(fontRegistry.availableFonts, key = { it.id }) { font ->
                FilterChip(
                    selected = selectedTextLayer.style.fontId == font.id,
                    onClick = { onUpdateStyle { it.copy(fontId = font.id) } },
                    label = { Text(font.displayName) },
                )
            }
        }

        // Text Color & Stroke Color
        Text("Text Color", style = MaterialTheme.typography.labelMedium)
        ColorSwatchRow(
            selectedArgb = selectedTextLayer.style.textColorArgb,
            onSelect = { c -> onUpdateStyle { it.copy(textColorArgb = c) } },
        )

        Text("Outline Stroke Color", style = MaterialTheme.typography.labelMedium)
        ColorSwatchRow(
            selectedArgb = selectedTextLayer.style.strokeColorArgb,
            onSelect = { c -> onUpdateStyle { it.copy(strokeColorArgb = c) } },
        )

        // Sliders: Size, Stroke, Scale, Rotation
        LabeledSlider(
            label = "Base Size",
            value = selectedTextLayer.style.fontSizeFraction,
            range = 0.03f..0.15f,
            valueLabel = "${(selectedTextLayer.style.fontSizeFraction * 1000).roundToInt()}",
            onValueChange = { v -> onUpdateStyle { it.copy(fontSizeFraction = v) } },
        )
        LabeledSlider(
            label = "Stroke Width",
            value = selectedTextLayer.style.strokeWidthFraction,
            range = 0f..0.24f,
            valueLabel = "${(selectedTextLayer.style.strokeWidthFraction * 100).roundToInt()}",
            onValueChange = { v -> onUpdateStyle { it.copy(strokeWidthFraction = v) } },
        )
        LabeledSlider(
            label = "Pinch Scale",
            value = selectedTextLayer.scale,
            range = 0.35f..3f,
            valueLabel = "${(selectedTextLayer.scale * 100).roundToInt()}%",
            onValueChange = onScaleChange,
        )
        LabeledSlider(
            label = "Rotate",
            value = selectedTextLayer.rotationDegrees,
            range = -180f..180f,
            valueLabel = "${selectedTextLayer.rotationDegrees.roundToInt()}°",
            onValueChange = onRotationChange,
        )

        // Alignment & toggles
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = { onUpdateStyle { it.copy(alignment = MemeTextAlignment.START) } }) {
                    Icon(
                        Icons.AutoMirrored.Filled.FormatAlignLeft,
                        contentDescription = "Align Left",
                        tint = if (selectedTextLayer.style.alignment == MemeTextAlignment.START) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                IconButton(onClick = { onUpdateStyle { it.copy(alignment = MemeTextAlignment.CENTER) } }) {
                    Icon(
                        Icons.Default.FormatAlignCenter,
                        contentDescription = "Align Center",
                        tint = if (selectedTextLayer.style.alignment == MemeTextAlignment.CENTER) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                IconButton(onClick = { onUpdateStyle { it.copy(alignment = MemeTextAlignment.END) } }) {
                    Icon(
                        Icons.AutoMirrored.Filled.FormatAlignRight,
                        contentDescription = "Align Right",
                        tint = if (selectedTextLayer.style.alignment == MemeTextAlignment.END) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("CAPS", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(4.dp))
                Switch(
                    checked = selectedTextLayer.style.isAllCaps,
                    onCheckedChange = { checked -> onUpdateStyle { it.copy(isAllCaps = checked) } },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Shadow", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(6.dp))
                Switch(
                    checked = selectedTextLayer.style.shadowRadius > 0.5f,
                    onCheckedChange = { on ->
                        onUpdateStyle { it.copy(shadowRadius = if (on) 6f else 0f) }
                    },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bg Pill", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(6.dp))
                Switch(
                    checked = selectedTextLayer.style.backgroundColorArgb != null,
                    onCheckedChange = { on ->
                        onUpdateStyle {
                            it.copy(backgroundColorArgb = if (on) 0xCC14161DL else null)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun StickersToolPanel(
    selectedLayer: MemeLayer?,
    assetCatalog: AssetCatalog,
    onAddBundledSticker: (String) -> Unit,
    onImportStickerClick: () -> Unit,
    onFlipSticker: () -> Unit,
    onScaleChange: (Float) -> Unit,
    onRotationChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = onImportStickerClick) {
                Icon(Icons.Default.Photo, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import PNG / Photo Sticker")
            }
            if (selectedLayer is MemeLayer.StickerLayer) {
                OutlinedButton(onClick = onFlipSticker) {
                    Icon(Icons.Default.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Flip")
                }
            }
        }

        Text("CC0 Stickers", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(assetCatalog.bundledStickers, key = { it.id }) { sticker ->
                val resId = assetCatalog.resolveStickerDrawableRes(sticker.id)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onAddBundledSticker(sticker.id) }
                        .padding(10.dp),
                ) {
                    Image(
                        painter = painterResource(resId),
                        contentDescription = sticker.label,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(sticker.label, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (selectedLayer is MemeLayer.StickerLayer) {
            LabeledSlider(
                label = "Scale",
                value = selectedLayer.scale,
                range = 0.25f..4f,
                valueLabel = "${(selectedLayer.scale * 100).roundToInt()}%",
                onValueChange = onScaleChange,
            )
            LabeledSlider(
                label = "Rotate",
                value = selectedLayer.rotationDegrees,
                range = -180f..180f,
                valueLabel = "${selectedLayer.rotationDegrees.roundToInt()}°",
                onValueChange = onRotationChange,
            )
            LabeledSlider(
                label = "Opacity",
                value = selectedLayer.opacity,
                range = 0.1f..1f,
                valueLabel = "${(selectedLayer.opacity * 100).roundToInt()}%",
                onValueChange = onOpacityChange,
            )
        }
    }
}

@Composable
private fun LayersToolPanel(
    layers: List<MemeLayer>,
    selectedLayerId: String?,
    onSelectLayer: (String) -> Unit,
    onMoveUp: (String) -> Unit,
    onMoveDown: (String) -> Unit,
    onToggleVisible: (String) -> Unit,
    onToggleLock: (String) -> Unit,
    onDuplicate: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    if (layers.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No layers yet. Add text or stickers.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(layers, key = { it.id }) { layer ->
            val isSelected = layer.id == selectedLayerId
            val title = when (layer) {
                is MemeLayer.TextLayer -> "Text: ${layer.text.replace('\n', ' ').take(24).ifBlank { "(empty)" }}"
                is MemeLayer.StickerLayer -> "Sticker (${layer.id.take(4)})"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                    )
                    .clickable { onSelectLayer(layer.id) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onMoveUp(layer.id) }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { onMoveDown(layer.id) }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { onToggleVisible(layer.id) }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        if (layer.isVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = "Toggle Visibility",
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = { onToggleLock(layer.id) }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        if (layer.isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                        contentDescription = "Toggle Lock",
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = { onDuplicate(layer.id) }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { onDelete(layer.id) }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun CanvasToolPanel(
    currentAspectRatio: Float,
    currentBgArgb: Long,
    onAspectChange: (Float) -> Unit,
    onBgChange: (Long) -> Unit,
    onReplaceBaseImage: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(onClick = onReplaceBaseImage) {
            Icon(Icons.Default.Photo, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Replace Base Photo")
        }

        Text("Canvas Aspect Ratio", style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                1f to "1:1 Square",
                0.8f to "4:5 Feed",
                9f / 16f to "9:16 Story",
                16f / 9f to "16:9 Wide",
            ).forEach { (ratio, label) ->
                FilterChip(
                    selected = kotlin.math.abs(currentAspectRatio - ratio) < 0.03f,
                    onClick = { onAspectChange(ratio) },
                    label = { Text(label) },
                )
            }
        }

        Text("Canvas Background Color", style = MaterialTheme.typography.labelMedium)
        ColorSwatchRow(selectedArgb = currentBgArgb, onSelect = onBgChange)
    }
}

@Composable
private fun ColorSwatchRow(
    selectedArgb: Long,
    onSelect: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SwatchColors.forEach { argb ->
            val selected = argb == selectedArgb
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(
                        width = if (selected) 3.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                    )
                    .clickable { onSelect(argb) },
            )
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(valueLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
        )
    }
}

@Composable
private fun AiToolPanel(
    state: EditorUiState,
    onScanImage: () -> Unit,
    onAutoPositionText: () -> Unit,
    onLanguageSelect: (CaptionLanguage) -> Unit,
    onMoodSelect: (CaptionStyleMood) -> Unit,
    onTopicChange: (String) -> Unit,
    onGenerateBatch: () -> Unit,
    onGenerateFallback: () -> Unit,
    onCancelGeneration: () -> Unit,
    onRequestGeminiVision: () -> Unit,
    onApplyCaption: (com.aimemefactory.domain.ai.CaptionSuggestion) -> Unit,
    onOpenModelManager: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Model status bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val isLoaded = state.modelStatus.lifecycleState == ModelLifecycleState.LOADED
            val offlineLabel = when {
                isLoaded && state.modelStatus.isVisionModelLoaded -> "Offline Vision AI Loaded"
                isLoaded -> "Offline Text AI Loaded"
                else -> "Offline: Smart Fallback"
            }
            Text(
                text = "$offlineLabel • Online: Gemini ${if (state.geminiPreferences.hasApiKey) "Ready" else "Opt-In"}",
                style = MaterialTheme.typography.labelMedium,
                color = if (isLoaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = onOpenModelManager) {
                Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Models")
            }
        }

        // Primary Offline + Online (Gemini) Generate Actions — always visible without scrolling
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.isGeneratingCaptions) {
                OutlinedButton(
                    onClick = onCancelGeneration,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cancel")
                }
            } else {
                Button(
                    onClick = onGenerateBatch,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Offline AI", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onRequestGeminiVision,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Gemini Online", maxLines = 1)
                }
            }
        }

        if (state.streamingPreview.isNotBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = state.streamingPreview,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        state.geminiSceneContext?.takeIf { it.isNotBlank() }?.let { ctxText ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Gemini Scene Context: $ctxText",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        state.generatedCaptions.forEach { suggestion ->
            Card(
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onApplyCaption(suggestion) },
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(suggestion.text, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${suggestion.source.label} • Tap to add to canvas",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // Vision OCR + Object Detection actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onScanImage,
                enabled = !state.isAnalyzingImage,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (state.isAnalyzingImage) "Scanning..." else "Scan OCR + Tags", maxLines = 1)
            }
            OutlinedButton(
                onClick = onAutoPositionText,
                enabled = !state.isAnalyzingImage,
                modifier = Modifier.weight(1f),
            ) {
                Text("Auto-Place Text", maxLines = 1)
            }
        }

        state.aiAnalysis?.let { analysis ->
            val tagsStr = analysis.uniqueTagLabels.joinToString(", ").ifEmpty { "None" }
            val ocrStr = analysis.fullOcrText.ifEmpty { "None" }
            Text(
                text = "Tags: $tagsStr • OCR: $ocrStr",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text("Language", style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CaptionLanguage.entries.forEach { lang ->
                FilterChip(
                    selected = state.aiLanguage == lang,
                    onClick = { onLanguageSelect(lang) },
                    label = { Text(lang.label) },
                )
            }
        }

        if (state.aiLanguage != CaptionLanguage.ENGLISH) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = "Note: Qwen2.5-1.5B is weaker at Hindi & Hinglish phrasing than English. Automatic Hindi/Hinglish fallbacks are applied if local LLM output is off-script.",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        Text("Mood / Style", style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CaptionStyleMood.entries.forEach { mood ->
                FilterChip(
                    selected = state.aiMood == mood,
                    onClick = { onMoodSelect(mood) },
                    label = { Text(mood.label) },
                )
            }
        }

        OutlinedTextField(
            value = state.aiTopicHint,
            onValueChange = onTopicChange,
            label = { Text("Optional topic or context (e.g. exam, office, chai)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedButton(
            onClick = onGenerateFallback,
            enabled = !state.isGeneratingCaptions,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Fast Offline Fallback (Zero RAM)")
        }
    }
}

