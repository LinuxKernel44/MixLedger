package io.github.linuxkernel44.mixledger.data.client

import io.github.linuxkernel44.mixledger.data.net.ApiClient
import io.github.linuxkernel44.mixledger.data.net.ApiErrorKind
import io.github.linuxkernel44.mixledger.data.net.ApiException

/** A final delivery: the approved mixes and files one client link gives access to. */
interface DeliveryRepository {
    val isDemo: Boolean get() = false
    suspend fun info(): DeliveryInfo

    /** A fresh private download address for one item, and the name to save it under. Short-lived: ask just before downloading. */
    suspend fun prepareDownload(itemId: Long, title: String): DownloadTarget
}

class DownloadTarget(val url: String, val fileName: String)

private val EXTENSION = Regex("\\.[A-Za-z0-9]{1,5}$")

/**
 * The name a downloaded file should get. The storage service names the file in `Content-Disposition`; when it does
 * not, the item's title is used, with an extension guessed from the content type if the title has none.
 */
fun downloadFileName(contentDisposition: String?, contentType: String?, title: String): String {
    contentDisposition?.let { header ->
        Regex("filename\\*\\s*=\\s*[^']*'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)?.trim()
            ?.let { runCatching { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull() }
            ?.takeIf { it.isNotBlank() }?.let { return it }
        Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotBlank() }?.let { return it }
    }
    if (EXTENSION.containsMatchIn(title)) return title
    val ext = when (contentType?.substringBefore(';')?.trim()?.lowercase()) {
        "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave" -> ".wav"
        "audio/mpeg", "audio/mp3" -> ".mp3"
        "audio/flac", "audio/x-flac" -> ".flac"
        "audio/aac", "audio/mp4", "audio/x-m4a" -> ".m4a"
        "application/zip" -> ".zip"
        "application/pdf" -> ".pdf"
        else -> ""
    }
    return title + ext
}

class HttpDeliveryRepository(
    private val api: ApiClient,
    /** Asks the storage address for (Content-Disposition, Content-Type). Replaceable so tests never touch the network. */
    private val headers: suspend (String) -> Pair<String?, String?> = ::headNames,
) : DeliveryRepository {
    override suspend fun info() = api.get("api/delivery", DeliveryInfo.serializer())

    /**
     * The server answers with a redirect to a temporary Dropbox link and counts the download. We must not follow it
     * ourselves (the system's download manager does the transfer), only read where it points.
     */
    override suspend fun prepareDownload(itemId: Long, title: String): DownloadTarget {
        val noFollow = api.http.newBuilder().followRedirects(false).followSslRedirects(false).build()
        val response = api.execute(api.build("GET", "api/delivery/items/$itemId/download", null), noFollow)
        val url = response.use {
            it.header("Location")?.takeIf { l -> l.startsWith("https://") || l.startsWith("http://") }
                ?: throw ApiException(ApiErrorKind.Server, it.code, "The server did not give a download address.")
        }
        // Ask the storage service for the file's real name (a HEAD request moves no data). Not fatal if it will not say.
        val named = runCatching { headers(url) }.getOrNull()
        return DownloadTarget(url, downloadFileName(named?.first, named?.second, title))
    }

}

private suspend fun headNames(url: String): Pair<String?, String?> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    val client = okhttp3.OkHttpClient.Builder().connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS).readTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build()
    client.newCall(okhttp3.Request.Builder().url(url).head().build()).execute().use { it.header("Content-Disposition") to it.header("Content-Type") }
}

class DemoDeliveryRepository : DeliveryRepository {
    override val isDemo = true
    override suspend fun info() = DeliveryInfo(
        project = "Nora - Night Drive EP",
        label = "Nora",
        message = "Here are the approved mixes. Thank you for a great project!",
        expiresAt = java.time.Instant.now().plus(27, java.time.temporal.ChronoUnit.DAYS).toString(),
        items = listOf(
            DeliveryItemDto(1, "approved", "Slow Burn (approved mix)", 41_800_000),
            DeliveryItemDto(2, "file", "Night Drive - stems.zip", 612_000_000),
        ),
    )

    override suspend fun prepareDownload(itemId: Long, title: String): DownloadTarget =
        throw ApiException(ApiErrorKind.Rejected, 0, "Demo mode: nothing is downloaded.")
}
