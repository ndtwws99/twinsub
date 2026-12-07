package com.example.domain

import java.util.Locale

data class ParsedSubtitleResult(
    val format: SubtitleFormat,
    val cues: List<SubtitleCue>
)

data class SampleSubtitlePreset(
    val title: String,
    val sourceLang: LanguageOption,
    val targetLang: LanguageOption,
    val style: TranslationStyle,
    val contextNote: String,
    val rawSrt: String
)

object SubtitleParser {
    private val TIMESTAMP_LINE_REGEX = Regex(
        """^\s*(\d{1,2}:)?(\d{1,2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}:)?(\d{1,2}):(\d{2})[,.](\d{1,3}).*$"""
    )

    fun parse(rawContent: String): ParsedSubtitleResult {
        val cleaned = rawContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()

        if (cleaned.isEmpty()) {
            return ParsedSubtitleResult(SubtitleFormat.SRT, emptyList())
        }

        val isVtt = cleaned.startsWith("WEBVTT", ignoreCase = true)
        val lines = cleaned.lines()
        val cues = mutableListOf<SubtitleCue>()

        var i = 0
        var nextIndex = 1
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty() || line.startsWith("WEBVTT", ignoreCase = true) ||
                line.startsWith("NOTE", ignoreCase = true) || line.startsWith("STYLE", ignoreCase = true)
            ) {
                i++
                continue
            }

            val match = TIMESTAMP_LINE_REGEX.matchEntire(line)
            if (match != null) {
                val startMs = parseTimestampGroup(
                    match.groupValues[1],
                    match.groupValues[2],
                    match.groupValues[3],
                    match.groupValues[4]
                )
                val endMs = parseTimestampGroup(
                    match.groupValues[5],
                    match.groupValues[6],
                    match.groupValues[7],
                    match.groupValues[8]
                )
                i++
                val textLines = mutableListOf<String>()
                while (i < lines.size && lines[i].isNotBlank()) {
                    textLines.add(lines[i].trimEnd())
                    i++
                }
                val text = textLines.joinToString("\n").trim()
                if (text.isNotEmpty()) {
                    cues.add(
                        SubtitleCue(
                            index = nextIndex++,
                            startMs = startMs,
                            endMs = maxOf(endMs, startMs + 500L),
                            originalText = text
                        )
                    )
                }
            } else {
                // Skip optional numeric cue ID line if followed by a timestamp line
                if (i + 1 < lines.size && TIMESTAMP_LINE_REGEX.matches(lines[i + 1].trim())) {
                    i++
                } else {
                    i++
                }
            }
        }

        if (cues.isNotEmpty()) {
            return ParsedSubtitleResult(
                format = if (isVtt) SubtitleFormat.VTT else SubtitleFormat.SRT,
                cues = cues
            )
        }

        // Plain-text fallback: treat each non-blank paragraph/line as a 3.5-second subtitle cue
        val fallbackLines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val fallbackCues = fallbackLines.mapIndexed { idx, text ->
            val start = idx * 3500L
            SubtitleCue(
                index = idx + 1,
                startMs = start,
                endMs = start + 3200L,
                originalText = text
            )
        }
        return ParsedSubtitleResult(SubtitleFormat.SRT, fallbackCues)
    }

    fun mergeOriginalAndTranslated(rawSrt: String, translatedSrt: String): List<SubtitleCue> {
        val originalCues = parse(rawSrt).cues
        if (translatedSrt.isBlank()) return originalCues
        val translatedCues = parse(translatedSrt).cues
        val byIndex = translatedCues.associateBy { it.index }
        return originalCues.mapIndexed { pos, cue ->
            val matched = byIndex[cue.index] ?: translatedCues.getOrNull(pos)
            cue.copy(translatedText = matched?.originalText.orEmpty())
        }
    }

    fun serialize(
        cues: List<SubtitleCue>,
        format: SubtitleFormat,
        mode: DualExportMode
    ): String {
        val sb = StringBuilder()
        if (format == SubtitleFormat.VTT) {
            sb.append("WEBVTT\n\n")
        }
        val decimalSep = if (format == SubtitleFormat.VTT) '.' else ','
        cues.forEachIndexed { idx, cue ->
            val body = when (mode) {
                DualExportMode.TRANSLATED_ONLY -> cue.translatedText.ifBlank { cue.originalText }
                DualExportMode.DUAL_TRANSLATED_TOP -> {
                    if (cue.translatedText.isBlank()) cue.originalText
                    else "${cue.translatedText}\n${cue.originalText}"
                }
                DualExportMode.DUAL_ORIGINAL_TOP -> {
                    if (cue.translatedText.isBlank()) cue.originalText
                    else "${cue.originalText}\n${cue.translatedText}"
                }
            }
            if (format == SubtitleFormat.SRT) {
                sb.append(idx + 1).append('\n')
            }
            sb.append(formatTimestamp(cue.startMs, decimalSep))
                .append(" --> ")
                .append(formatTimestamp(cue.endMs, decimalSep))
                .append('\n')
                .append(body)
                .append("\n\n")
        }
        return sb.toString().trimEnd() + "\n"
    }

    fun serializeOriginalOnly(cues: List<SubtitleCue>, format: SubtitleFormat): String {
        val sb = StringBuilder()
        if (format == SubtitleFormat.VTT) {
            sb.append("WEBVTT\n\n")
        }
        val decimalSep = if (format == SubtitleFormat.VTT) '.' else ','
        cues.forEachIndexed { idx, cue ->
            if (format == SubtitleFormat.SRT) {
                sb.append(idx + 1).append('\n')
            }
            sb.append(formatTimestamp(cue.startMs, decimalSep))
                .append(" --> ")
                .append(formatTimestamp(cue.endMs, decimalSep))
                .append('\n')
                .append(cue.originalText)
                .append("\n\n")
        }
        return sb.toString().trimEnd()
    }

    fun serializeTranslatedOnly(cues: List<SubtitleCue>, format: SubtitleFormat): String {
        val sb = StringBuilder()
        if (format == SubtitleFormat.VTT) {
            sb.append("WEBVTT\n\n")
        }
        val decimalSep = if (format == SubtitleFormat.VTT) '.' else ','
        cues.forEachIndexed { idx, cue ->
            if (format == SubtitleFormat.SRT) {
                sb.append(idx + 1).append('\n')
            }
            sb.append(formatTimestamp(cue.startMs, decimalSep))
                .append(" --> ")
                .append(formatTimestamp(cue.endMs, decimalSep))
                .append('\n')
                .append(cue.translatedText.ifBlank { " " })
                .append("\n\n")
        }
        return sb.toString().trimEnd()
    }

    fun shiftTimestamps(cues: List<SubtitleCue>, deltaMs: Long): List<SubtitleCue> {
        if (deltaMs == 0L) return cues
        return cues.map { cue ->
            val shiftedStart = (cue.startMs + deltaMs).coerceAtLeast(0L)
            val duration = (cue.endMs - cue.startMs).coerceAtLeast(400L)
            cue.copy(
                startMs = shiftedStart,
                endMs = shiftedStart + duration
            )
        }
    }

    fun formatTimestamp(ms: Long, decimalSeparator: Char = ','): String {
        val safe = ms.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return String.format(
            Locale.US,
            "%02d:%02d:%02d%c%03d",
            hours,
            minutes,
            seconds,
            decimalSeparator,
            millis
        )
    }

    fun formatShortTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val totalSeconds = safe / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    private fun parseTimestampGroup(
        hourGroup: String,
        minGroup: String,
        secGroup: String,
        msGroup: String
    ): Long {
        val hours = hourGroup.trimEnd(':').toLongOrNull() ?: 0L
        val minutes = minGroup.toLongOrNull() ?: 0L
        val seconds = secGroup.toLongOrNull() ?: 0L
        val millisPadded = msGroup.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        return hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L + millisPadded
    }

    val samplePresets: List<SampleSubtitlePreset> = listOf(
        SampleSubtitlePreset(
            title = "Horizon Beyond — Trailer (EN → VI)",
            sourceLang = LanguageOption.EN,
            targetLang = LanguageOption.VI,
            style = TranslationStyle.NATURAL,
            contextNote = "Phim khoa học viễn tưởng cảm động. Nhân vật chính tên Cooper nói chuyện với con gái Murph.",
            rawSrt = """
                1
                00:00:01,200 --> 00:00:04,600
                We used to look up at the sky and wonder at our place in the stars.

                2
                00:00:05,100 --> 00:00:08,800
                Now we just look down, and worry about our place in the dirt.

                3
                00:00:09,400 --> 00:00:12,700
                Cooper, we don't have much time left before the window closes.

                4
                00:00:13,200 --> 00:00:16,900
                Promise me you'll come back before I'm the same age as you.

                5
                00:00:17,500 --> 00:00:21,400
                I will, Murph. Even if I have to bend time itself to find you.

                6
                00:00:22,000 --> 00:00:26,000
                Mankind was born on Earth. It was never meant to die here.
            """.trimIndent()
        ),
        SampleSubtitlePreset(
            title = "Kaze no Yakusoku — Anime (JA → VI)",
            sourceLang = LanguageOption.JA,
            targetLang = LanguageOption.VI,
            style = TranslationStyle.ANIME_WUXIA,
            contextNote = "Anime học đường kỳ ảo. Haruto và Sakura là bạn thân cùng lớp, xưng hô cậu - tớ.",
            rawSrt = """
                1
                00:00:01,000 --> 00:00:04,200
                ねぇ、ハルト。あの夏の約束、まだ覚えている？

                2
                00:00:04,800 --> 00:00:08,300
                忘れるわけないだろ。君が笑ってくれたあの日から、ずっとだ。

                3
                00:00:09,000 --> 00:00:12,600
                たとえ世界が離れ離れになっても、必ず見つけ出してみせる。

                4
                00:00:13,200 --> 00:00:16,800
                風が強くなってきたね。そろそろ時間みたい。

                5
                00:00:17,400 --> 00:00:21,000
                行こう、サクラ。僕たちの物語は、まだ始まったばかりだ！
            """.trimIndent()
        ),
        SampleSubtitlePreset(
            title = "Kiếm Đạo Trường Sinh — Tiên Hiệp (ZH → VI)",
            sourceLang = LanguageOption.ZH,
            targetLang = LanguageOption.VI,
            style = TranslationStyle.ANIME_WUXIA,
            contextNote = "Phim tiên hiệp cổ trang. Sư tôn và đệ tử Lâm Phong nói chuyện, dùng xưng hô cổ trang chuẩn.",
            rawSrt = """
                1
                00:00:01,500 --> 00:00:05,000
                师尊，弟子已突破筑基期，随时可以下山历练。

                2
                00:00:05,600 --> 00:00:09,500
                林风，江湖险恶，修仙之路一步错便万劫不复。

                3
                00:00:10,100 --> 00:00:14,200
                这柄青霜剑随我百年，今日便赠予你防身。

                4
                00:00:14,800 --> 00:00:18,600
                多谢师尊厚爱！弟子定不负宗门所托，早日证道长生。
            """.trimIndent()
        )
    )
}
