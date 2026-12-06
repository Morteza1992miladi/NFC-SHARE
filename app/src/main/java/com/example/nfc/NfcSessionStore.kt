package com.example.nfc

import com.example.model.NfcDiagnosticEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

object NfcSessionStore {
    @Volatile
    var isHostingActive: Boolean = false

    @Volatile
    var activePayloadBytes: ByteArray? = null

    @Volatile
    var onHandshakeAcked: (() -> Unit)? = null

    private val eventIdGen = AtomicLong(1L)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _logs = MutableStateFlow<List<NfcDiagnosticEvent>>(emptyList())
    val logs: StateFlow<List<NfcDiagnosticEvent>> = _logs.asStateFlow()

    fun setSessionPayload(payload: ByteArray, onAcked: () -> Unit) {
        activePayloadBytes = payload
        onHandshakeAcked = onAcked
        isHostingActive = true
        appendLog(
            direction = "SYS",
            summary = "سرویس HCE آماده ارسال شد (${payload.size} بایت)",
            hexPreview = null
        )
    }

    fun clearSession() {
        isHostingActive = false
        activePayloadBytes = null
        onHandshakeAcked = null
    }

    fun appendLog(direction: String, summary: String, hexPreview: String? = null) {
        val event = NfcDiagnosticEvent(
            id = eventIdGen.getAndIncrement(),
            timestamp = timeFormat.format(Date()),
            direction = direction,
            summary = summary,
            hexPreview = hexPreview
        )
        _logs.update { current ->
            (listOf(event) + current).take(40)
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }
}
