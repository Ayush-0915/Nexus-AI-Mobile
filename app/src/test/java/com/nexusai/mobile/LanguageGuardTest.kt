package com.nexusai.mobile

import com.nexusai.mobile.core.LanguageGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageGuardTest {

    @Test
    fun detectsPauseAndWakePhrasesInEnglishAndHinglish() {
        assertTrue(LanguageGuard.isPauseCommand("wait"))
        assertTrue(LanguageGuard.isPauseCommand("thoda ruko"))
        assertTrue(LanguageGuard.isPauseCommand("mute mic"))
        assertFalse(LanguageGuard.isPauseCommand("what is the weather in delhi"))

        assertTrue(LanguageGuard.isWakeCommand("Hey Nexus"))
        assertTrue(LanguageGuard.isWakeCommand("listen"))
        assertTrue(LanguageGuard.isWakeCommand("सुनो"))
    }

    @Test
    fun allowsEnglishAndDevanagariBlocksForeignNoise() {
        assertTrue(LanguageGuard.isAllowedScript("Hello Ayush, kaise ho?"))
        assertTrue(LanguageGuard.isAllowedScript("आज मौसम अच्छा है"))
        assertFalse(LanguageGuard.isAllowedScript("مرحبا بالعالم"))
        assertFalse(LanguageGuard.isAllowedScript("こんにちは世界"))
    }
}
