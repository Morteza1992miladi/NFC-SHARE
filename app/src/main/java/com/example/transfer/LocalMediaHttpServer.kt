package com.example.transfer

import android.content.Context
import com.example.model.SelectedMediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object NetworkAddressUtils {
    fun getCandidateIpv4Addresses(): List<String> {
        val prioritized = mutableListOf<Pair<Int, String>>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                val priority = when {
                    name.startsWith("ap") || name.startsWith("swlan") -> 0
                    name.startsWith("wlan") -> 1
                    name.startsWith("p2p") -> 2
                    else -> 3
                }
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        prioritized.add(priority to ip)
                    }
                }
            }
        }
        return prioritized.sortedBy { it.first }.map { it.second }.distinct()
    }
}

class LocalMediaHttpServer(
    private val context: Context,
    private val items: List<SelectedMediaItem>,
    private val scope: CoroutineScope,
    private val onProgress: (fileIndex: Int, fileName: String, bytesSent: Long, totalBytes: Long, speedBps: Long) -> Unit,
    private val onCompleted: () -> Unit,
    private val onError: (String) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()

    @Volatile
    private var running = false

    private val totalSentAllFiles = AtomicLong(0L)
    private val completedFilesCount = AtomicInteger(0)
    private val totalSizeAllFiles: Long = items.sumOf { maxOf(it.sizeBytes, 0L) }

    val port: Int
        get() = serverSocket?.localPort ?: 0

    fun start(): Int {
        val socket = ServerSocket(0)
        serverSocket = socket
        running = true
        totalSentAllFiles.set(0L)
        completedFilesCount.set(0)

        scope.launch(Dispatchers.IO) {
            while (running && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    executor.execute { handleClient(client) }
                } catch (_: Exception) {
                    if (running) {
                        // Ignore accept interruption when stopping
                    }
                }
            }
        }
        return socket.localPort
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { executor.shutdownNow() }
    }

    private fun handleClient(client: Socket) {
        client.use { socket ->
            socket.soTimeout = 30_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val requestLine = reader.readLine() ?: return
            // Drain headers
            while (true) {
                val line = reader.readLine()
                if (line.isNullOrEmpty()) break
            }

            val parts = requestLine.split(" ")
            val path = parts.getOrNull(1) ?: "/"
            val out = BufferedOutputStream(socket.getOutputStream())

            if (path == "/ping") {
                val body = "OK".toByteArray(StandardCharsets.UTF_8)
                writeHeaders(out, 200, "text/plain", body.size.toLong())
                out.write(body)
                out.flush()
                return
            }

            if (path.startsWith("/file/")) {
                val index = path.removePrefix("/file/").toIntOrNull()
                val item = index?.let { items.getOrNull(it) }
                if (item == null || item.uri == null) {
                    writeHeaders(out, 404, "text/plain", 0L)
                    out.flush()
                    return
                }

                try {
                    val resolver = context.contentResolver
                    val input = resolver.openInputStream(item.uri)
                    if (input == null) {
                        writeHeaders(out, 404, "text/plain", 0L)
                        out.flush()
                        return
                    }

                    val contentLength = if (item.sizeBytes > 0L) item.sizeBytes else -1L
                    writeHeaders(out, 200, item.mimeType, contentLength)

                    val buffer = ByteArray(64 * 1024)
                    var fileSent = 0L
                    val startTimeNs = System.nanoTime()
                    var lastReportNs = startTimeNs

                    BufferedInputStream(input).use { bis ->
                        while (running) {
                            val read = bis.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            fileSent += read
                            val globalSent = totalSentAllFiles.addAndGet(read.toLong())
                            val now = System.nanoTime()
                            if (now - lastReportNs > 120_000_000L) {
                                lastReportNs = now
                                val elapsedSec = maxOf((now - startTimeNs) / 1_000_000_000.0, 0.05)
                                val speedBps = (fileSent / elapsedSec).toLong()
                                onProgress(
                                    index,
                                    item.displayName,
                                    globalSent,
                                    maxOf(totalSizeAllFiles, globalSent),
                                    speedBps
                                )
                            }
                        }
                    }
                    out.flush()

                    val doneCount = completedFilesCount.incrementAndGet()
                    val elapsedSec = maxOf((System.nanoTime() - startTimeNs) / 1_000_000_000.0, 0.05)
                    onProgress(
                        index,
                        item.displayName,
                        totalSentAllFiles.get(),
                        maxOf(totalSizeAllFiles, totalSentAllFiles.get()),
                        (fileSent / elapsedSec).toLong()
                    )
                    if (doneCount >= items.count { it.uri != null }) {
                        onCompleted()
                    }
                } catch (e: Exception) {
                    onError("خطا در ارسال فایل ${item.displayName}: ${e.message}")
                }
                return
            }

            writeHeaders(out, 404, "text/plain", 0L)
            out.flush()
        }
    }

    private fun writeHeaders(
        out: BufferedOutputStream,
        code: Int,
        mimeType: String,
        contentLength: Long
    ) {
        val statusText = if (code == 200) "OK" else "Not Found"
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $code $statusText\r\n")
        sb.append("Content-Type: $mimeType\r\n")
        if (contentLength >= 0) {
            sb.append("Content-Length: $contentLength\r\n")
        }
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(StandardCharsets.US_ASCII))
    }
}
