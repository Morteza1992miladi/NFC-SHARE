package com.example.nfc

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import com.example.nfc.NfcProtocol.toHexString

class NfcShareApduService : HostApduService() {

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray {
        if (commandApdu == null || commandApdu.size < 4) {
            return NfcProtocol.SW_WRONG_CMD
        }

        // 1. SELECT AID
        if (commandApdu.size >= NfcProtocol.SELECT_APDU.size &&
            commandApdu.copyOfRange(0, NfcProtocol.SELECT_APDU.size)
                .contentEquals(NfcProtocol.SELECT_APDU)
        ) {
            return if (NfcSessionStore.isHostingActive && NfcSessionStore.activePayloadBytes != null) {
                NfcSessionStore.appendLog(
                    direction = "RX",
                    summary = "دریافت دستور SELECT AID از گوشی گیرنده",
                    hexPreview = commandApdu.toHexString()
                )
                "NFCSHARE1".toByteArray() + NfcProtocol.SW_OK
            } else {
                NfcSessionStore.appendLog(
                    direction = "RX",
                    summary = "گوشی دیگر متصل شد اما ارسال‌کننده آماده نیست",
                    hexPreview = commandApdu.toHexString()
                )
                NfcProtocol.SW_NOT_READY
            }
        }

        val payload = NfcSessionStore.activePayloadBytes
        if (!NfcSessionStore.isHostingActive || payload == null) {
            return NfcProtocol.SW_NOT_READY
        }

        val cla = commandApdu[0]
        val ins = commandApdu[1]
        if (cla != NfcProtocol.CLA_CUSTOM) {
            return NfcProtocol.SW_WRONG_CMD
        }

        return when (ins) {
            NfcProtocol.INS_GET_INFO -> {
                val lenBytes = NfcProtocol.encodeInt(payload.size)
                NfcSessionStore.appendLog(
                    direction = "TX",
                    summary = "ارسال اندازه داده (${payload.size} بایت)",
                    hexPreview = lenBytes.toHexString()
                )
                lenBytes + NfcProtocol.SW_OK
            }

            NfcProtocol.INS_READ_CHUNK -> {
                val p1 = commandApdu[2].toInt() and 0xFF
                val p2 = commandApdu[3].toInt() and 0xFF
                val chunkIndex = (p1 shl 8) or p2
                val start = chunkIndex * NfcProtocol.CHUNK_SIZE
                if (start >= payload.size) {
                    NfcProtocol.SW_OUT_OF_RANGE
                } else {
                    val end = minOf(start + NfcProtocol.CHUNK_SIZE, payload.size)
                    val chunk = payload.copyOfRange(start, end)
                    if (chunkIndex == 0 || end == payload.size) {
                        NfcSessionStore.appendLog(
                            direction = "TX",
                            summary = "ارسال بسته NFC شماره ${chunkIndex + 1} (${chunk.size} بایت)",
                            hexPreview = chunk.toHexString(16)
                        )
                    }
                    chunk + NfcProtocol.SW_OK
                }
            }

            NfcProtocol.INS_ACK_DONE -> {
                NfcSessionStore.appendLog(
                    direction = "RX",
                    summary = "تایید دریافت اطلاعات NFC از گوشی مقابل",
                    hexPreview = commandApdu.toHexString()
                )
                NfcSessionStore.onHandshakeAcked?.invoke()
                NfcProtocol.SW_OK
            }

            else -> NfcProtocol.SW_WRONG_CMD
        }
    }

    override fun onDeactivated(reason: Int) {
        val reasonText = when (reason) {
            DEACTIVATION_LINK_LOSS -> "قطع ارتباط فیزیکی NFC"
            DEACTIVATION_DESELECTED -> "تغییر سرویس NFC"
            else -> "خاتمه ارتباط ($reason)"
        }
        NfcSessionStore.appendLog(
            direction = "SYS",
            summary = reasonText
        )
    }
}
