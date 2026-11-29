package com.localcaption.app.data.model

/**
 * Languages supported by the translation backends.
 *
 * [code] is the stable code persisted in settings and also understood by ML Kit's
 * `TranslateLanguage.fromLanguageTag`. The prompt-based backends use [englishName].
 */
enum class TranslationLanguage(
    val code: String,
    val displayName: String,
    val englishName: String,
) {
    CHINESE("zh", "中文", "Chinese"),
    ENGLISH("en", "英语", "English"),
    JAPANESE("ja", "日语", "Japanese"),
    KOREAN("ko", "韩语", "Korean"),
    SPANISH("es", "西班牙语", "Spanish"),
    FRENCH("fr", "法语", "French"),
    GERMAN("de", "德语", "German"),
    RUSSIAN("ru", "俄语", "Russian"),
    PORTUGUESE("pt", "葡萄牙语", "Portuguese"),
    ITALIAN("it", "意大利语", "Italian"),
    ARABIC("ar", "阿拉伯语", "Arabic"),
    THAI("th", "泰语", "Thai"),
    VIETNAMESE("vi", "越南语", "Vietnamese"),
    INDONESIAN("id", "印尼语", "Indonesian"),
    HINDI("hi", "印地语", "Hindi"),
    TURKISH("tr", "土耳其语", "Turkish"),
    DUTCH("nl", "荷兰语", "Dutch"),
    POLISH("pl", "波兰语", "Polish"),
    UKRAINIAN("uk", "乌克兰语", "Ukrainian"),
    ;

    companion object {
        const val AUTO = "auto"

        /** Target languages offered in pickers (order is stable). */
        val targets: List<TranslationLanguage> = entries

        fun fromCode(code: String?): TranslationLanguage? {
            if (code.isNullOrBlank()) return null
            val normalized = code.trim()
                .lowercase()
                .replace('_', '-')
            if (normalized == AUTO) return null
            val primary = normalized.substringBefore('-')
            return entries.firstOrNull { it.code == normalized }
                ?: entries.firstOrNull { it.code == primary }
                ?: when (primary) {
                    "zh", "yue", "cmn", "wuu", "nan", "hak" -> CHINESE
                    "jp" -> JAPANESE
                    "kr" -> KOREAN
                    "iw" -> null
                    else -> null
                }
        }

        /** Parses the language tag reported by sherpa-onnx (for example `<|zh|>`). */
        fun fromAsr(language: String?): TranslationLanguage? {
            if (language.isNullOrBlank()) return null
            val cleaned = language
                .removePrefix("<|")
                .removeSuffix("|>")
                .trim()
            return fromCode(cleaned)
        }
    }
}
