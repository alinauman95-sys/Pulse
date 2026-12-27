package com.example.system

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.example.data.BackupCrypto
import com.example.model.LanEndpointInfo
import com.example.model.RemoteFileItem
import com.example.mqtt.PulseTopics
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Play-policy-compliant SAF Shared Folder browser + ephemeral AES-GCM LAN HTTP ServerSocket.
 * No broad storage permissions required: reads user-selected SAF tree URIs + app-private drops & clips.
 */
class LanFileTransferManager(
    private val context: Context,
    private val onUploadedViaLan: ((name: String, sizeBytes: Int, savedPath: String) -> Unit)? = null
) {
    private val serverRunning = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val workerPool = Executors.newFixedThreadPool(MAX_LAN_WORKERS) { r ->
        Thread(r, "PulseLanWorker").apply { isDaemon = true }
    }

    @Volatile
    private var currentToken: String = ""

    @Volatile
    private var tokenExpiresAtMs: Long = 0L

    @Volatile
    private var currentPin: String = ""

    @Volatile
    private var currentTreeUriString: String = ""

    fun listSharedFiles(sharedTreeUriString: String): Pair<String, List<RemoteFileItem>> {
        val items = mutableListOf<RemoteFileItem>()
        var folderLabel = "App Drops & Clips"

        if (sharedTreeUriString.isNotBlank()) {
            val treeUri = runCatching { Uri.parse(sharedTreeUriString) }.getOrNull()
            if (treeUri != null) {
                val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                if (!treeDocId.isNullOrBlank()) {
                    folderLabel = treeDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Shared Folder" }
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
                    runCatching {
                        context.contentResolver.query(
                            childrenUri,
                            arrayOf(
                                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                                DocumentsContract.Document.COLUMN_MIME_TYPE,
                                DocumentsContract.Document.COLUMN_SIZE,
                                DocumentsContract.Document.COLUMN_LAST_MODIFIED
                            ),
                            null,
                            null,
                            null
                        )?.use { cursor ->
                            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                            val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                            val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                            val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                            while (cursor.moveToNext() && items.size < 50) {
                                val docId = if (idCol >= 0) cursor.getString(idCol).orEmpty() else ""
                                val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                                val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
                                val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                                val mod = if (modCol >= 0) cursor.getLong(modCol) else 0L
                                if (docId.isBlank() || mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                                items.add(
                                    RemoteFileItem(
                                        id = "saf:$docId",
                                        name = PulseTopics.sanitizeDropFileName(name.ifBlank { "document.bin" }),
                                        mimeType = PulseTopics.sanitizeDropMimeType(mime),
                                        sizeBytes = size.coerceAtLeast(0L),
                                        modifiedAtMs = mod,
                                        source = "SAF"
                                    )
                                )
                            }
                        }
                    }.onFailure {
                        Log.w(TAG, "SAF tree query failed: ${it.message}")
                    }
                }
            }
        }

        val dropsDir = File(context.filesDir, "drops")
        if (dropsDir.isDirectory) {
            dropsDir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.take(20)
                ?.forEach { file ->
                    if (file.isFile) {
                        items.add(
                            RemoteFileItem(
                                id = "drop:${file.name}",
                                name = PulseTopics.sanitizeDropFileName(file.name.substringAfter('_', file.name)),
                                mimeType = "application/octet-stream",
                                sizeBytes = file.length(),
                                modifiedAtMs = file.lastModified(),
                                source = "DROPS"
                            )
                        )
                    }
                }
        }

        val clipsDir = File(context.filesDir, "clips")
        if (clipsDir.isDirectory) {
            clipsDir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.take(15)
                ?.forEach { file ->
                    if (file.isFile) {
                        items.add(
                            RemoteFileItem(
                                id = "clip:${file.name}",
                                name = PulseTopics.sanitizeDropFileName(file.name),
                                mimeType = "image/jpeg",
                                sizeBytes = file.length(),
                                modifiedAtMs = file.lastModified(),
                                source = "CLIPS"
                            )
                        )
                    }
                }
        }

        return folderLabel to items.take(80)
    }

    fun readFileBytes(fileId: String, sharedTreeUriString: String): Triple<String, String, ByteArray>? {
        val safeId = PulseTopics.sanitizeRemoteFileId(fileId)
        if (safeId.isBlank()) return null

        return when {
            safeId.startsWith("drop:") -> {
                val leaf = safeId.removePrefix("drop:")
                val dir = File(context.filesDir, "drops")
                val target = File(dir, leaf)
                val canonDir = runCatching { dir.canonicalPath + File.separator }.getOrNull() ?: return null
                val canonFile = runCatching { target.canonicalPath }.getOrNull() ?: return null
                if (!canonFile.startsWith(canonDir) || !target.isFile || target.length() > MAX_TRANSFER_BYTES) return null
                Triple(PulseTopics.sanitizeDropFileName(leaf.substringAfter('_', leaf)), "application/octet-stream", target.readBytes())
            }
            safeId.startsWith("clip:") -> {
                val leaf = safeId.removePrefix("clip:")
                val dir = File(context.filesDir, "clips")
                val target = File(dir, leaf)
                val canonDir = runCatching { dir.canonicalPath + File.separator }.getOrNull() ?: return null
                val canonFile = runCatching { target.canonicalPath }.getOrNull() ?: return null
                if (!canonFile.startsWith(canonDir) || !target.isFile || target.length() > MAX_TRANSFER_BYTES) return null
                Triple(PulseTopics.sanitizeDropFileName(leaf), "image/jpeg", target.readBytes())
            }
            safeId.startsWith("saf:") -> {
                if (sharedTreeUriString.isBlank()) return null
                val treeUri = runCatching { Uri.parse(sharedTreeUriString) }.getOrNull() ?: return null
                val docId = safeId.removePrefix("saf:")
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                var name = "shared_file.bin"
                var mime = "application/octet-stream"
                runCatching {
                    context.contentResolver.query(
                        docUri,
                        arrayOf(
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE,
                            DocumentsContract.Document.COLUMN_SIZE
                        ),
                        null,
                        null,
                        null
                    )?.use { c ->
                        if (c.moveToFirst()) {
                            name = c.getString(0).orEmpty().ifBlank { name }
                            mime = c.getString(1).orEmpty().ifBlank { mime }
                            val sz = c.getLong(2)
                            if (sz > MAX_TRANSFER_BYTES) return null
                        }
                    }
                }
                val bytes = context.contentResolver.openInputStream(docUri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    var total = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_TRANSFER_BYTES) return null
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                } ?: return null
                Triple(PulseTopics.sanitizeDropFileName(name), PulseTopics.sanitizeDropMimeType(mime), bytes)
            }
            else -> null
        }
    }

    fun ensureLanServer(secretPin: String, sharedTreeUriString: String): LanEndpointInfo? {
        currentPin = secretPin
        currentTreeUriString = sharedTreeUriString
        val localIp = findLocalLanIpv4() ?: return null

        if (!serverRunning.get()) {
            val started = runCatching {
                val ss = ServerSocket(0)
                serverSocket = ss
                serverRunning.set(true)
                val thread = Thread({
                    while (serverRunning.get() && !ss.isClosed) {
                        val client = runCatching { ss.accept() }.getOrNull() ?: break
                        workerPool.execute { handleHttpClient(client) }
                    }
                }, "PulseLanServer")
                thread.isDaemon = true
                thread.start()
                acceptThread = thread
                true
            }.getOrDefault(false)
            if (!started) return null
        }

        val port = serverSocket?.localPort ?: return null
        if (currentToken.isBlank() || System.currentTimeMillis() > tokenExpiresAtMs - 60_000L) {
            currentToken = generateSessionToken()
        }
        tokenExpiresAtMs = System.currentTimeMillis() + TOKEN_TTL_MS
        return LanEndpointInfo(
            host = localIp,
            port = port,
            sessionToken = currentToken,
            expiresAtMs = tokenExpiresAtMs
        )
    }

    fun stop() {
        serverRunning.set(false)
        currentToken = ""
        tokenExpiresAtMs = 0L
        currentPin = ""
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread = null
    }

    fun release() {
        stop()
        runCatching { workerPool.shutdownNow() }
    }

    private fun handleHttpClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 10_000
            val input = BufferedInputStream(s.getInputStream())
            val out = BufferedOutputStream(s.getOutputStream())
            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullPath = parts[1]

            var contentLength = 0
            var headerCount = 0
            while (headerCount < MAX_HEADERS) {
                val header = readAsciiLine(input) ?: break
                if (header.isEmpty()) break
                headerCount++
                if (header.startsWith("Content-Length:", ignoreCase = true)) {
                    val parsedLen = header.substringAfter(":").trim().toIntOrNull()
                    if (parsedLen == null || parsedLen < 0) {
                        writeHttpError(out, 400, "Invalid Content-Length")
                        return
                    }
                    contentLength = parsedLen
                }
            }

            val pathOnly = fullPath.substringBefore("?")
            val queryParams = parseQueryParams(fullPath.substringAfter("?", ""))
            val token = queryParams["token"].orEmpty()
            val expectedToken = currentToken
            val now = System.currentTimeMillis()
            val tokenValid = token.isNotBlank() &&
                expectedToken.isNotBlank() &&
                MessageDigest.isEqual(
                    token.toByteArray(StandardCharsets.UTF_8),
                    expectedToken.toByteArray(StandardCharsets.UTF_8)
                )
            if (!tokenValid || now > tokenExpiresAtMs || currentPin.isBlank()) {
                writeHttpError(out, 401, "Unauthorized")
                return
            }

            if (method == "GET" && pathOnly == "/file") {
                val fileId = queryParams["id"].orEmpty()
                val fileTriple = readFileBytes(fileId, currentTreeUriString)
                if (fileTriple == null) {
                    writeHttpError(out, 404, "File not found or exceeds 12MB LAN limit")
                    return
                }
                val (name, _, plainBytes) = fileTriple
                val envelope = BackupCrypto.encryptPinGcm(plainBytes, currentPin).getOrNull()
                if (envelope == null) {
                    writeHttpError(out, 500, "Encryption failed")
                    return
                }
                val body = envelope.toByteArray(StandardCharsets.UTF_8)
                val headers = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: text/plain; charset=utf-8\r\n")
                    append("Content-Length: ${body.size}\r\n")
                    append("X-PulseLink-FileName: ${name.replace("\r", "").replace("\n", "")}\r\n")
                    append("Connection: close\r\n\r\n")
                }.toByteArray(StandardCharsets.US_ASCII)
                out.write(headers)
                out.write(body)
                out.flush()
            } else if (method == "POST" && pathOnly == "/upload") {
                if (contentLength <= 0 || contentLength > MAX_ENCRYPTED_BODY_BYTES) {
                    writeHttpError(out, 413, "Payload too large or empty")
                    return
                }
                val bodyBytes = ByteArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val r = input.read(bodyBytes, readTotal, contentLength - readTotal)
                    if (r <= 0) break
                    readTotal += r
                }
                if (readTotal != contentLength) {
                    writeHttpError(out, 400, "Incomplete upload")
                    return
                }
                val envelope = String(bodyBytes, StandardCharsets.UTF_8).trim()
                val decrypted = BackupCrypto.decryptPinGcm(envelope, currentPin).getOrNull()
                if (decrypted == null) {
                    writeHttpError(out, 403, "Decryption failed")
                    return
                }
                val safeName = PulseTopics.sanitizeDropFileName(queryParams["name"].orEmpty().ifBlank { "lan_upload.bin" })
                val dropsDir = File(context.filesDir, "drops").apply { mkdirs() }
                val outFile = File(dropsDir, "${System.currentTimeMillis()}_$safeName")
                val canonDir = dropsDir.canonicalPath + File.separator
                if (!outFile.canonicalPath.startsWith(canonDir)) {
                    writeHttpError(out, 400, "Unsafe file path")
                    return
                }
                outFile.writeBytes(decrypted)
                onUploadedViaLan?.invoke(safeName, decrypted.size, outFile.absolutePath)
                val resp = "OK:${safeName}:${decrypted.size}".toByteArray(StandardCharsets.UTF_8)
                val headers = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: ${resp.size}\r\nConnection: close\r\n\r\n"
                    .toByteArray(StandardCharsets.US_ASCII)
                out.write(headers)
                out.write(resp)
                out.flush()
            } else {
                writeHttpError(out, 404, "Not Found")
            }
        }
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val bytes = java.io.ByteArrayOutputStream()
        while (bytes.size() < 4096) {
            val b = input.read()
            if (b == -1) return if (bytes.size() == 0) null else String(bytes.toByteArray(), StandardCharsets.US_ASCII)
            if (b == '\n'.code) break
            if (b != '\r'.code) bytes.write(b)
        }
        return String(bytes.toByteArray(), StandardCharsets.US_ASCII)
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        query.split("&").forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault("")
                val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault("")
                if (k.isNotBlank()) map[k] = v
            }
        }
        return map
    }

    private fun writeHttpError(out: BufferedOutputStream, code: Int, message: String) {
        val body = message.toByteArray(StandardCharsets.UTF_8)
        val headers = "HTTP/1.1 $code $message\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
            .toByteArray(StandardCharsets.US_ASCII)
        runCatching {
            out.write(headers)
            out.write(body)
            out.flush()
        }
    }

    private fun findLocalLanIpv4(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            interfaces
                .filter { it.isUp && !it.isLoopback }
                .flatMap { iface -> iface.inetAddresses.toList().map { iface.name to it } }
                .firstOrNull { (name, addr) ->
                    addr is Inet4Address &&
                        addr.isSiteLocalAddress &&
                        !addr.isLoopbackAddress &&
                        (name.startsWith("wlan", ignoreCase = true) || name.startsWith("eth", ignoreCase = true) || name.startsWith("ap", ignoreCase = true))
                }?.second?.hostAddress
                ?: interfaces
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .firstOrNull { it is Inet4Address && it.isSiteLocalAddress && !it.isLoopbackAddress }
                    ?.hostAddress
        }.getOrNull()
    }

    private fun generateSessionToken(): String {
        val chars = "abcdefghijkmnpqrstuvwxyz23456789"
        val rnd = SecureRandom()
        return buildString(24) {
            repeat(24) { append(chars[rnd.nextInt(chars.length)]) }
        }
    }

    companion object {
        private const val TAG = "LanFileTransfer"
        private const val MAX_LAN_WORKERS = 4
        private const val MAX_HEADERS = 64
        private const val TOKEN_TTL_MS = 10 * 60_000L
        const val MAX_TRANSFER_BYTES = 12 * 1024 * 1024L
        private const val MAX_ENCRYPTED_BODY_BYTES = 20 * 1024 * 1024
        const val MQTT_CHUNK_PLAIN_BYTES = 48 * 1024
    }
}
