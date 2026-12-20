package com.aimemefactory.ui.video

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GifBox
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.aimemefactory.data.rendering.FontRegistry
import com.aimemefactory.domain.media.SubtitlePosition
import com.aimemefactory.domain.media.SubtitleTimeline
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoStudioScreen(
    viewModel: VideoStudioViewModel,
    fontRegistry: FontRegistry,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.loadVideo(uri)
    }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    LaunchedEffect(state.sourceUri) {
        val uri = state.sourceUri ?: return@LaunchedEffect
        exoPlayer.setMediaItem(MediaItem.fromUri(uri))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    LaunchedEffect(state.sourceUri, state.trimStartMs, state.trimEndMs) {
        if (state.sourceUri == null) return@LaunchedEffect
        while (true) {
            val pos = exoPlayer.currentPosition
            viewModel.updatePlaybackPosition(pos)
            if (state.trimEndMs > state.trimStartMs && pos > state.trimEndMs) {
                exoPlayer.seekTo(state.trimStartMs)
            }
            delay(120L)
        }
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
                title = { Text("Video & GIF Studio") },
                actions = {
                    if (state.lastOutputFile != null) {
                        IconButton(
                            onClick = {
                                val (uri, mime) = viewModel.getShareUriForLastOutput() ?: return@IconButton
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = mime
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share Meme Clip"))
                            },
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "Share Last Export")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        if (state.sourceUri == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Trim Videos, Burn Subtitles & Create GIFs", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Pick a video from your device to trim with Media3 Transformer, add Hindi/Hinglish/English timed subtitles, or export an animated GIF.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                    ) {
                        Icon(Icons.Default.VideoLibrary, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Pick Video")
                    }
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // ExoPlayer Video Preview + Live Subtitle Preview Overlay
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(230.dp)
                    .background(Color.Black),
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                val activeSubtitle = SubtitleTimeline.activeSegmentAt(state.subtitles, state.currentPlaybackMs)
                if (activeSubtitle != null) {
                    val alignment = when (activeSubtitle.position) {
                        SubtitlePosition.TOP -> Alignment.TopCenter
                        SubtitlePosition.CENTER -> Alignment.Center
                        SubtitlePosition.BOTTOM -> Alignment.BottomCenter
                    }
                    Box(
                        modifier = Modifier
                            .align(alignment)
                            .padding(16.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (activeSubtitle.hasBackgroundPill) Color(0xBB12141A) else Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = activeSubtitle.text,
                            color = Color(activeSubtitle.textColorArgb),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (state.isExporting) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text("${state.exportLabel} ${state.exportProgress}%", style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(
                        progress = { state.exportProgress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                    ) {
                        Text("Change Video")
                    }
                    Text(
                        "Trim: ${formatSec(state.trimStartMs)} – ${formatSec(state.trimEndMs)}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }

                val maxDur = state.durationMs.coerceAtLeast(1000L).toFloat()
                RangeSlider(
                    value = state.trimStartMs.toFloat()..state.trimEndMs.toFloat(),
                    onValueChange = { range ->
                        viewModel.updateTrimRange(range.start.toLong(), range.endInclusive.toLong())
                    },
                    valueRange = 0f..maxDur,
                )

                // Subtitles Section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Timed Subtitles (${state.subtitles.size})", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = viewModel::addSubtitleSegment) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Cue")
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.subtitles.forEachIndexed { idx, seg ->
                        FilterChip(
                            selected = seg.id == state.selectedSubtitleId,
                            onClick = { viewModel.selectSubtitle(seg.id) },
                            label = { Text("#${idx + 1} (${formatSec(seg.startMs)})") },
                        )
                    }
                }

                state.selectedSubtitle?.let { selected ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Cue: ${formatSec(selected.startMs)} → ${formatSec(selected.endMs)}",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                IconButton(onClick = viewModel::deleteSelectedSubtitle, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete Subtitle", modifier = Modifier.size(18.dp))
                                }
                            }
                            OutlinedTextField(
                                value = selected.text,
                                onValueChange = { txt -> viewModel.updateSelectedSubtitle { it.copy(text = txt) } },
                                label = { Text("Subtitle (Hindi / Hinglish / English)") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            RangeSlider(
                                value = selected.startMs.toFloat().coerceIn(0f, maxDur)..selected.endMs.toFloat().coerceIn(0f, maxDur),
                                onValueChange = { r ->
                                    val s = r.start.toLong()
                                    val e = r.endInclusive.toLong().coerceAtLeast(s + 300L)
                                    viewModel.updateSelectedSubtitle { it.copy(startMs = s, endMs = e) }
                                },
                                valueRange = 0f..maxDur,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SubtitlePosition.entries.forEach { pos ->
                                    FilterChip(
                                        selected = selected.position == pos,
                                        onClick = { viewModel.updateSelectedSubtitle { it.copy(position = pos) } },
                                        label = { Text(pos.label) },
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                fontRegistry.availableFonts.take(5).forEach { font ->
                                    FilterChip(
                                        selected = selected.fontId == font.id,
                                        onClick = { viewModel.updateSelectedSubtitle { it.copy(fontId = font.id) } },
                                        label = { Text(font.displayName.substringBefore(" (")) },
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Dark Subtitle Pill", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = selected.hasBackgroundPill,
                                    onCheckedChange = { pill ->
                                        viewModel.updateSelectedSubtitle { it.copy(hasBackgroundPill = pill) }
                                    },
                                )
                            }
                        }
                    }
                }

                // GIF Settings
                Text("GIF Settings", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(6, 10, 12, 15).forEach { fps ->
                        FilterChip(
                            selected = state.gifConfig.fps == fps,
                            onClick = { viewModel.setGifFps(fps) },
                            label = { Text("$fps FPS") },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(360, 480, 640).forEach { w ->
                        FilterChip(
                            selected = state.gifConfig.maxWidthPx == w,
                            onClick = { viewModel.setGifWidth(w) },
                            label = { Text("${w}px wide") },
                        )
                    }
                }
            }

            // Export Actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = { viewModel.exportTrimmedMp4(saveToGallery = true) },
                    enabled = !state.isExporting,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save MP4")
                }
                OutlinedButton(
                    onClick = { viewModel.exportAnimatedGif(saveToGallery = true) },
                    enabled = !state.isExporting,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.GifBox, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save GIF")
                }
            }
        }
    }
}

private fun formatSec(ms: Long): String =
    String.format(Locale.US, "%.1fs", ms / 1000.0)
