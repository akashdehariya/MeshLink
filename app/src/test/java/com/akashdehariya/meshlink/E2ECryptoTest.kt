package com.akashdehariya.meshlink

import com.akashdehariya.meshlink.crypto.E2ECrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class E2ECryptoTest {

    @Test
    fun ecdhAesGcmRoundTripWorks() {
        val alice = E2ECrypto()
        val bob = E2ECrypto()

        val secret = "Namaste MeshLink — Offline E2EE test 🔒"
        val enc = alice.encrypt(secret, bob.publicKeyBase64)
        assertNotNull(enc)
        assertNotEquals(secret, enc!!.second)

        val decrypted = bob.decrypt(enc.first, enc.second, alice.publicKeyBase64)
        assertEquals(secret, decrypted)
    }
}
