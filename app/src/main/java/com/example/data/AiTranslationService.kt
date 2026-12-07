package com.example.data

import android.util.Log
import com.example.domain.GlossaryTerm
import com.example.domain.LanguageOption
import com.example.domain.SubtitleCue
import com.example.domain.TranslationStyle
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiTranslationService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class AiTranslationService {

    private val batchTranslationSchema: Schema = Schema.obj(
        properties = mapOf(
            "translations" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "id" to Schema.integer(description = "Exact cue index from input"),
                        "text" to Schema.string(description = "Translated subtitle text for this cue")
                    )
                ),
                description = "Translated subtitle cues matching every input cue index 1-to-1"
            )
        )
    )

    private fun structuredConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = batchTranslationSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryStructuredModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = structuredConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackStructuredModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = structuredConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = textConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = textConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    /**
     * Translates a batch of subtitle cues with structured JSON output so indices & timestamps
     * remain 100% locked to the original subtitle track.
     */
    suspend fun translateSubtitleBatch(
        batch: List<SubtitleCue>,
        previousContext: List<SubtitleCue>,
        sourceLang: LanguageOption,
        targetLang: LanguageOption,
        style: TranslationStyle,
        contextNote: String,
        glossary: List<GlossaryTerm>
    ): Map<Int, String> {
        val prompt = buildBatchPrompt(
            batch = batch,
            previousContext = previousContext,
            sourceLang = sourceLang,
            targetLang = targetLang,
            style = style,
            contextNote = contextNote,
            glossary = glossary
        )

        val jsonString = runWithFallback(
            primary = primaryStructuredModel,
            fallback = fallbackStructuredModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            error("AI trả về kết quả trống cho nhóm phụ đề này.")
        }

        val root = JSONObject(jsonString)
        val array = root.getJSONArray("translations")
        val result = LinkedHashMap<Int, String>(array.length())
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val id = item.getInt("id")
            val text = item.getString("text").trim()
            result[id] = text
        }
        return result
    }

    /**
     * Streams quick text translation directly to the UI callback.
     */
    suspend fun translateTextStream(
        text: String,
        sourceLang: LanguageOption,
        targetLang: LanguageOption,
        style: TranslationStyle,
        glossary: List<GlossaryTerm>,
        onChunk: (String) -> Unit
    ): String {
        val glossaryBlock = formatGlossary(glossary)
        val sourceDesc = if (sourceLang == LanguageOption.AUTO) {
            "the detected source language"
        } else {
            sourceLang.englishName
        }

        val prompt = buildString {
            appendLine("You are an expert subtitle and dialogue translator.")
            appendLine("Translate the following text from $sourceDesc into ${targetLang.englishName}.")
            appendLine("Style directive: ${style.promptDirective}")
            if (glossaryBlock.isNotEmpty()) {
                appendLine()
                appendLine("Mandatory Glossary (always obey these translations):")
                appendLine(glossaryBlock)
            }
            appendLine()
            appendLine("Output ONLY the translated text without quotes, explanations, or markdown wrappers.")
            appendLine()
            appendLine("TEXT TO TRANSLATE:")
            append(text.trim())
        }

        return runWithFallback(
            primary = primaryTextModel,
            fallback = fallbackTextModel
        ) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onChunk(accumulated.toString())
                }
            }
            accumulated.toString().trim()
        }
    }

    /**
     * Streams an AI linguistic & cultural explanation (idioms, slang, grammar, nuance) in Vietnamese.
     */
    suspend fun explainTextStream(
        originalText: String,
        translatedText: String,
        sourceLang: LanguageOption,
        targetLang: LanguageOption,
        onChunk: (String) -> Unit
    ): String {
        val prompt = buildString {
            appendLine("Bạn là chuyên gia ngôn ngữ học và biên dịch phụ đề phim.")
            appendLine("Hãy giải thích ngắn gọn, rõ ràng bằng tiếng Việt cho câu thoại sau:")
            appendLine("- Câu gốc (${sourceLang.labelVi}): $originalText")
            if (translatedText.isNotBlank()) {
                appendLine("- Bản dịch (${targetLang.labelVi}): $translatedText")
            }
            appendLine()
            appendLine("Hãy trình bày gọn gàng gồm:")
            appendLine("1. Từ vựng / Thành ngữ / Tiếng lóng nổi bật (nếu có)")
            appendLine("2. Sắc thái ngữ cảnh & cách dùng tự nhiên")
            appendLine("3. Một gợi ý cách dịch thay thế hay hơn (nếu phù hợp)")
            appendLine("Giữ câu trả lời ngắn gọn, dễ đọc trên điện thoại, không dùng bảng Markdown phức tạp.")
        }

        return runWithFallback(
            primary = primaryTextModel,
            fallback = fallbackTextModel
        ) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onChunk(accumulated.toString())
                }
            }
            accumulated.toString().trim()
        }
    }

    private fun buildBatchPrompt(
        batch: List<SubtitleCue>,
        previousContext: List<SubtitleCue>,
        sourceLang: LanguageOption,
        targetLang: LanguageOption,
        style: TranslationStyle,
        contextNote: String,
        glossary: List<GlossaryTerm>
    ): String = buildString {
        val sourceDesc = if (sourceLang == LanguageOption.AUTO) {
            "the detected source language"
        } else {
            sourceLang.englishName
        }

        appendLine("You are TwinSub, an elite cinematic subtitle translator.")
        appendLine("Translate EVERY subtitle cue from $sourceDesc into ${targetLang.englishName}.")
        appendLine("Style directive: ${style.promptDirective}")
        appendLine("Strict rules:")
        appendLine("- Return one item in `translations` for EVERY input cue, using the exact integer `id`.")
        appendLine("- Keep line lengths readable for video subtitles; preserve line breaks only when natural.")
        appendLine("- Do NOT merge, split, skip, or add explanations outside the translation text.")

        if (contextNote.isNotBlank()) {
            appendLine()
            appendLine("Film / Context Notes:")
            appendLine(contextNote.trim())
        }

        val glossaryBlock = formatGlossary(glossary)
        if (glossaryBlock.isNotEmpty()) {
            appendLine()
            appendLine("Mandatory Glossary (must match consistently):")
            appendLine(glossaryBlock)
        }

        if (previousContext.isNotEmpty()) {
            appendLine()
            appendLine("Previous translated cues (context only — DO NOT include these in output):")
            previousContext.forEach { prev ->
                appendLine("[#${prev.index}] ${prev.originalText.replace("\n", " / ")} => ${prev.translatedText.replace("\n", " / ")}")
            }
        }

        appendLine()
        appendLine("Cues to translate:")
        batch.forEach { cue ->
            appendLine("ID=${cue.index}: ${cue.originalText.replace("\n", " \\n ")}")
        }
    }

    private fun formatGlossary(glossary: List<GlossaryTerm>): String {
        if (glossary.isEmpty()) return ""
        return glossary.take(40).joinToString("\n") { term ->
            val noteSuffix = if (term.note.isNotBlank()) " (${term.note})" else ""
            "- ${term.sourceTerm} -> ${term.targetTerm}$noteSuffix"
        }
    }
}
