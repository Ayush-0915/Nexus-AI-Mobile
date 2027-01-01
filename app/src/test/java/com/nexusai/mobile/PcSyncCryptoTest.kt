package com.nexusai.mobile

import com.nexusai.mobile.core.PcSyncCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.SecureRandom

class PcSyncCryptoTest {

    @Test
    fun roundTripSealAndOpenMatchesAad() {
        val rawMaster = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val masterB64 = PcSyncCrypto.encodeB64Url(rawMaster)
        val crypto = PcSyncCrypto(masterB64)

        val payload = """{"kind":"task","text":"Revise DBMS notes"}"""
        val sealed = crypto.seal("inbox:abc12345", payload)
        val opened = crypto.open("inbox:abc12345", sealed)
        assertEquals(payload, opened)
    }

    @Test
    fun parsesValidPairingLink() {
        val rawMaster = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val key = PcSyncCrypto.encodeB64Url(rawMaster)
        val parsed = PcSyncCrypto.parsePairingLink("https://nexus.example.workers.dev/#k=$key")
        assertNotNull(parsed)
        assertEquals("https://nexus.example.workers.dev", parsed!!.first)
        assertEquals(key, parsed.second)
    }

    @Test
    fun rejectsInsecurePairingLink() {
        val parsed = PcSyncCrypto.parsePairingLink("http://evil.example.com/#k=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
        assertNull(parsed)
    }
}
