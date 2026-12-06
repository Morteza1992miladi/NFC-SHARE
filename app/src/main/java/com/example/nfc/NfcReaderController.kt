package com.example.nfc

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import com.example.model.TagInspectionResult
import com.example.model.TransferSessionManifest
import com.example.nfc.NfcProtocol.toHexString
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface NfcReadOutcome {
    data class ManifestReceived(val manifest: TransferSessionManifest, val uidHex: String) : NfcReadOutcome
    data class SenderNotReady(val uidHex: String) : NfcReadOutcome
    data class StandardTagRead(val inspection: TagInspectionResult) : NfcReadOutcome
    data class Error(val message: String) : NfcReadOutcome
}

class NfcReaderController {

    private var activeAdapter: NfcAdapter? = null

    fun enableReader(
        activity: Activity,
        isDiagnosticOnly: Boolean,
        onTransferProgress: (bytesRead: Int, totalBytes: Int) -> Unit,
        onOutcome: (NfcReadOutcome) -> Unit
    ): Boolean {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return false
        if (!adapter.isEnabled) return false

        activeAdapter = adapter
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or
            NfcAdapter.FLAG_READER_NFC_V

        adapter.enableReaderMode(
            activity,
            { tag ->
                val outcome = handleDiscoveredTag(
                    tag = tag,
                    isDiagnosticOnly = isDiagnosticOnly,
                    onTransferProgress = onTransferProgress
                )
                onOutcome(outcome)
            },
            flags,
            null
        )
        return true
    }

    fun disableReader(activity: Activity) {
        runCatching {
            activeAdapter?.disableReaderMode(activity)
        }
        activeAdapter = null
    }

    private fun handleDiscoveredTag(
        tag: Tag,
        isDiagnosticOnly: Boolean,
        onTransferProgress: (Int, Int) -> Unit
    ): NfcReadOutcome {
        val uidHex = tag.id?.toHexString(maxBytes = 16) ?: "نامشخص"
        val techList = tag.techList.map { it.substringAfterLast('.') }
        NfcSessionStore.appendLog(
            direction = "RX",
            summary = "تگ/گوشی NFC شناسایی شد ($uidHex)",
            hexPreview = techList.joinToString(", ")
        )

        if (isDiagnosticOnly) {
            return inspectTagOnly(tag, uidHex, techList)
        }

        val isoDep = IsoDep.get(tag)
        if (isoDep != null) {
            try {
                isoDep.connect()
                isoDep.timeout = 5000

                val selectResp = isoDep.transceive(NfcProtocol.SELECT_APDU)
                if (NfcProtocol.isNotReadySw(selectResp)) {
                    NfcSessionStore.appendLog(
                        direction = "RX",
                        summary = "گوشی فرستنده در حالت آماده نیست (SW=6985)",
                        hexPreview = selectResp.toHexString()
                    )
                    return NfcReadOutcome.SenderNotReady(uidHex)
                }

                if (NfcProtocol.isSuccessSw(selectResp)) {
                    val infoResp = isoDep.transceive(NfcProtocol.buildGetInfoApdu())
                    if (!NfcProtocol.isSuccessSw(infoResp)) {
                        return NfcReadOutcome.Error("خطا در خواندن اطلاعات اولیه NFC")
                    }
                    val totalSize = NfcProtocol.decodeInt(NfcProtocol.stripSw(infoResp))
                    if (totalSize <= 0 || totalSize > 1024 * 1024) {
                        return NfcReadOutcome.Error("اندازه بسته NFC نامعتبر است ($totalSize بایت)")
                    }

                    val buffer = ByteArrayOutputStream(totalSize)
                    var chunkIndex = 0
                    while (buffer.size() < totalSize) {
                        val chunkResp = isoDep.transceive(NfcProtocol.buildReadChunkApdu(chunkIndex))
                        if (!NfcProtocol.isSuccessSw(chunkResp)) {
                            return NfcReadOutcome.Error("قطع ارتباط در حین خواندن بسته ${chunkIndex + 1}؛ گوشی‌ها را ثابت نگه دارید")
                        }
                        val data = NfcProtocol.stripSw(chunkResp)
                        if (data.isEmpty()) break
                        buffer.write(data)
                        chunkIndex++
                        onTransferProgress(buffer.size(), totalSize)
                    }

                    runCatching { isoDep.transceive(NfcProtocol.buildAckDoneApdu()) }
                    val manifest = NfcProtocol.decodeManifestPayload(buffer.toByteArray())
                    NfcSessionStore.appendLog(
                        direction = "RX",
                        summary = "داده هم‌رسان NFC کامل دریافت شد (${buffer.size()} بایت)",
                        hexPreview = null
                    )
                    return NfcReadOutcome.ManifestReceived(manifest, uidHex)
                }
            } catch (e: Exception) {
                NfcSessionStore.appendLog(
                    direction = "SYS",
                    summary = "خطا در ارتباط IsoDep: ${e.message}"
                )
                return NfcReadOutcome.Error("ارتباط NFC قطع شد؛ لطفاً پشت دو گوشی را ۱ تا ۲ ثانیه کنار هم نگه دارید.")
            } finally {
                runCatching { isoDep.close() }
            }
        }

        // Fallback: read standard NDEF tag if tapped
        val ndefRecords = readNdefStrings(tag)
        if (ndefRecords.isNotEmpty()) {
            return NfcReadOutcome.StandardTagRead(
                TagInspectionResult(
                    uidHex = uidHex,
                    techList = techList,
                    ndefRecords = ndefRecords,
                    hcePingStatus = "تگ استاندارد NDEF شناسایی شد",
                    detectedAt = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                )
            )
        }

        return NfcReadOutcome.Error("تگ یا گوشی مقابل سرویس هم‌رسان NFC را فعال نکرده است (فناوری: ${techList.joinToString()})")
    }

    private fun inspectTagOnly(
        tag: Tag,
        uidHex: String,
        techList: List<String>
    ): NfcReadOutcome {
        val ndefRecords = readNdefStrings(tag)
        var hceStatus = "پشتیبانی IsoDep ندارد"
        val isoDep = IsoDep.get(tag)
        if (isoDep != null) {
            try {
                isoDep.connect()
                isoDep.timeout = 2500
                val resp = isoDep.transceive(NfcProtocol.SELECT_APDU)
                hceStatus = when {
                    NfcProtocol.isSuccessSw(resp) -> "سرویس هم‌رسان NFC فعال و آماده دریافت است ✓"
                    NfcProtocol.isNotReadySw(resp) -> "سرویس هم‌رسان NFC پیدا شد (در انتظار انتخاب فایل در فرستنده)"
                    else -> "دستگاه IsoDep پاسخ داد (${resp.toHexString()})"
                }
            } catch (e: Exception) {
                hceStatus = "خطا در تست IsoDep: ${e.message ?: "نامشخص"}"
            } finally {
                runCatching { isoDep.close() }
            }
        }

        return NfcReadOutcome.StandardTagRead(
            TagInspectionResult(
                uidHex = uidHex,
                techList = techList,
                ndefRecords = ndefRecords,
                hcePingStatus = hceStatus,
                detectedAt = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            )
        )
    }

    private fun readNdefStrings(tag: Tag): List<String> {
        val ndef = Ndef.get(tag) ?: return emptyList()
        return try {
            ndef.connect()
            val msg = ndef.ndefMessage ?: return emptyList()
            msg.records.mapNotNull { record ->
                val payload = record.payload
                if (payload.isEmpty()) return@mapNotNull null
                when {
                    record.tnf == android.nfc.NdefRecord.TNF_WELL_KNOWN &&
                        record.type.contentEquals(android.nfc.NdefRecord.RTD_TEXT) -> {
                        val langLen = payload[0].toInt() and 0x3F
                        if (1 + langLen < payload.size) {
                            String(payload, 1 + langLen, payload.size - 1 - langLen, StandardCharsets.UTF_8)
                        } else null
                    }
                    record.tnf == android.nfc.NdefRecord.TNF_WELL_KNOWN &&
                        record.type.contentEquals(android.nfc.NdefRecord.RTD_URI) -> {
                        record.toUri()?.toString()
                    }
                    else -> String(payload, StandardCharsets.UTF_8)
                }
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            runCatching { ndef.close() }
        }
    }
}
