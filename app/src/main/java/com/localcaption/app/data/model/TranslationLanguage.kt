package com.localcaption.app.data.model

/**
 * Languages supported by the translation backends.
 *
 * [code] is the stable code persisted in settings and also understood by ML Kit's
 * `TranslateLanguage.fromLanguageTag`. The prompt-based backends use [displayName].
 */
enum class TranslationLanguage(
    val code: String,
    val displayName: String,
) {
    CHINESE("zh", "中文"),
    ENGLISH("en", "英语"),
    JAPANESE("ja", "日语"),
    KOREAN("ko", "韩语"),
    SPANISH("es", "西班牙语"),
    FRENCH("fr", "法语"),
    GERMAN("de", "德语"),
    RUSSIAN("ru", "俄语"),
    PORTUGUESE("pt", "葡萄牙语"),
    ITALIAN("it", "意大利语"),
    ARABIC("ar", "阿拉伯语"),
    THAI("th", "泰语"),
    VIETNAMESE("vi", "越南语"),
    INDONESIAN("id", "印尼语"),
    HINDI("hi", "印地语"),
    TURKISH("tr", "土耳其语"),
    DUTCH("nl", "荷兰语"),
    POLISH("pl", "波兰语"),
    UKRAINIAN("uk", "乌克兰语"),
    ;

    companion object {
        const val AUTO = "auto"

        /** Target languages offered in pickers (English first is not implied; order is stable). */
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
