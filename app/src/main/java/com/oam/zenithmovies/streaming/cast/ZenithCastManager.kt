package com.oam.zenithmovies.streaming.cast

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.provider.Settings
import android.util.Log
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.core.network.UserAgent
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class CastDeviceType {
    DLNA_TV,
    GOOGLE_CAST,
    AIRPLAY
}

data class CastDevice(
    val id: String,
    val name: String,
    val model: String,
    val ipAddress: String,
    val port: Int = 0,
    val type: CastDeviceType,
    val controlUrl: String? = null,
    val serviceType: String = "urn:schemas-upnp-org:service:AVTransport:1"
)

data class CastSessionState(
    val isScanning: Boolean = false,
    val devices: List<CastDevice> = emptyList(),
    val connectedDevice: CastDevice? = null,
    val isConnecting: Boolean = false,
    val isPlayingOnCast: Boolean = false,
    val castPositionMs: Long = 0L,
    val castDurationMs: Long = 0L,
    val activeStreamUrl: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

/**
 * Complete Wi-Fi Cast Manager supporting:
 * 1. Direct DLNA / UPnP Smart TV discovery & SOAP AVTransport playback control.
 * 2. Chromecast / Google TV / Android TV discovery via Android NSD (_googlecast._tcp).
 * 3. Embedded LAN HTTP Range proxy for streams requiring Referer, Origin, Cookie, or User-Agent.
 * 4. System Wireless Display / Cast settings & External Cast App launcher fallbacks.
 */
class ZenithCastManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(CastSessionState())
    val state: StateFlow<CastSessionState> = _state.asStateFlow()

    private val discoveredMap = ConcurrentHashMap<String, CastDevice>()
    private var scanJob: Job? = null
    private var positionPollJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var nsdManager: NsdManager? = null
    private var googleCastListener: NsdManager.DiscoveryListener? = null
    private var proxyServer: LocalCastProxyServer? = null

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    fun startDiscovery() {
        stopDiscoveryInternal(keepConnected = true)
        _state.value = _state.value.copy(isScanning = true, errorMessage = null)

        acquireMulticastLock()
        startNsdDiscovery()

        scanJob = scope.launch {
            try {
                discoverSsdpDevices()
            } catch (e: Exception) {
                Log.w(TAG, "SSDP scan notice: ${e.message}")
            } finally {
                _state.value = _state.value.copy(isScanning = false)
            }
        }
    }

    fun stopDiscovery() {
        stopDiscoveryInternal(keepConnected = true)
    }

    private fun stopDiscoveryInternal(keepConnected: Boolean) {
        scanJob?.cancel()
        scanJob = null
        stopNsdDiscovery()
        releaseMulticastLock()
        if (!keepConnected) {
            positionPollJob?.cancel()
            positionPollJob = null
        }
        _state.value = _state.value.copy(isScanning = false)
    }

    private fun acquireMulticastLock() {
        try {
            val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifiMgr?.createMulticastLock("ZenithCastLock")?.apply {
                setReferenceCounted(true)
                acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "MulticastLock unavailable: ${e.message}")
        }
    }

    private fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {
        } finally {
            multicastLock = null
        }
    }

    private fun startNsdDiscovery() {
        try {
            val manager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsdManager = manager
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    resolveNsdService(manager, serviceInfo)
                }
                override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            googleCastListener = listener
            manager.discoverServices("_googlecast._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "NSD discovery notice: ${e.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNsdService(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        try {
            manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    val host = resolved.host?.hostAddress ?: return
                    val friendly = resolved.attributes["fn"]?.toString(Charsets.UTF_8)
                        ?: resolved.serviceName
                    val model = resolved.attributes["md"]?.toString(Charsets.UTF_8)
                        ?: "Google Cast Device"
                    val id = "gcast_${host}_${resolved.port}"
                    val device = CastDevice(
                        id = id,
                        name = friendly,
                        model = model,
                        ipAddress = host,
                        port = resolved.port,
                        type = CastDeviceType.GOOGLE_CAST
                    )
                    addDiscoveredDevice(device)
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "NSD resolve notice: ${e.message}")
        }
    }

    private fun stopNsdDiscovery() {
        try {
            googleCastListener?.let { nsdManager?.stopServiceDiscovery(it) }
        } catch (_: Exception) {
        } finally {
            googleCastListener = null
        }
    }

    private suspend fun discoverSsdpDevices() = withContext(Dispatchers.IO) {
        val searchTargets = listOf(
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "urn:schemas-upnp-org:service:AVTransport:1"
        )
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                soTimeout = 3500
                broadcast = true
            }
            val group = InetAddress.getByName("239.255.255.250")
            for (st in searchTargets) {
                val msg = buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: 239.255.255.250:1900\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: 2\r\n")
                    append("ST: $st\r\n")
                    append("\r\n")
                }.toByteArray()
                val packet = DatagramPacket(msg, msg.size, group, 1900)
                socket.send(packet)
            }

            val seenLocations = HashSet<String>()
            val buffer = ByteArray(4096)
            val deadline = System.currentTimeMillis() + 4500L

            while (System.currentTimeMillis() < deadline && scope.isActive) {
                try {
                    val responsePacket = DatagramPacket(buffer, buffer.size)
                    socket.receive(responsePacket)
                    val response = String(responsePacket.data, 0, responsePacket.length)
                    val location = extractHeader(response, "LOCATION")
                    if (!location.isNullOrBlank() && seenLocations.add(location)) {
                        scope.launch {
                            parseUpnpDeviceDescription(location)
                        }
                    }
                } catch (_: Exception) {
                    break
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "SSDP socket error: ${e.message}")
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {}
        }
    }

    private fun extractHeader(raw: String, name: String): String? {
        return raw.lineSequence()
            .firstOrNull { it.startsWith("$name:", ignoreCase = true) }
            ?.substringAfter(":")
            ?.trim()
    }

    private fun parseUpnpDeviceDescription(locationUrl: String) {
        try {
            val req = Request.Builder().url(locationUrl).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val xml = resp.body?.string() ?: return
                val factory = XmlPullParserFactory.newInstance()
                val parser = factory.newPullParser()
                parser.setInput(StringReader(xml))

                var friendlyName = ""
                var manufacturer = ""
                var modelName = ""
                var currentServiceType = ""
                var avTransportControlUrl: String? = null
                var avTransportServiceType = "urn:schemas-upnp-org:service:AVTransport:1"
                var currentTag = ""

                var eventType = parser.eventType
                while (eventType != XmlPullParser.END_DOCUMENT) {
                    when (eventType) {
                        XmlPullParser.START_TAG -> currentTag = parser.name ?: ""
                        XmlPullParser.TEXT -> {
                            val text = parser.text?.trim().orEmpty()
                            if (text.isNotEmpty()) {
                                when (currentTag) {
                                    "friendlyName" -> if (friendlyName.isBlank()) friendlyName = text
                                    "manufacturer" -> if (manufacturer.isBlank()) manufacturer = text
                                    "modelName" -> if (modelName.isBlank()) modelName = text
                                    "serviceType" -> currentServiceType = text
                                    "controlURL" -> {
                                        if (currentServiceType.contains("AVTransport", ignoreCase = true)) {
                                            avTransportControlUrl = resolveUrl(locationUrl, text)
                                            avTransportServiceType = currentServiceType
                                        }
                                    }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> currentTag = ""
                    }
                    eventType = parser.next()
                }

                if (!avTransportControlUrl.isNullOrBlank()) {
                    val baseUri = URL(locationUrl)
                    val displayName = friendlyName.ifBlank { modelName.ifBlank { "Smart TV (${baseUri.host})" } }
                    val displayModel = listOf(manufacturer, modelName)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                        .ifBlank { "DLNA Media Renderer" }

                    addDiscoveredDevice(
                        CastDevice(
                            id = "dlna_${baseUri.host}_${avTransportControlUrl.hashCode()}",
                            name = displayName,
                            model = displayModel,
                            ipAddress = baseUri.host,
                            port = if (baseUri.port > 0) baseUri.port else 80,
                            type = CastDeviceType.DLNA_TV,
                            controlUrl = avTransportControlUrl,
                            serviceType = avTransportServiceType
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed parsing UPnP description at $locationUrl: ${e.message}")
        }
    }

    private fun resolveUrl(baseUrl: String, path: String): String {
        return try {
            URL(URL(baseUrl), path).toString()
        } catch (_: Exception) {
            path
        }
    }

    private fun addDiscoveredDevice(device: CastDevice) {
        discoveredMap[device.id] = device
        val sorted = discoveredMap.values.sortedWith(
            compareBy<CastDevice> { it.type != CastDeviceType.DLNA_TV }
                .thenBy { it.name.lowercase(Locale.US) }
        )
        _state.value = _state.value.copy(devices = sorted)
    }

    /**
     * Prepares a TV-accessible stream URL (directly if public/HLS, or via LAN proxy if headers/cookies are required).
     */
    fun resolveCastableUrl(stream: StreamItem): String {
        val isHls = stream.mediaType == StreamMediaType.HLS ||
            stream.url.contains(".m3u8", ignoreCase = true)
        val hasCustomAuth = stream.headers.isNotEmpty() || !stream.cookie.isNullOrBlank()
        if (!hasCustomAuth || isHls) {
            return stream.url
        }
        val lanIp = getLocalWifiIpv4() ?: return stream.url
        if (proxyServer == null) {
            proxyServer = LocalCastProxyServer().also { it.start() }
        }
        return proxyServer?.registerStream(lanIp, stream) ?: stream.url
    }

    fun castToDlnaDevice(
        device: CastDevice,
        stream: StreamItem,
        title: String,
        startPositionMs: Long = 0L,
        onCastStarted: () -> Unit = {}
    ) {
        val controlUrl = device.controlUrl ?: return
        _state.value = _state.value.copy(
            isConnecting = true,
            errorMessage = null,
            statusMessage = "Connecting to ${device.name}..."
        )

        scope.launch {
            try {
                val castUrl = resolveCastableUrl(stream)
                val mime = when {
                    stream.mediaType == StreamMediaType.HLS || castUrl.contains(".m3u8", true) ->
                        "application/x-mpegURL"
                    castUrl.contains(".mkv", true) -> "video/x-matroska"
                    else -> "video/mp4"
                }

                val setUriSuccess = sendSoapAction(
                    controlUrl = controlUrl,
                    serviceType = device.serviceType,
                    action = "SetAVTransportURI",
                    bodyXml = buildSetUriSoap(device.serviceType, castUrl, title, mime)
                )

                if (!setUriSuccess) {
                    _state.value = _state.value.copy(
                        isConnecting = false,
                        errorMessage = "${device.name} rejected the stream format or timed out."
                    )
                    return@launch
                }

                sendSoapAction(
                    controlUrl = controlUrl,
                    serviceType = device.serviceType,
                    action = "Play",
                    bodyXml = buildSimpleSoap(device.serviceType, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
                )

                if (startPositionMs > 5000L) {
                    delay(800)
                    seekCastInternal(device, startPositionMs)
                }

                _state.value = _state.value.copy(
                    connectedDevice = device,
                    isConnecting = false,
                    isPlayingOnCast = true,
                    activeStreamUrl = castUrl,
                    statusMessage = "Casting to ${device.name}",
                    errorMessage = null
                )

                startCastPositionPolling(device)
                withContext(Dispatchers.Main) {
                    onCastStarted()
                }
            } catch (e: Exception) {
                Log.e(TAG, "DLNA cast failed", e)
                _state.value = _state.value.copy(
                    isConnecting = false,
                    errorMessage = "Could not connect to ${device.name}: ${e.localizedMessage ?: "Network error"}"
                )
            }
        }
    }

    fun toggleCastPlayPause() {
        val device = _state.value.connectedDevice ?: return
        val controlUrl = device.controlUrl ?: return
        val currentlyPlaying = _state.value.isPlayingOnCast
        scope.launch {
            val action = if (currentlyPlaying) "Pause" else "Play"
            val extra = if (currentlyPlaying) "<InstanceID>0</InstanceID>" else "<InstanceID>0</InstanceID><Speed>1</Speed>"
            if (sendSoapAction(controlUrl, device.serviceType, action, buildSimpleSoap(device.serviceType, action, extra))) {
                _state.value = _state.value.copy(isPlayingOnCast = !currentlyPlaying)
            }
        }
    }

    fun seekCastBy(deltaMs: Long) {
        val device = _state.value.connectedDevice ?: return
        val target = (_state.value.castPositionMs + deltaMs).coerceAtLeast(0L)
        scope.launch {
            seekCastInternal(device, target)
        }
    }

    private fun seekCastInternal(device: CastDevice, positionMs: Long): Boolean {
        val controlUrl = device.controlUrl ?: return false
        val targetTime = formatDlnaTime(positionMs)
        val ok = sendSoapAction(
            controlUrl = controlUrl,
            serviceType = device.serviceType,
            action = "Seek",
            bodyXml = buildSimpleSoap(
                device.serviceType,
                "Seek",
                "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>$targetTime</Target>"
            )
        )
        if (ok) {
            _state.value = _state.value.copy(castPositionMs = positionMs)
        }
        return ok
    }

    fun disconnectCast() {
        val device = _state.value.connectedDevice
        positionPollJob?.cancel()
        positionPollJob = null
        if (device?.controlUrl != null) {
            scope.launch {
                sendSoapAction(
                    controlUrl = device.controlUrl,
                    serviceType = device.serviceType,
                    action = "Stop",
                    bodyXml = buildSimpleSoap(device.serviceType, "Stop", "<InstanceID>0</InstanceID>")
                )
            }
        }
        _state.value = _state.value.copy(
            connectedDevice = null,
            isConnecting = false,
            isPlayingOnCast = false,
            castPositionMs = 0L,
            castDurationMs = 0L,
            activeStreamUrl = null,
            statusMessage = null
        )
    }

    private fun startCastPositionPolling(device: CastDevice) {
        positionPollJob?.cancel()
        val controlUrl = device.controlUrl ?: return
        positionPollJob = scope.launch {
            while (isActive && _state.value.connectedDevice?.id == device.id) {
                delay(1500L)
                val xml = sendSoapActionForResponse(
                    controlUrl = controlUrl,
                    serviceType = device.serviceType,
                    action = "GetPositionInfo",
                    bodyXml = buildSimpleSoap(device.serviceType, "GetPositionInfo", "<InstanceID>0</InstanceID>")
                ) ?: continue

                val relTime = Regex("<RelTime>(.*?)</RelTime>").find(xml)?.groupValues?.getOrNull(1)
                val trackDur = Regex("<TrackDuration>(.*?)</TrackDuration>").find(xml)?.groupValues?.getOrNull(1)
                val posMs = parseDlnaTime(relTime)
                val durMs = parseDlnaTime(trackDur)
                _state.value = _state.value.copy(
                    castPositionMs = posMs,
                    castDurationMs = durMs
                )
            }
        }
    }

    private fun sendSoapAction(controlUrl: String, serviceType: String, action: String, bodyXml: String): Boolean {
        return sendSoapActionForResponse(controlUrl, serviceType, action, bodyXml) != null
    }

    private fun sendSoapActionForResponse(controlUrl: String, serviceType: String, action: String, bodyXml: String): String? {
        return try {
            val requestBody = bodyXml.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType())
            val req = Request.Builder()
                .url(controlUrl)
                .addHeader("SOAPACTION", "\"$serviceType#$action\"")
                .addHeader("Content-Type", "text/xml; charset=\"utf-8\"")
                .post(requestBody)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string().orEmpty() else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "SOAP $action error: ${e.message}")
            null
        }
    }

    private fun buildSimpleSoap(serviceType: String, action: String, innerXml: String): String {
        return """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:$action xmlns:u="$serviceType">
      $innerXml
    </u:$action>
  </s:Body>
</s:Envelope>"""
    }

    private fun buildSetUriSoap(serviceType: String, mediaUrl: String, title: String, mimeType: String): String {
        val safeTitle = escapeXml(title)
        val safeUrl = escapeXml(mediaUrl)
        val didl = escapeXml(
            """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="0" parentID="-1" restricted="1"><dc:title>$safeTitle</dc:title><upnp:class>object.item.videoItem</upnp:class><res protocolInfo="http-get:*:$mimeType:*">$safeUrl</res></item></DIDL-Lite>"""
        )
        return buildSimpleSoap(
            serviceType,
            "SetAVTransportURI",
            """<InstanceID>0</InstanceID>
      <CurrentURI>$safeUrl</CurrentURI>
      <CurrentURIMetaData>$didl</CurrentURIMetaData>"""
        )
    }

    private fun escapeXml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun formatDlnaTime(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hrs = totalSeconds / 3600L
        val mins = (totalSeconds % 3600L) / 60L
        val secs = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
    }

    private fun parseDlnaTime(timeStr: String?): Long {
        if (timeStr.isNullOrBlank()) return 0L
        val parts = timeStr.trim().split(":")
        if (parts.size != 3) return 0L
        val h = parts[0].toLongOrNull() ?: 0L
        val m = parts[1].toLongOrNull() ?: 0L
        val s = parts[2].substringBefore(".").toLongOrNull() ?: 0L
        return ((h * 3600L) + (m * 60L) + s) * 1000L
    }

    fun openSystemCastSettings(ctx: Context): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_CAST_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            true
        } catch (_: Exception) {
            try {
                ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    fun launchExternalCastApp(ctx: Context, stream: StreamItem, title: String): Boolean {
        return try {
            val castUrl = resolveCastableUrl(stream)
            val mime = if (stream.mediaType == StreamMediaType.HLS || castUrl.contains(".m3u8", true)) {
                "application/x-mpegURL"
            } else {
                "video/*"
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(castUrl), mime)
                putExtra("title", title)
                putExtra(Intent.EXTRA_TITLE, title)
                val headersArray = ArrayList<String>()
                stream.headers.forEach { (k, v) ->
                    headersArray.add(k)
                    headersArray.add(v)
                }
                if (headersArray.isNotEmpty()) {
                    putExtra("headers", headersArray.toTypedArray())
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "Cast or Play with").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
            true
        } catch (e: Exception) {
            Log.w(TAG, "External cast launch failed: ${e.message}")
            false
        }
    }

    fun copyCastUrlToClipboard(ctx: Context, stream: StreamItem): String {
        val url = resolveCastableUrl(stream)
        val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Zenith Cast Stream URL", url))
        return url
    }

    private fun getLocalWifiIpv4(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    fun release() {
        stopDiscoveryInternal(keepConnected = false)
        positionPollJob?.cancel()
        proxyServer?.stop()
        proxyServer = null
    }

    companion object {
        private const val TAG = "ZenithCastManager"
    }
}

/**
 * Lightweight local LAN HTTP Reverse Proxy for Smart TVs & External Cast Apps.
 * Injects protected Referer, Origin, Cookie, and User-Agent headers and forwards Range requests.
 */
private class LocalCastProxyServer {
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    @Volatile
    private var activeStream: StreamItem? = null
    @Volatile
    private var running = false

    fun start() {
        if (running) return
        try {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress("0.0.0.0", 0))
            serverSocket = ss
            running = true

            acceptThread = Thread {
                while (running && !ss.isClosed) {
                    try {
                        val client = ss.accept()
                        Thread { handleClient(client) }.start()
                    } catch (_: Exception) {
                        if (!running) break
                    }
                }
            }.apply {
                isDaemon = true
                name = "ZenithCastProxy"
                start()
            }
        } catch (e: Exception) {
            Log.e("LocalCastProxy", "Failed to start local proxy", e)
        }
    }

    fun registerStream(lanIp: String, stream: StreamItem): String? {
        val port = serverSocket?.localPort ?: return null
        activeStream = stream
        val ext = if (stream.url.contains(".mkv", true)) "mkv" else "mp4"
        return "http://$lanIp:$port/zenith_cast_stream.$ext"
    }

    private fun handleClient(client: Socket) {
        try {
            val stream = activeStream ?: run {
                client.close()
                return
            }
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            val requestLine = reader.readLine() ?: return
            var rangeHeader: String? = null
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) break
                if (line.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = line.substringAfter(":").trim()
                }
            }

            val isHead = requestLine.startsWith("HEAD", ignoreCase = true)
            val headersMap = LinkedHashMap<String, String>().apply {
                putAll(stream.headers)
                put("User-Agent", stream.headers["User-Agent"] ?: UserAgent.MODERN_MOBILE_CHROME)
                val cookie = stream.cookie ?: CookieSyncManager.getCookie(stream.url)
                if (!cookie.isNullOrBlank()) put("Cookie", cookie)
            }

            val okClient = NetworkClient.createMediaOkHttpClient(headersMap)
            val reqBuilder = Request.Builder().url(stream.url)
            headersMap.forEach { (k, v) -> reqBuilder.header(k, v) }
            if (!rangeHeader.isNullOrBlank()) {
                reqBuilder.header("Range", rangeHeader)
            }
            if (isHead) {
                reqBuilder.head()
            } else {
                reqBuilder.get()
            }

            okClient.newCall(reqBuilder.build()).execute().use { upstream ->
                val out = client.getOutputStream()
                val statusCode = upstream.code
                val statusMsg = if (statusCode == 206) "Partial Content" else "OK"
                val contentType = upstream.header("Content-Type") ?: "video/mp4"
                val contentLength = upstream.header("Content-Length")
                val contentRange = upstream.header("Content-Range")

                val headerBuilder = StringBuilder()
                headerBuilder.append("HTTP/1.1 $statusCode $statusMsg\r\n")
                headerBuilder.append("Content-Type: $contentType\r\n")
                headerBuilder.append("Accept-Ranges: bytes\r\n")
                if (!contentLength.isNullOrBlank()) {
                    headerBuilder.append("Content-Length: $contentLength\r\n")
                }
                if (!contentRange.isNullOrBlank()) {
                    headerBuilder.append("Content-Range: $contentRange\r\n")
                }
                headerBuilder.append("Connection: close\r\n\r\n")
                out.write(headerBuilder.toString().toByteArray(Charsets.US_ASCII))

                if (!isHead) {
                    upstream.body?.byteStream()?.use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (running) {
                            val read = input.read(buf)
                            if (read == -1) break
                            out.write(buf, 0, read)
                        }
                    }
                }
                out.flush()
            }
        } catch (_: Exception) {
        } finally {
            try {
                client.close()
            } catch (_: Exception) {}
        }
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {}
        serverSocket = null
        activeStream = null
    }
}
