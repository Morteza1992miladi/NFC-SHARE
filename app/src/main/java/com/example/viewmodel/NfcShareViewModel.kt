package com.example.viewmodel

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.model.ManifestFileEntry
import com.example.model.MediaKind
import com.example.model.NfcDiagnosticEvent
import com.example.model.NfcHardwareStatus
import com.example.model.ReceivedItemRecord
import com.example.model.SelectedMediaItem
import com.example.model.ShareMode
import com.example.model.TagInspectionResult
import com.example.model.TransferProgressState
import com.example.model.TransferSessionManifest
import com.example.nfc.NfcProtocol
import com.example.nfc.NfcReadOutcome
import com.example.nfc.NfcReaderController
import com.example.nfc.NfcSessionStore
import com.example.transfer.HotspotAndWifiConnector
import com.example.transfer.HotspotSession
import com.example.transfer.LocalMediaHttpServer
import com.example.transfer.NetworkAddressUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class NfcShareViewModel(application: Application) : AndroidViewModel(application) {

    private val readerController = NfcReaderController()
    private var activeHttpServer: LocalMediaHttpServer? = null
    private var activeHotspot: HotspotSession? = null

    private val _hardwareStatus = MutableStateFlow(NfcHardwareStatus())
    val hardwareStatus: StateFlow<NfcHardwareStatus> = _hardwareStatus.asStateFlow()

    private val _selectedItems = MutableStateFlow<List<SelectedMediaItem>>(emptyList())
    val selectedItems: StateFlow<List<SelectedMediaItem>> = _selectedItems.asStateFlow()

    private val _textMessage = MutableStateFlow("")
    val textMessage: StateFlow<String> = _textMessage.asStateFlow()

    private val _shareMode = MutableStateFlow(ShareMode.FAST_NFC_WIFI)
    val shareMode: StateFlow<ShareMode> = _shareMode.asStateFlow()

    private val _senderState = MutableStateFlow<TransferProgressState>(TransferProgressState.Idle)
    val senderState: StateFlow<TransferProgressState> = _senderState.asStateFlow()

    private val _receiverState = MutableStateFlow<TransferProgressState>(TransferProgressState.Idle)
    val receiverState: StateFlow<TransferProgressState> = _receiverState.asStateFlow()

    private val _isReceivingActive = MutableStateFlow(false)
    val isReceivingActive: StateFlow<Boolean> = _isReceivingActive.asStateFlow()

    private val _isDiagnosticActive = MutableStateFlow(false)
    val isDiagnosticActive: StateFlow<Boolean> = _isDiagnosticActive.asStateFlow()

    private val _tagInspection = MutableStateFlow<TagInspectionResult?>(null)
    val tagInspection: StateFlow<TagInspectionResult?> = _tagInspection.asStateFlow()

    private val _receivedHistory = MutableStateFlow<List<ReceivedItemRecord>>(emptyList())
    val receivedHistory: StateFlow<List<ReceivedItemRecord>> = _receivedHistory.asStateFlow()

    val apduLogs: StateFlow<List<NfcDiagnosticEvent>> = NfcSessionStore.logs

    init {
        refreshHardwareStatus()
        loadSavedHistory()
    }

    fun refreshHardwareStatus() {
        val ctx = getApplication<Application>()
        val pm = ctx.packageManager
        val adapter = NfcAdapter.getDefaultAdapter(ctx)
        _hardwareStatus.value = NfcHardwareStatus(
            hasNfcFeature = adapter != null || pm.hasSystemFeature(PackageManager.FEATURE_NFC),
            isNfcEnabled = adapter?.isEnabled == true,
            hasHceFeature = pm.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION),
            deviceName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            localIps = NetworkAddressUtils.getCandidateIpv4Addresses()
        )
    }

    fun updateTextMessage(text: String) {
        _textMessage.value = text
    }

    fun selectShareMode(mode: ShareMode) {
        _shareMode.value = mode
    }

    fun addPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val ctx = getApplication<Application>()
        val resolver = ctx.contentResolver

        val newItems = uris.mapNotNull { uri ->
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            var displayName = "file_${System.currentTimeMillis()}"
            var sizeBytes = 0L

            resolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.let { displayName = it }
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }

            val kind = when {
                mime.startsWith("image/") -> MediaKind.PHOTO
                mime.startsWith("video/") -> MediaKind.VIDEO
                else -> MediaKind.FILE
            }
            SelectedMediaItem(
                id = UUID.randomUUID().toString(),
                uri = uri,
                displayName = displayName,
                mimeType = mime,
                sizeBytes = sizeBytes,
                kind = kind
            )
        }

        _selectedItems.update { current ->
            val existingUris = current.mapNotNull { it.uri?.toString() }.toSet()
            current + newItems.filter { it.uri?.toString() !in existingUris }
        }
    }

    fun removeSelectedItem(id: String) {
        _selectedItems.update { list -> list.filterNot { it.id == id } }
    }

    fun clearSelectedItems() {
        _selectedItems.value = emptyList()
        _textMessage.value = ""
    }

    fun startSendingSession() {
        refreshHardwareStatus()
        val status = _hardwareStatus.value
        if (!status.hasNfcFeature) {
            _senderState.value = TransferProgressState.Error("این دستگاه سخت‌افزار NFC ندارد.")
            return
        }
        if (!status.isNfcEnabled) {
            _senderState.value = TransferProgressState.Error("NFC خاموش است. لطفاً ابتدا NFC را در تنظیمات گوشی روشن کنید.")
            return
        }

        val items = _selectedItems.value
        val text = _textMessage.value.trim().takeIf { it.isNotEmpty() }
        if (items.isEmpty() && text == null) {
            _senderState.value = TransferProgressState.Error("لطفاً حداقل یک عکس، ویدیو، فایل یا متن برای ارسال انتخاب کنید.")
            return
        }

        stopSendingSession()

        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val mode = _shareMode.value

            if (mode == ShareMode.PURE_NFC_DIRECT) {
                if (items.size > 1) {
                    _senderState.value = TransferProgressState.Error("در حالت NFC مستقیم (بدون وای‌فای) حداکثر ۱ فایل کوچک تا ۱۲۸ کیلوبایت قابل ارسال است. برای عکس‌های باکیفیت و ویدیو از حالت «NFC + هات‌اسپات» استفاده کنید.")
                    return@launch
                }
                val singleItem = items.firstOrNull()
                if (singleItem != null && singleItem.sizeBytes > NfcProtocol.MAX_PURE_NFC_BYTES) {
                    _senderState.value = TransferProgressState.Error("حجم فایل (${formatSize(singleItem.sizeBytes)}) بیشتر از ۱۲۸ کیلوبایت است؛ برای ارسال آن حالت «NFC + هات‌اسپات سریع» را انتخاب کنید.")
                    return@launch
                }

                _senderState.value = TransferProgressState.Preparing("در حال آماده‌سازی بسته مستقیم NFC…")
                val fileBytes = withContext(Dispatchers.IO) {
                    singleItem?.uri?.let { uri ->
                        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }
                }
                if (singleItem != null && fileBytes == null) {
                    _senderState.value = TransferProgressState.Error("امکان خواندن فایل انتخاب‌شده وجود ندارد.")
                    return@launch
                }

                val manifest = TransferSessionManifest(
                    sessionId = UUID.randomUUID().toString().take(8),
                    senderName = status.deviceName,
                    mode = ShareMode.PURE_NFC_DIRECT,
                    hostIps = emptyList(),
                    port = 0,
                    hotspotSsid = null,
                    hotspotPassphrase = null,
                    textPayload = text,
                    directFileBytes = fileBytes,
                    files = if (singleItem != null) {
                        listOf(
                            ManifestFileEntry(
                                index = 0,
                                name = singleItem.displayName,
                                mimeType = singleItem.mimeType,
                                sizeBytes = fileBytes?.size?.toLong() ?: singleItem.sizeBytes,
                                kind = singleItem.kind
                            )
                        )
                    } else emptyList()
                )
                val payload = NfcProtocol.encodeManifestPayload(manifest)
                NfcSessionStore.setSessionPayload(payload) {
                    vibrateSuccess()
                    _senderState.value = TransferProgressState.Completed(
                        summary = "اطلاعات با موفقیت از طریق NFC مستقیم ارسال شد",
                        itemCount = maxOf(manifest.files.size, if (text != null) 1 else 0),
                        totalBytes = payload.size.toLong(),
                        methodLabel = "NFC مستقیم (APDU)"
                    )
                }
                _senderState.value = TransferProgressState.WaitingForTap(
                    summary = if (singleItem != null) "ارسال مستقیم ${singleItem.displayName}" else "ارسال مستقیم پیام متنی",
                    activeIp = null,
                    port = 0,
                    hotspotSsid = null,
                    isPureNfc = true
                )
                return@launch
            }

            // FAST_NFC_WIFI Mode (Photos, Videos, Movies, Files of any size + optional text)
            _senderState.value = TransferProgressState.Preparing("در حال راه‌اندازی سرور انتقال و هات‌اسپات محلی…")

            val hotspot = HotspotAndWifiConnector.tryStartLocalHotspot(ctx)
            activeHotspot = hotspot

            val server = LocalMediaHttpServer(
                context = ctx,
                items = items,
                scope = viewModelScope,
                onProgress = { idx, name, sent, total, speed ->
                    _senderState.value = TransferProgressState.Transferring(
                        currentFileName = name,
                        fileIndex = idx,
                        totalFiles = items.size,
                        bytesTransferred = sent,
                        totalBytes = total,
                        speedBytesPerSec = speed
                    )
                },
                onCompleted = {
                    vibrateSuccess()
                    _senderState.value = TransferProgressState.Completed(
                        summary = "${items.size} فایل با موفقیت ارسال شد",
                        itemCount = items.size,
                        totalBytes = items.sumOf { it.sizeBytes },
                        methodLabel = if (hotspot != null) "NFC + هات‌اسپات سریع" else "NFC + شبکه وای‌فای محلی"
                    )
                },
                onError = { msg ->
                    _senderState.value = TransferProgressState.Error(msg)
                }
            )
            val boundPort = server.start()
            activeHttpServer = server

            val candidateIps = NetworkAddressUtils.getCandidateIpv4Addresses()
            if (candidateIps.isEmpty() && hotspot == null) {
                stopSendingSession()
                _senderState.value = TransferProgressState.Error("برای ارسال فایل‌های سنگین (عکس و ویدیو) به وای‌فای مشترک یا مجوز هات‌اسپات محلی نیاز است، یا برای متن از «NFC مستقیم» استفاده کنید.")
                return@launch
            }

            val manifest = TransferSessionManifest(
                sessionId = UUID.randomUUID().toString().take(8),
                senderName = status.deviceName,
                mode = ShareMode.FAST_NFC_WIFI,
                hostIps = candidateIps,
                port = boundPort,
                hotspotSsid = hotspot?.ssid,
                hotspotPassphrase = hotspot?.passphrase,
                textPayload = text,
                directFileBytes = null,
                files = items.mapIndexed { index, item ->
                    ManifestFileEntry(
                        index = index,
                        name = item.displayName,
                        mimeType = item.mimeType,
                        sizeBytes = item.sizeBytes,
                        kind = item.kind
                    )
                }
            )
            val payload = NfcProtocol.encodeManifestPayload(manifest)
            NfcSessionStore.setSessionPayload(payload) {
                vibrateSuccess()
                if (items.isEmpty() && text != null) {
                    _senderState.value = TransferProgressState.Completed(
                        summary = "متن از طریق NFC ارسال شد",
                        itemCount = 1,
                        totalBytes = text.toByteArray().size.toLong(),
                        methodLabel = "NFC HCE"
                    )
                }
            }

            _senderState.value = TransferProgressState.WaitingForTap(
                summary = buildString {
                    if (items.isNotEmpty()) append("${items.size} فایل (${formatSize(items.sumOf { it.sizeBytes })})")
                    if (items.isNotEmpty() && text != null) append(" + ")
                    if (text != null) append("پیام متنی")
                },
                activeIp = candidateIps.firstOrNull(),
                port = boundPort,
                hotspotSsid = hotspot?.ssid,
                isPureNfc = false
            )
        }
    }

    fun stopSendingSession() {
        NfcSessionStore.clearSession()
        activeHttpServer?.stop()
        activeHttpServer = null
        activeHotspot?.close()
        activeHotspot = null
        if (_senderState.value !is TransferProgressState.Completed) {
            _senderState.value = TransferProgressState.Idle
        }
    }

    fun resetSenderState() {
        stopSendingSession()
        _senderState.value = TransferProgressState.Idle
    }

    fun startReceivingMode(activity: Activity) {
        refreshHardwareStatus()
        val status = _hardwareStatus.value
        if (!status.hasNfcFeature) {
            _receiverState.value = TransferProgressState.Error("این گوشی سخت‌افزار NFC ندارد.")
            return
        }
        if (!status.isNfcEnabled) {
            _receiverState.value = TransferProgressState.Error("NFC خاموش است. ابتدا NFC را در تنظیمات روشن کنید.")
            return
        }

        _isDiagnosticActive.value = false
        val enabled = readerController.enableReader(
            activity = activity,
            isDiagnosticOnly = false,
            onTransferProgress = { read, total ->
                _receiverState.value = TransferProgressState.Transferring(
                    currentFileName = "در حال خواندن بسته NFC…",
                    fileIndex = 0,
                    totalFiles = 1,
                    bytesTransferred = read.toLong(),
                    totalBytes = total.toLong(),
                    speedBytesPerSec = 0L
                )
            },
            onOutcome = { outcome ->
                handleReceiveOutcome(activity, outcome)
            }
        )
        if (enabled) {
            _isReceivingActive.value = true
            _receiverState.value = TransferProgressState.WaitingForTap(
                summary = "آماده دریافت از گوشی فرستنده",
                activeIp = null,
                port = 0,
                hotspotSsid = null,
                isPureNfc = false
            )
        } else {
            _receiverState.value = TransferProgressState.Error("فعال‌سازی خواننده NFC ناموفق بود.")
        }
    }

    fun stopReceivingMode(activity: Activity) {
        readerController.disableReader(activity)
        _isReceivingActive.value = false
        if (_receiverState.value is TransferProgressState.WaitingForTap) {
            _receiverState.value = TransferProgressState.Idle
        }
    }

    fun startDiagnosticReader(activity: Activity) {
        refreshHardwareStatus()
        val enabled = readerController.enableReader(
            activity = activity,
            isDiagnosticOnly = true,
            onTransferProgress = { _, _ -> },
            onOutcome = { outcome ->
                vibrateSuccess()
                if (outcome is NfcReadOutcome.StandardTagRead) {
                    _tagInspection.value = outcome.inspection
                }
            }
        )
        _isDiagnosticActive.value = enabled
        _isReceivingActive.value = false
    }

    fun stopDiagnosticReader(activity: Activity) {
        readerController.disableReader(activity)
        _isDiagnosticActive.value = false
    }

    private fun handleReceiveOutcome(activity: Activity, outcome: NfcReadOutcome) {
        viewModelScope.launch {
            when (outcome) {
                is NfcReadOutcome.SenderNotReady -> {
                    vibrateSuccess()
                    _receiverState.value = TransferProgressState.Error(
                        "گوشی مقابل شناسایی شد (${outcome.uidHex}) اما دکمه «شروع ارسال» در گوشی فرستنده هنوز فعال نیست."
                    )
                }
                is NfcReadOutcome.Error -> {
                    _receiverState.value = TransferProgressState.Error(outcome.message)
                }
                is NfcReadOutcome.StandardTagRead -> {
                    vibrateSuccess()
                    _tagInspection.value = outcome.inspection
                    val firstNdef = outcome.inspection.ndefRecords.firstOrNull()
                    if (firstNdef != null) {
                        val rec = ReceivedItemRecord(
                            id = UUID.randomUUID().toString(),
                            fileName = "داده تگ NFC",
                            mimeType = "text/plain",
                            sizeBytes = firstNdef.toByteArray().size.toLong(),
                            localFilePath = null,
                            mediaStoreUri = null,
                            textContent = firstNdef,
                            kind = MediaKind.TEXT,
                            receivedAtMillis = System.currentTimeMillis(),
                            transferMethod = "تگ استاندارد NFC"
                        )
                        _receivedHistory.update { listOf(rec) + it }
                        _receiverState.value = TransferProgressState.Completed(
                            summary = "پیام تگ NFC خوانده شد",
                            itemCount = 1,
                            totalBytes = rec.sizeBytes,
                            methodLabel = "تگ NDEF"
                        )
                    } else {
                        _receiverState.value = TransferProgressState.Error("تگ شناسایی شد (${outcome.inspection.uidHex}) اما داده هم‌رسان نداشت.")
                    }
                }
                is NfcReadOutcome.ManifestReceived -> {
                    vibrateSuccess()
                    stopReceivingMode(activity)
                    processReceivedManifest(outcome.manifest)
                }
            }
        }
    }

    private suspend fun processReceivedManifest(manifest: TransferSessionManifest) {
        val ctx = getApplication<Application>()
        val createdRecords = mutableListOf<ReceivedItemRecord>()

        // Save text payload if present
        manifest.textPayload?.let { txt ->
            createdRecords.add(
                ReceivedItemRecord(
                    id = UUID.randomUUID().toString(),
                    fileName = "پیام از ${manifest.senderName}",
                    mimeType = "text/plain",
                    sizeBytes = txt.toByteArray().size.toLong(),
                    localFilePath = null,
                    mediaStoreUri = null,
                    textContent = txt,
                    kind = MediaKind.TEXT,
                    receivedAtMillis = System.currentTimeMillis(),
                    transferMethod = if (manifest.mode == ShareMode.PURE_NFC_DIRECT) "NFC مستقیم" else "NFC HCE"
                )
            )
        }

        if (manifest.mode == ShareMode.PURE_NFC_DIRECT) {
            val fileEntry = manifest.files.firstOrNull()
            val directBytes = manifest.directFileBytes
            if (fileEntry != null && directBytes != null) {
                val saved = withContext(Dispatchers.IO) {
                    HotspotAndWifiConnector.saveDirectFileToStorage(
                        context = ctx,
                        fileName = fileEntry.name,
                        mimeType = fileEntry.mimeType,
                        kind = fileEntry.kind,
                        bytes = directBytes
                    )
                }
                createdRecords.add(saved)
            }
            _receivedHistory.update { createdRecords + it }
            _receiverState.value = TransferProgressState.Completed(
                summary = "دریافت از ${manifest.senderName} کامل شد",
                itemCount = createdRecords.size,
                totalBytes = createdRecords.sumOf { it.sizeBytes },
                methodLabel = "NFC مستقیم (APDU)"
            )
            return
        }

        // FAST_NFC_WIFI Mode
        if (manifest.files.isEmpty()) {
            _receivedHistory.update { createdRecords + it }
            _receiverState.value = TransferProgressState.Completed(
                summary = "پیام از ${manifest.senderName} دریافت شد",
                itemCount = createdRecords.size,
                totalBytes = createdRecords.sumOf { it.sizeBytes },
                methodLabel = "NFC HCE"
            )
            return
        }

        _receiverState.value = TransferProgressState.Preparing("ارتباط NFC برقرار شد! در حال دریافت ${manifest.files.size} فایل از ${manifest.senderName}…")
        try {
            val downloaded = HotspotAndWifiConnector.receiveManifestOverWifiOrHotspot(
                context = ctx,
                manifest = manifest,
                onStatus = { statusText ->
                    _receiverState.value = TransferProgressState.Preparing(statusText)
                },
                onProgress = { idx, name, bytesRead, totalBytes, speedBps ->
                    _receiverState.value = TransferProgressState.Transferring(
                        currentFileName = name,
                        fileIndex = idx,
                        totalFiles = manifest.files.size,
                        bytesTransferred = bytesRead,
                        totalBytes = totalBytes,
                        speedBytesPerSec = speedBps
                    )
                }
            )
            createdRecords.addAll(downloaded)
            vibrateSuccess()
            _receivedHistory.update { createdRecords + it }
            _receiverState.value = TransferProgressState.Completed(
                summary = "${downloaded.size} فایل از ${manifest.senderName} در گالری/دانلودها ذخیره شد",
                itemCount = createdRecords.size,
                totalBytes = createdRecords.sumOf { it.sizeBytes },
                methodLabel = downloaded.firstOrNull()?.transferMethod ?: "NFC + وای‌فای"
            )
        } catch (e: Exception) {
            if (createdRecords.isNotEmpty()) {
                _receivedHistory.update { createdRecords + it }
            }
            _receiverState.value = TransferProgressState.Error(e.message ?: "خطا در دریافت فایل‌ها")
        }
    }

    fun resetReceiverState() {
        _receiverState.value = TransferProgressState.Idle
    }

    fun clearLogs() {
        NfcSessionStore.clearLogs()
        _tagInspection.value = null
    }

    fun openReceivedFile(context: Context, record: ReceivedItemRecord) {
        val path = record.localFilePath ?: return
        val file = File(path)
        if (!file.exists()) return
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, record.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "باز کردن فایل"))
        }
    }

    fun deleteHistoryRecord(record: ReceivedItemRecord) {
        record.localFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        _receivedHistory.update { list -> list.filterNot { it.id == record.id } }
    }

    private fun loadSavedHistory() {
        val ctx = getApplication<Application>()
        val dir = File(ctx.filesDir, "received")
        if (!dir.exists()) return
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        val loaded = files.map { file ->
            val ext = file.extension.lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            val kind = when {
                mime.startsWith("image/") -> MediaKind.PHOTO
                mime.startsWith("video/") -> MediaKind.VIDEO
                else -> MediaKind.FILE
            }
            ReceivedItemRecord(
                id = file.absolutePath,
                fileName = file.name,
                mimeType = mime,
                sizeBytes = file.length(),
                localFilePath = file.absolutePath,
                mediaStoreUri = null,
                textContent = null,
                kind = kind,
                receivedAtMillis = file.lastModified(),
                transferMethod = "ذخیره‌شده در دستگاه"
            )
        }
        _receivedHistory.value = loaded
    }

    @Suppress("DEPRECATION")
    private fun vibrateSuccess() {
        val ctx = getApplication<Application>()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(
                    VibrationEffect.createOneShot(90, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(90, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    v.vibrate(90)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopSendingSession()
    }

    companion object {
        fun formatSize(bytes: Long): String {
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return "%.1f KB".format(kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return "%.1f MB".format(mb)
            val gb = mb / 1024.0
            return "%.2f GB".format(gb)
        }
    }
}
