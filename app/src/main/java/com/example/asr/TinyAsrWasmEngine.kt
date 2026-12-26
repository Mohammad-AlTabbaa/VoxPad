package com.example.asr

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class TinyAsrWord(
    val text: String,
    val join: Boolean,
    val startSec: Double
)

sealed interface TinyAsrEngineEvent {
    data class Commit(val words: List<TinyAsrWord>) : TinyAsrEngineEvent
    data class Replace(val words: List<TinyAsrWord>) : TinyAsrEngineEvent
    data class Partial(val openWords: List<TinyAsrWord>, val tailWords: List<TinyAsrWord>) : TinyAsrEngineEvent
    data class LanguageDetected(val lang: String) : TinyAsrEngineEvent
    data class SegmentRollover(val totalSamples: Long = 0L) : TinyAsrEngineEvent
    data class FilePiece(val json: String, val progress: Float) : TinyAsrEngineEvent
    data class FileDone(val detectedLang: String, val cancelled: Boolean) : TinyAsrEngineEvent
    data object SessionStarted : TinyAsrEngineEvent
    data object SessionStopped : TinyAsrEngineEvent
    data class Error(val message: String) : TinyAsrEngineEvent
}

class TinyAsrWasmEngine(
    private val context: Context,
    private val modelsDir: File
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null

    private val _engineReady = MutableStateFlow(false)
    val engineReady: StateFlow<Boolean> = _engineReady.asStateFlow()

    private val _loadedModels = MutableStateFlow<Set<String>>(emptySet())
    val loadedModels: StateFlow<Set<String>> = _loadedModels.asStateFlow()

    private val _events = MutableSharedFlow<TinyAsrEngineEvent>(extraBufferCapacity = 256)
    val events: SharedFlow<TinyAsrEngineEvent> = _events.asSharedFlow()

    @Volatile
    private var readyDeferred = CompletableDeferred<Unit>()
    private val loadMutex = Mutex()
    private val pendingModelLoads = mutableMapOf<String, CompletableDeferred<Unit>>()

    // Coalesces rapid PCM frames on the Kotlin side if mainHandler is momentarily busy
    private val pcmLock = Any()
    private val pcmQueue = ArrayDeque<ShortArray>()
    private var flushScheduled = false

    @Volatile
    var defaultBeamWidth: Int = 2

    @Volatile
    private var preserveAllAudioMode: Boolean = false

    @Volatile
    var pendingAudioMs: Int = 0
        private set

    @Volatile
    var supportsFileApi: Boolean = false
        private set

    private val _isAutoThrottled = MutableStateFlow(false)
    val isAutoThrottled: StateFlow<Boolean> = _isAutoThrottled.asStateFlow()

    fun warmUp() {
        mainHandler.post { initWebView() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initWebView() {
        if (webView != null) return
        val wv = WebView(context.applicationContext).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                settings.safeBrowsingEnabled = false
            }
            addJavascriptInterface(JsBridge(), "AndroidBridge")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val uri = request?.url ?: return null
                    if (uri.host != "appassets.androidplatform.net") return null
                    val path = uri.path ?: return null
                    return when {
                        path.startsWith("/assets/") -> serveAsset(path.removePrefix("/assets/"))
                        path.startsWith("/models/") -> serveModel(path.removePrefix("/models/"))
                        else -> null
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    resetWebViewAfterCrash()
                    return true
                }
            }
            loadUrl("https://appassets.androidplatform.net/assets/tinyasr/bridge.html")
        }
        webView = wv
    }

    private fun resetWebViewAfterCrash() {
        mainHandler.post {
            webView?.destroy()
            webView = null
            _engineReady.value = false
            _loadedModels.value = emptySet()
            readyDeferred = CompletableDeferred()
            pendingModelLoads.values.forEach {
                it.completeExceptionally(IllegalStateException("Speech runtime restarted"))
            }
            pendingModelLoads.clear()
        }
    }

    private fun serveAsset(assetPath: String): WebResourceResponse? {
        return runCatching {
            val stream = context.assets.open(assetPath)
            val mime = when {
                assetPath.endsWith(".html") -> "text/html"
                assetPath.endsWith(".js") -> "application/javascript"
                assetPath.endsWith(".wasm") -> "application/wasm"
                else -> "application/octet-stream"
            }
            WebResourceResponse(
                mime,
                if (mime == "text/html") "utf-8" else null,
                200,
                "OK",
                mapOf("Access-Control-Allow-Origin" to "*"),
                stream
            )
        }.getOrNull()
    }

    private fun serveModel(encodedName: String): WebResourceResponse? {
        val fileName = android.net.Uri.decode(encodedName)
        if (fileName.contains("..") || fileName.contains("/")) return null
        val file = File(modelsDir, fileName)
        if (!file.exists()) return null
        return runCatching {
            WebResourceResponse(
                "application/octet-stream",
                null,
                200,
                "OK",
                mapOf("Access-Control-Allow-Origin" to "*"),
                FileInputStream(file)
            )
        }.getOrNull()
    }

    suspend fun ensureModelLoaded(fileName: String, evictOthers: Boolean = true): Result<Unit> = loadMutex.withLock {
        runCatching {
            warmUp()
            withTimeout(25_000L) { readyDeferred.await() }
            if (_loadedModels.value.contains(fileName)) {
                if (evictOthers) {
                    withContext(Dispatchers.Main) {
                        webView?.evaluateJavascript("window.tinyAsrEvictOthers(${quoteJs(fileName)});", null)
                    }
                }
                return@runCatching
            }
            val deferred = CompletableDeferred<Unit>()
            pendingModelLoads[fileName] = deferred
            withContext(Dispatchers.Main) {
                val safeName = quoteJs(fileName)
                webView?.evaluateJavascript("window.tinyAsrLoadModel($safeName, $evictOthers);", null)
            }
            withTimeout(60_000L) { deferred.await() }
        }.also {
            pendingModelLoads.remove(fileName)
        }
    }

    fun evictOtherModels(keepFileName: String) {
        mainHandler.post {
            webView?.evaluateJavascript("window.tinyAsrEvictOthers(${quoteJs(keepFileName)});", null)
        }
    }

    fun startSession(
        fileName: String,
        langsCsv: String,
        startLang: String,
        beamWidth: Int = defaultBeamWidth,
        preserveAllAudio: Boolean = false
    ) {
        preserveAllAudioMode = preserveAllAudio
        pendingAudioMs = 0
        val safeBeam = beamWidth.coerceIn(1, 4)
        synchronized(pcmLock) {
            pcmQueue.clear()
            flushScheduled = false
        }
        mainHandler.post {
            val f = quoteJs(fileName)
            val l = quoteJs(langsCsv)
            val s = quoteJs(startLang)
            webView?.evaluateJavascript("window.tinyAsrStartSession($f, $l, $s, $safeBeam, $preserveAllAudio);", null)
        }
    }

    fun pushPcm16(samples: ShortArray, count: Int) {
        if (count <= 0) return
        val copy = samples.copyOf(count)
        var shouldPost = false
        synchronized(pcmLock) {
            if (!preserveAllAudioMode) {
                while (pcmQueue.size >= 48) {
                    pcmQueue.removeFirst()
                }
            }
            pcmQueue.addLast(copy)
            if (!flushScheduled) {
                flushScheduled = true
                shouldPost = true
            }
        }
        if (shouldPost) {
            mainHandler.post { flushPcmToJs() }
        }
    }

    private fun flushPcmToJs() {
        val batches = mutableListOf<ShortArray>()
        var totalSamples = 0
        synchronized(pcmLock) {
            while (pcmQueue.isNotEmpty()) {
                val item = pcmQueue.removeFirst()
                batches.add(item)
                totalSamples += item.size
            }
            flushScheduled = false
        }
        if (totalSamples == 0) return

        val bb = ByteBuffer.allocate(totalSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
        val sb = bb.asShortBuffer()
        for (chunk in batches) {
            sb.put(chunk)
        }
        val b64 = Base64.encodeToString(bb.array(), Base64.NO_WRAP)
        webView?.evaluateJavascript("window.tinyAsrPushPcmBase64('$b64');", null)
    }

    fun stopSession() {
        mainHandler.post {
            flushPcmToJs()
            webView?.evaluateJavascript("window.tinyAsrStopSession();", null)
        }
    }

    fun beginFileTranscribe(fileName: String, langsCsv: String, beamWidth: Int = 4) {
        val safeBeam = beamWidth.coerceIn(1, 4)
        mainHandler.post {
            webView?.evaluateJavascript(
                "window.tinyAsrBeginFileTranscribe(${quoteJs(fileName)}, ${quoteJs(langsCsv)}, $safeBeam);",
                null
            )
        }
    }

    fun appendFilePcm16(samples: ShortArray, count: Int) {
        if (count <= 0) return
        val bb = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.asShortBuffer().put(samples, 0, count)
        val b64 = Base64.encodeToString(bb.array(), Base64.NO_WRAP)
        mainHandler.post {
            webView?.evaluateJavascript("window.tinyAsrAppendFilePcmBase64('$b64');", null)
        }
    }

    fun runFileTranscribe() {
        mainHandler.post {
            webView?.evaluateJavascript("window.tinyAsrRunFileTranscribe();", null)
        }
    }

    fun cancelFileTranscribe() {
        mainHandler.post {
            webView?.evaluateJavascript("window.tinyAsrCancelFileTranscribe();", null)
        }
    }

    private fun quoteJs(value: String): String {
        val escaped = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        return "\"$escaped\""
    }

    private inner class JsBridge {
        @JavascriptInterface
        fun onEngineReady(hasFileApi: Boolean) {
            supportsFileApi = hasFileApi
            _engineReady.value = true
            readyDeferred.complete(Unit)
        }

        @JavascriptInterface
        fun onModelLoaded(fileName: String, elapsedMs: Int) {
            _loadedModels.value = _loadedModels.value + fileName
            pendingModelLoads.remove(fileName)?.complete(Unit)
        }

        @JavascriptInterface
        fun onModelUnloaded(fileName: String) {
            _loadedModels.value = _loadedModels.value - fileName
        }

        @JavascriptInterface
        fun onSessionStarted(fileName: String) {
            _events.tryEmit(TinyAsrEngineEvent.SessionStarted)
        }

        @JavascriptInterface
        fun onSegmentRollover(totalSamples: Long) {
            _events.tryEmit(TinyAsrEngineEvent.SegmentRollover(totalSamples))
        }

        @JavascriptInterface
        fun onBacklogMs(ms: Int) {
            pendingAudioMs = ms.coerceAtLeast(0)
        }

        @JavascriptInterface
        fun onAdaptiveBeamChanged(effectiveBeam: Int, requestedBeam: Int) {
            _isAutoThrottled.value = requestedBeam > 1 && effectiveBeam < requestedBeam
        }

        @JavascriptInterface
        fun onSessionStopped() {
            pendingAudioMs = 0
            _isAutoThrottled.value = false
            _events.tryEmit(TinyAsrEngineEvent.SessionStopped)
        }

        @JavascriptInterface
        fun onFilePiece(json: String, progress: Float) {
            _events.tryEmit(TinyAsrEngineEvent.FilePiece(json, progress.coerceIn(0f, 1f)))
        }

        @JavascriptInterface
        fun onFileDone(detectedLang: String, cancelled: Boolean) {
            _events.tryEmit(TinyAsrEngineEvent.FileDone(detectedLang, cancelled))
        }

        @JavascriptInterface
        fun onEngineError(message: String) {
            pendingModelLoads.values.forEach {
                it.completeExceptionally(IllegalStateException(message))
            }
            pendingModelLoads.clear()
            _events.tryEmit(TinyAsrEngineEvent.Error(message))
        }

        @JavascriptInterface
        fun onEvents(json: String) {
            runCatching {
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    when (obj.optString("type")) {
                        "commit" -> {
                            val words = parseWords(obj.optJSONArray("words"))
                            if (words.isNotEmpty()) {
                                _events.tryEmit(TinyAsrEngineEvent.Commit(words))
                            }
                        }
                        "replace" -> {
                            val words = parseWords(obj.optJSONArray("words"))
                            _events.tryEmit(TinyAsrEngineEvent.Replace(words))
                        }
                        "partial" -> {
                            val open = parseWords(obj.optJSONArray("open"))
                            val tail = parseWords(obj.optJSONArray("tail"))
                            _events.tryEmit(TinyAsrEngineEvent.Partial(open, tail))
                        }
                        "language" -> {
                            val lang = obj.optString("lang")
                            if (lang.isNotEmpty()) {
                                _events.tryEmit(TinyAsrEngineEvent.LanguageDetected(lang))
                            }
                        }
                    }
                }
            }
        }

        private fun parseWords(arr: JSONArray?): List<TinyAsrWord> {
            if (arr == null) return emptyList()
            return buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val w = arr.optJSONObject(i) ?: continue
                    add(
                        TinyAsrWord(
                            text = w.optString("text", ""),
                            join = w.optBoolean("join", false),
                            startSec = w.optDouble("start", 0.0)
                        )
                    )
                }
            }
        }
    }
}
