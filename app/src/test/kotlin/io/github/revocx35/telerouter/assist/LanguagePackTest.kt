package io.github.revocx35.telerouter.assist

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguagePackTest {
    @Test fun theRecogniserUsesAnInstalledVariantOfTelerouterLanguage() {
        val us = java.util.Locale.US
        assertEquals("en-US", pickLanguagePack("en", listOf("de-DE", "en-US"), us))
        assertEquals("en-GB", pickLanguagePack("en", listOf("en-GB"), us))
        assertEquals("en-US", pickLanguagePack("", listOf("en-US"), us))            // auto: the phone's language
        assertEquals("tr-TR", pickLanguagePack("tr", listOf("en-US", "tr-TR"), us))
        assertEquals(null, pickLanguagePack("tr", listOf("en-US"), us))
    }
}
