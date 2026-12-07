package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.CueFilter
import com.example.domain.DataUiState
import com.example.domain.DualExportMode
import com.example.domain.SubtitleCue
import com.example.domain.SubtitleFormat
import com.example.domain.SubtitleParser
import com.example.ui.components.CueEditDialog
import com.example.ui.components.ExplainCueBottomSheet
import com.example.ui.components.ExportSubtitleDialog
import com.example.ui.components.LanguageSelectorBar
import com.example.ui.components.PasteSubtitleDialog
import com.example.ui.components.SamplePickerDialog
import com.example.ui.components.TranslationStyleRow
import com.example.viewmodel.StudioViewModel

@Composable
fun SubtitleStudioScreen(
    viewModel: StudioViewModel,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val workspace by viewModel.workspace.collectAsStateWithLifecycle()
    val explainState by viewModel.explainSheet.collectAsStateWithLifecycle()
    val glossaryState by viewModel.glossaryState.collectAsStateWithLifecycle()
    val glossaryCount = (glossaryState as? DataUiState.Success)?.data?.size ?: 0

    var showPasteDialog by remember { mutableStateOf(false) }
    var showSampleDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var editingCue by remember { mutableStateOf<SubtitleCue?>(null) }
    var showAdvancedSettings by remember { mutableStateOf(false) }
    var pendingExportText by remember { mutableStateOf<String?>(null) }

    val openSubtitleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                val fileName = resolveDisplayName(context, uri)
                    .substringBeforeLast('.')
                    .ifBlank { "Phụ đề đã nhập" }
                if (!raw.isNullOrBlank()) {
                    viewModel.importSubtitleContent(fileName, raw)
                } else {
                    onShowMessage("File phụ đề trống hoặc không đọc được.")
                }
            } catch (e: Exception) {
                onShowMessage("Không thể đọc file: ${e.localizedMessage ?: "Lỗi định dạng"}")
            }
        }
    }

    val createSubtitleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        val content = pendingExportText
        pendingExportText = null
        if (uri != null && content != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(content.toByteArray(Charsets.UTF_8))
                }
                onShowMessage("Đã xuất file phụ đề thành công!")
            } catch (e: Exception) {
                onShowMessage("Xuất file thất bại: ${e.localizedMessage ?: "Lỗi ghi file"}")
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Quick Action Import / Save / Export Strip
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = workspace.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (workspace.cues.isEmpty()) {
                                    "Chưa nạp phụ đề • Từ điển: $glossaryCount thuật ngữ"
                                } else {
                                    "${workspace.translatedCount}/${workspace.cues.size} dòng đã dịch • ${workspace.format.label} • $glossaryCount thuật ngữ"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (workspace.cues.isNotEmpty()) {
                            IconButton(
                                onClick = { viewModel.saveCurrentProjectToCloud() },
                                enabled = !workspace.savingProject,
                                modifier = Modifier.testTag("save_project_button")
                            ) {
                                if (workspace.savingProject) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(
                                        imageVector = if (workspace.unsavedChanges || workspace.activeProjectId == null) {
                                            Icons.Filled.CloudUpload
                                        } else {
                                            Icons.Filled.CloudDone
                                        },
                                        contentDescription = stringResource(R.string.save_project),
                                        tint = if (workspace.unsavedChanges) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.tertiary
                                        }
                                    )
                                }
                            }
                            IconButton(
                                onClick = { showExportDialog = true },
                                modifier = Modifier.testTag("export_subtitle_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = stringResource(R.string.export_subtitle),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                openSubtitleLauncher.launch(arrayOf("text/*", "application/x-subrip", "application/octet-stream", "*/*"))
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("import_file_button")
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Mở file", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        }
                        FilledTonalButton(
                            onClick = { showPasteDialog = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("paste_subtitle_button")
                        ) {
                            Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Dán SRT", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = { showSampleDialog = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("sample_subtitle_button")
                        ) {
                            Icon(Icons.Filled.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Mẫu thử", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    LanguageSelectorBar(
                        sourceLang = workspace.sourceLang,
                        targetLang = workspace.targetLang,
                        onSourceSelected = viewModel::updateSourceLang,
                        onTargetSelected = viewModel::updateTargetLang
                    )

                    TranslationStyleRow(
                        selectedStyle = workspace.style,
                        onStyleSelected = viewModel::updateStyle
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showAdvancedSettings = !showAdvancedSettings }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Tên dự án, ngữ cảnh phim & đồng bộ thời gian",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Icon(
                            imageVector = if (showAdvancedSettings) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = "Mở rộng tùy chọn",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    AnimatedVisibility(visible = showAdvancedSettings) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = workspace.title,
                                onValueChange = viewModel::updateProjectTitle,
                                label = { Text("Tên dự án") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = workspace.contextNote,
                                onValueChange = viewModel::updateContextNote,
                                label = { Text("Ngữ cảnh / Quy tắc xưng hô cho AI") },
                                placeholder = { Text("Ví dụ: Phim trinh thám, nhân vật chính xưng tôi - cô...") },
                                minLines = 2,
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (workspace.cues.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Dời mốc sub:",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedButton(
                                        onClick = { viewModel.shiftAllTimestamps(-500L) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("shift_minus_500")
                                    ) {
                                        Icon(Icons.Filled.FastRewind, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("-0.5s", style = MaterialTheme.typography.labelSmall)
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.shiftAllTimestamps(500L) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("shift_plus_500")
                                    ) {
                                        Icon(Icons.Filled.FastForward, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("+0.5s", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    // Primary AI Batch Translate CTA
                    if (workspace.translating) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val progress = if (workspace.translatedBatchTotal > 0) {
                                workspace.translatedBatchDone.toFloat() / workspace.translatedBatchTotal.toFloat()
                            } else 0f
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = MaterialTheme.colorScheme.secondary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "AI đang dịch ${workspace.translatedBatchDone}/${workspace.translatedBatchTotal} dòng...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                TextButton(
                                    onClick = viewModel::cancelBatchTranslation,
                                    modifier = Modifier.testTag("stop_translate_button")
                                ) {
                                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.stop_translation))
                                }
                            }
                        }
                    } else if (workspace.cues.isNotEmpty()) {
                        val hasUntranslated = workspace.translatedCount < workspace.cues.size
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { viewModel.translateAllCues(onlyUntranslated = false) },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("translate_all_button")
                            ) {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (workspace.translatedCount > 0) "Dịch lại toàn bộ" else stringResource(R.string.translate_all),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            if (hasUntranslated && workspace.translatedCount > 0) {
                                FilledTonalButton(
                                    onClick = { viewModel.translateAllCues(onlyUntranslated = true) },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("translate_remaining_button")
                                ) {
                                    Text("Dịch phần thiếu", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Error Banner
        if (workspace.errorBanner != null) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = workspace.errorBanner.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = viewModel::dismissErrorBanner) {
                            Text("Đóng", color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }
        }

        // Empty State or Search + Filter + Bilingual Cue Timeline
        if (workspace.cues.isEmpty()) {
            item {
                EmptyStudioHeroCard(
                    onOpenSample = { showSampleDialog = true },
                    onPaste = { showPasteDialog = true }
                )
            }
        } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = workspace.searchQuery,
                        onValueChange = viewModel::updateSearchQuery,
                        placeholder = { Text("Tìm kiếm câu thoại gốc, bản dịch hoặc số dòng...") },
                        leadingIcon = {
                            Icon(Icons.Filled.Search, contentDescription = null)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cue_search_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CueFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = workspace.filter == filter,
                                onClick = { viewModel.updateFilter(filter) },
                                label = { Text(filter.labelVi) }
                            )
                        }
                    }
                }
            }

            items(
                items = workspace.filteredCues,
                key = { it.index }
            ) { cue ->
                SubtitleCueCard(
                    cue = cue,
                    isRetranslating = workspace.translatingCueIndex == cue.index,
                    onEditClick = { editingCue = cue },
                    onRetranslateClick = { viewModel.retranslateSingleCue(cue) },
                    onExplainClick = { viewModel.explainCue(cue) }
                )
            }
        }
    }

    if (showPasteDialog) {
        PasteSubtitleDialog(
            onDismiss = { showPasteDialog = false },
            onConfirm = { title, raw ->
                showPasteDialog = false
                viewModel.importSubtitleContent(title, raw)
            }
        )
    }

    if (showSampleDialog) {
        SamplePickerDialog(
            onDismiss = { showSampleDialog = false },
            onSelect = { preset ->
                showSampleDialog = false
                viewModel.loadSamplePreset(preset)
            }
        )
    }

    editingCue?.let { cue ->
        CueEditDialog(
            cue = cue,
            onDismiss = { editingCue = null },
            onSave = { updatedText ->
                viewModel.updateCueTranslation(cue.index, updatedText)
                editingCue = null
            }
        )
    }

    if (showExportDialog) {
        ExportSubtitleDialog(
            defaultFormat = workspace.format,
            onDismiss = { showExportDialog = false },
            onSaveToFile = { format, mode ->
                showExportDialog = false
                val exported = viewModel.buildExportContent(format, mode)
                pendingExportText = exported
                val safeName = workspace.title.replace(Regex("[^a-zA-Z0-9_\\- ]"), "").trim()
                    .ifBlank { "twinsub_export" }
                createSubtitleLauncher.launch("${safeName}_${mode.name.lowercase()}.${format.extension}")
            },
            onCopyText = { format, mode ->
                showExportDialog = false
                val exported = viewModel.buildExportContent(format, mode)
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("TwinSub Subtitle", exported))
                onShowMessage("Đã sao chép toàn bộ nội dung ${format.label} vào bộ nhớ tạm.")
            },
            onShareText = { format, mode ->
                showExportDialog = false
                val exported = viewModel.buildExportContent(format, mode)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "${workspace.title}.${format.extension}")
                    putExtra(Intent.EXTRA_TEXT, exported)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Chia sẻ phụ đề"))
            }
        )
    }

    ExplainCueBottomSheet(
        state = explainState,
        onDismiss = viewModel::dismissExplainSheet
    )
}

@Composable
private fun SubtitleCueCard(
    cue: SubtitleCue,
    isRetranslating: Boolean,
    onEditClick: () -> Unit,
    onRetranslateClick: () -> Unit,
    onExplainClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (cue.translatedText.isNotBlank()) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onEditClick)
            .testTag("cue_card_${cue.index}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "#${cue.index}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = "${SubtitleParser.formatTimestamp(cue.startMs)} → ${SubtitleParser.formatTimestamp(cue.endMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(
                        onClick = onExplainClick,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Psychology,
                            contentDescription = "Giải nghĩa AI",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onRetranslateClick,
                        enabled = !isRetranslating,
                        modifier = Modifier.size(36.dp)
                    ) {
                        if (isRetranslating) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Dịch lại bằng AI",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onEditClick,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Chỉnh sửa bản dịch",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Original track
            Text(
                text = cue.originalText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Translated track
            Surface(
                color = if (cue.translatedText.isNotBlank()) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = cue.translatedText.ifBlank { "Chưa dịch — bấm Dịch AI hoặc chạm để nhập tay" },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (cue.translatedText.isNotBlank()) FontWeight.Medium else FontWeight.Normal
                    ),
                    color = if (cue.translatedText.isNotBlank()) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyStudioHeroCard(
    onOpenSample: () -> Unit,
    onPaste: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(155.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_studio_hero_1796613015622),
                    contentDescription = "TwinSub Studio artwork",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, MaterialTheme.colorScheme.surface)
                            )
                        )
                )
            }
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.no_cues_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.no_cues_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onOpenSample,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("empty_open_sample_button")
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Thử mẫu ngay")
                    }
                    OutlinedButton(
                        onClick = onPaste,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("empty_paste_button")
                    ) {
                        Text("Dán văn bản")
                    }
                }
            }
        }
    }
}

private fun resolveDisplayName(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (nameIndex >= 0 && cursor.moveToFirst()) {
            return cursor.getString(nameIndex).orEmpty()
        }
    }
    return uri.lastPathSegment.orEmpty()
}
