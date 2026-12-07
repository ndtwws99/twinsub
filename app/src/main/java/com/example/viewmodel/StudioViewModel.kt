package com.example.viewmodel

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AiTranslationService
import com.example.data.TwinSubRepository
import com.example.domain.CueFilter
import com.example.domain.DataUiState
import com.example.domain.DualExportMode
import com.example.domain.GlossaryCategory
import com.example.domain.GlossaryTerm
import com.example.domain.LanguageOption
import com.example.domain.QuickTranslation
import com.example.domain.SampleSubtitlePreset
import com.example.domain.SubtitleColorPreset
import com.example.domain.SubtitleCue
import com.example.domain.SubtitleDisplayMode
import com.example.domain.SubtitleFormat
import com.example.domain.SubtitleParser
import com.example.domain.SubtitleProject
import com.example.domain.TranslationStyle
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "StudioViewModel"
private const val BATCH_SIZE = 16

data class WorkspaceUiState(
    val activeProjectId: String? = null,
    val title: String = "Dự án phụ đề mới",
    val format: SubtitleFormat = SubtitleFormat.SRT,
    val sourceLang: LanguageOption = LanguageOption.AUTO,
    val targetLang: LanguageOption = LanguageOption.VI,
    val style: TranslationStyle = TranslationStyle.NATURAL,
    val contextNote: String = "",
    val cues: List<SubtitleCue> = emptyList(),
    val searchQuery: String = "",
    val filter: CueFilter = CueFilter.ALL,
    val translating: Boolean = false,
    val translatedBatchDone: Int = 0,
    val translatedBatchTotal: Int = 0,
    val translatingCueIndex: Int? = null,
    val savingProject: Boolean = false,
    val unsavedChanges: Boolean = false,
    val errorBanner: String? = null,
    val statusMessage: String? = null
) {
    val translatedCount: Int get() = cues.count { it.translatedText.isNotBlank() }

    val filteredCues: List<SubtitleCue>
        get() {
            val q = searchQuery.trim().lowercase()
            return cues.filter { cue ->
                val matchesFilter = when (filter) {
                    CueFilter.ALL -> true
                    CueFilter.TRANSLATED -> cue.translatedText.isNotBlank()
                    CueFilter.UNTRANSLATED -> cue.translatedText.isBlank()
                }
                val matchesQuery = q.isEmpty() ||
                    cue.originalText.lowercase().contains(q) ||
                    cue.translatedText.lowercase().contains(q) ||
                    cue.index.toString() == q
                matchesFilter && matchesQuery
            }
        }
}

data class ExplainSheetState(
    val visible: Boolean = false,
    val cueIndex: Int? = null,
    val originalText: String = "",
    val translatedText: String = "",
    val loading: Boolean = false,
    val content: String = "",
    val error: String? = null
)

data class QuickTranslateUiState(
    val inputText: String = "",
    val sourceLang: LanguageOption = LanguageOption.AUTO,
    val targetLang: LanguageOption = LanguageOption.VI,
    val style: TranslationStyle = TranslationStyle.NATURAL,
    val translating: Boolean = false,
    val outputText: String = "",
    val analyzing: Boolean = false,
    val analysisText: String = "",
    val saving: Boolean = false,
    val error: String? = null
)

data class VideoPlayerUiState(
    val videoUri: Uri? = null,
    val videoName: String = "",
    val displayMode: SubtitleDisplayMode = SubtitleDisplayMode.DUAL,
    val fontSizeSp: Float = 16f,
    val backgroundAlpha: Float = 0.72f,
    val colorPreset: SubtitleColorPreset = SubtitleColorPreset.CINEMA_AMBER,
    val playbackSpeed: Float = 1.0f,
    val timeShiftMs: Long = 0L
)

class StudioViewModel(
    private val repository: TwinSubRepository,
    private val aiService: AiTranslationService,
    val currentUserId: String
) : ViewModel() {

    val projectsState: StateFlow<DataUiState<List<SubtitleProject>>> =
        repository.observeProjects(currentUserId)
            .map<List<SubtitleProject>, DataUiState<List<SubtitleProject>>> { DataUiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing projects", rootError)
                emit(DataUiState.Error(rootError.localizedMessage ?: "Không thể tải danh sách dự án."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = DataUiState.Loading
            )

    val glossaryState: StateFlow<DataUiState<List<GlossaryTerm>>> =
        repository.observeGlossary(currentUserId)
            .map<List<GlossaryTerm>, DataUiState<List<GlossaryTerm>>> { DataUiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing glossary", rootError)
                emit(DataUiState.Error(rootError.localizedMessage ?: "Không thể tải từ điển thuật ngữ."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = DataUiState.Loading
            )

    val historyState: StateFlow<DataUiState<List<QuickTranslation>>> =
        repository.observeHistory(currentUserId)
            .map<List<QuickTranslation>, DataUiState<List<QuickTranslation>>> { DataUiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing history", rootError)
                emit(DataUiState.Error(rootError.localizedMessage ?: "Không thể tải lịch sử dịch."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = DataUiState.Loading
            )

    private val _workspace = MutableStateFlow(WorkspaceUiState())
    val workspace: StateFlow<WorkspaceUiState> = _workspace.asStateFlow()

    private val _explainSheet = MutableStateFlow(ExplainSheetState())
    val explainSheet: StateFlow<ExplainSheetState> = _explainSheet.asStateFlow()

    private val _quickTranslate = MutableStateFlow(QuickTranslateUiState())
    val quickTranslate: StateFlow<QuickTranslateUiState> = _quickTranslate.asStateFlow()

    private val _videoPlayer = MutableStateFlow(VideoPlayerUiState())
    val videoPlayer: StateFlow<VideoPlayerUiState> = _videoPlayer.asStateFlow()

    private var batchTranslationJob: Job? = null
    private var explainJob: Job? = null
    private var quickTranslateJob: Job? = null
    private var quickAnalyzeJob: Job? = null

    private fun currentGlossary(): List<GlossaryTerm> =
        (glossaryState.value as? DataUiState.Success)?.data.orEmpty()

    fun consumeStatusMessage() {
        _workspace.update { it.copy(statusMessage = null) }
    }

    fun dismissErrorBanner() {
        _workspace.update { it.copy(errorBanner = null) }
    }

    fun importSubtitleContent(title: String, rawContent: String) {
        cancelBatchTranslation()
        val parsed = SubtitleParser.parse(rawContent)
        if (parsed.cues.isEmpty()) {
            _workspace.update {
                it.copy(errorBanner = "Không nhận diện được dòng phụ đề hợp lệ trong nội dung đã nhập.")
            }
            return
        }
        _workspace.update {
            it.copy(
                activeProjectId = null,
                title = title.trim().ifBlank { "Phụ đề đã nhập" }.take(120),
                format = parsed.format,
                cues = parsed.cues,
                searchQuery = "",
                filter = CueFilter.ALL,
                unsavedChanges = true,
                errorBanner = null,
                statusMessage = "Đã nạp ${parsed.cues.size} dòng phụ đề (${parsed.format.label})."
            )
        }
    }

    fun loadSamplePreset(preset: SampleSubtitlePreset) {
        cancelBatchTranslation()
        val parsed = SubtitleParser.parse(preset.rawSrt)
        _workspace.update {
            it.copy(
                activeProjectId = null,
                title = preset.title,
                format = parsed.format,
                sourceLang = preset.sourceLang,
                targetLang = preset.targetLang,
                style = preset.style,
                contextNote = preset.contextNote,
                cues = parsed.cues,
                searchQuery = "",
                filter = CueFilter.ALL,
                unsavedChanges = true,
                errorBanner = null,
                statusMessage = "Đã mở mẫu \"${preset.title}\" (${parsed.cues.size} dòng)."
            )
        }
    }

    fun loadSavedProject(project: SubtitleProject) {
        cancelBatchTranslation()
        val mergedCues = SubtitleParser.mergeOriginalAndTranslated(project.rawSrt, project.translatedSrt)
        _workspace.update {
            it.copy(
                activeProjectId = project.id.ifBlank { null },
                title = project.title.ifBlank { "Dự án phụ đề" },
                format = SubtitleFormat.fromRaw(project.format),
                sourceLang = LanguageOption.fromCode(project.sourceLang),
                targetLang = LanguageOption.fromCode(project.targetLang),
                style = TranslationStyle.fromRaw(project.style),
                contextNote = project.contextNote,
                cues = mergedCues,
                searchQuery = "",
                filter = CueFilter.ALL,
                unsavedChanges = false,
                errorBanner = null,
                statusMessage = "Đã mở dự án \"${project.title}\"."
            )
        }
    }

    fun updateProjectTitle(title: String) {
        _workspace.update { it.copy(title = title.take(120), unsavedChanges = true) }
    }

    fun updateSourceLang(lang: LanguageOption) {
        _workspace.update { it.copy(sourceLang = lang, unsavedChanges = true) }
    }

    fun updateTargetLang(lang: LanguageOption) {
        _workspace.update { it.copy(targetLang = lang, unsavedChanges = true) }
    }

    fun updateStyle(style: TranslationStyle) {
        _workspace.update { it.copy(style = style, unsavedChanges = true) }
    }

    fun updateContextNote(note: String) {
        _workspace.update { it.copy(contextNote = note.take(600), unsavedChanges = true) }
    }

    fun updateSearchQuery(query: String) {
        _workspace.update { it.copy(searchQuery = query) }
    }

    fun updateFilter(filter: CueFilter) {
        _workspace.update { it.copy(filter = filter) }
    }

    fun updateCueTranslation(cueIndex: Int, newTranslation: String) {
        _workspace.update { state ->
            val updated = state.cues.map { cue ->
                if (cue.index == cueIndex) cue.copy(translatedText = newTranslation) else cue
            }
            state.copy(cues = updated, unsavedChanges = true)
        }
    }

    fun shiftAllTimestamps(deltaMs: Long) {
        _workspace.update { state ->
            if (state.cues.isEmpty()) return@update state
            state.copy(
                cues = SubtitleParser.shiftTimestamps(state.cues, deltaMs),
                unsavedChanges = true,
                statusMessage = if (deltaMs > 0) "Đã dời phụ đề +${deltaMs}ms" else "Đã dời phụ đề ${deltaMs}ms"
            )
        }
    }

    fun cancelBatchTranslation() {
        batchTranslationJob?.cancel()
        batchTranslationJob = null
        _workspace.update {
            it.copy(translating = false, translatingCueIndex = null)
        }
    }

    fun translateAllCues(onlyUntranslated: Boolean = false) {
        val snapshot = _workspace.value
        if (snapshot.cues.isEmpty()) {
            _workspace.update { it.copy(errorBanner = "Hãy nhập hoặc mở mẫu phụ đề trước khi dịch.") }
            return
        }
        val targets = if (onlyUntranslated) {
            snapshot.cues.filter { it.translatedText.isBlank() }
        } else {
            snapshot.cues
        }
        if (targets.isEmpty()) {
            _workspace.update { it.copy(statusMessage = "Tất cả các dòng phụ đề đều đã được dịch.") }
            return
        }

        batchTranslationJob?.cancel()
        batchTranslationJob = viewModelScope.launch {
            _workspace.update {
                it.copy(
                    translating = true,
                    translatedBatchDone = 0,
                    translatedBatchTotal = targets.size,
                    errorBanner = null
                )
            }
            try {
                val glossary = currentGlossary()
                val chunks = targets.chunked(BATCH_SIZE)
                var completedCount = 0

                for (chunk in chunks) {
                    val currentCues = _workspace.value.cues
                    val firstIdx = chunk.first().index
                    val prevContext = currentCues
                        .filter { it.index < firstIdx && it.translatedText.isNotBlank() }
                        .takeLast(2)

                    val translatedMap = aiService.translateSubtitleBatch(
                        batch = chunk,
                        previousContext = prevContext,
                        sourceLang = _workspace.value.sourceLang,
                        targetLang = _workspace.value.targetLang,
                        style = _workspace.value.style,
                        contextNote = _workspace.value.contextNote,
                        glossary = glossary
                    )

                    completedCount += chunk.size
                    _workspace.update { state ->
                        val updatedCues = state.cues.map { cue ->
                            val newText = translatedMap[cue.index]
                            if (newText != null) cue.copy(translatedText = newText) else cue
                        }
                        state.copy(
                            cues = updatedCues,
                            translatedBatchDone = completedCount,
                            unsavedChanges = true
                        )
                    }
                }
                _workspace.update {
                    it.copy(
                        translating = false,
                        statusMessage = "Hoàn tất dịch AI ${targets.size} dòng phụ đề!"
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Batch translation timed out", e)
                _workspace.update {
                    it.copy(
                        translating = false,
                        errorBanner = "Quá thời gian chờ AI. Bạn có thể bấm dịch tiếp các dòng còn lại."
                    )
                }
            } catch (e: CancellationException) {
                _workspace.update { it.copy(translating = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Batch translation failed", e)
                _workspace.update {
                    it.copy(
                        translating = false,
                        errorBanner = e.localizedMessage ?: "Dịch AI thất bại. Vui lòng thử lại."
                    )
                }
            }
        }
    }

    fun retranslateSingleCue(cue: SubtitleCue) {
        if (_workspace.value.translating) return
        viewModelScope.launch {
            _workspace.update { it.copy(translatingCueIndex = cue.index, errorBanner = null) }
            try {
                val prevContext = _workspace.value.cues
                    .filter { it.index < cue.index && it.translatedText.isNotBlank() }
                    .takeLast(2)
                val map = aiService.translateSubtitleBatch(
                    batch = listOf(cue),
                    previousContext = prevContext,
                    sourceLang = _workspace.value.sourceLang,
                    targetLang = _workspace.value.targetLang,
                    style = _workspace.value.style,
                    contextNote = _workspace.value.contextNote,
                    glossary = currentGlossary()
                )
                val newText = map[cue.index]
                if (!newText.isNullOrBlank()) {
                    _workspace.update { state ->
                        state.copy(
                            cues = state.cues.map { item ->
                                if (item.index == cue.index) item.copy(translatedText = newText) else item
                            },
                            translatingCueIndex = null,
                            unsavedChanges = true,
                            statusMessage = "Đã dịch lại dòng #${cue.index}."
                        )
                    }
                } else {
                    _workspace.update {
                        it.copy(
                            translatingCueIndex = null,
                            errorBanner = "AI không trả về bản dịch cho dòng #${cue.index}."
                        )
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Single cue translation timed out", e)
                _workspace.update {
                    it.copy(
                        translatingCueIndex = null,
                        errorBanner = "Quá thời gian chờ AI cho dòng #${cue.index}."
                    )
                }
            } catch (e: CancellationException) {
                _workspace.update { it.copy(translatingCueIndex = null) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Single cue translation failed", e)
                _workspace.update {
                    it.copy(
                        translatingCueIndex = null,
                        errorBanner = e.localizedMessage ?: "Không thể dịch lại dòng #${cue.index}."
                    )
                }
            }
        }
    }

    fun explainCue(cue: SubtitleCue) {
        explainJob?.cancel()
        _explainSheet.value = ExplainSheetState(
            visible = true,
            cueIndex = cue.index,
            originalText = cue.originalText,
            translatedText = cue.translatedText,
            loading = true,
            content = "",
            error = null
        )
        explainJob = viewModelScope.launch {
            try {
                val result = aiService.explainTextStream(
                    originalText = cue.originalText,
                    translatedText = cue.translatedText,
                    sourceLang = _workspace.value.sourceLang,
                    targetLang = _workspace.value.targetLang,
                    onChunk = { partial ->
                        _explainSheet.update {
                            it.copy(loading = false, content = partial)
                        }
                    }
                )
                if (result.isBlank()) {
                    _explainSheet.update {
                        it.copy(loading = false, error = "AI không trả về nội dung giải thích.")
                    }
                } else {
                    _explainSheet.update {
                        it.copy(loading = false, content = result)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Explain cue timed out", e)
                _explainSheet.update {
                    it.copy(loading = false, error = "Quá thời gian chờ giải thích AI. Hãy thử lại.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Explain cue failed", e)
                _explainSheet.update {
                    it.copy(loading = false, error = e.localizedMessage ?: "Không thể phân tích câu thoại.")
                }
            }
        }
    }

    fun dismissExplainSheet() {
        explainJob?.cancel()
        _explainSheet.update { it.copy(visible = false) }
    }

    fun saveCurrentProjectToCloud() {
        val state = _workspace.value
        if (state.cues.isEmpty()) {
            _workspace.update { it.copy(errorBanner = "Chưa có phụ đề nào để lưu.") }
            return
        }
        viewModelScope.launch {
            _workspace.update { it.copy(savingProject = true, errorBanner = null) }
            val rawSrt = SubtitleParser.serializeOriginalOnly(state.cues, state.format)
            val translatedSrt = SubtitleParser.serializeTranslatedOnly(state.cues, state.format)
            val result = repository.saveProject(
                userId = currentUserId,
                existingProjectId = state.activeProjectId,
                title = state.title,
                sourceLang = state.sourceLang.code,
                targetLang = state.targetLang.code,
                style = state.style,
                contextNote = state.contextNote,
                format = state.format,
                cueCount = state.cues.size,
                translatedCount = state.translatedCount,
                rawSrt = rawSrt,
                translatedSrt = translatedSrt
            )
            result.fold(
                onSuccess = { savedId ->
                    _workspace.update {
                        it.copy(
                            activeProjectId = savedId,
                            savingProject = false,
                            unsavedChanges = false,
                            statusMessage = "Đã đồng bộ dự án lên đám mây."
                        )
                    }
                },
                onFailure = { err ->
                    _workspace.update {
                        it.copy(
                            savingProject = false,
                            errorBanner = err.localizedMessage ?: "Không thể lưu dự án lên đám mây."
                        )
                    }
                }
            )
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            val result = repository.deleteProject(currentUserId, projectId)
            result.fold(
                onSuccess = {
                    _workspace.update { state ->
                        state.copy(
                            activeProjectId = if (state.activeProjectId == projectId) null else state.activeProjectId,
                            statusMessage = "Đã xóa dự án."
                        )
                    }
                },
                onFailure = { err ->
                    _workspace.update {
                        it.copy(errorBanner = err.localizedMessage ?: "Không thể xóa dự án.")
                    }
                }
            )
        }
    }

    fun buildExportContent(format: SubtitleFormat, mode: DualExportMode): String {
        return SubtitleParser.serialize(_workspace.value.cues, format, mode)
    }

    // --- Glossary CRUD ---

    fun saveGlossaryTerm(
        existingTermId: String?,
        sourceTerm: String,
        targetTerm: String,
        category: GlossaryCategory,
        note: String
    ) {
        viewModelScope.launch {
            val result = repository.saveGlossaryTerm(
                userId = currentUserId,
                existingTermId = existingTermId,
                sourceTerm = sourceTerm,
                targetTerm = targetTerm,
                category = category,
                note = note
            )
            result.fold(
                onSuccess = {
                    _workspace.update {
                        it.copy(statusMessage = "Đã lưu thuật ngữ \"$sourceTerm → $targetTerm\".")
                    }
                },
                onFailure = { err ->
                    _workspace.update {
                        it.copy(errorBanner = err.localizedMessage ?: "Không thể lưu thuật ngữ.")
                    }
                }
            )
        }
    }

    fun deleteGlossaryTerm(termId: String) {
        viewModelScope.launch {
            val result = repository.deleteGlossaryTerm(currentUserId, termId)
            result.onFailure { err ->
                _workspace.update {
                    it.copy(errorBanner = err.localizedMessage ?: "Không thể xóa thuật ngữ.")
                }
            }
        }
    }

    // --- Quick Translate Tab ---

    fun updateQuickInput(text: String) {
        _quickTranslate.update { it.copy(inputText = text.take(5000), error = null) }
    }

    fun updateQuickSourceLang(lang: LanguageOption) {
        _quickTranslate.update { it.copy(sourceLang = lang) }
    }

    fun updateQuickTargetLang(lang: LanguageOption) {
        _quickTranslate.update { it.copy(targetLang = lang) }
    }

    fun updateQuickStyle(style: TranslationStyle) {
        _quickTranslate.update { it.copy(style = style) }
    }

    fun swapQuickLanguages() {
        _quickTranslate.update { state ->
            if (state.sourceLang == LanguageOption.AUTO) {
                state.copy(
                    sourceLang = state.targetLang,
                    targetLang = LanguageOption.VI,
                    inputText = state.outputText.ifBlank { state.inputText },
                    outputText = ""
                )
            } else {
                state.copy(
                    sourceLang = state.targetLang,
                    targetLang = state.sourceLang,
                    inputText = state.outputText.ifBlank { state.inputText },
                    outputText = ""
                )
            }
        }
    }

    fun runQuickTranslate() {
        val state = _quickTranslate.value
        val input = state.inputText.trim()
        if (input.isEmpty()) {
            _quickTranslate.update { it.copy(error = "Hãy nhập đoạn văn hoặc lời thoại cần dịch.") }
            return
        }
        quickTranslateJob?.cancel()
        quickTranslateJob = viewModelScope.launch {
            _quickTranslate.update {
                it.copy(translating = true, outputText = "", analysisText = "", error = null)
            }
            try {
                val result = aiService.translateTextStream(
                    text = input,
                    sourceLang = state.sourceLang,
                    targetLang = state.targetLang,
                    style = state.style,
                    glossary = currentGlossary(),
                    onChunk = { partial ->
                        _quickTranslate.update { it.copy(outputText = partial) }
                    }
                )
                if (result.isBlank()) {
                    _quickTranslate.update {
                        it.copy(translating = false, error = "AI trả về kết quả trống.")
                    }
                } else {
                    _quickTranslate.update {
                        it.copy(translating = false, outputText = result)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Quick translate timed out", e)
                _quickTranslate.update {
                    it.copy(translating = false, error = "Quá thời gian chờ AI. Vui lòng thử lại.")
                }
            } catch (e: CancellationException) {
                _quickTranslate.update { it.copy(translating = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Quick translate failed", e)
                _quickTranslate.update {
                    it.copy(translating = false, error = e.localizedMessage ?: "Dịch nhanh thất bại.")
                }
            }
        }
    }

    fun runQuickAnalysis() {
        val state = _quickTranslate.value
        val input = state.inputText.trim()
        if (input.isEmpty()) return
        quickAnalyzeJob?.cancel()
        quickAnalyzeJob = viewModelScope.launch {
            _quickTranslate.update { it.copy(analyzing = true, analysisText = "", error = null) }
            try {
                val result = aiService.explainTextStream(
                    originalText = input,
                    translatedText = state.outputText,
                    sourceLang = state.sourceLang,
                    targetLang = state.targetLang,
                    onChunk = { partial ->
                        _quickTranslate.update { it.copy(analysisText = partial) }
                    }
                )
                _quickTranslate.update { it.copy(analyzing = false, analysisText = result) }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Quick analysis timed out", e)
                _quickTranslate.update {
                    it.copy(analyzing = false, error = "Quá thời gian phân tích ngữ nghĩa.")
                }
            } catch (e: CancellationException) {
                _quickTranslate.update { it.copy(analyzing = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Quick analysis failed", e)
                _quickTranslate.update {
                    it.copy(analyzing = false, error = e.localizedMessage ?: "Không thể phân tích văn bản.")
                }
            }
        }
    }

    fun saveQuickTranslationToHistory() {
        val state = _quickTranslate.value
        if (state.inputText.isBlank() || state.outputText.isBlank()) return
        viewModelScope.launch {
            _quickTranslate.update { it.copy(saving = true) }
            val result = repository.saveQuickTranslation(
                userId = currentUserId,
                sourceText = state.inputText,
                translatedText = state.outputText,
                sourceLang = state.sourceLang.code,
                targetLang = state.targetLang.code,
                style = state.style,
                notes = state.analysisText
            )
            result.fold(
                onSuccess = {
                    _quickTranslate.update { it.copy(saving = false) }
                    _workspace.update { it.copy(statusMessage = "Đã lưu bản dịch vào lịch sử.") }
                },
                onFailure = { err ->
                    _quickTranslate.update {
                        it.copy(saving = false, error = err.localizedMessage ?: "Không thể lưu lịch sử.")
                    }
                }
            )
        }
    }

    fun deleteHistoryEntry(entryId: String) {
        viewModelScope.launch {
            repository.deleteQuickTranslation(currentUserId, entryId)
        }
    }

    fun restoreHistoryEntry(entry: QuickTranslation) {
        _quickTranslate.update {
            it.copy(
                inputText = entry.sourceText,
                outputText = entry.translatedText,
                sourceLang = LanguageOption.fromCode(entry.sourceLang),
                targetLang = LanguageOption.fromCode(entry.targetLang),
                style = TranslationStyle.fromRaw(entry.style),
                analysisText = entry.notes,
                error = null
            )
        }
    }

    // --- Video Player State ---

    fun selectVideo(uri: Uri, displayName: String) {
        _videoPlayer.update { it.copy(videoUri = uri, videoName = displayName) }
    }

    fun updateVideoDisplayMode(mode: SubtitleDisplayMode) {
        _videoPlayer.update { it.copy(displayMode = mode) }
    }

    fun updateVideoFontSize(sizeSp: Float) {
        _videoPlayer.update { it.copy(fontSizeSp = sizeSp.coerceIn(12f, 26f)) }
    }

    fun updateVideoBgAlpha(alpha: Float) {
        _videoPlayer.update { it.copy(backgroundAlpha = alpha.coerceIn(0f, 0.95f)) }
    }

    fun updateVideoColorPreset(preset: SubtitleColorPreset) {
        _videoPlayer.update { it.copy(colorPreset = preset) }
    }

    fun updateVideoSpeed(speed: Float) {
        _videoPlayer.update { it.copy(playbackSpeed = speed) }
    }

    fun adjustVideoTimeShift(deltaMs: Long) {
        _videoPlayer.update { it.copy(timeShiftMs = it.timeShiftMs + deltaMs) }
    }

    fun resetVideoTimeShift() {
        _videoPlayer.update { it.copy(timeShiftMs = 0L) }
    }
}
