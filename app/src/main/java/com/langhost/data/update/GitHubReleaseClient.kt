package com.langhost.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import javax.net.ssl.HttpsURLConnection

internal data class StableRelease(
    val tag: String, val draft: Boolean, val prerelease: Boolean,
    val assets: List<ReleaseAsset>, val notes: String
)

internal sealed interface ReleaseCheck {
    data object Current : ReleaseCheck
    data object InvalidRelease : ReleaseCheck
    data object RateLimited : ReleaseCheck
    data object Unavailable : ReleaseCheck
    data class Available(val metadata: ReleaseMetadata, val notes: String) : ReleaseCheck
}

internal object GitHubReleaseUrls {
    const val LATEST = "https://api.github.com/repos/skrskr7799-design/LanGhost/releases/latest"
    private const val DOWNLOAD = "https://github.com/skrskr7799-design/LanGhost/releases/download/"
    private val stableTag = Regex("v(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})")
    private val cdnHosts = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")
    fun validTag(tag: String) = stableTag.matches(tag)
    fun metadata(tag: String): URI? =
        if (validTag(tag)) URI(DOWNLOAD + tag + "/update.json") else null

    fun apk(metadata: ReleaseMetadata): URI? {
        val tag = "v" + metadata.versionName
        if (!ReleaseContract.valid(metadata, tag, listOf(
                ReleaseAsset(metadata.apkAsset, metadata.sizeBytes),
                ReleaseAsset(ReleaseContract.METADATA_ASSET, 1L)
            ))) return null
        return URI(DOWNLOAD + tag + "/" + metadata.apkAsset)
    }

    /** Only known GitHub asset hosts may receive redirected asset requests. */
    fun assetRedirect(current: URI, location: String?): URI? {
        if (location.isNullOrBlank() || location.length > 8192) return null
        val target = try { current.resolve(URI(location)) } catch (_: Exception) { return null }
        if (target.scheme != "https" || target.host !in cdnHosts ||
            target.rawUserInfo != null || target.rawFragment != null ||
            (target.port != -1 && target.port != 443) || target.rawPath.isNullOrBlank()) return null
        return target
    }
}

/** Independently testable release selection. No asset URLs supplied by the API are trusted. */
internal suspend fun evaluateRelease(
    release: StableRelease,
    installedCode: Long,
    loadMetadata: suspend (URI, Int) -> ByteArray
): ReleaseCheck {
    if (installedCode !in 1L..ReleaseContract.MAX_VERSION_CODE || release.draft || release.prerelease ||
        !GitHubReleaseUrls.validTag(release.tag)) return ReleaseCheck.InvalidRelease
    val manifests = release.assets.filter { it.name == ReleaseContract.METADATA_ASSET }
    // The only known pre-updater release is 1.0.0 (versionCode 5).
    if (manifests.isEmpty() && release.tag == "v1.0.0" && installedCode >= 5) return ReleaseCheck.Current
    val manifest = manifests.singleOrNull() ?: return ReleaseCheck.InvalidRelease
    if (manifest.sizeBytes !in 1L..ReleaseContract.MAX_METADATA_BYTES) return ReleaseCheck.InvalidRelease
    val uri = GitHubReleaseUrls.metadata(release.tag) ?: return ReleaseCheck.InvalidRelease
    val bytes = loadMetadata(uri, manifest.sizeBytes.toInt())
    if (bytes.size.toLong() != manifest.sizeBytes) return ReleaseCheck.InvalidRelease
    val text = try { decodeUtf8(bytes) } catch (_: java.nio.charset.CharacterCodingException) {
        return ReleaseCheck.InvalidRelease
    }
    val metadata = ReleaseMetadataParser.parse(text) ?: return ReleaseCheck.InvalidRelease
    if (!ReleaseContract.valid(metadata, release.tag, release.assets)) return ReleaseCheck.InvalidRelease
    return if (ReleaseContract.newer(metadata, installedCode)) ReleaseCheck.Available(metadata, release.notes)
    else ReleaseCheck.Current
}

private fun decodeUtf8(bytes: ByteArray): String = Charsets.UTF_8.newDecoder()
    .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
    .decode(ByteBuffer.wrap(bytes)).toString()

internal class GitHubReleaseClient {
    suspend fun check(installedCode: Long): ReleaseCheck = withContext(Dispatchers.IO) {
        val deadline = System.nanoTime() + 15_000_000_000L
        try {
            val bytes = request(URI(GitHubReleaseUrls.LATEST), 256 * 1024, false, deadline)
            val release = parseRelease(decodeUtf8(bytes)) ?: return@withContext ReleaseCheck.InvalidRelease
            evaluateRelease(release, installedCode) { uri, limit -> request(uri, limit, true, deadline) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RateLimitException) {
            ReleaseCheck.RateLimited
        } catch (_: InvalidResponseException) {
            ReleaseCheck.InvalidRelease
        } catch (_: java.nio.charset.CharacterCodingException) {
            ReleaseCheck.InvalidRelease
        } catch (_: Exception) {
            ReleaseCheck.Unavailable
        }
    }

    private suspend fun request(initial: URI, maxBytes: Int, asset: Boolean, deadline: Long): ByteArray {
        val context = currentCoroutineContext()
        fun remaining(): Int {
            context.ensureActive()
            val millis = (deadline - System.nanoTime()) / 1_000_000
            if (millis <= 0) throw java.net.SocketTimeoutException()
            return millis.coerceAtMost(4000).toInt()
        }
        var uri = initial
        repeat(4) {
            val timeout = remaining()
            val connection = (uri.toURL().openConnection() as HttpsURLConnection).apply {
                connectTimeout = timeout
                readTimeout = timeout
                instanceFollowRedirects = false
                useCaches = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "LanGhost-Update")
                setRequestProperty("Accept", if (asset) "application/octet-stream" else "application/vnd.github+json")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Connection", "close")
            }
            try {
                val status = connection.responseCode
                remaining()
                if (status == 429 || status == 403 &&
                    (connection.getHeaderField("X-RateLimit-Remaining") == "0" ||
                        connection.getHeaderField("Retry-After") != null)) throw RateLimitException()
                if (status in setOf(301, 302, 303, 307, 308)) {
                    if (!asset) throw InvalidResponseException()
                    uri = GitHubReleaseUrls.assetRedirect(uri, connection.getHeaderField("Location"))
                        ?: throw InvalidResponseException()
                } else {
                    if (status != 200) throw java.io.IOException()
                    val encoding = connection.getHeaderField("Content-Encoding")
                    if (encoding != null && !encoding.equals("identity", true)) throw InvalidResponseException()
                    if (connection.getHeaderFieldLong("Content-Length", -1L) > maxBytes) throw InvalidResponseException()
                    return connection.inputStream.use { input ->
                        val output = ByteArrayOutputStream(minOf(maxBytes, 8192))
                        val buffer = ByteArray(4096)
                        while (true) {
                            remaining()
                            val count = input.read(buffer, 0, minOf(buffer.size, maxBytes - output.size() + 1))
                            if (count < 0) break
                            if (count == 0 || output.size() + count > maxBytes) throw InvalidResponseException()
                            output.write(buffer, 0, count)
                        }
                        remaining()
                        output.toByteArray()
                    }
                }
            } finally {
                connection.disconnect()
            }
        }
        throw InvalidResponseException()
    }

    private fun parseRelease(text: String): StableRelease? {
        return try {
        val json = JSONObject(text)
        val tag = json.get("tag_name") as? String ?: return null
        val draft = json.get("draft") as? Boolean ?: return null
        val prerelease = json.get("prerelease") as? Boolean ?: return null
        val entries = json.getJSONArray("assets")
        if (entries.length() > 100) return null
        val assets = (0 until entries.length()).map { index ->
            val item = entries.getJSONObject(index)
            val name = item.get("name") as? String ?: return null
            val size = when (val value = item.get("size")) {
                is Int -> value.toLong()
                is Long -> value
                else -> return null
            }
            if (name.length > 256 || size < 0) return null
            ReleaseAsset(name, size)
        }
        val notes = (json.opt("body") as? String).orEmpty().take(6000)
            .filter { !Character.isISOControl(it) || it == '\n' || it == '\t' }
        StableRelease(tag, draft, prerelease, assets, notes)
    } catch (_: Exception) {
        null
    }

    }

    private class RateLimitException : java.io.IOException()
    private class InvalidResponseException : java.io.IOException()
}
