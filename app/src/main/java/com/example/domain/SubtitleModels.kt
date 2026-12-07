package com.example.domain

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

data class SubtitleCue(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val originalText: String,
    val translatedText: String = ""
)

enum class SubtitleFormat(val label: String, val extension: String) {
    SRT("SRT", "srt"),
    VTT("WebVTT", "vtt");

    companion object {
        fun fromRaw(raw: String?): SubtitleFormat =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SRT
    }
}

enum class TranslationStyle(
    val labelVi: String,
    val shortDesc: String,
    val promptDirective: String
) {
    NATURAL(
        labelVi = "Phim / Tự nhiên",
        shortDesc = "Trôi chảy, giàu cảm xúc, đúng văn nói phim ảnh",
        promptDirective = "Natural cinematic subtitle translation: fluent, emotionally resonant, idiomatic dialogue that sounds like real spoken language rather than word-for-word literal translation."
    ),
    ACADEMIC(
        labelVi = "Học thuật / Chuẩn xác",
        shortDesc = "Trang trọng, chính xác thuật ngữ cho bài giảng & tài liệu",
        promptDirective = "Accurate, clear, formal translation suitable for lectures, documentaries, technical tutorials, and courses. Preserve exact technical meaning."
    ),
    ANIME_WUXIA(
        labelVi = "Anime / Cổ trang",
        shortDesc = "Xưng hô giàu sắc thái, hợp anime, tiên hiệp, kiếm hiệp",
        promptDirective = "Expressive anime/wuxia/historical drama subtitle translation: preserve character honorifics, dramatic tone, and appropriate Vietnamese pronouns (huynh/đệ, tiền bối, cậu/tớ, ngươi/ta) matching the scene."
    ),
    CASUAL(
        labelVi = "Đời thường / Vlog",
        shortDesc = "Gần gũi, hiện đại cho YouTube, vlog, podcast",
        promptDirective = "Casual modern conversational translation suitable for YouTube vlogs, podcasts, comedy, and everyday street interviews."
    ),
    CONCISE(
        labelVi = "Ngắn gọn (Đọc nhanh)",
        shortDesc = "Súc tích, dễ đọc nhanh trên màn hình nhỏ",
        promptDirective = "Concise, punchy subtitle translation optimized for fast reading on mobile video players (keep each line short while retaining full meaning)."
    );

    companion object {
        fun fromRaw(raw: String?): TranslationStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NATURAL
    }
}

enum class LanguageOption(val code: String, val labelVi: String, val englishName: String) {
    AUTO("AUTO", "Tự nhận diện", "Auto-detect"),
    VI("VI", "Tiếng Việt", "Vietnamese"),
    EN("EN", "Tiếng Anh", "English"),
    ZH("ZH", "Tiếng Trung", "Chinese"),
    JA("JA", "Tiếng Nhật", "Japanese"),
    KO("KO", "Tiếng Hàn", "Korean"),
    FR("FR", "Tiếng Pháp", "French"),
    DE("DE", "Tiếng Đức", "German"),
    ES("ES", "Tiếng Tây Ban Nha", "Spanish"),
    TH("TH", "Tiếng Thái", "Thai"),
    ID("ID", "Tiếng Indonesia", "Indonesian");

    companion object {
        val targetLanguages: List<LanguageOption> = entries.filter { it != AUTO }

        fun fromCode(code: String?): LanguageOption =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: EN
    }
}

enum class GlossaryCategory(val labelVi: String) {
    CHARACTER("Nhân vật"),
    TERM("Thuật ngữ"),
    PRONOUN("Xưng hô"),
    LOCATION("Địa danh"),
    OTHER("Khác");

    companion object {
        fun fromRaw(raw: String?): GlossaryCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TERM
    }
}

enum class DualExportMode(val labelVi: String, val description: String) {
    TRANSLATED_ONLY("Chỉ bản dịch", "Xuất phụ đề 1 ngôn ngữ đã dịch"),
    DUAL_TRANSLATED_TOP("Song ngữ (Dịch trên • Gốc dưới)", "Hiển thị bản dịch nổi bật phía trên"),
    DUAL_ORIGINAL_TOP("Song ngữ (Gốc trên • Dịch dưới)", "Hiển thị câu gốc phía trên để học ngoại ngữ")
}

enum class SubtitleDisplayMode(val labelVi: String) {
    DUAL("Song ngữ"),
    TRANSLATED_ONLY("Chỉ bản dịch"),
    ORIGINAL_ONLY("Chỉ câu gốc")
}

enum class SubtitleColorPreset(val labelVi: String) {
    CINEMA_AMBER("Vàng điện ảnh"),
    AQUA_STUDIO("Xanh ngọc Studio"),
    HIGH_CONTRAST("Tương phản cao")
}

enum class CueFilter(val labelVi: String) {
    ALL("Tất cả"),
    TRANSLATED("Đã dịch"),
    UNTRANSLATED("Chưa dịch")
}

@Keep
@IgnoreExtraProperties
data class SubtitleProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val sourceLang: String = "AUTO",
    val targetLang: String = "VI",
    val style: String = "NATURAL",
    val contextNote: String = "",
    val format: String = "SRT",
    val cueCount: Long = 0L,
    val translatedCount: Long = 0L,
    val rawSrt: String = "",
    val translatedSrt: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GlossaryTerm(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sourceTerm: String = "",
    val targetTerm: String = "",
    val category: String = "TERM",
    val note: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class QuickTranslation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sourceText: String = "",
    val translatedText: String = "",
    val sourceLang: String = "AUTO",
    val targetLang: String = "VI",
    val style: String = "NATURAL",
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

sealed interface DataUiState<out T> {
    data object Loading : DataUiState<Nothing>
    data class Success<T>(val data: T) : DataUiState<T>
    data class Error(val message: String) : DataUiState<Nothing>
}
