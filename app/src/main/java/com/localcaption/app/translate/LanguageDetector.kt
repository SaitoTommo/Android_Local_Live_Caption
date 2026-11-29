package com.localcaption.app.translate

import com.localcaption.app.data.model.TranslationLanguage

/**
 * Lightweight, fully local source-language detector.
 *
 * sherpa-onnx reports a language for models that support it (SenseVoice). When that hint is
 * missing, the dominant Unicode script is used. Latin-script languages fall back to the ASR
 * language hint and finally English.
 */
object LanguageDetector {

    fun detect(text: String, hint: String? = null): TranslationLanguage {
        val hinted = TranslationLanguage.fromAsr(hint)
        if (text.isBlank()) return hinted ?: TranslationLanguage.ENGLISH

        var han = 0
        var kana = 0
        var hangul = 0
        var cyrillic = 0
        var arabic = 0
        var thai = 0
        var devanagari = 0
        var latin = 0

        for (ch in text) {
            when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.HAN -> han++
                Character.UnicodeScript.HIRAGANA,
                Character.UnicodeScript.KATAKANA,
                -> kana++

                Character.UnicodeScript.HANGUL -> hangul++
                Character.UnicodeScript.CYRILLIC -> cyrillic++
                Character.UnicodeScript.ARABIC -> arabic++
                Character.UnicodeScript.THAI -> thai++
                Character.UnicodeScript.DEVANAGARI -> devanagari++
                Character.UnicodeScript.LATIN -> latin++
                else -> Unit
            }
        }

        return when {
            kana > 0 -> TranslationLanguage.JAPANESE
            hangul > 0 -> TranslationLanguage.KOREAN
            han > 0 -> TranslationLanguage.CHINESE
            thai > 0 -> TranslationLanguage.THAI
            devanagari > 0 -> TranslationLanguage.HINDI
            arabic > 0 -> hinted?.takeIf {
                it == TranslationLanguage.ARABIC
            } ?: TranslationLanguage.ARABIC

            cyrillic > 0 -> hinted?.takeIf {
                it == TranslationLanguage.RUSSIAN || it == TranslationLanguage.UKRAINIAN
            } ?: TranslationLanguage.RUSSIAN

            latin > 0 -> hinted?.takeIf { it in LATIN_LANGUAGES } ?: TranslationLanguage.ENGLISH
            else -> hinted ?: TranslationLanguage.ENGLISH
        }
    }

    private val LATIN_LANGUAGES = setOf(
        TranslationLanguage.ENGLISH,
        TranslationLanguage.SPANISH,
        TranslationLanguage.FRENCH,
        TranslationLanguage.GERMAN,
        TranslationLanguage.PORTUGUESE,
        TranslationLanguage.ITALIAN,
        TranslationLanguage.TURKISH,
        TranslationLanguage.DUTCH,
        TranslationLanguage.POLISH,
        TranslationLanguage.INDONESIAN,
        TranslationLanguage.VIETNAMESE,
    )
}
