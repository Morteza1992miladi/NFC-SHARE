package com.example

import com.example.model.ManifestFileEntry
import com.example.model.MediaKind
import com.example.model.ShareMode
import com.example.model.TransferSessionManifest
import com.example.nfc.NfcProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NfcProtocolTest {

    @Test
    fun `manifest round trip preserves files and hotspot details`() {
        val original = TransferSessionManifest(
            sessionId = "ab12cd34",
            senderName = "Pixel 8",
            mode = ShareMode.FAST_NFC_WIFI,
            hostIps = listOf("192.168.43.1", "192.168.1.55"),
            port = 45678,
            hotspotSsid = "AndroidShare_1234",
            hotspotPassphrase = "pass9876",
            textPayload = "سلام تست",
            directFileBytes = null,
            files = listOf(
                ManifestFileEntry(0, "video.mp4", "video/mp4", 42_000_000L, MediaKind.VIDEO),
                ManifestFileEntry(1, "photo.jpg", "image/jpeg", 2_500_000L, MediaKind.PHOTO)
            )
        )

        val encoded = NfcProtocol.encodeManifestPayload(original)
        val decoded = NfcProtocol.decodeManifestPayload(encoded)

        assertEquals(original.sessionId, decoded.sessionId)
        assertEquals(original.senderName, decoded.senderName)
        assertEquals(original.mode, decoded.mode)
        assertEquals(original.hostIps, decoded.hostIps)
        assertEquals(original.port, decoded.port)
        assertEquals(original.hotspotSsid, decoded.hotspotSsid)
        assertEquals(original.hotspotPassphrase, decoded.hotspotPassphrase)
        assertEquals(original.textPayload, decoded.textPayload)
        assertEquals(2, decoded.files.size)
        assertEquals("video.mp4", decoded.files[0].name)
        assertEquals(MediaKind.VIDEO, decoded.files[0].kind)
    }

    @Test
    fun `direct nfc manifest preserves binary file bytes`() {
        val sampleBytes = byteArrayOf(1, 2, 3, 4, 5, 42, -1)
        val original = TransferSessionManifest(
            sessionId = "dir01",
            senderName = "Galaxy",
            mode = ShareMode.PURE_NFC_DIRECT,
            hostIps = emptyList(),
            port = 0,
            hotspotSsid = null,
            hotspotPassphrase = null,
            textPayload = null,
            directFileBytes = sampleBytes,
            files = listOf(ManifestFileEntry(0, "tiny.bin", "application/octet-stream", 7L, MediaKind.FILE))
        )

        val decoded = NfcProtocol.decodeManifestPayload(NfcProtocol.encodeManifestPayload(original))
        assertArrayEquals(sampleBytes, decoded.directFileBytes)
    }

    @Test
    fun `status words and integer codec work accurately`() {
        assertTrue(NfcProtocol.isSuccessSw(byteArrayOf(0x01, 0x02, 0x90.toByte(), 0x00)))
        assertTrue(NfcProtocol.isNotReadySw(byteArrayOf(0x69, 0x85.toByte())))
        val len = 123456
        assertEquals(len, NfcProtocol.decodeInt(NfcProtocol.encodeInt(len)))
    }
}
