package com.example.nfc

import android.util.Base64
import com.example.model.ManifestFileEntry
import com.example.model.MediaKind
import com.example.model.ShareMode
import com.example.model.TransferSessionManifest
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

object NfcProtocol {
    // Custom AID: F0 + "NFCSHARE" in ASCII
    val AID_BYTES: ByteArray = byteArrayOf(
        0xF0.toByte(), 0x4E, 0x46, 0x43, 0x53, 0x48, 0x41, 0x52, 0x45
    )

    val SELECT_APDU: ByteArray = byteArrayOf(
        0x00.toByte(), // CLA
        0xA4.toByte(), // INS: SELECT
        0x04.toByte(), // P1: Select by name
        0x00.toByte(), // P2
        AID_BYTES.size.toByte()
    ) + AID_BYTES

    const val CLA_CUSTOM: Byte = 0x80.toByte()
    const val INS_GET_INFO: Byte = 0x10
    const val INS_READ_CHUNK: Byte = 0x20
    const val INS_ACK_DONE: Byte = 0x30

    val SW_OK: ByteArray = byteArrayOf(0x90.toByte(), 0x00.toByte())
    val SW_NOT_READY: ByteArray = byteArrayOf(0x69.toByte(), 0x85.toByte())
    val SW_WRONG_CMD: ByteArray = byteArrayOf(0x6D.toByte(), 0x00.toByte())
    val SW_OUT_OF_RANGE: ByteArray = byteArrayOf(0x6B.toByte(), 0x00.toByte())

    const val CHUNK_SIZE = 200
    const val MAX_PURE_NFC_BYTES = 128 * 1024 // 128 KB max for direct APDU file payload

    fun buildGetInfoApdu(): ByteArray =
        byteArrayOf(CLA_CUSTOM, INS_GET_INFO, 0x00, 0x00, 0x04)

    fun buildReadChunkApdu(chunkIndex: Int): ByteArray {
        val p1 = ((chunkIndex shr 8) and 0xFF).toByte()
        val p2 = (chunkIndex and 0xFF).toByte()
        return byteArrayOf(CLA_CUSTOM, INS_READ_CHUNK, p1, p2, 0x00)
    }

    fun buildAckDoneApdu(): ByteArray =
        byteArrayOf(CLA_CUSTOM, INS_ACK_DONE, 0x00, 0x00)

    fun isSuccessSw(response: ByteArray): Boolean {
        if (response.size < 2) return false
        return response[response.size - 2] == SW_OK[0] &&
            response[response.size - 1] == SW_OK[1]
    }

    fun isNotReadySw(response: ByteArray): Boolean {
        if (response.size < 2) return false
        return response[response.size - 2] == SW_NOT_READY[0] &&
            response[response.size - 1] == SW_NOT_READY[1]
    }

    fun stripSw(response: ByteArray): ByteArray {
        if (response.size <= 2) return ByteArray(0)
        return response.copyOfRange(0, response.size - 2)
    }

    fun encodeInt(value: Int): ByteArray =
        ByteBuffer.allocate(4).putInt(value).array()

    fun decodeInt(bytes: ByteArray): Int {
        if (bytes.size < 4) return 0
        return ByteBuffer.wrap(bytes, 0, 4).int
    }

    fun encodeManifestPayload(manifest: TransferSessionManifest): ByteArray {
        val json = JSONObject().apply {
            put("sid", manifest.sessionId)
            put("sn", manifest.senderName)
            put("m", if (manifest.mode == ShareMode.FAST_NFC_WIFI) "W" else "D")
            put("ips", JSONArray(manifest.hostIps))
            put("p", manifest.port)
            manifest.hotspotSsid?.let { put("ss", it) }
            manifest.hotspotPassphrase?.let { put("pw", it) }
            manifest.textPayload?.let { put("tx", it) }
            manifest.directFileBytes?.let {
                put("fb", Base64.encodeToString(it, Base64.NO_WRAP))
            }
            val arr = JSONArray()
            manifest.files.forEach { file ->
                arr.put(JSONObject().apply {
                    put("i", file.index)
                    put("n", file.name)
                    put("mt", file.mimeType)
                    put("s", file.sizeBytes)
                    put("k", file.kind.name)
                })
            }
            put("f", arr)
        }
        return json.toString().toByteArray(StandardCharsets.UTF_8)
    }

    fun decodeManifestPayload(bytes: ByteArray): TransferSessionManifest {
        val json = JSONObject(String(bytes, StandardCharsets.UTF_8))
        val ipsArr = json.optJSONArray("ips") ?: JSONArray()
        val ips = buildList {
            for (i in 0 until ipsArr.length()) {
                add(ipsArr.getString(i))
            }
        }
        val filesArr = json.optJSONArray("f") ?: JSONArray()
        val files = buildList {
            for (i in 0 until filesArr.length()) {
                val obj = filesArr.getJSONObject(i)
                add(
                    ManifestFileEntry(
                        index = obj.getInt("i"),
                        name = obj.getString("n"),
                        mimeType = obj.optString("mt", "application/octet-stream"),
                        sizeBytes = obj.optLong("s", 0L),
                        kind = runCatching {
                            MediaKind.valueOf(obj.optString("k", MediaKind.FILE.name))
                        }.getOrDefault(MediaKind.FILE)
                    )
                )
            }
        }
        val directBytes = if (json.has("fb")) {
            Base64.decode(json.getString("fb"), Base64.NO_WRAP)
        } else {
            null
        }
        return TransferSessionManifest(
            sessionId = json.getString("sid"),
            senderName = json.optString("sn", "دستگاه اندروید"),
            mode = if (json.optString("m") == "W") ShareMode.FAST_NFC_WIFI else ShareMode.PURE_NFC_DIRECT,
            hostIps = ips,
            port = json.optInt("p", 0),
            hotspotSsid = json.optString("ss").takeIf { it.isNotBlank() },
            hotspotPassphrase = json.optString("pw").takeIf { it.isNotBlank() },
            textPayload = json.optString("tx").takeIf { it.isNotBlank() },
            directFileBytes = directBytes,
            files = files
        )
    }

    fun ByteArray.toHexString(maxBytes: Int = 24): String {
        val limit = minOf(size, maxBytes)
        val sb = StringBuilder(limit * 3)
        for (i in 0 until limit) {
            if (i > 0) sb.append(' ')
            sb.append("%02X".format(this[i]))
        }
        if (size > maxBytes) sb.append(" … (+${size - maxBytes}B)")
        return sb.toString()
    }
}
