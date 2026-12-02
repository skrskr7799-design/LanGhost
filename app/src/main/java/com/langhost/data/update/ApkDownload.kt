package com.langhost.data.update

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal data class DownloadProgress(val received: Long, val total: Long, val bytesPerSecond: Long)

internal class DownloadIntegrityException : IOException("APK integrity mismatch")

/** Stream exactly the advertised length and verify SHA-256 without buffering the APK in memory. */
internal fun copyApk(
    input: InputStream, output: OutputStream, expectedSize: Long, expectedHash: String,
    checkpoint: () -> Unit = {}, progress: (Long) -> Unit = {}
) {
    require(expectedSize in 1L..ReleaseContract.MAX_APK_BYTES)
    require(Regex("[0-9a-f]{64}").matches(expectedHash))
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(32 * 1024)
    var total = 0L
    while (true) {
        checkpoint()
        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), expectedSize - total + 1).toInt())
        checkpoint()
        if (count < 0) break
        if (count == 0 || total + count > expectedSize) throw DownloadIntegrityException()
        output.write(buffer, 0, count)
        digest.update(buffer, 0, count)
        total += count
        progress(total)
    }
    val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    if (total != expectedSize || actual != expectedHash) throw DownloadIntegrityException()
}

/** Private staging only; a successfully downloaded file is NOT yet trusted for installation. */
internal class ApkDownloader(private val directory: File) {
    fun clear() {
        if (!directory.exists()) return
        if (!directory.isDirectory) throw IOException("Invalid staging directory")
        val entries = directory.listFiles() ?: throw IOException("Cannot list staging directory")
        entries.filter { it.name.startsWith("pending-") }.forEach {
            if (!it.delete() && it.exists()) throw IOException("Could not remove staged file")
        }
    }

    suspend fun download(metadata: ReleaseMetadata, progress: (DownloadProgress) -> Unit): File {
        val initial = GitHubReleaseUrls.apk(metadata) ?: throw DownloadIntegrityException()
        val coroutine = currentCoroutineContext()
        val start = System.nanoTime()
        val deadline = start + 600_000_000_000L
        fun checkpoint() {
            coroutine.ensureActive()
            if (System.nanoTime() >= deadline) throw SocketTimeoutException()
        }
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
        clear()
        if (directory.usableSpace < metadata.sizeBytes + 1024 * 1024) throw IOException()
        val file = File.createTempFile("pending-", ".apk", directory)
        var success = false
        try {
            var uri = initial
            var lastProgress = start
            repeat(4) {
                checkpoint()
                val connection = (uri.toURL().openConnection() as HttpsURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    instanceFollowRedirects = false
                    useCaches = false
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "LanGhost-Update")
                    setRequestProperty("Accept", "application/octet-stream")
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("Connection", "close")
                }
                try {
                    val status = connection.responseCode
                    checkpoint()
                    if (status in setOf(301, 302, 303, 307, 308)) {
                        uri = GitHubReleaseUrls.assetRedirect(uri, connection.getHeaderField("Location"))
                            ?: throw DownloadIntegrityException()
                    } else {
                        if (status != 200) throw IOException()
                        val encoding = connection.getHeaderField("Content-Encoding")
                        if (encoding != null && !encoding.equals("identity", true)) throw DownloadIntegrityException()
                        val length = connection.getHeaderFieldLong("Content-Length", -1L)
                        if (length != -1L && length != metadata.sizeBytes) throw DownloadIntegrityException()
                        connection.inputStream.use { input ->
                            file.outputStream().buffered().use { output ->
                                copyApk(input, output, metadata.sizeBytes, metadata.sha256, ::checkpoint) { bytes ->
                                    val now = System.nanoTime()
                                    if (now - lastProgress >= 250_000_000L || bytes == metadata.sizeBytes) {
                                        val elapsed = (now - start).coerceAtLeast(1L)
                                        val speed = (bytes.toDouble() * 1_000_000_000 / elapsed).toLong()
                                        progress(DownloadProgress(bytes, metadata.sizeBytes, speed))
                                        lastProgress = now
                                    }
                                }
                            }
                        }
                        checkpoint()
                        success = true
                        return file
                    }
                } finally {
                    connection.disconnect()
                }
            }
            throw DownloadIntegrityException()
        } finally {
            if (!success) file.delete()
        }
    }
}
