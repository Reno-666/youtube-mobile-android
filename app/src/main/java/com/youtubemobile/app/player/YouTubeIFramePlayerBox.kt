package com.youtubemobile.app.player

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

class YouTubeIFrameBridge(
    private val onReady: () -> Unit,
    private val onStateChange: (Int) -> Unit,
    private val onTimeUpdate: (Long, Long) -> Unit,
    private val onError: (Int) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun notifyReady() {
        mainHandler.post { onReady() }
    }

    @JavascriptInterface
    fun notifyState(stateCode: Int) {
        mainHandler.post { onStateChange(stateCode) }
    }

    @JavascriptInterface
    fun notifyTime(currentSec: Double, durationSec: Double) {
        val posMs = (currentSec * 1000.0).toLong().coerceAtLeast(0L)
        val durMs = (durationSec * 1000.0).toLong().coerceAtLeast(0L)
        mainHandler.post { onTimeUpdate(posMs, durMs) }
    }

    @JavascriptInterface
    fun notifyError(errorCode: Int) {
        mainHandler.post { onError(errorCode) }
    }
}

class YouTubeIFrameCommandHandle {
    internal var webView: WebView? = null
    internal var isReady: Boolean = false
    private var currentLoadedVideoId: String? = null

    fun loadVideo(videoId: String, startSeconds: Float = 0f) {
        val safeId = videoId.replace(Regex("[^A-Za-z0-9_-]"), "")
        if (safeId == currentLoadedVideoId && isReady) return
        currentLoadedVideoId = safeId
        if (isReady) {
            eval("if(window.ytPlayer && window.ytPlayer.loadVideoById){ window.ytPlayer.loadVideoById('$safeId', $startSeconds); }")
        }
    }

    fun play() = eval("if(window.ytPlayer && window.ytPlayer.playVideo){ window.ytPlayer.playVideo(); }")
    fun pause() = eval("if(window.ytPlayer && window.ytPlayer.pauseVideo){ window.ytPlayer.pauseVideo(); }")
    fun seekToMs(positionMs: Long) {
        val sec = (positionMs.coerceAtLeast(0L)) / 1000.0
        eval("if(window.ytPlayer && window.ytPlayer.seekTo){ window.ytPlayer.seekTo($sec, true); }")
    }
    fun setPlaybackRate(speed: Float) {
        eval("if(window.ytPlayer && window.ytPlayer.setPlaybackRate){ window.ytPlayer.setPlaybackRate($speed); }")
    }
    fun setMuted(muted: Boolean) {
        if (muted) eval("if(window.ytPlayer && window.ytPlayer.mute){ window.ytPlayer.mute(); }")
        else eval("if(window.ytPlayer && window.ytPlayer.unMute){ window.ytPlayer.unMute(); }")
    }
    fun setCaptionsEnabled(enabled: Boolean, languageCode: String = "vi") {
        if (enabled) {
            eval("if(window.ytPlayer && window.ytPlayer.loadModule){ window.ytPlayer.loadModule('captions'); window.ytPlayer.setOption('captions', 'track', {'languageCode': '$languageCode'}); }")
        } else {
            eval("if(window.ytPlayer && window.ytPlayer.unloadModule){ window.ytPlayer.unloadModule('captions'); }")
        }
    }
    fun setQualityHint(height: Int) {
        val q = when {
            height >= 2160 -> "hd2160"
            height >= 1440 -> "hd1440"
            height >= 1080 -> "hd1080"
            height >= 720 -> "hd720"
            height >= 480 -> "large"
            height >= 360 -> "medium"
            height > 0 -> "small"
            else -> "default"
        }
        eval("if(window.ytPlayer && window.ytPlayer.setPlaybackQuality){ window.ytPlayer.setPlaybackQuality('$q'); }")
    }

    private fun eval(js: String) {
        webView?.post { webView?.evaluateJavascript(js, null) }
    }
}

/**
 * Isolated Official YouTube IFrame Player API surface (100% Google/YouTube ToS compliant).
 * Complies with Google's Required Minimum Functionality (including Error 153 fix):
 * - Identifies app via HTTPS Referer baseUrl (`https://<packageName>`).
 * - Sets `<meta name="referrer" content="strict-origin-when-cross-origin" />`.
 * - Enables third-party cookies required by YouTube embedded player.
 * - Never overlays visual elements on top of YouTube player controls.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeIFramePlayerBox(
    videoId: String,
    startPositionMs: Long,
    commandHandle: YouTubeIFrameCommandHandle,
    onReady: () -> Unit,
    onStateChange: (Int) -> Unit,
    onTimeUpdate: (Long, Long) -> Unit,
    onError: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val cleanId = remember(videoId) { videoId.replace(Regex("[^A-Za-z0-9_-]"), "") }
    val bridge = remember {
        YouTubeIFrameBridge(
            onReady = {
                commandHandle.isReady = true
                onReady()
            },
            onStateChange = onStateChange,
            onTimeUpdate = onTimeUpdate,
            onError = onError
        )
    }

    LaunchedEffect(cleanId) {
        if (commandHandle.isReady) {
            commandHandle.loadVideo(cleanId, (startPositionMs / 1000f).coerceAtLeast(0f))
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            commandHandle.pause()
            commandHandle.isReady = false
            commandHandle.webView?.destroy()
            commandHandle.webView = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            val appIdentityOrigin = "https://${context.packageName.lowercase()}"
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(Color.BLACK)
                isFocusable = true
                isClickable = true

                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    allowFileAccess = false
                    allowContentAccess = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                }
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val host = request?.url?.host?.lowercase().orEmpty()
                        // Allow internal YouTube embed frames; block navigating the WebView away
                        return !host.endsWith("youtube.com") && !host.endsWith("youtube-nocookie.com")
                    }
                }
                addJavascriptInterface(bridge, "AndroidYTBridge")

                val startSec = (startPositionMs / 1000).toInt().coerceAtLeast(0)
                val html = buildOfficialIFrameHtml(cleanId, startSec, appIdentityOrigin)
                loadDataWithBaseURL(
                    appIdentityOrigin,
                    html,
                    "text/html",
                    "UTF-8",
                    null
                )
                commandHandle.webView = this
            }
        }
    )
}

private fun buildOfficialIFrameHtml(
    initialVideoId: String,
    startSeconds: Int,
    appOrigin: String
): String = """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
<meta name="referrer" content="strict-origin-when-cross-origin" />
<style>
  html, body { margin: 0; padding: 0; width: 100%; height: 100%; background: #000; overflow: hidden; }
  #player, iframe { width: 100%; height: 100%; border: 0; display: block; }
</style>
</head>
<body>
<div id="player"></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
  var ytPlayer;
  function onYouTubeIframeAPIReady() {
    ytPlayer = new YT.Player('player', {
      width: '100%',
      height: '100%',
      videoId: '$initialVideoId',
      playerVars: {
        'autoplay': 1,
        'controls': 1,
        'playsinline': 1,
        'rel': 0,
        'fs': 0,
        'enablejsapi': 1,
        'iv_load_policy': 3,
        'start': $startSeconds,
        'origin': '$appOrigin',
        'widget_referrer': '$appOrigin'
      },
      events: {
        'onReady': function(e) {
          window.ytPlayer = e.target;
          AndroidYTBridge.notifyReady();
          e.target.playVideo();
          setInterval(function() {
            if (window.ytPlayer && window.ytPlayer.getCurrentTime) {
              AndroidYTBridge.notifyTime(
                window.ytPlayer.getCurrentTime() || 0,
                window.ytPlayer.getDuration() || 0
              );
            }
          }, 500);
        },
        'onStateChange': function(e) {
          AndroidYTBridge.notifyState(e.data);
        },
        'onError': function(e) {
          AndroidYTBridge.notifyError(e.data);
        }
      }
    });
  }
</script>
</body>
</html>
""".trimIndent()
