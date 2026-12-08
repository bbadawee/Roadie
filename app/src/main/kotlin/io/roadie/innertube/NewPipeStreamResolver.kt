package io.roadie.innertube

import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException

/**
 * Native NewPipeExtractor stream resolver using Roadie's IPv4-consistent OkHttpClient.
 * Handles YouTube's JS n-parameter, signatureCipher decryption, and client rotation
 * without WebView.
 */
object NewPipeStreamResolver {

    @Volatile
    private var initialized = false

    private val okDownloader = object : Downloader() {
        @Throws(IOException::class, ReCaptchaException::class)
        override fun execute(request: NpRequest): NpResponse {
            val builder = Request.Builder().url(request.url())
            for ((key, values) in request.headers()) {
                for (value in values) {
                    builder.addHeader(key, value)
                }
            }
            if (request.headers()["User-Agent"].isNullOrEmpty()) {
                builder.header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                )
            }
            val data = request.dataToSend()
            when (request.httpMethod().uppercase()) {
                "POST" -> builder.post((data ?: ByteArray(0)).toRequestBody(null))
                "HEAD" -> builder.head()
                else -> builder.get()
            }
            InnerTubeHttp.client.newCall(builder.build()).execute().use { resp ->
                if (resp.code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", request.url())
                }
                val body = resp.body?.string().orEmpty()
                return NpResponse(
                    resp.code,
                    resp.message,
                    resp.headers.toMultimap(),
                    body,
                    resp.request.url.toString()
                )
            }
        }
    }

    fun warmUp() {
        runCatching { ensureInit() }
    }

    private fun ensureInit() {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    NewPipe.init(okDownloader)
                    initialized = true
                }
            }
        }
    }

    fun resolve(videoId: String): ResolvedStream? = runCatching {
        ensureInit()
        val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$videoId")
        extractor.fetchPage()

        val hls = extractor.hlsUrl?.takeIf { it.isNotBlank() }
        val muxedMp4 = extractor.videoStreams
            ?.filter { it.content.isNotBlank() && it.format?.mimeType?.startsWith("video/mp4") == true }
            ?.maxByOrNull { it.height }
            ?.content
        val audioMp4 = extractor.audioStreams
            ?.filter { it.content.isNotBlank() && it.format?.mimeType?.startsWith("audio/mp4") == true }
            ?.maxByOrNull { it.averageBitrate }
            ?.content

        val playUrl = muxedMp4 ?: hls ?: return@runCatching null
        val thumb = extractor.thumbnails.maxByOrNull { it.height }?.url
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        val chapters = ChapterParser.parse(extractor.description?.content.orEmpty())

        ResolvedStream(
            videoId = videoId,
            title = extractor.name ?: "Untitled",
            channel = extractor.uploaderName ?: "",
            streamUrl = playUrl,
            audioUrl = audioMp4,
            isHls = muxedMp4 == null && hls != null,
            clientName = "NEWPIPE",
            userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            thumbnailUrl = thumb,
            chapters = chapters
        )
    }.onFailure { e ->
        android.util.Log.w("RoadieDebug", "NewPipeStreamResolver failed: ${e.message}")
    }.getOrNull()
}
