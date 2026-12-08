package io.roadie.innertube

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.Inet4Address
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Shared OkHttpClient preferring IPv4 so signed googlevideo.com URLs (&ip=...)
 * stay bound to the exact same IP family across InnerTube and Media3 ExoPlayer.
 */
object InnerTubeHttp {
    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val v4 = all.filterIsInstance<Inet4Address>()
            return v4.ifEmpty { all }
        }
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    val systemDnsClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

/**
 * Clean-room InnerTube API client for Browse, Search, and Player resolution.
 * Avoids Google Play Services and HTML scraping; parses structured JSON responses.
 */
class InnerTubeClient(
    private val http: OkHttpClient = InnerTubeHttp.client
) {
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile
    private var cachedVisitorData: String? = null

    private data class PlayerClientProfile(
        val clientName: String,
        val clientVersion: String,
        val extraFields: String = "",
        val userAgent: String? = null
    )

    private val playerProfiles = listOf(
        PlayerClientProfile(
            clientName = "ANDROID_VR",
            clientVersion = "1.60.19",
            extraFields = """"deviceMake": "Oculus", "deviceModel": "Quest 3", "androidSdkVersion": 32,""",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        ),
        PlayerClientProfile(
            clientName = "WEB_EMBEDDED_PLAYER",
            clientVersion = "1.20250312.01.00",
            extraFields = """"platform": "DESKTOP","""
        ),
        PlayerClientProfile(
            clientName = "IOS",
            clientVersion = "20.10.4",
            extraFields = """"deviceMake": "Apple", "deviceModel": "iPhone16,2",""",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)"
        ),
        PlayerClientProfile(
            clientName = "ANDROID",
            clientVersion = "19.44.38",
            extraFields = """"androidSdkVersion": 34,"""
        )
    )

    suspend fun fetchHomeFeed(): List<VideoItem> = withContext(Dispatchers.IO) {
        val browseBody = """
            {
              "context": {
                "client": {
                  "clientName": "WEB",
                  "clientVersion": "2.20250312.01.00",
                  "hl": "en",
                  "gl": "US"
                }
              },
              "browseId": "FEwhat_to_watch"
            }
        """.trimIndent()
        val browseRoot = post("https://www.youtube.com/youtubei/v1/browse", browseBody)
        val browseItems = if (browseRoot != null) extractVideos(browseRoot).distinctBy { it.id } else emptyList()
        android.util.Log.i("RoadieDebug", "fetchHomeFeed browseRoot=${browseRoot != null} items=${browseItems.size}")
        if (browseItems.isNotEmpty()) return@withContext browseItems

        // Fallback to curated car-friendly discovery query when anonymous browse is gated
        search("night drive music 4k")
    }

    suspend fun fetchSubscriptionsFeed(): List<VideoItem> = withContext(Dispatchers.IO) {
        val body = """
            {
              "context": {
                "client": {
                  "clientName": "WEB",
                  "clientVersion": "2.20250312.01.00",
                  "hl": "en",
                  "gl": "US"
                }
              },
              "browseId": "FEsubscriptions"
            }
        """.trimIndent()
        val root = post("https://www.youtube.com/youtubei/v1/browse", body) ?: return@withContext emptyList()
        extractVideos(root).distinctBy { it.id }
    }

    suspend fun search(query: String): List<VideoItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val escaped = trimmed.replace("\\", "\\\\").replace("\"", "\\\"")
        val body = """
            {
              "context": {
                "client": {
                  "clientName": "WEB",
                  "clientVersion": "2.20250312.01.00",
                  "hl": "en",
                  "gl": "US"
                }
              },
              "query": "$escaped"
            }
        """.trimIndent()
        val root = post("https://www.youtube.com/youtubei/v1/search", body) ?: return@withContext emptyList()
        extractVideos(root).distinctBy { it.id }
    }

    suspend fun resolveStream(
        videoId: String,
        skipClientNames: Set<String> = emptySet()
    ): StreamResult = withContext(Dispatchers.IO) {
        var lastError = "Failed to resolve playback stream."

        if ("NEWPIPE" !in skipClientNames) {
            NewPipeStreamResolver.resolve(videoId)?.let { npStream ->
                val streamOk = isUrlReachable(npStream.streamUrl, npStream.userAgent)
                val verifiedAudio = npStream.audioUrl?.takeIf { isUrlReachable(it, npStream.userAgent) }
                android.util.Log.i(
                    "RoadieDebug",
                    "NewPipe hls=${npStream.isHls} streamOk=$streamOk audioOk=${verifiedAudio != null}"
                )
                if (streamOk) {
                    return@withContext StreamResult.Success(npStream.copy(audioUrl = verifiedAudio))
                }
                if (verifiedAudio != null) {
                    return@withContext StreamResult.Success(
                        npStream.copy(streamUrl = verifiedAudio, audioUrl = verifiedAudio, isHls = false)
                    )
                }
                lastError = "NewPipe stream unreachable."
            }
        }

        val visitorField = cachedVisitorData?.let {
            val escaped = it.replace("\\", "\\\\").replace("\"", "\\\"")
            """"visitorData": "$escaped","""
        }.orEmpty()

        for (profile in playerProfiles) {
            if (profile.clientName in skipClientNames) continue
            val body = """
                {
                  "context": {
                    "client": {
                      "clientName": "${profile.clientName}",
                      "clientVersion": "${profile.clientVersion}",
                      ${profile.extraFields}
                      $visitorField
                      "hl": "en",
                      "gl": "US"
                    }
                  },
                  "videoId": "$videoId",
                  "contentCheckOk": true,
                  "racyCheckOk": true
                }
            """.trimIndent()
            val root = post(
                url = "https://www.youtube.com/youtubei/v1/player",
                payload = body,
                userAgent = profile.userAgent
            ) ?: continue
            when (val parsed = parsePlayerResponse(videoId, root)) {
                is StreamResult.Success -> {
                    val s = parsed.stream
                    val streamReachable = isUrlReachable(s.streamUrl, profile.userAgent)
                    android.util.Log.i("RoadieDebug", "profile=${profile.clientName} hls=${s.isHls} reachable=$streamReachable url=${s.streamUrl.take(90)}")
                    if (!streamReachable) {
                        lastError = "Stream returned HTTP error (${profile.clientName})."
                        continue
                    }
                    val verifiedAudio = s.audioUrl?.takeIf { isUrlReachable(it, profile.userAgent) }
                    val related = fetchRelated(videoId, s.title, s.channel)
                    return@withContext StreamResult.Success(
                        s.copy(
                            audioUrl = verifiedAudio,
                            clientName = profile.clientName,
                            userAgent = profile.userAgent,
                            relatedVideos = related
                        )
                    )
                }
                is StreamResult.Error -> {
                    android.util.Log.w("RoadieDebug", "profile=${profile.clientName} error=${parsed.reason}")
                    lastError = parsed.reason
                }
            }
        }
        if (skipClientNames.isEmpty() || "PIPED" !in skipClientNames) {
            resolveViaPiped(videoId)?.let { pipedStream ->
                val related = fetchRelated(videoId, pipedStream.title, pipedStream.channel)
                return@withContext StreamResult.Success(pipedStream.copy(relatedVideos = related))
            }
        }
        StreamResult.Error(lastError)
    }

    private fun fetchOEmbedMeta(videoId: String): Pair<String, String> {
        val req = Request.Builder()
            .url("https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$videoId&format=json")
            .get()
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use "YouTube Video" to ""
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "YouTube Video"
                val author = obj["author_name"]?.jsonPrimitive?.contentOrNull ?: ""
                title to author
            }
        }.getOrDefault("YouTube Video" to "")
    }

    private fun resolveViaPiped(videoId: String): ResolvedStream? {
        val instances = listOf(
            "https://api.piped.private.coffee",
            "https://pipedapi.kavin.rocks"
        )
        for (base in instances) {
            val request = Request.Builder()
                .url("$base/streams/$videoId")
                .header("User-Agent", "Roadie/0.4.5")
                .get()
                .build()
            val raw = runCatching {
                http.newCall(request).execute().use { resp ->
                    android.util.Log.i("RoadieDebug", "piped $base code=${resp.code}")
                    if (!resp.isSuccessful) return@use null
                    resp.body?.string()
                }
            }.getOrNull() ?: continue

            val parsed = runCatching {
                val obj = json.parseToJsonElement(raw).jsonObject
                val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "Untitled"
                val channel = obj["uploader"]?.jsonPrimitive?.contentOrNull ?: ""
                val thumb = obj["thumbnailUrl"]?.jsonPrimitive?.contentOrNull
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                val hls = obj["hls"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                val muxedMp4 = obj["videoStreams"]?.jsonArray
                    ?.map { it.jsonObject }
                    ?.firstOrNull { stream ->
                        val videoOnly = stream["videoOnly"]?.jsonPrimitive?.booleanOrNull ?: true
                        val mime = stream["mimeType"]?.jsonPrimitive?.contentOrNull ?: ""
                        val url = stream["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        !videoOnly && mime.startsWith("video/mp4") && url.isNotBlank()
                    }
                    ?.get("url")?.jsonPrimitive?.contentOrNull
                val audioMp4 = obj["audioStreams"]?.jsonArray
                    ?.map { it.jsonObject }
                    ?.firstOrNull { stream ->
                        val mime = stream["mimeType"]?.jsonPrimitive?.contentOrNull ?: ""
                        val url = stream["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        mime.startsWith("audio/mp4") && url.isNotBlank()
                    }
                    ?.get("url")?.jsonPrimitive?.contentOrNull
                val playUrl = muxedMp4 ?: hls ?: return@runCatching null
                val ok = isUrlReachable(playUrl, null)
                android.util.Log.i("RoadieDebug", "piped playUrl=${playUrl.take(70)} ok=$ok")
                if (!ok) return@runCatching null
                ResolvedStream(
                    videoId = videoId,
                    title = title,
                    channel = channel,
                    streamUrl = playUrl,
                    audioUrl = audioMp4?.takeIf { isUrlReachable(it, null) },
                    isHls = muxedMp4 == null && hls != null,
                    clientName = "PIPED",
                    thumbnailUrl = thumb
                )
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    internal fun parsePlayerResponse(videoId: String, root: JsonObject): StreamResult {
        val playability = root["playabilityStatus"]?.jsonObject
        val status = playability?.get("status")?.jsonPrimitive?.contentOrNull
        val reason = playability?.get("reason")?.jsonPrimitive?.contentOrNull

        val streamingData = root["streamingData"]?.jsonObject
        val hlsUrl = streamingData?.get("hlsManifestUrl")?.jsonPrimitive?.contentOrNull
        val progressiveUrl = streamingData?.get("formats")?.jsonArray
            ?.mapNotNull { it.jsonObject["url"]?.jsonPrimitive?.contentOrNull }
            ?.lastOrNull()
        val adaptive = streamingData?.get("adaptiveFormats")?.jsonArray
        val adaptiveVideoUrl = adaptive
            ?.firstOrNull {
                val obj = it.jsonObject
                val mime = obj["mimeType"]?.jsonPrimitive?.contentOrNull ?: ""
                mime.startsWith("video/mp4") && obj["url"]?.jsonPrimitive?.contentOrNull != null
            }?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
        val adaptiveAudioUrl = adaptive
            ?.lastOrNull {
                val obj = it.jsonObject
                val mime = obj["mimeType"]?.jsonPrimitive?.contentOrNull ?: ""
                mime.startsWith("audio/mp4") && obj["url"]?.jsonPrimitive?.contentOrNull != null
            }?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull

        val finalUrl = hlsUrl ?: progressiveUrl ?: adaptiveVideoUrl

        if (finalUrl == null) {
            val message = reason
                ?: status?.let { "Playback unavailable ($it)." }
                ?: "No playable stream URL returned."
            return StreamResult.Error(message)
        }

        val details = root["videoDetails"]?.jsonObject
        val title = details?.get("title")?.jsonPrimitive?.contentOrNull ?: "Untitled"
        val channel = details?.get("author")?.jsonPrimitive?.contentOrNull ?: ""
        val description = details?.get("shortDescription")?.jsonPrimitive?.contentOrNull ?: ""
        val chapters = ChapterParser.parse(description)
        val thumb = details?.get("thumbnail")?.jsonObject
            ?.get("thumbnails")?.jsonArray?.lastOrNull()?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        return StreamResult.Success(
            ResolvedStream(
                videoId = videoId,
                title = title,
                channel = channel,
                streamUrl = finalUrl,
                audioUrl = adaptiveAudioUrl,
                isHls = hlsUrl != null,
                thumbnailUrl = thumb,
                chapters = chapters
            )
        )
    }

    suspend fun fetchRelated(videoId: String, title: String, channel: String): List<VideoItem> = withContext(Dispatchers.IO) {
        val nextBody = """
            {
              "context": {
                "client": {
                  "clientName": "WEB",
                  "clientVersion": "2.20250312.01.00",
                  "hl": "en",
                  "gl": "US"
                }
              },
              "videoId": "$videoId"
            }
        """.trimIndent()
        val nextRoot = post("https://www.youtube.com/youtubei/v1/next", nextBody)
        val fromNext = if (nextRoot != null) {
            extractVideos(nextRoot).filter { it.id != videoId }.distinctBy { it.id }.take(15)
        } else {
            emptyList()
        }
        if (fromNext.isNotEmpty()) return@withContext fromNext
        val query = channel.ifBlank { title.take(40) }
        search(query).filter { it.id != videoId }.take(15)
    }

    private fun isUrlReachable(url: String, userAgent: String?): Boolean {
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("Range", "bytes=0-")
        if (userAgent != null) {
            builder.header("User-Agent", userAgent)
        }
        return runCatching {
            http.newCall(builder.build()).execute().use { response ->
                response.isSuccessful
            }
        }.getOrDefault(false)
    }

    private fun post(url: String, payload: String, userAgent: String? = null): JsonObject? {
        val builder = Request.Builder()
            .url(url)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (userAgent != null) {
            builder.header("User-Agent", userAgent)
        } else {
            builder.header("Origin", "https://www.youtube.com")
            builder.header("X-Origin", "https://www.youtube.com")
        }
        val cookies = runCatching {
            CookieManager.getInstance().getCookie("https://www.youtube.com")
        }.getOrNull()
        if (!cookies.isNullOrBlank()) {
            builder.header("Cookie", cookies)
            builder.header("X-Goog-AuthUser", "0")
            buildSapisidHash(cookies)?.let { authHeader ->
                builder.header("Authorization", authHeader)
            }
        }
        val request = builder.build()
        return runCatching {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val raw = response.body?.string() ?: return null
                val obj = json.parseToJsonElement(raw).jsonObject
                obj["responseContext"]?.jsonObject?.get("visitorData")?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                    ?.let { cachedVisitorData = it }
                obj
            }
        }.getOrNull()
    }

    private fun buildSapisidHash(cookies: String): String? {
        val pairs = cookies.split(";").mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
        }.toMap()
        val sapisid = pairs["SAPISID"] ?: pairs["__Secure-3PAPISID"] ?: return null
        val ts = System.currentTimeMillis() / 1000L
        val input = "$ts $sapisid https://www.youtube.com"
        val sha1 = MessageDigest.getInstance("SHA-1")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${ts}_$sha1"
    }

    internal fun extractVideos(element: JsonElement): List<VideoItem> {
        val results = mutableListOf<VideoItem>()
        walk(element, results)
        return results
    }

    private fun walk(element: JsonElement, out: MutableList<VideoItem>) {
        when (element) {
            is JsonObject -> {
                val renderer = element["videoRenderer"]?.jsonObject
                    ?: element["compactVideoRenderer"]?.jsonObject
                    ?: element["gridVideoRenderer"]?.jsonObject
                if (renderer != null) {
                    parseRenderer(renderer)?.let(out::add)
                }
                element["lockupViewModel"]?.jsonObject?.let { lockup ->
                    parseLockupViewModel(lockup)?.let(out::add)
                }
                for (value in element.values) {
                    walk(value, out)
                }
            }
            is JsonArray -> {
                for (item in element) {
                    walk(item, out)
                }
            }
            else -> Unit
        }
    }

    private fun parseRenderer(obj: JsonObject): VideoItem? {
        val id = obj["videoId"]?.jsonPrimitive?.contentOrNull ?: return null
        val title = readText(obj["title"]) ?: return null
        val channel = readText(obj["ownerText"]) ?: readText(obj["shortBylineText"]) ?: ""
        val duration = readText(obj["lengthText"]) ?: ""
        val views = readText(obj["shortViewCountText"]) ?: readText(obj["viewCountText"]) ?: ""
        val rawThumb = obj["thumbnail"]?.jsonObject
            ?.get("thumbnails")?.jsonArray?.lastOrNull()?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull
        val thumb = when {
            rawThumb.isNullOrBlank() -> "https://i.ytimg.com/vi/$id/hqdefault.jpg"
            rawThumb.startsWith("//") -> "https:$rawThumb"
            else -> rawThumb
        }
        return VideoItem(
            id = id,
            title = title,
            channel = channel,
            durationText = duration,
            viewCountText = views,
            thumbnailUrl = thumb,
            isLive = duration.isEmpty() && views.contains("watching", ignoreCase = true)
        )
    }

    private fun parseLockupViewModel(obj: JsonObject): VideoItem? {
        val id = obj["contentId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.length == 11 } ?: return null
        val contentType = obj["contentType"]?.jsonPrimitive?.contentOrNull
        if (contentType != null && !contentType.contains("VIDEO", ignoreCase = true)) return null

        val metaVm = obj["metadata"]?.jsonObject?.get("lockupMetadataViewModel")?.jsonObject ?: return null
        val title = metaVm["title"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
            ?: return null
        val rows = metaVm["metadata"]?.jsonObject
            ?.get("contentMetadataViewModel")?.jsonObject
            ?.get("metadataRows")?.jsonArray
        val channel = rows?.getOrNull(0)?.jsonObject
            ?.get("metadataParts")?.jsonArray?.getOrNull(0)?.jsonObject
            ?.get("text")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
        val views = rows?.getOrNull(1)?.jsonObject
            ?.get("metadataParts")?.jsonArray?.getOrNull(0)?.jsonObject
            ?.get("text")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()

        val thumbVm = obj["contentImage"]?.jsonObject?.get("thumbnailViewModel")?.jsonObject
        val rawThumb = thumbVm?.get("image")?.jsonObject
            ?.get("sources")?.jsonArray?.firstOrNull { src ->
                src.jsonObject["url"]?.jsonPrimitive?.contentOrNull?.startsWith("http") == true
            }?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
        val thumb = when {
            rawThumb.isNullOrBlank() -> "https://i.ytimg.com/vi/$id/hqdefault.jpg"
            rawThumb.startsWith("//") -> "https:$rawThumb"
            else -> rawThumb
        }
        val duration = thumbVm?.get("overlays")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("thumbnailOverlayBadgeViewModel")?.jsonObject
            ?.get("thumbnailBadges")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("thumbnailBadgeViewModel")?.jsonObject
            ?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()

        return VideoItem(
            id = id,
            title = title,
            channel = channel,
            durationText = duration,
            viewCountText = views,
            thumbnailUrl = thumb,
            isLive = duration.equals("LIVE", ignoreCase = true)
        )
    }

    private fun readText(element: JsonElement?): String? {
        val obj = element as? JsonObject ?: return null
        obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return null
        return runs.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            .joinToString("")
            .takeIf { it.isNotBlank() }
    }
}
