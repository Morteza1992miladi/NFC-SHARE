package com.example.model

import android.net.Uri

enum class MediaKind {
    PHOTO,
    VIDEO,
    FILE,
    TEXT
}

enum class ShareMode {
    FAST_NFC_WIFI,
    PURE_NFC_DIRECT
}

data class SelectedMediaItem(
    val id: String,
    val uri: Uri?,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val kind: MediaKind,
    val textContent: String? = null
)

data class ManifestFileEntry(
    val index: Int,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val kind: MediaKind
)

data class TransferSessionManifest(
    val sessionId: String,
    val senderName: String,
    val mode: ShareMode,
    val hostIps: List<String>,
    val port: Int,
    val hotspotSsid: String?,
    val hotspotPassphrase: String?,
    val textPayload: String?,
    val directFileBytes: ByteArray?,
    val files: List<ManifestFileEntry>
)

data class NfcHardwareStatus(
    val hasNfcFeature: Boolean = false,
    val isNfcEnabled: Boolean = false,
    val hasHceFeature: Boolean = false,
    val deviceName: String = "",
    val localIps: List<String> = emptyList()
)

sealed interface TransferProgressState {
    data object Idle : TransferProgressState
    data class Preparing(val message: String) : TransferProgressState
    data class WaitingForTap(
        val summary: String,
        val activeIp: String?,
        val port: Int,
        val hotspotSsid: String?,
        val isPureNfc: Boolean
    ) : TransferProgressState

    data class Transferring(
        val currentFileName: String,
        val fileIndex: Int,
        val totalFiles: Int,
        val bytesTransferred: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long
    ) : TransferProgressState

    data class Completed(
        val summary: String,
        val itemCount: Int,
        val totalBytes: Long,
        val methodLabel: String
    ) : TransferProgressState

    data class Error(val message: String) : TransferProgressState
}

data class ReceivedItemRecord(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val localFilePath: String?,
    val mediaStoreUri: String?,
    val textContent: String?,
    val kind: MediaKind,
    val receivedAtMillis: Long,
    val transferMethod: String
)

data class NfcDiagnosticEvent(
    val id: Long,
    val timestamp: String,
    val direction: String,
    val summary: String,
    val hexPreview: String? = null
)

data class TagInspectionResult(
    val uidHex: String,
    val techList: List<String>,
    val ndefRecords: List<String>,
    val hcePingStatus: String,
    val detectedAt: String
)
