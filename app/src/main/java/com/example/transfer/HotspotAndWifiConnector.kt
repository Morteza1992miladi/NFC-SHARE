package com.example.transfer

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.example.model.ManifestFileEntry
import com.example.model.MediaKind
import com.example.model.ReceivedItemRecord
import com.example.model.TransferSessionManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.UUID
import kotlin.coroutines.resume

data class HotspotSession(
    val ssid: String,
    val passphrase: String,
    val reservation: WifiManager.LocalOnlyHotspotReservation
) {
    fun close() {
        runCatching { reservation.close() }
    }
}

object HotspotAndWifiConnector {

    @SuppressLint("MissingPermission")
    suspend fun tryStartLocalHotspot(context: Context): HotspotSession? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return null

        return withTimeoutOrNull(4500L) {
            suspendCancellableCoroutine { cont ->
                try {
                    wifiManager.startLocalOnlyHotspot(
                        object : WifiManager.LocalOnlyHotspotCallback() {
                            override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                                val ssid: String?
                                val pass: String?
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    val cfg = reservation.softApConfiguration
                                    ssid = cfg.ssid
                                    pass = cfg.passphrase
                                } else {
                                    @Suppress("DEPRECATION")
                                    val cfg = reservation.wifiConfiguration
                                    @Suppress("DEPRECATION")
                                    ssid = cfg?.SSID
                                    @Suppress("DEPRECATION")
                                    pass = cfg?.preSharedKey
                                }
                                if (!ssid.isNullOrBlank() && !pass.isNullOrBlank()) {
                                    if (cont.isActive) {
                                        cont.resume(HotspotSession(ssid, pass, reservation))
                                    } else {
                                        reservation.close()
                                    }
                                } else {
                                    reservation.close()
                                    if (cont.isActive) cont.resume(null)
                                }
                            }

                            override fun onFailed(reason: Int) {
                                if (cont.isActive) cont.resume(null)
                            }

                            override fun onStopped() {
                                if (cont.isActive) cont.resume(null)
                            }
                        },
                        Handler(Looper.getMainLooper())
                    )
                } catch (_: SecurityException) {
                    if (cont.isActive) cont.resume(null)
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    suspend fun receiveManifestOverWifiOrHotspot(
        context: Context,
        manifest: TransferSessionManifest,
        onStatus: (String) -> Unit,
        onProgress: (fileIndex: Int, fileName: String, bytesRead: Long, totalBytes: Long, speedBps: Long) -> Unit
    ): List<ReceivedItemRecord> = withContext(Dispatchers.IO) {
        // 1. First check if any advertised IP is directly reachable (same Wi-Fi LAN)
        val reachableDirectIp = findReachableIp(manifest.hostIps, manifest.port, network = null)
        if (reachableDirectIp != null) {
            return@withContext downloadAllFiles(
                context = context,
                hostIp = reachableDirectIp,
                port = manifest.port,
                files = manifest.files,
                network = null,
                methodLabel = "NFC + شبکه وای‌فای محلی",
                onProgress = onProgress
            )
        }

        // 2. Otherwise try joining Sender's LocalOnlyHotspot (Android 10+)
        val ssid = manifest.hotspotSsid
        val pass = manifest.hotspotPassphrase
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !ssid.isNullOrBlank() && !pass.isNullOrBlank()) {
            onStatus("در حال اتصال خودکار به هات‌اسپات گوشی فرستنده ($ssid)…")
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val specifier = WifiNetworkSpecifier.Builder()
                .setSsid(ssid)
                .setWpa2Passphrase(pass)
                .build()
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(specifier)
                .build()

            var callbackRef: ConnectivityManager.NetworkCallback? = null
            try {
                val hotspotNetwork = withTimeoutOrNull(18_000L) {
                    suspendCancellableCoroutine<Network?> { cont ->
                        val cb = object : ConnectivityManager.NetworkCallback() {
                            override fun onAvailable(network: Network) {
                                if (cont.isActive) cont.resume(network)
                            }

                            override fun onUnavailable() {
                                if (cont.isActive) cont.resume(null)
                            }
                        }
                        callbackRef = cb
                        cm.requestNetwork(request, cb)
                        cont.invokeOnCancellation {
                            runCatching { cm.unregisterNetworkCallback(cb) }
                        }
                    }
                }

                if (hotspotNetwork != null) {
                    val hotspotIp = findReachableIp(
                        candidates = (manifest.hostIps + listOf("192.168.43.1", "192.168.49.1")).distinct(),
                        port = manifest.port,
                        network = hotspotNetwork
                    ) ?: throw IllegalStateException("اتصال به هات‌اسپات برقرار شد اما سرور فایل یافت نشد.")

                    return@withContext downloadAllFiles(
                        context = context,
                        hostIp = hotspotIp,
                        port = manifest.port,
                        files = manifest.files,
                        network = hotspotNetwork,
                        methodLabel = "NFC + هات‌اسپات سریع",
                        onProgress = onProgress
                    )
                }
            } finally {
                callbackRef?.let { cb ->
                    runCatching { cm.unregisterNetworkCallback(cb) }
                }
            }
        }

        throw IllegalStateException(
            "گوشی فرستنده در شبکه محلی در دسترس نبود. مطمئن شوید هر دو گوشی به یک Wi-Fi متصل هستند یا دسترسی دستگاه‌های اطراف برای هات‌اسپات داده شده است."
        )
    }

    private fun findReachableIp(
        candidates: List<String>,
        port: Int,
        network: Network?
    ): String? {
        if (port <= 0) return null
        for (ip in candidates) {
            try {
                val socket = network?.socketFactory?.createSocket() ?: Socket()
                socket.use { s ->
                    s.connect(InetSocketAddress(ip, port), 1500)
                }
                return ip
            } catch (_: Exception) {
                // Try next candidate
            }
        }
        return null
    }

    private fun downloadAllFiles(
        context: Context,
        hostIp: String,
        port: Int,
        files: List<ManifestFileEntry>,
        network: Network?,
        methodLabel: String,
        onProgress: (fileIndex: Int, fileName: String, bytesRead: Long, totalBytes: Long, speedBps: Long) -> Unit
    ): List<ReceivedItemRecord> {
        val receivedDir = File(context.filesDir, "received").apply { mkdirs() }
        val totalExpectedAll = files.sumOf { maxOf(it.sizeBytes, 0L) }
        var globalDownloaded = 0L
        val results = mutableListOf<ReceivedItemRecord>()

        files.forEachIndexed { idx, entry ->
            val url = URL("http://$hostIp:$port/file/${entry.index}")
            val conn = (network?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 30000
            conn.requestMethod = "GET"

            val safeName = entry.name.replace(Regex("[^a-zA-Z0-9._\\-\u0600-\u06FF ]"), "_")
            val targetFile = uniqueFile(receivedDir, safeName)

            val startNs = System.nanoTime()
            var lastUiNs = startNs
            var fileRead = 0L

            conn.inputStream.use { rawIn ->
                BufferedInputStream(rawIn).use { bis ->
                    FileOutputStream(targetFile).use { fos ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val read = bis.read(buf)
                            if (read == -1) break
                            fos.write(buf, 0, read)
                            fileRead += read
                            globalDownloaded += read
                            val now = System.nanoTime()
                            if (now - lastUiNs > 100_000_000L) {
                                lastUiNs = now
                                val elapsedSec = maxOf((now - startNs) / 1_000_000_000.0, 0.05)
                                onProgress(
                                    idx,
                                    entry.name,
                                    globalDownloaded,
                                    maxOf(totalExpectedAll, globalDownloaded),
                                    (fileRead / elapsedSec).toLong()
                                )
                            }
                        }
                        fos.flush()
                    }
                }
            }
            conn.disconnect()

            val elapsedSec = maxOf((System.nanoTime() - startNs) / 1_000_000_000.0, 0.05)
            onProgress(
                idx,
                entry.name,
                globalDownloaded,
                maxOf(totalExpectedAll, globalDownloaded),
                (fileRead / elapsedSec).toLong()
            )

            val galleryUri = exportToMediaStoreIfSupported(
                context = context,
                sourceFile = targetFile,
                displayName = entry.name,
                mimeType = entry.mimeType,
                kind = entry.kind
            )

            results.add(
                ReceivedItemRecord(
                    id = UUID.randomUUID().toString(),
                    fileName = entry.name,
                    mimeType = entry.mimeType,
                    sizeBytes = targetFile.length(),
                    localFilePath = targetFile.absolutePath,
                    mediaStoreUri = galleryUri,
                    textContent = null,
                    kind = entry.kind,
                    receivedAtMillis = System.currentTimeMillis(),
                    transferMethod = methodLabel
                )
            )
        }
        return results
    }

    fun saveDirectFileToStorage(
        context: Context,
        fileName: String,
        mimeType: String,
        kind: MediaKind,
        bytes: ByteArray
    ): ReceivedItemRecord {
        val receivedDir = File(context.filesDir, "received").apply { mkdirs() }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-\u0600-\u06FF ]"), "_")
        val targetFile = uniqueFile(receivedDir, safeName)
        targetFile.writeBytes(bytes)
        val galleryUri = exportToMediaStoreIfSupported(context, targetFile, fileName, mimeType, kind)
        return ReceivedItemRecord(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            mimeType = mimeType,
            sizeBytes = bytes.size.toLong(),
            localFilePath = targetFile.absolutePath,
            mediaStoreUri = galleryUri,
            textContent = null,
            kind = kind,
            receivedAtMillis = System.currentTimeMillis(),
            transferMethod = "NFC مستقیم (APDU)"
        )
    }

    private fun exportToMediaStoreIfSupported(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String,
        kind: MediaKind
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            val resolver = context.contentResolver
            val (collection, relPath) = when (kind) {
                MediaKind.PHOTO -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to
                    "${Environment.DIRECTORY_PICTURES}/NFCShare"
                MediaKind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to
                    "${Environment.DIRECTORY_MOVIES}/NFCShare"
                else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to
                    "${Environment.DIRECTORY_DOWNLOADS}/NFCShare"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri.toString()
        }.getOrNull()
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$counter$ext")
            counter++
        }
        return candidate
    }
}
