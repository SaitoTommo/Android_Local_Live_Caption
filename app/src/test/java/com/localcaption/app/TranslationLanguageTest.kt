package com.localcaption.app

import com.localcaption.app.data.model.TranslationLanguage
import com.localcaption.app.translate.LanguageDetector
import org.junit.Assert.assertEquals
import org.junit.Test

class TranslationLanguageTest {

    @Test
    fun languageCodeNormalizationHandlesRegionsAndAsrTags() {
        assertEquals(TranslationLanguage.CHINESE, TranslationLanguage.fromCode("zh-CN"))
        assertEquals(TranslationLanguage.CHINESE, TranslationLanguage.fromCode("zh_Hant"))
        assertEquals(TranslationLanguage.ENGLISH, TranslationLanguage.fromAsr("<|en|>"))
        assertEquals(TranslationLanguage.JAPANESE, TranslationLanguage.fromAsr("<|ja|>"))
        assertEquals(null, TranslationLanguage.fromCode("auto"))
    }

    @Test
    fun scriptDetectionCoversCommonSubtitleLanguages() {
        assertEquals(
            TranslationLanguage.CHINESE,
            LanguageDetector.detect("你好，世界"),
        )
        assertEquals(
            TranslationLanguage.JAPANESE,
            LanguageDetector.detect("こんにちは世界"),
        )
        assertEquals(
            TranslationLanguage.KOREAN,
            LanguageDetector.detect("안녕하세요"),
        )
        assertEquals(
            TranslationLanguage.RUSSIAN,
            LanguageDetector.detect("Привет мир"),
        )
        assertEquals(
            TranslationLanguage.ARABIC,
            LanguageDetector.detect("مرحبا بالعالم"),
        )
        assertEquals(
            TranslationLanguage.ENGLISH,
            LanguageDetector.detect("Hello world"),
        )
    }

    @Test
    fun asrLanguageHintWinsForLatinScripts() {
        assertEquals(
            TranslationLanguage.SPANISH,
            LanguageDetector.detect("Hola mundo", "es"),
        )
        assertEquals(
            TranslationLanguage.FRENCH,
            LanguageDetector.detect("Bonjour le monde", "fr"),
        )
    }
}
