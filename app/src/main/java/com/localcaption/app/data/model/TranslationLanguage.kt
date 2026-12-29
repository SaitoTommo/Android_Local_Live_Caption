package com.localcaption.app.data.model

import com.localcaption.app.R
import com.localcaption.app.localText

/**
 * Languages supported by the translation backends.
 *
 * [code] is the stable code persisted in settings and also understood by ML Kit's
 * `TranslateLanguage.fromLanguageTag`. The prompt-based backends use [englishName].
 */
enum class TranslationLanguage(
    val code: String,
    private val displayNameRes: Int,
    val englishName: String,
) {
    CHINESE("zh", R.string.lang_chinese, "Chinese"),
    ENGLISH("en", R.string.lang_english, "English"),
    JAPANESE("ja", R.string.lang_japanese, "Japanese"),
    KOREAN("ko", R.string.lang_korean, "Korean"),
    SPANISH("es", R.string.lang_spanish, "Spanish"),
    FRENCH("fr", R.string.lang_french, "French"),
    GERMAN("de", R.string.lang_german, "German"),
    RUSSIAN("ru", R.string.lang_russian, "Russian"),
    PORTUGUESE("pt", R.string.lang_portuguese, "Portuguese"),
    ITALIAN("it", R.string.lang_italian, "Italian"),
    ARABIC("ar", R.string.lang_arabic, "Arabic"),
    THAI("th", R.string.lang_thai, "Thai"),
    VIETNAMESE("vi", R.string.lang_vietnamese, "Vietnamese"),
    INDONESIAN("id", R.string.lang_indonesian, "Indonesian"),
    HINDI("hi", R.string.lang_hindi, "Hindi"),
    TURKISH("tr", R.string.lang_turkish, "Turkish"),
    DUTCH("nl", R.string.lang_dutch, "Dutch"),
    POLISH("pl", R.string.lang_polish, "Polish"),
    UKRAINIAN("uk", R.string.lang_ukrainian, "Ukrainian"),
    ;

    val displayName: String get() = localText(displayNameRes)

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
