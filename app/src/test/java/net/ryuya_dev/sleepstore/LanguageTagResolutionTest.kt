package net.ryuya_dev.sleepstore

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** アプリ内言語ピッカーのロケール判定ロジックを検証する。 */
class LanguageTagResolutionTest {
    @Test
    fun resolvesSystemAndBasicLanguages() {
        assertEquals("", MainActivity.resolveLanguageTag(null))
        assertEquals("ja", MainActivity.resolveLanguageTag(Locale.forLanguageTag("ja-JP")))
        assertEquals("en", MainActivity.resolveLanguageTag(Locale.forLanguageTag("en-US")))
        assertEquals("ko", MainActivity.resolveLanguageTag(Locale.forLanguageTag("ko-KR")))
        assertEquals("ru", MainActivity.resolveLanguageTag(Locale.forLanguageTag("ru-RU")))
        assertEquals("pt-BR", MainActivity.resolveLanguageTag(Locale.forLanguageTag("pt-BR")))
        assertEquals("pt-BR", MainActivity.resolveLanguageTag(Locale.forLanguageTag("pt")))
        assertEquals("tr", MainActivity.resolveLanguageTag(Locale.forLanguageTag("tr-TR")))
        assertEquals("es", MainActivity.resolveLanguageTag(Locale.forLanguageTag("es-ES")))
    }

    @Test
    fun resolvesIndonesianBothIdAndLegacyIn() {
        assertEquals("id", MainActivity.resolveLanguageTag(Locale.forLanguageTag("id")))
        assertEquals("id", MainActivity.resolveLanguageTag(Locale.forLanguageTag("id-ID")))
        assertEquals("id", MainActivity.resolveLanguageTag(Locale.Builder().setLanguage("in").build()))
    }

    @Test
    fun resolvesSimplifiedAndTraditionalChinese() {
        assertEquals("zh-CN", MainActivity.resolveLanguageTag(Locale.forLanguageTag("zh-CN")))
        assertEquals("zh-CN", MainActivity.resolveLanguageTag(Locale.forLanguageTag("zh-Hans")))
        assertEquals("zh-TW", MainActivity.resolveLanguageTag(Locale.forLanguageTag("zh-TW")))
        assertEquals("zh-TW", MainActivity.resolveLanguageTag(Locale.forLanguageTag("zh-Hant")))
        assertEquals("zh-TW", MainActivity.resolveLanguageTag(Locale.forLanguageTag("zh-HK")))
    }

    @Test
    fun languageTagsContainAllTenLocalesPlusSystemDefault() {
        assertEquals(11, MainActivity.LANGUAGE_TAGS.size)
        assertEquals("", MainActivity.LANGUAGE_TAGS[0])
    }
}
