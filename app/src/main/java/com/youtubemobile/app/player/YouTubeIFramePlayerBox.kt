package com.youtubemobile.app.player

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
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
 * Used ONLY for rendering the video frame of YouTube video IDs; all app chrome, controls,
 * gestures, comments, and navigation remain 100% native Jetpack Compose.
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
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(Color.BLACK)
                // Touch gestures are handled by our native Compose overlay so left/right swipe
                // brightness/volume, double-tap 10s seek, and screen lock work uniformly!
                isFocusable = false
                isClickable = false
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    allowFileAccess = false
                    allowContentAccess = false
                }
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        // Prevent navigating outside the embedded official player frame
                        return true
                    }
                }
                addJavascriptInterface(bridge, "AndroidYTBridge")

                val startSec = (startPositionMs / 1000).toInt().coerceAtLeast(0)
                val html = buildOfficialIFrameHtml(cleanId, startSec)
                loadDataWithBaseURL(
                    "https://www.youtube.com",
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

private fun buildOfficialIFrameHtml(initialVideoId: String, startSeconds: Int): String = """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<style>
  html, body { margin: 0; padding: 0; width: 100%; height: 100%; background: #000; overflow: hidden; }
  #player { width: 100%; height: 100%; pointer-events: none; }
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
        'controls': 0,
        'playsinline': 1,
        'rel': 0,
        'modestbranding': 1,
        'iv_load_policy': 3,
        'cc_load_policy': 0,
        'start': $startSeconds,
        'origin': 'https://www.youtube.com'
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
