package io.roadie.innertube

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Headless 1x1 WebView stream & ad-stripper modeled on begati/yt-auto's page_start.js.
 * Runs m.youtube.com with real Chrome BotGuard + CookieManager cookies, strips ad slots,
 * and extracts direct streamingData URLs for native ExoPlayer playback.
 */
object WebStreamExtractor {
    private val json = Json { ignoreUnknownKeys = true }

    const val AD_AND_PLAYER_HOOK_JS = """
        (() => {
          if (window.__roadieStart) return;
          window.__roadieStart = 1;
          const AD_FIELDS = ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams'];
          const clean = o => {
            if (o && typeof o === 'object' && !Array.isArray(o)) {
              for (const k of AD_FIELDS) delete o[k];
              if (o.streamingData && o.videoDetails && window.RoadieBridge) {
                try { window.RoadieBridge.onPlayerJson(JSON.stringify(o)); } catch (e) {}
              }
            }
          };
          const strip = o => {
            if (Array.isArray(o)) o.forEach(i => i && clean(i.playerResponse));
            else if (o && typeof o === 'object') { clean(o); if (o.playerResponse) clean(o.playerResponse); }
            return o;
          };
          const parse = JSON.parse;
          JSON.parse = function () { return strip(parse.apply(this, arguments)); };
          const origJson = Response.prototype.json;
          Response.prototype.json = function () { return origJson.apply(this, arguments).then(strip); };
          let initial;
          Object.defineProperty(window, 'ytInitialPlayerResponse', {
            configurable: true,
            get: () => initial,
            set: v => { initial = strip(v); }
          });
        })();
    """

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extractNativeStream(
        context: Context,
        videoId: String
    ): ResolvedStream? = withTimeoutOrNull(10_000L) {
        val result = CompletableDeferred<ResolvedStream?>()
        val mainHandler = Handler(Looper.getMainLooper())
        val webUserAgent = runCatching { WebSettings.getDefaultUserAgent(context.applicationContext) }.getOrNull()
        var webView: WebView? = null

        withContext(Dispatchers.Main) {
            val wv = WebView(context.applicationContext)
            webView = wv
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.mediaPlaybackRequiresUserGesture = true
            CookieManager.getInstance().setAcceptCookie(true)

            val capturedMeta = CompletableDeferred<ResolvedStream?>()
            var metaSnapshot: ResolvedStream? = null
            var capturedVideoUrl: String? = null
            var capturedAudioUrl: String? = null

            val bridge = object {
                @JavascriptInterface
                fun onPlayerJson(rawJson: String) {
                    val parsed = parseCapturedPlayerJson(videoId, rawJson, webUserAgent)
                    if (parsed != null && metaSnapshot == null) {
                        metaSnapshot = parsed
                        if (!capturedMeta.isCompleted) capturedMeta.complete(parsed)
                    }
                }
            }
            wv.addJavascriptInterface(bridge, "RoadieBridge")

            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(
                    wv,
                    AD_AND_PLAYER_HOOK_JS,
                    setOf("https://m.youtube.com", "https://www.youtube.com")
                )
            }

            wv.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: android.webkit.WebResourceRequest?
                ): android.webkit.WebResourceResponse? {
                    val u = request?.url?.toString().orEmpty()
                    if (u.contains("googlevideo.com/videoplayback")) {
                        val cleaned = stripRangeParam(u)
                        when {
                            u.contains("mime=video") -> {
                                if (capturedVideoUrl == null) capturedVideoUrl = cleaned
                            }
                            u.contains("mime=audio") -> {
                                if (capturedAudioUrl == null) capturedAudioUrl = cleaned
                            }
                        }
                        val vUrl = capturedVideoUrl
                        val aUrl = capturedAudioUrl
                        val isMuxed = u.contains("itag=18") || u.contains("itag=22")
                        if (!result.isCompleted && vUrl != null && (aUrl != null || isMuxed)) {
                            android.util.Log.i("RoadieDebug", "WebStreamExtractor CAPTURED v=${vUrl.take(70)} a=${aUrl?.take(40)}")
                            val base = metaSnapshot ?: ResolvedStream(
                                videoId = videoId,
                                title = "YouTube Video",
                                channel = "",
                                streamUrl = vUrl,
                                thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                            )
                            result.complete(
                                base.copy(
                                    streamUrl = vUrl,
                                    audioUrl = aUrl,
                                    isHls = false,
                                    clientName = "WEB_EXTRACTOR",
                                    userAgent = webUserAgent
                                )
                            )
                        }
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (result.isCompleted) return
                    view?.evaluateJavascript(
                        "(function(){ if(window.ytInitialPlayerResponse && window.RoadieBridge){ window.RoadieBridge.onPlayerJson(JSON.stringify(window.ytInitialPlayerResponse)); } var v=document.querySelector('video'); if(v){ v.muted=true; v.play().catch(function(){}); } })();",
                        null
                    )
                }
            }
            wv.settings.mediaPlaybackRequiresUserGesture = false
            wv.loadUrl("https://m.youtube.com/watch?v=$videoId")
        }

        try {
            result.await()
        } finally {
            mainHandler.post {
                runCatching {
                    webView?.stopLoading()
                    webView?.destroy()
                }
            }
        }
    }

    private fun stripRangeParam(url: String): String =
        url.replace(Regex("[&?]range=[^&]*"), { m ->
            if (m.value.startsWith("?")) "?" else ""
        }).replace("?&", "?").trimEnd('?', '&')

    internal fun parseCapturedPlayerJson(
        videoId: String,
        rawJson: String,
        webUserAgent: String? = null
    ): ResolvedStream? = runCatching {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val streamingData = root["streamingData"]?.jsonObject ?: return@runCatching null
        val hlsUrl = streamingData["hlsManifestUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val progUrl = streamingData["formats"]?.jsonArray
            ?.mapNotNull { it.jsonObject["url"]?.jsonPrimitive?.contentOrNull }
            ?.lastOrNull()
        val audioUrl = streamingData["adaptiveFormats"]?.jsonArray
            ?.lastOrNull {
                val obj = it.jsonObject
                val mime = obj["mimeType"]?.jsonPrimitive?.contentOrNull ?: ""
                mime.startsWith("audio/mp4") && obj["url"]?.jsonPrimitive?.contentOrNull != null
            }?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull

        val finalUrl = hlsUrl ?: progUrl ?: return@runCatching null
        val details = root["videoDetails"]?.jsonObject
        val title = details?.get("title")?.jsonPrimitive?.contentOrNull ?: "Untitled"
        val channel = details?.get("author")?.jsonPrimitive?.contentOrNull ?: ""
        val description = details?.get("shortDescription")?.jsonPrimitive?.contentOrNull ?: ""
        val chapters = ChapterParser.parse(description)
        val thumb = details?.get("thumbnail")?.jsonObject
            ?.get("thumbnails")?.jsonArray?.lastOrNull()?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        ResolvedStream(
            videoId = videoId,
            title = title,
            channel = channel,
            streamUrl = finalUrl,
            audioUrl = audioUrl,
            isHls = hlsUrl != null,
            clientName = "WEB_EXTRACTOR",
            userAgent = webUserAgent,
            thumbnailUrl = thumb,
            chapters = chapters
        )
    }.getOrNull()
}
