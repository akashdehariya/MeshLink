package com.akashdehariya.meshlink

import com.akashdehariya.meshlink.mesh.AdaptiveQualityController
import com.akashdehariya.meshlink.mesh.BinaryCallFrame
import com.akashdehariya.meshlink.mesh.PairingUri
import com.akashdehariya.meshlink.mesh.RssiSmoother
import com.akashdehariya.meshlink.model.VideoQualityPreset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshV12HelpersTest {

    @Test
    fun binaryCallFrameRoundTripsAudioAndVideo() {
        val pcm = ByteArray(640) { (it % 127).toByte() }
        val encoded = BinaryCallFrame.encode(BinaryCallFrame.TYPE_AUDIO, 42, "m-alice", "m-bob", pcm)
        assertTrue(BinaryCallFrame.isBinaryFrame(encoded))

        val decoded = BinaryCallFrame.decode(encoded)
        assertNotNull(decoded)
        assertEquals(BinaryCallFrame.TYPE_AUDIO, decoded!!.type)
        assertEquals(42, decoded.seq)
        assertEquals("m-alice", decoded.from)
        assertEquals("m-bob", decoded.to)
        assertArrayEquals(pcm, decoded.payload)

        assertFalse(BinaryCallFrame.isBinaryFrame("{\"id\":\"1\"}".toByteArray()))
    }

    @Test
    fun adaptiveQualityDowngradesOnSpikeAndUpgradesWhenHealthy() {
        val degraded = AdaptiveQualityController.evaluate(
            selected = VideoQualityPreset.AUTO,
            currentEffective = VideoQualityPreset.HD,
            rttMs = 310,
            jitterMs = 70,
            lossPct = 8f,
            maintainFps = true
        )
        assertEquals(VideoQualityPreset.LOW_LATENCY, degraded.recommended)
        assertTrue(degraded.recoveryActive)
        assertEquals("D", degraded.grade)

        val healthy = AdaptiveQualityController.evaluate(
            selected = VideoQualityPreset.AUTO,
            currentEffective = VideoQualityPreset.BALANCED,
            rttMs = 20,
            jitterMs = 4,
            lossPct = 0f,
            maintainFps = true
        )
        assertEquals(VideoQualityPreset.HD, healthy.recommended)
        assertFalse(healthy.recoveryActive)
        assertEquals("A", healthy.grade)
    }

    @Test
    fun rssiSmootherStabilizesBars() {
        val smoother = RssiSmoother(alpha = 0.35)
        val first = smoother.update("peer1", -50)
        assertEquals(-50, first)
        assertEquals(4, RssiSmoother.barsForRssi(first))

        // Sudden drop is smoothed instead of flickering straight to 0 bars
        val afterSpike = smoother.update("peer1", -95)
        assertTrue(afterSpike in -70..-60)
        assertEquals(3, RssiSmoother.barsForRssi(afterSpike))
    }

    @Test
    fun pairingUriBuildsAndParsesCorrectly() {
        val uri = PairingUri.build("m-abc123", "Akash Phone", "192.168.43.1", 45455)
        val parsed = PairingUri.parse(uri)
        assertNotNull(parsed)
        assertEquals("m-abc123", parsed!!.nodeId)
        assertEquals("Akash Phone", parsed.name)
        assertEquals("192.168.43.1", parsed.ip)
        assertEquals(45455, parsed.port)

        val rawIp = PairingUri.parse("192.168.1.55")
        assertNotNull(rawIp)
        assertEquals("192.168.1.55", rawIp!!.ip)
        assertEquals(45455, rawIp.port)

        assertNull(PairingUri.parse("invalid!!uri??"))
    }
}
