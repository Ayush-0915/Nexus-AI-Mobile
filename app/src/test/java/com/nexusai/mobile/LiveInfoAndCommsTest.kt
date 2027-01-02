package com.nexusai.mobile

import com.nexusai.mobile.core.CommsActions
import com.nexusai.mobile.core.LiveInfoClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveInfoAndCommsTest {

    @Test
    fun detectsWeatherCitiesInEnglishAndHinglish() {
        val w1 = LiveInfoClient.detect("What is the weather in Mumbai today?")
        assertTrue(w1 is LiveInfoClient.LiveQuery.Weather && w1.city == "Mumbai")

        val w2 = LiveInfoClient.detect("Delhi ka mausam kaisa hai")
        assertTrue(w2 is LiveInfoClient.LiveQuery.Weather && w2.city == "Delhi")

        val w3 = LiveInfoClient.detect("weather", defaultCity = "Lucknow")
        assertTrue(w3 is LiveInfoClient.LiveQuery.Weather && w3.city == "Lucknow")

        val w4 = LiveInfoClient.detect("will it rain in Pune tomorrow")
        assertTrue(w4 is LiveInfoClient.LiveQuery.Weather && w4.city == "Pune")
    }

    @Test
    fun detectsLiveWebSearchQueries() {
        val s1 = LiveInfoClient.detect("search latest ISRO mission")
        assertTrue(s1 is LiveInfoClient.LiveQuery.WebSearch && s1.query == "latest isro mission")

        val s2 = LiveInfoClient.detect("today's cricket score")
        assertTrue(s2 is LiveInfoClient.LiveQuery.WebSearch)

        val s3 = LiveInfoClient.detect("gold price in India")
        assertTrue(s3 is LiveInfoClient.LiveQuery.WebSearch)

        assertNull(LiveInfoClient.detect("tell me a joke"))
    }

    @Test
    fun parsesCallSmsAndWhatsAppCommands() {
        val c1 = CommsActions.parse("Call Mom")
        assertNotNull(c1)
        assertEquals(CommsActions.Channel.CALL, c1!!.channel)
        assertEquals("Mom", c1.target)

        val c2 = CommsActions.parse("WhatsApp Rahul I'm 10 min late")
        assertNotNull(c2)
        assertEquals(CommsActions.Channel.WHATSAPP, c2!!.channel)
        assertEquals("Rahul", c2.target)
        assertEquals("I'm 10 min late", c2.message)

        val c3 = CommsActions.parse("Send SMS to Priya saying reached safely")
        assertNotNull(c3)
        assertEquals(CommsActions.Channel.SMS, c3!!.channel)
        assertEquals("Priya", c3.target)
        assertEquals("reached safely", c3.message)

        val c4 = CommsActions.parse("Mom ko call karo")
        assertNotNull(c4)
        assertEquals(CommsActions.Channel.CALL, c4!!.channel)
        assertEquals("Mom", c4.target)

        val c5 = CommsActions.parse("Rahul ko whatsapp bhejo kal milte hain")
        assertNotNull(c5)
        assertEquals(CommsActions.Channel.WHATSAPP, c5!!.channel)
        assertEquals("Rahul", c5.target)
        assertEquals("kal milte hain", c5.message)
    }

    @Test
    fun matchesConfirmAndCancelPhrases() {
        assertTrue(CommsActions.isConfirmPhrase("Confirm"))
        assertTrue(CommsActions.isConfirmPhrase("haan bhejo"))
        assertTrue(CommsActions.isConfirmPhrase("yes send it"))
        assertFalse(CommsActions.isConfirmPhrase("maybe later"))

        assertTrue(CommsActions.isCancelPhrase("cancel"))
        assertTrue(CommsActions.isCancelPhrase("nahi mat bhejo"))
        assertTrue(CommsActions.isCancelPhrase("stop"))
        assertFalse(CommsActions.isCancelPhrase("confirm"))
    }

    @Test
    fun distinguishesLiveOnlyTopicsFromEncyclopedicSearch() {
        assertTrue(LiveInfoClient.isLiveOnlyTopic("today's cricket score"))
        assertTrue(LiveInfoClient.isLiveOnlyTopic("gold price in India"))
        assertTrue(LiveInfoClient.isNewsQuery("latest news India"))
        assertFalse(LiveInfoClient.isLiveOnlyTopic("ISRO Chandrayaan"))
    }

    @Test
    fun normalizesIndianWhatsAppNumbers() {
        assertEquals("919876543210", CommsActions.normalizeWhatsAppPhone("9876543210"))
        assertEquals("919876543210", CommsActions.normalizeWhatsAppPhone("09876543210"))
        assertEquals("919876543210", CommsActions.normalizeWhatsAppPhone("+91 98765-43210"))
    }
}
