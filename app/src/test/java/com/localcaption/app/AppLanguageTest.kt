package com.localcaption.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

// JVM tests run without an Android Application. Read the actual string tables.
open class LocalizedTest {
    protected fun strings(suffix: String): Map<String, String> {
        val file = File("src/main/res/values$suffix/strings.xml")
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(file).getElementsByTagName("string")
        return (0 until nodes.length).associate {
            val node = nodes.item(it)
            node.attributes.getNamedItem("name").nodeValue to node.textContent
        }
    }

    protected fun install(table: Map<String, String>) {
        val values = table.entries.associate { (name, value) ->
            R.string::class.java.getField(name).getInt(null) to value
        }
        AppLanguage.lookup = values::getValue
    }

    @Before fun english() = install(defaultStrings)

    companion object {
        private val defaultStrings by lazy { LocalizedTest().strings("") }
    }
}

class AppLanguageTest : LocalizedTest() {
    private val catalog = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/res/xml/locales_config.xml")).getElementsByTagName("locale").let { nodes ->
            (0 until nodes.length).map { nodes.item(it).attributes.getNamedItem("android:name").nodeValue }
        }

    @Test fun chineseSystemVariantsUseChinese() {
        for (tag in listOf("zh-CN", "zh-Hans-CN", "zh-Hant-TW", "zh-HK")) {
            assertEquals("zh", AppLanguage.match(java.util.Locale.forLanguageTag(tag), catalog))
        }
    }

    @Test fun missingLanguageUsesEnglish() {
        assertEquals(true, "en" in catalog)
        assertEquals("en", AppLanguage.match(java.util.Locale.forLanguageTag("fr-FR"), listOf("zh", "en")))
    }

    @Test fun additionalLanguageIsMatchedFromCatalog() {
        val primary = java.util.Locale.forLanguageTag("fr-CA")
        assertEquals("fr", AppLanguage.match(primary, catalog + "fr"))
        assertEquals("fr-CA", AppLanguage.match(primary, catalog + listOf("fr", "fr-CA")))
    }

    @Test fun matchingTranslations() {
        val en = strings("")
        val zh = strings("-zh")
        assertEquals(en.keys, zh.keys)
        fun arguments(value: String) = Regex("""%\d+\$[.\d]*[sdf]""")
            .findAll(value).map { it.value }.toList().sorted()
        en.forEach { (key, value) ->
            assertEquals(key, arguments(value), arguments(zh.getValue(key)))
        }
    }

    @Test fun speakerLabelsFollowLanguage() {
        assertEquals("Speaker 1", speakerName("说话人 1"))
        assertEquals("张三", speakerName("张三"))
        install(strings("-zh"))
        assertEquals("说话人 1", speakerName("说话人 1"))
        assertEquals("Alice", speakerName("Alice"))
    }
}
