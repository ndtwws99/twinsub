package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.domain.SubtitleColorPreset
import com.example.domain.SubtitleCue
import com.example.domain.SubtitleDisplayMode
import com.example.domain.SubtitleParser
import com.example.ui.components.ExplainCueBottomSheet
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    viewModel: StudioViewModel,
    onNavigateToSubtitles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val workspace by viewModel.workspace.collectAsStateWithLifecycle()
    val playerUi by viewModel.videoPlayer.collectAsStateWithLifecycle()
    val explainState by viewModel.explainSheet.collectAsStateWithLifecycle()

    var showStyleControls by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var isPreviewPlaying by remember { mutableStateOf(false) }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build()
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    LaunchedEffect(playerUi.videoUri) {
        val uri = playerUi.videoUri
        if (uri != null) {
            isPreviewPlaying = false
            exoPlayer.setMediaItem(MediaItem.fromUri(uri))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    LaunchedEffect(playerUi.playbackSpeed) {
        exoPlayer.playbackParameters = PlaybackParameters(playerUi.playbackSpeed)
    }

    // Real-time subtitle sync clock (drives both real ExoPlayer and preview clock when no video is attached)
    LaunchedEffect(playerUi.videoUri, isPreviewPlaying, workspace.cues, playerUi.playbackSpeed) {
        val maxEndMs = workspace.cues.maxOfOrNull { it.endMs } ?: 30_000L
        while (true) {
            if (playerUi.videoUri != null) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            } else if (isPreviewPlaying && workspace.cues.isNotEmpty()) {
                val step = (100f * playerUi.playbackSpeed).toLong()
                positionMs = if (positionMs + step > maxEndMs + 1000L) 0L else positionMs + step
            }
            delay(100L)
        }
    }

    // Zero-permission Android Photo Picker for local videos (Play Policy compliant)
    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = resolveVideoName(context, uri).ifBlank { "Video đã chọn" }
            viewModel.selectVideo(uri, name)
        }
    }

    val effectiveTimeMs = (positionMs - playerUi.timeShiftMs).coerceAtLeast(0L)
    val activeCue: SubtitleCue? = remember(workspace.cues, effectiveTimeMs) {
        workspace.cues.firstOrNull { effectiveTimeMs in it.startMs..it.endMs }
    }

    val primarySubColor = when (playerUi.colorPreset) {
        SubtitleColorPreset.CINEMA_AMBER -> Color(0xFFFBBF24)
        SubtitleColorPreset.AQUA_STUDIO -> Color(0xFF38BDF8)
        SubtitleColorPreset.HIGH_CONTRAST -> Color.White
    }
    val secondarySubColor = when (playerUi.colorPreset) {
        SubtitleColorPreset.CINEMA_AMBER -> Color(0xFFF1F5F9)
        SubtitleColorPreset.AQUA_STUDIO -> Color(0xFFE2E8F0)
        SubtitleColorPreset.HIGH_CONTRAST -> Color(0xFFCBD5E1)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Cinema Dual-Subtitle Stage
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF050811))
        ) {
            if (playerUi.videoUri != null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // Interactive Subtitle Preview Stage when user hasn't picked a video yet
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.VideoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (workspace.cues.isEmpty()) {
                            "Chọn video từ máy hoặc nạp phụ đề để xem song ngữ"
                        } else {
                            "Chế độ xem trước phụ đề song ngữ (${SubtitleParser.formatShortTime(positionMs)})"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8),
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Live TwinSub Dual-Subtitle Overlay
            if (activeCue != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 14.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = playerUi.backgroundAlpha))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (playerUi.displayMode == SubtitleDisplayMode.DUAL ||
                            playerUi.displayMode == SubtitleDisplayMode.ORIGINAL_ONLY
                        ) {
                            Text(
                                text = activeCue.originalText,
                                color = secondarySubColor,
                                fontSize = (playerUi.fontSizeSp - 2f).coerceAtLeast(11f).sp,
                                textAlign = TextAlign.Center,
                                lineHeight = (playerUi.fontSizeSp + 2f).sp
                            )
                        }
                        if (playerUi.displayMode == SubtitleDisplayMode.DUAL ||
                            playerUi.displayMode == SubtitleDisplayMode.TRANSLATED_ONLY
                        ) {
                            Text(
                                text = activeCue.translatedText.ifBlank { activeCue.originalText },
                                color = primarySubColor,
                                fontSize = playerUi.fontSizeSp.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                lineHeight = (playerUi.fontSizeSp + 5f).sp
                            )
                        }
                    }
                }
            }
        }

        // Video Action Controls Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = {
                    videoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                    )
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("pick_video_button")
            ) {
                Icon(Icons.Filled.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (playerUi.videoUri == null) stringResource(R.string.pick_video) else "Đổi video",
                    style = MaterialTheme.typography.labelLarge
                )
            }
            if (playerUi.videoUri == null && workspace.cues.isNotEmpty()) {
                FilledTonalButton(
                    onClick = { isPreviewPlaying = !isPreviewPlaying },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("preview_play_toggle")
                ) {
                    Icon(
                        imageVector = if (isPreviewPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPreviewPlaying) "Tạm dừng xem trước" else "Chạy xem trước",
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isPreviewPlaying) "Dừng" else "Chạy thử")
                }
            }
            OutlinedButton(
                onClick = { showStyleControls = !showStyleControls },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("toggle_subtitle_style_button")
            ) {
                Icon(Icons.Filled.Tune, contentDescription = "Tùy chỉnh phụ đề", modifier = Modifier.size(18.dp))
            }
        }

        // Display Mode & Style Customizer Panel
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SubtitleDisplayMode.entries.forEach { mode ->
                FilterChip(
                    selected = playerUi.displayMode == mode,
                    onClick = { viewModel.updateVideoDisplayMode(mode) },
                    label = { Text(mode.labelVi, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }

        if (showStyleControls) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Cỡ chữ phụ đề: ${playerUi.fontSizeSp.toInt()}sp",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = playerUi.fontSizeSp,
                        onValueChange = viewModel::updateVideoFontSize,
                        valueRange = 12f..24f
                    )
                    Text(
                        text = "Độ đậm nền phụ đề: ${(playerUi.backgroundAlpha * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = playerUi.backgroundAlpha,
                        onValueChange = viewModel::updateVideoBgAlpha,
                        valueRange = 0f..0.95f
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SubtitleColorPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = playerUi.colorPreset == preset,
                                onClick = { viewModel.updateVideoColorPreset(preset) },
                                label = { Text(preset.labelVi, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Tốc độ:", style = MaterialTheme.typography.labelMedium)
                        listOf(0.75f, 1.0f, 1.25f, 1.5f).forEach { speed ->
                            FilterChip(
                                selected = playerUi.playbackSpeed == speed,
                                onClick = { viewModel.updateVideoSpeed(speed) },
                                label = { Text("${speed}x", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Lệch sub: ${playerUi.timeShiftMs}ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        IconButton(onClick = { viewModel.adjustVideoTimeShift(-250L) }) {
                            Icon(Icons.Filled.FastRewind, contentDescription = "Sớm hơn 250ms")
                        }
                        IconButton(onClick = { viewModel.adjustVideoTimeShift(250L) }) {
                            Icon(Icons.Filled.FastForward, contentDescription = "Trễ hơn 250ms")
                        }
                        if (playerUi.timeShiftMs != 0L) {
                            IconButton(onClick = viewModel::resetVideoTimeShift) {
                                Icon(Icons.Filled.Replay, contentDescription = "Đặt lại lệch sub")
                            }
                        }
                    }
                }
            }
        }

        // Synced Interactive Transcript (Tap any cue to jump directly to timestamp)
        if (workspace.cues.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Chưa có phụ đề gắn với trình phát",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Hãy nhập hoặc dịch phụ đề ở tab Phụ đề, sau đó quay lại đây để xem song ngữ khớp thời gian.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    FilledTonalButton(
                        onClick = onNavigateToSubtitles,
                        modifier = Modifier.testTag("go_to_subtitles_button")
                    ) {
                        Text("Mở Studio Phụ đề")
                    }
                }
            }
        } else {
            Text(
                text = "Dòng phụ đề đồng bộ (${workspace.cues.size}) • Chạm để tua ngay",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(workspace.cues, key = { it.index }) { cue ->
                    val isActive = activeCue?.index == cue.index
                    Surface(
                        color = if (isActive) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = if (isActive) 1.5.dp else 1.dp,
                            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                val targetMs = (cue.startMs + playerUi.timeShiftMs).coerceAtLeast(0L)
                                positionMs = targetMs
                                if (playerUi.videoUri != null) {
                                    exoPlayer.seekTo(targetMs)
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "#${cue.index} • ${SubtitleParser.formatShortTime(cue.startMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = cue.originalText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (cue.translatedText.isNotBlank()) {
                                    Text(
                                        text = cue.translatedText,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            IconButton(
                                onClick = { viewModel.explainCue(cue) },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Psychology,
                                    contentDescription = "Giải nghĩa AI",
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    ExplainCueBottomSheet(
        state = explainState,
        onDismiss = viewModel::dismissExplainSheet
    )
}

private fun resolveVideoName(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) {
            return cursor.getString(idx).orEmpty()
        }
    }
    return uri.lastPathSegment.orEmpty()
}
