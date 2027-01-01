package com.nexusai.mobile

import com.nexusai.mobile.core.QuickUtilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickUtilitiesTest {

    @Test
    fun evaluatesArithmetic() {
        assertEquals("5850", QuickUtilities.tryAnswer("what is 128 * 45 + 90"))
        assertEquals("14", QuickUtilities.tryAnswer("(20 + 8) / 2"))
    }

    @Test
    fun convertsUnits() {
        val c = QuickUtilities.tryAnswer("convert 72 f to c")
        assertTrue(c != null && c.contains("22.2222"))
        val gb = QuickUtilities.tryAnswer("2 gb to mb")
        assertEquals("2 gb = 2048 mb.", gb)
    }

    @Test
    fun answersWorldClock() {
        val tokyo = QuickUtilities.tryAnswer("time in tokyo")
        assertTrue(tokyo != null && tokyo.contains("Tokyo"))
    }
}
