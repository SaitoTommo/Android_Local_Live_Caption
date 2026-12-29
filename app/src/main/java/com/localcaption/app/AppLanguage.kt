package com.localcaption.app

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import java.util.Locale
import org.xmlpull.v1.XmlPullParser

/** Separate from ASR hints and translation preferences. Empty means system default. */
internal object AppLanguage {
    private const val PREFS = "interface_language"
    private const val KEY = "language"

    // The manifest, the settings picker and automatic matching share one catalog.
    private lateinit var catalog: List<String>

    fun supported(context: Context): List<String> {
        if (!::catalog.isInitialized) {
            catalog = context.resources.getXml(R.xml.locales_config).use { xml ->
                buildList {
                    while (xml.next() != XmlPullParser.END_DOCUMENT) {
                        if (xml.eventType == XmlPullParser.START_TAG && xml.name == "locale") {
                            add(xml.getAttributeValue("http://schemas.android.com/apk/res/android", "name"))
                        }
                    }
                }
            }
        }
        return catalog
    }

    fun match(primary: Locale, available: List<String>): String {
        val tag = primary.toLanguageTag()
        return available.firstOrNull { it.equals(tag, ignoreCase = true) }
            ?: available.firstOrNull { primary.script.isNotEmpty() && it == "${primary.language}-${primary.script}" }
            ?: available.firstOrNull { it == primary.language }
            ?: "en"
    }

    fun selected(context: Context): String {
        val language = if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales[0]?.toLanguageTag()
        } else context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "")
        return language?.takeIf { it in supported(context) }.orEmpty()
    }

    fun effective(context: Context): String = selected(context).ifEmpty {
        // App resources may already have promoted a secondary language to first place.
        val system = if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).systemLocales
        } else Resources.getSystem().configuration.locales
        match(system[0] ?: Locale.ENGLISH, supported(context))
    }

    fun localized(base: Context, language: String = effective(base)): Context {
        val config = Configuration().apply { setLocale(Locale.forLanguageTag(language)) }
        return base.createConfigurationContext(config)
    }

    fun apply(context: Context, choice: String) {
        val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().first()
        require(choice.isEmpty() || choice in supported(activity))
        if (choice == selected(activity)) return
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                LocaleList.forLanguageTags(choice)
        } else {
            activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, choice).apply()
            refresh(activity.application)
            activity.recreate()
        }
    }

    // Services and background tasks have no Compose resource scope.
    @Volatile
    internal lateinit var lookup: (Int) -> String

    fun refresh(application: Context) {
        val resources = localized(application).resources
        lookup = { resources.getString(it) }
    }
}

internal fun localText(@StringRes id: Int, vararg args: Any?): String {
    val template = AppLanguage.lookup(id)
    return if (args.isEmpty()) template else String.format(Locale.ROOT, template, *args)
}

private val defaultSpeaker = Regex("说话人 ([1-9][0-9]*)")

internal fun speakerName(raw: String): String = defaultSpeaker.matchEntire(raw)?.let {
    localText(R.string.speaker_number, it.groupValues[1])
} ?: raw
