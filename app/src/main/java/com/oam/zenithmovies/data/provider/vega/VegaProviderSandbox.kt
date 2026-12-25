package com.oam.zenithmovies.data.provider.vega

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.core.network.WafResolver
import com.oam.zenithmovies.data.provider.ProviderCloudSupport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/**
 * Native Kotlin host for Vega's compiled JS provider modules (`assets/vega-providers/`).
 *
 * Lazily boots a single isolated offscreen Android WebView hosting Vega's Worker-based
 * `sandbox_runtime.js` only when a Vega provider is actually invoked, keeping Default
 * TMDB mode completely free of WebView overhead.
 */
object VegaProviderSandbox {

    private const val TAG = "VegaProviderSandbox"
    private const val SANDBOX_ORIGIN = "https://provider-sandbox.invalid/"
    private const val RUNTIME_ASSET = "vega-providers/sandbox_runtime.js"
    private const val KV_PREFS_NAME = "zenith_vega_kv_v1"
    private const val DEFAULT_TIMEOUT_MS = 60_000L
    private const val MAX_RESPONSE_BYTES = 32 * 1024 * 1024

    private val CSP = listOf(
        "default-src 'none'",
        "script-src 'unsafe-inline' 'unsafe-eval' blob:",
        "worker-src blob:",
        "connect-src 'none'",
        "img-src 'none'",
        "style-src 'none'",
        "frame-src 'none'",
        "object-src 'none'",
        "base-uri 'none'",
        "form-action 'none'"
    ).joinToString("; ")

    val DEFAULT_COMMON_HEADERS: Map<String, String> = linkedMapOf(
        "sec-ch-ua" to "\"Not_A Brand\";v=\"8\", \"Chromium\";v=\"120\", \"Google Chrome\";v=\"120\"",
        "sec-ch-ua-mobile" to "?1",
        "sec-ch-ua-platform" to "\"Android\"",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
        "Accept-Language" to "en-US,en;q=0.9"
    )

    private class PendingInvoke(
        val token: String,
        val providerValue: String,
        val deferred: CompletableDeferred<JsonElement?>,
        val jobScope: CoroutineScope
    )

    private val gson = Gson()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val rpcScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initMutex = Mutex()
    private val pendingInvokes = ConcurrentHashMap<String, PendingInvoke>()
    private val providerStateMap = ConcurrentHashMap<String, JsonObject>()
    private val moduleCodeCache = ConcurrentHashMap<String, String>()
    private val scopedCookieJar = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()
    private val secureRandom = SecureRandom()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var kvPrefs: SharedPreferences? = null

    @Volatile
    private var webView: WebView? = null

    @Volatile
    private var readyDeferred: CompletableDeferred<Unit> = CompletableDeferred()

    private val followRedirectsClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient
    }

    private val manualRedirectsClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        kvPrefs = appCtx.getSharedPreferences(KV_PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun clearProviderState(providerValue: String) {
        providerStateMap.remove(providerValue)
    }

    fun invalidateProviderCache(providerValue: String) {
        val prefix = "${providerValue.trim().lowercase()}/"
        moduleCodeCache.keys.removeAll { it.lowercase().startsWith(prefix) }
        providerStateMap.remove(providerValue.trim())
    }

    internal fun hasModule(providerValue: String, moduleName: String): Boolean {
        return loadModuleCode(providerValue, moduleName) != null
    }

    internal fun loadModuleCode(providerValue: String, moduleName: String): String? {
        val safeProvider = providerValue.trim()
        val safeModule = moduleName.trim()
        if (safeProvider.isBlank() || safeModule.isBlank()) return null
        val cacheKey = "$safeProvider/$safeModule"
        moduleCodeCache[cacheKey]?.let { return it }

        // Priority 1: Check verified remote override in <filesDir>/remote_providers/<id>/<module>.js
        val remoteCode = com.oam.zenithmovies.data.provider.RemoteProviderSyncManager.readOverrideModule(safeProvider, safeModule)
        if (remoteCode != null) {
            moduleCodeCache[cacheKey] = remoteCode
            return remoteCode
        }

        // Priority 2: Built-in read-only APK assets fallback
        val ctx = appContext ?: return null
        val code = runCatching {
            ctx.assets.open("vega-providers/modules/$safeProvider/$safeModule.js")
                .bufferedReader()
                .use { it.readText() }
        }.getOrNull() ?: return null
        moduleCodeCache[cacheKey] = code
        return code
    }

    private fun escapeInlineScript(runtime: String): String {
        return runtime
            .replace("</script", "<\\/script", ignoreCase = true)
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")
    }

    private fun buildSandboxHtml(runtime: String): String {
        return """<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="$CSP">
</head>
<body>
<script>${escapeInlineScript(runtime)}</script>
</body>
</html>"""
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private suspend fun ensureSandboxReady() {
        if (webView != null && readyDeferred.isCompleted) return
        initMutex.withLock {
            if (webView != null && readyDeferred.isCompleted) return@withLock
            val ctx = appContext ?: error("VegaProviderSandbox not initialized with Context")
            val runtimeJs = ctx.assets.open(RUNTIME_ASSET).bufferedReader().use { it.readText() }
            val html = buildSandboxHtml(runtimeJs)
            val newReady = CompletableDeferred<Unit>()
            readyDeferred = newReady

            val created = CompletableDeferred<Unit>()
            mainHandler.post {
                try {
                    webView?.destroy()
                    val view = WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        addJavascriptInterface(JsBridge(), "ReactNativeWebView")
                    }
                    webView = view
                    view.loadDataWithBaseURL(SANDBOX_ORIGIN, html, "text/html", "utf-8", null)
                    created.complete(Unit)
                } catch (e: Exception) {
                    created.completeExceptionally(e)
                }
            }
            created.await()
            withTimeout(15_000L) {
                newReady.await()
            }
        }
    }

    private class JsBridge {
        @JavascriptInterface
        fun postMessage(rawJson: String) {
            onSandboxMessage(rawJson)
        }
    }

    private fun onSandboxMessage(rawJson: String) {
        val msg = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return
        when (msg.get("type")?.takeIf { it.isJsonPrimitive }?.asString) {
            "ready" -> {
                readyDeferred.complete(Unit)
                Log.i(TAG, "Vega provider JS sandbox ready")
            }
            "log" -> {
                val level = msg.get("level")?.takeIf { it.isJsonPrimitive }?.asString ?: "log"
                val text = msg.get("message")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (level == "error" || level == "warn") {
                    Log.w(TAG, "[VegaJS:$level] $text")
                } else {
                    Log.d(TAG, "[VegaJS] $text")
                }
            }
            "result" -> {
                val token = msg.get("token")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val session = pendingInvokes.remove(token) ?: return
                val err = msg.get("error")?.takeIf { it.isJsonPrimitive }?.asString
                if (!err.isNullOrBlank()) {
                    session.deferred.completeExceptionally(RuntimeException(err))
                    return
                }
                val nextState = msg.get("state")?.takeIf { it.isJsonObject }?.asJsonObject
                if (nextState != null) {
                    providerStateMap[session.providerValue] = nextState
                }
                session.deferred.complete(msg.get("result"))
            }
            "rpc" -> {
                val token = msg.get("token")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val rpcId = msg.get("id")?.takeIf { it.isJsonPrimitive }?.asInt ?: return
                val operation = msg.get("operation")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val args = msg.get("args")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
                val session = pendingInvokes[token] ?: return
                session.jobScope.launch {
                    val reply = JsonObject().apply {
                        addProperty("type", "rpc-result")
                        addProperty("token", token)
                        addProperty("id", rpcId)
                    }
                    try {
                        val res = handleRpc(session.providerValue, operation, args)
                        if (res != null && !res.isJsonNull) {
                            reply.add("result", res)
                        }
                    } catch (e: Exception) {
                        reply.addProperty("error", e.message ?: "RPC $operation failed")
                    }
                    if (pendingInvokes.containsKey(token)) {
                        postToSandbox(reply)
                    }
                }
            }
        }
    }

    private fun postToSandbox(message: JsonObject) {
        val view = webView ?: return
        val innerJson = gson.toJson(message)
        val quoted = gson.toJson(innerJson)
        mainHandler.post {
            runCatching {
                view.evaluateJavascript("window.__sandboxReceive && window.__sandboxReceive($quoted);", null)
            }
        }
    }

    suspend fun invokeModule(
        providerValue: String,
        moduleName: String,
        exportName: String? = null,
        args: Map<String, Any?> = emptyMap(),
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): JsonElement? {
        val code = loadModuleCode(providerValue, moduleName)
            ?: throw IllegalStateException("Missing Vega module '$moduleName' for provider '$providerValue'")
        ensureSandboxReady()

        val token = UUID.randomUUID().toString().replace("-", "")
        val deferred = CompletableDeferred<JsonElement?>()
        val session = PendingInvoke(token, providerValue, deferred, rpcScope)
        pendingInvokes[token] = session

        val argsObj = gson.toJsonTree(args).asJsonObject.apply {
            add("commonHeaders", gson.toJsonTree(DEFAULT_COMMON_HEADERS))
        }
        val payload = JsonObject().apply {
            addProperty("type", "invoke")
            addProperty("token", token)
            addProperty("moduleCode", code)
            if (!exportName.isNullOrBlank()) {
                addProperty("exportName", exportName)
            }
            add("args", argsObj)
            add("state", providerStateMap[providerValue] ?: JsonObject())
            addProperty("timeoutMs", timeoutMs)
        }
        postToSandbox(payload)

        return try {
            withTimeout(timeoutMs) {
                deferred.await()
            }
        } catch (e: CancellationException) {
            pendingInvokes.remove(token)
            postToSandbox(JsonObject().apply {
                addProperty("type", "cancel")
                addProperty("token", token)
            })
            throw e
        } catch (e: Exception) {
            pendingInvokes.remove(token)
            postToSandbox(JsonObject().apply {
                addProperty("type", "cancel")
                addProperty("token", token)
            })
            throw e
        }
    }

    private suspend fun handleRpc(
        providerValue: String,
        operation: String,
        args: JsonObject
    ): JsonElement? {
        return when (operation) {
            "fetch" -> handleFetch(providerValue, args)
            "getBaseUrl" -> {
                val key = args.get("providerValue")?.takeIf { it.isJsonPrimitive }?.asString ?: providerValue
                val url = ProviderCloudSupport.getDynamicUrl(key, "")
                com.google.gson.JsonPrimitive(url)
            }
            "openWebView" -> handleOpenWebView(providerValue, args)
            "getCookies" -> handleGetCookies(providerValue, args)
            "crypto" -> handleCrypto(args)
            "kvGet" -> handleKvGet(providerValue, args)
            "kvSet" -> {
                handleKvSet(providerValue, args)
                JsonNull.INSTANCE
            }
            "kvDelete" -> com.google.gson.JsonPrimitive(handleKvDelete(providerValue, args))
            "kvKeys" -> handleKvKeys(providerValue)
            "kvClear" -> {
                handleKvClear(providerValue)
                JsonNull.INSTANCE
            }
            else -> throw UnsupportedOperationException("Unsupported sandbox RPC: $operation")
        }
    }

    private fun cookieScopeKey(providerValue: String, host: String): String =
        "${providerValue.lowercase()}::${host.lowercase().removePrefix("www.")}"

    private fun recordResponseCookies(providerValue: String, httpUrl: HttpUrl, setCookieHeaders: List<String>) {
        if (setCookieHeaders.isEmpty()) return
        val host = httpUrl.host
        val scope = scopedCookieJar.computeIfAbsent(cookieScopeKey(providerValue, host)) { ConcurrentHashMap() }
        for (raw in setCookieHeaders) {
            val parsed = Cookie.parse(httpUrl, raw)
            if (parsed != null) {
                if (parsed.expiresAt <= System.currentTimeMillis()) {
                    scope.remove(parsed.name)
                } else {
                    scope[parsed.name] = parsed.value
                }
            }
        }
    }

    private fun buildCookieMapForUrl(providerValue: String, urlStr: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        val host = runCatching { URI(urlStr).host.orEmpty() }.getOrDefault("")
        if (host.isNotBlank()) {
            scopedCookieJar[cookieScopeKey(providerValue, host)]?.let { map.putAll(it) }
        }
        val nativeCookie = runCatching { CookieManager.getInstance().getCookie(urlStr) }.getOrNull()
        if (!nativeCookie.isNullOrBlank()) {
            for (part in nativeCookie.split(";")) {
                val eq = part.indexOf('=')
                if (eq > 0) {
                    val name = part.substring(0, eq).trim()
                    val value = part.substring(eq + 1).trim()
                    if (name.isNotBlank() && !map.containsKey(name)) {
                        map[name] = value
                    }
                }
            }
        }
        return map
    }

    private fun handleFetch(providerValue: String, args: JsonObject): JsonObject {
        val rawUrl = args.get("url")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        val parsedUrl = rawUrl.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid provider fetch URL: $rawUrl")
        if (parsedUrl.scheme != "http" && parsedUrl.scheme != "https") {
            throw SecurityException("Disallowed scheme: ${parsedUrl.scheme}")
        }

        val init = args.get("init")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
        val method = init.get("method")?.takeIf { it.isJsonPrimitive }?.asString?.uppercase() ?: "GET"
        val redirectMode = init.get("redirect")?.takeIf { it.isJsonPrimitive }?.asString ?: "follow"

        val headersMap = LinkedHashMap<String, String>()
        DEFAULT_COMMON_HEADERS.forEach { (k, v) -> headersMap[k] = v }

        val headerPairs = init.get("headers")?.takeIf { it.isJsonArray }?.asJsonArray
        if (headerPairs != null) {
            for (pairElem in headerPairs) {
                if (!pairElem.isJsonArray) continue
                val pair = pairElem.asJsonArray
                if (pair.size() < 2) continue
                val key = pair[0].asString.trim()
                val value = pair[1].asString
                if (key.isBlank() || key.equals("set-cookie", ignoreCase = true) || key.equals("set-cookie2", ignoreCase = true)) {
                    continue
                }
                headersMap.keys.removeAll { it.equals(key, ignoreCase = true) }
                headersMap[key] = value
            }
        }

        val hasExplicitCookie = headersMap.keys.any { it.equals("cookie", ignoreCase = true) }
        if (!hasExplicitCookie) {
            val jarCookies = buildCookieMapForUrl(providerValue, rawUrl)
            if (jarCookies.isNotEmpty()) {
                headersMap["Cookie"] = jarCookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
            }
        }

        val bodyObj = init.get("body")?.takeIf { it.isJsonObject }?.asJsonObject
        val bodyKind = bodyObj?.get("kind")?.takeIf { it.isJsonPrimitive }?.asString ?: "none"
        val explicitContentType = headersMap.entries
            .firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value
        val requestBody = when (bodyKind) {
            "text" -> {
                val text = bodyObj?.get("value")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val ct = (explicitContentType ?: "text/plain; charset=utf-8").toMediaTypeOrNull()
                text.toRequestBody(ct)
            }
            "base64" -> {
                val b64 = bodyObj?.get("value")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val ctStr = bodyObj?.get("contentType")?.takeIf { it.isJsonPrimitive }?.asString ?: explicitContentType
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                bytes.toRequestBody(ctStr?.toMediaTypeOrNull())
            }
            else -> if (method == "POST" || method == "PUT" || method == "PATCH") {
                ByteArray(0).toRequestBody(null)
            } else {
                null
            }
        }

        val reqBuilder = Request.Builder().url(parsedUrl).method(method, requestBody)
        headersMap.forEach { (k, v) -> reqBuilder.header(k, v) }

        val client = if (redirectMode == "manual") manualRedirectsClient else followRedirectsClient
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val setCookies = resp.headers("Set-Cookie")
            recordResponseCookies(providerValue, resp.request.url, setCookies)

            val respHeadersArray = JsonArray()
            for (i in 0 until resp.headers.size) {
                val pair = JsonArray().apply {
                    add(resp.headers.name(i))
                    add(resp.headers.value(i))
                }
                respHeadersArray.add(pair)
            }

            val bytes = resp.body?.byteStream()?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_RESPONSE_BYTES) {
                        throw IllegalStateException("Response exceeds 32MB limit")
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            } ?: ByteArray(0)

            return JsonObject().apply {
                addProperty("status", resp.code)
                addProperty("statusText", resp.message)
                addProperty("url", resp.request.url.toString())
                add("headers", respHeadersArray)
                addProperty("bodyBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
            }
        }
    }

    private suspend fun handleOpenWebView(providerValue: String, args: JsonObject): JsonObject {
        val url = args.get("url")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        val httpUrl = url.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid WebView URL: $url")
        val options = args.get("options")?.takeIf { it.isJsonObject }?.asJsonObject
        val waitForCookie = options?.get("waitForCookie")?.takeIf { it.isJsonPrimitive }?.asString
            ?.takeIf { it.isNotBlank() } ?: "cf_clearance"
        val headersMap = LinkedHashMap<String, String>()
        options?.get("headers")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (k, v) ->
            if (v.isJsonPrimitive) headersMap[k] = v.asString
        }

        val existing = buildCookieMapForUrl(providerValue, url)
        val force = options?.get("force")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
        if (!force && existing.containsKey(waitForCookie)) {
            val cookieHeader = existing.entries.joinToString("; ") { "${it.key}=${it.value}" }
            return JsonObject().apply {
                addProperty("data", "")
                addProperty("url", url)
                addProperty("userAgent", headersMap["User-Agent"] ?: DEFAULT_COMMON_HEADERS["User-Agent"].orEmpty())
                addProperty("cookies", cookieHeader)
                addProperty("cookie", cookieHeader)
            }
        }

        val result = WafResolver.resolve(
            url = url,
            headers = headersMap,
            waitForCookie = waitForCookie
        )
        if (result.cookies.isNotBlank()) {
            CookieSyncManager.storeWafCookies(url, result.cookies)
            val scope = scopedCookieJar.computeIfAbsent(cookieScopeKey(providerValue, httpUrl.host)) { ConcurrentHashMap() }
            for (segment in result.cookies.split(";")) {
                val eq = segment.indexOf('=')
                if (eq > 0) {
                    val name = segment.substring(0, eq).trim()
                    val value = segment.substring(eq + 1).trim()
                    if (name.isNotBlank()) scope[name] = value
                }
            }
        }
        return JsonObject().apply {
            addProperty("data", result.html)
            addProperty("url", result.url)
            addProperty("userAgent", result.userAgent)
            addProperty("cookies", result.cookies)
            addProperty("cookie", result.cookies)
        }
    }

    fun getCookieHeaderForUrl(providerValue: String, urlStr: String): String? {
        val map = buildCookieMapForUrl(providerValue, urlStr)
        if (map.isEmpty()) return null
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun handleGetCookies(providerValue: String, args: JsonObject): JsonObject {
        val url = args.get("url")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        val obj = JsonObject()
        buildCookieMapForUrl(providerValue, url).forEach { (k, v) -> obj.addProperty(k, v) }
        return obj
    }

    internal fun executeCryptoRpcForTest(args: JsonObject): JsonElement = handleCrypto(args)

    private fun handleCrypto(args: JsonObject): JsonElement {
        val method = args.get("method")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        return when (method) {
            "digestStringAsync" -> {
                val rawAlg = args.get("algorithm")?.takeIf { it.isJsonPrimitive }?.asString ?: "SHA-256"
                val javaAlg = resolveJavaDigestAlg(rawAlg)
                val data = args.get("data")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val encoding = args.get("options")?.takeIf { it.isJsonObject }?.asJsonObject
                    ?.get("encoding")?.takeIf { it.isJsonPrimitive }?.asString?.lowercase() ?: "hex"
                val digest = MessageDigest.getInstance(javaAlg).digest(data.toByteArray(StandardCharsets.UTF_8))
                com.google.gson.JsonPrimitive(formatCryptoOutput(digest, encoding))
            }
            "getRandomBytesAsync" -> {
                val count = args.get("byteCount")?.takeIf { it.isJsonPrimitive }?.asInt ?: 16
                val bounded = count.coerceIn(1, 1024)
                val bytes = ByteArray(bounded)
                secureRandom.nextBytes(bytes)
                com.google.gson.JsonPrimitive(encodeStdBase64(bytes))
            }
            "md5" -> {
                val data = decodeCryptoInput(
                    args.get("data")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    args.get("inputEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "utf8"
                )
                val outEnc = args.get("outputEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "hex"
                val digest = MessageDigest.getInstance("MD5").digest(data)
                com.google.gson.JsonPrimitive(formatCryptoOutput(digest, outEnc))
            }
            "sha256" -> {
                val data = decodeCryptoInput(
                    args.get("data")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    args.get("inputEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "utf8"
                )
                val outEnc = args.get("outputEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "hex"
                val digest = MessageDigest.getInstance("SHA-256").digest(data)
                com.google.gson.JsonPrimitive(formatCryptoOutput(digest, outEnc))
            }
            "hmacMd5" -> handleHmacCrypto("HmacMD5", args)
            "hmacSha256" -> handleHmacCrypto("HmacSHA256", args)
            "aesGcmDecrypt" -> handleAesGcmDecrypt(args)
            "aesCbcDecrypt" -> handleAesCbcDecrypt(args)
            "ecdhP256" -> handleEcdhP256(args)
            "hkdfSha256" -> handleHkdfSha256(args)
            else -> throw UnsupportedOperationException("Unsupported crypto method: $method")
        }
    }

    private fun resolveJavaDigestAlg(rawAlg: String): String = when (rawAlg.uppercase()) {
        "MD5" -> "MD5"
        "SHA-1", "SHA1" -> "SHA-1"
        "SHA-256", "SHA256" -> "SHA-256"
        "SHA-384", "SHA384" -> "SHA-384"
        "SHA-512", "SHA512" -> "SHA-512"
        else -> throw IllegalArgumentException("Unsupported digest algorithm: $rawAlg")
    }

    private fun handleHmacCrypto(javaAlg: String, args: JsonObject): com.google.gson.JsonPrimitive {
        val data = decodeCryptoInput(
            args.get("data")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            args.get("inputEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "utf8"
        )
        val keyBytes = decodeCryptoInput(
            args.get("key")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            args.get("keyEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "utf8"
        )
        val outEnc = args.get("outputEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "hex"
        val mac = javax.crypto.Mac.getInstance(javaAlg).apply {
            init(javax.crypto.spec.SecretKeySpec(keyBytes, javaAlg))
        }
        return com.google.gson.JsonPrimitive(formatCryptoOutput(mac.doFinal(data), outEnc))
    }

    private fun handleAesGcmDecrypt(args: JsonObject): com.google.gson.JsonPrimitive {
        val ctBytes = decodeCryptoInput(
            args.get("ciphertext")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            args.get("ciphertextEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "base64"
        )
        val keyBytes = decodeCryptoInput(
            args.get("key")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            args.get("keyEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "base64"
        )
        val ivBytes = decodeCryptoInput(
            args.get("iv")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            args.get("ivEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "base64"
        )
        val aadStr = args.get("aad")?.takeIf { it.isJsonPrimitive }?.asString
        val aadEnc = args.get("aadEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "utf8"
        val outEnc = args.get("outputEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "utf8"

        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(keyBytes, "AES"),
            javax.crypto.spec.GCMParameterSpec(128, ivBytes)
        )
        if (!aadStr.isNullOrEmpty()) {
            cipher.updateAAD(decodeCryptoInput(aadStr, aadEnc))
        }
        val plain = cipher.doFinal(ctBytes)
        return com.google.gson.JsonPrimitive(formatCryptoOutput(plain, outEnc))
    }

    private fun handleAesCbcDecrypt(args: JsonObject): com.google.gson.JsonPrimitive {
        val ctBytes = decodeCryptoInput(
            args.get("ciphertext")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            args.get("ciphertextEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "base64"
        )
        val keyBytes = decodeCryptoInput(
            args.get("key")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            args.get("keyEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "utf8"
        )
        val ivBytes = decodeCryptoInput(
            args.get("iv")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            args.get("ivEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "utf8"
        )
        val outEnc = args.get("outputEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "utf8"

        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(keyBytes, "AES"),
            javax.crypto.spec.IvParameterSpec(ivBytes)
        )
        val plain = cipher.doFinal(ctBytes)
        return com.google.gson.JsonPrimitive(formatCryptoOutput(plain, outEnc))
    }

    private fun handleEcdhP256(args: JsonObject): JsonObject {
        val action = args.get("action")?.takeIf { it.isJsonPrimitive }?.asString ?: "generateKeyPair"
        return when (action) {
            "generateKeyPair" -> {
                val kp = com.oam.zenithmovies.data.provider.MovieBoxPlayV2Crypto.generateClientKeyPair()
                JsonObject().apply {
                    addProperty("privateKeyBase64", encodeStdBase64(kp.keyPair.private.encoded))
                    addProperty("publicKeyBase64Url", kp.publicKeyBase64Url)
                }
            }
            "deriveSecret" -> {
                val privB64 = args.get("privateKeyBase64")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val peerPubB64 = args.get("serverPublicKeyBase64Url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val outEnc = args.get("outputEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "base64"
                val kf = java.security.KeyFactory.getInstance("EC")
                val privKey = kf.generatePrivate(java.security.spec.PKCS8EncodedKeySpec(decodeFlexibleBase64(privB64)))
                val pubBytes = decodeFlexibleBase64(peerPubB64)
                require(pubBytes.size == 65 && pubBytes[0] == 0x04.toByte()) {
                    "Expected 65-byte uncompressed P-256 public key"
                }
                val x = java.math.BigInteger(1, pubBytes.copyOfRange(1, 33))
                val y = java.math.BigInteger(1, pubBytes.copyOfRange(33, 65))
                val ecSpec = (privKey as java.security.interfaces.ECPrivateKey).params
                val peerPub = kf.generatePublic(java.security.spec.ECPublicKeySpec(java.security.spec.ECPoint(x, y), ecSpec))
                val ka = javax.crypto.KeyAgreement.getInstance("ECDH")
                ka.init(privKey)
                ka.doPhase(peerPub, true)
                val rawSecret = ka.generateSecret()
                val normalized = ByteArray(32).apply {
                    if (rawSecret.size >= 32) {
                        System.arraycopy(rawSecret, rawSecret.size - 32, this, 0, 32)
                    } else {
                        System.arraycopy(rawSecret, 0, this, 32 - rawSecret.size, rawSecret.size)
                    }
                }
                JsonObject().apply {
                    addProperty("sharedSecret", formatCryptoOutput(normalized, outEnc))
                }
            }
            else -> throw IllegalArgumentException("Unsupported ecdhP256 action: $action")
        }
    }

    private fun handleHkdfSha256(args: JsonObject): com.google.gson.JsonPrimitive {
        val ikm = decodeCryptoInput(
            args.get("ikm")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            args.get("ikmEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "base64"
        )
        val salt = decodeCryptoInput(
            args.get("salt")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            args.get("saltEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "base64"
        )
        val info = decodeCryptoInput(
            args.get("info")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            args.get("infoEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "utf8"
        )
        val length = (args.get("length")?.takeIf { it.isJsonPrimitive }?.asInt ?: 32).coerceIn(1, 256)
        val outEnc = args.get("outputEncoding")?.takeIf { it.isJsonPrimitive }?.asString ?: "base64"
        val okm = com.oam.zenithmovies.data.provider.MovieBoxPlayV2Crypto.hkdfSha256(ikm, salt, info, length)
        return com.google.gson.JsonPrimitive(formatCryptoOutput(okm, outEnc))
    }

    private fun decodeCryptoInput(value: String, encoding: String): ByteArray {
        return when (encoding.trim().lowercase()) {
            "hex" -> {
                val clean = value.trim()
                ByteArray(clean.length / 2) { idx ->
                    clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
                }
            }
            "base64", "base64url", "b64" -> decodeFlexibleBase64(value)
            else -> value.toByteArray(StandardCharsets.UTF_8)
        }
    }

    private fun formatCryptoOutput(bytes: ByteArray, encoding: String): String {
        return when (encoding.trim().lowercase()) {
            "base64", "b64" -> encodeStdBase64(bytes)
            "base64url" -> com.oam.zenithmovies.data.provider.MovieBoxPlayV2Crypto.b64UrlEncode(bytes)
            "utf8", "utf-8", "text" -> String(bytes, StandardCharsets.UTF_8)
            else -> bytes.joinToString("") { "%02x".format(it) }
        }
    }

    private fun encodeStdBase64(input: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder(((input.size + 2) / 3) * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i++].toInt() and 0xFF
            val hasB1 = i < input.size
            val b1 = if (hasB1) input[i++].toInt() and 0xFF else 0
            val hasB2 = i < input.size
            val b2 = if (hasB2) input[i++].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(alphabet[(triple ushr 18) and 0x3F])
            sb.append(alphabet[(triple ushr 12) and 0x3F])
            sb.append(if (hasB1) alphabet[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (hasB2) alphabet[triple and 0x3F] else '=')
        }
        return sb.toString()
    }

    private fun decodeFlexibleBase64(input: String): ByteArray {
        val clean = input.trim().replace("=", "")
        val out = ByteArrayOutputStream((clean.length * 3) / 4)
        var acc = 0
        var bits = 0
        for (ch in clean) {
            val v = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '-', '+' -> 62
                '_', '/' -> 63
                else -> continue
            }
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((acc ushr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    private fun kvKey(providerValue: String, rawKey: String): String =
        "${providerValue.trim()}::${rawKey.trim()}"

    private fun handleKvGet(providerValue: String, args: JsonObject): JsonElement? {
        val key = args.get("key")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
        val raw = kvPrefs?.getString(kvKey(providerValue, key), null) ?: return null
        return runCatching { JsonParser.parseString(raw) }.getOrElse { com.google.gson.JsonPrimitive(raw) }
    }

    private fun handleKvSet(providerValue: String, args: JsonObject) {
        val key = args.get("key")?.takeIf { it.isJsonPrimitive }?.asString ?: return
        val value = args.get("value")
        val editor = kvPrefs?.edit() ?: return
        if (value == null || value.isJsonNull) {
            editor.remove(kvKey(providerValue, key)).apply()
        } else {
            editor.putString(kvKey(providerValue, key), gson.toJson(value)).apply()
        }
    }

    private fun handleKvDelete(providerValue: String, args: JsonObject): Boolean {
        val key = args.get("key")?.takeIf { it.isJsonPrimitive }?.asString ?: return false
        val scoped = kvKey(providerValue, key)
        val p = kvPrefs ?: return false
        val exists = p.contains(scoped)
        p.edit().remove(scoped).apply()
        return exists
    }

    private fun handleKvKeys(providerValue: String): JsonArray {
        val prefix = "${providerValue.trim()}::"
        val arr = JsonArray()
        kvPrefs?.all?.keys?.filter { it.startsWith(prefix) }?.forEach {
            arr.add(it.removePrefix(prefix))
        }
        return arr
    }

    private fun handleKvClear(providerValue: String) {
        val prefix = "${providerValue.trim()}::"
        val p = kvPrefs ?: return
        val editor = p.edit()
        p.all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
        editor.apply()
    }
}
