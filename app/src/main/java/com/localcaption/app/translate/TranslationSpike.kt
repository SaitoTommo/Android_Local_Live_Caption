package com.localcaption.app.translate

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

/** Temporary compile-time spike for the new translation dependencies. */
internal object TranslationSpike {

    fun litert(modelPath: String) {
        val config = EngineConfig(modelPath = modelPath, backend = Backend.CPU())
        Engine(config).use { engine ->
            engine.initialize()
            engine.createConversation(
                ConversationConfig(systemInstruction = Contents.of("translate")),
            ).use { conversation ->
                conversation.sendMessage("hello")
            }
        }
    }

    fun mlKit() {
        LanguageIdentification.getClient()
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.CHINESE)
                .build(),
        )
    }
}
