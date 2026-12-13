package com.oam.zenithmovies.streaming.diagnostics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.oam.zenithmovies.core.network.AntiCensorshipDns
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Temporary diagnostic telemetry system for investigating streaming throughput, DNS/CDN routing,
 * buffering stalls, HTTP errors, and quality-switching behavior across Test A/B/C sessions.
 *
 * Privacy guarantees:
 * - Never stores passwords, cookies, Authorization headers, or query/token strings.
 * - Extracts only hostnames from URLs and redacts embedded URLs in error messages.
 */
object StreamingDiagnostics {

    private const val TAG = "StreamingDiagnostics"
    private const val PREFS_NAME = "zenith_diagnostics_prefs"
    private const val KEY_ENABLED = "diagnostics_enabled"
    private const val KEY_SCENARIO = "diagnostics_scenario_tag"
    private const val KEY_MANUAL_VPN = "diagnostics_manual_vpn"
    private const val STORE_FILENAME = "diagnostics_store_v1.json"
    private const val MAX_SESSIONS = 24
    private const val MAX_HTTP_EVENTS = 2500
    private const val MAX_PLAYER_EVENTS = 2000

    enum class TestScenarioTag(val id: String, val label: String) {
        NONE("none", "Normal (Untagged)"),
        TEST_A_MORNING_NO_VPN("test_a_morning_no_vpn", "Test A: Morning (No VPN)"),
        TEST_B_EVENING_NO_VPN("test_b_evening_no_vpn", "Test B: Evening (No VPN)"),
        TEST_C_EVENING_VPN("test_c_evening_vpn", "Test C: Evening (With VPN)")
    }

    enum class ManualVpnStatus(val id: String, val label: String) {
        AUTO("auto", "Auto-detect"),
        VPN_OFF("vpn_off", "Manual: VPN OFF"),
        VPN_ON("vpn_on", "Manual: VPN ON")
    }

    enum class ExportFormat(val ext: String, val mimeType: String) {
        JSON("json", "application/json"),
        CSV("csv", "text/csv")
    }

    data class NetworkSnapshot(
        val networkType: String,
        val connectionStatus: String,
        val detectedVpnActive: Boolean,
        val isValidated: Boolean,
        val isMetered: Boolean
    )

    data class DiagnosticSession(
        val sessionId: String,
        val startedAtIso: String,
        val startedAtMs: Long,
        var endedAtIso: String? = null,
        var endedAtMs: Long? = null,
        val scenarioTag: String,
        val manualVpnStatus: String,
        val detectedVpnActive: Boolean,
        val networkType: String,
        val connectionStatus: String,
        val providerId: String,
        val providerName: String,
        val serverName: String,
        val serverHost: String,
        val mediaType: String,
        val titleLabel: String,
        val dnsProvider: String,
        val parallelStreamingEnabled: Boolean
    )

    data class HttpMetricEvent(
        val id: Long,
        val sessionId: String,
        val timestampIso: String,
        val epochMs: Long,
        val networkType: String,
        val connectionStatus: String,
        val vpnStatus: String,
        val provider: String,
        val serverHost: String,
        val resolvedIp: String?,
        val ipFamily: String?,
        val dnsDurationMs: Long?,
        val dnsSource: String?,
        val connectDurationMs: Long?,
        val tlsDurationMs: Long?,
        val ttfbMs: Long?,
        val downloadDurationMs: Long?,
        val bytesDownloaded: Long,
        val throughputBps: Long?,
        val throughputMbps: Double?,
        val httpStatusCode: Int?,
        val requestKind: String,
        val errorMessage: String?
    )

    data class PlayerMetricEvent(
        val id: Long,
        val sessionId: String,
        val timestampIso: String,
        val epochMs: Long,
        val networkType: String,
        val connectionStatus: String,
        val vpnStatus: String,
        val provider: String,
        val serverHost: String,
        val eventType: String,
        val resolution: String?,
        val bitrateBps: Long?,
        val codecs: String?,
        val qualityLabel: String?,
        val bufferLevelSec: Double?,
        val positionSec: Double?,
        val bufferingDurationMs: Long?,
        val bandwidthEstimateMbps: Double?,
        val httpStatusCode: Int?,
        val detail: String?
    )

    data class SessionComparisonSummary(
        val sessionId: String,
        val scenarioTag: String,
        val vpnStatus: String,
        val networkType: String,
        val provider: String,
        val serverName: String,
        val serverHost: String,
        val mediaType: String,
        val dnsProvider: String,
        val startedAtIso: String,
        val httpRequestCount: Int,
        val avgDnsMs: Double?,
        val avgConnectMs: Double?,
        val avgTlsMs: Double?,
        val avgTtfbMs: Double?,
        val p95TtfbMs: Long?,
        val avgThroughputMbps: Double?,
        val minThroughputMbps: Double?,
        val bufferingCount: Int,
        val totalBufferingMs: Long,
        val distinctHostnames: List<String>,
        val distinctResolvedIps: List<String>,
        val httpErrorCounts: Map<String, Int>,
        val qualitySwitchCount: Int,
        val qualitySwitchSuccessCount: Int,
        val playerErrorCount: Int
    )

    data class ScenarioComparisonSummary(
        val scenarioTag: String,
        val sessionCount: Int,
        val avgTtfbMs: Double?,
        val avgThroughputMbps: Double?,
        val totalBufferingCount: Int,
        val totalBufferingMs: Long,
        val distinctHostnames: List<String>,
        val distinctResolvedIps: List<String>,
        val httpErrorCounts: Map<String, Int>,
        val qualitySwitchCount: Int,
        val qualitySwitchSuccessCount: Int
    )

    data class DiagnosticsExportPayload(
        val exportedAtIso: String,
        val appPackage: String = "com.oam.zenithmovies",
        val scenarioComparison: List<ScenarioComparisonSummary>,
        val sessionSummaries: List<SessionComparisonSummary>,
        val sessions: List<DiagnosticSession>,
        val httpEvents: List<HttpMetricEvent>,
        val playerEvents: List<PlayerMetricEvent>
    )

    data class UiSummary(
        val enabled: Boolean = true,
        val scenarioTag: TestScenarioTag = TestScenarioTag.NONE,
        val manualVpnStatus: ManualVpnStatus = ManualVpnStatus.AUTO,
        val sessionCount: Int = 0,
        val httpEventCount: Int = 0,
        val playerEventCount: Int = 0,
        val activeSessionHost: String? = null,
        val lastThroughputMbps: Double? = null,
        val lastTtfbMs: Long? = null,
        val lastResolvedIp: String? = null
    )

    data class DnsResolutionMeta(
        val source: String,
        val durationMs: Long,
        val recordedAtMs: Long
    )

    private val lock = Any()
    private val sessions = ArrayDeque<DiagnosticSession>()
    private val httpEvents = ArrayDeque<HttpMetricEvent>()
    private val playerEvents = ArrayDeque<PlayerMetricEvent>()
    private val eventIdSeq = AtomicLong(1L)
    private val lastDnsMetaByHost = ConcurrentHashMap<String, DnsResolutionMeta>()
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Zenith-Diagnostics-IO").apply { isDaemon = true }
    }
    private val initialized = AtomicBoolean(false)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var activeSessionId: String? = null

    @Volatile
    var isEnabled: Boolean = true
        private set

    @Volatile
    var currentScenarioTag: TestScenarioTag = TestScenarioTag.NONE
        private set

    @Volatile
    var currentManualVpnStatus: ManualVpnStatus = ManualVpnStatus.AUTO
        private set

    private val _uiSummary = MutableStateFlow(UiSummary())
    val uiSummary: StateFlow<UiSummary> = _uiSummary.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext
        if (!initialized.compareAndSet(false, true)) return

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        isEnabled = prefs.getBoolean(KEY_ENABLED, true)
        val savedScenario = prefs.getString(KEY_SCENARIO, TestScenarioTag.NONE.id)
        currentScenarioTag = TestScenarioTag.entries.firstOrNull { it.id == savedScenario } ?: TestScenarioTag.NONE
        val savedVpn = prefs.getString(KEY_MANUAL_VPN, ManualVpnStatus.AUTO.id)
        currentManualVpnStatus = ManualVpnStatus.entries.firstOrNull { it.id == savedVpn } ?: ManualVpnStatus.AUTO

        loadFromDiskSync(context.applicationContext)
        publishSummary()
    }

    fun setEnabled(enabled: Boolean) {
        isEnabled = enabled
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putBoolean(KEY_ENABLED, enabled)?.apply()
        publishSummary()
    }

    fun setScenarioTag(tag: TestScenarioTag) {
        currentScenarioTag = tag
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putString(KEY_SCENARIO, tag.id)?.apply()
        publishSummary()
    }

    fun setManualVpnStatus(status: ManualVpnStatus) {
        currentManualVpnStatus = status
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putString(KEY_MANUAL_VPN, status.id)?.apply()
        publishSummary()
    }

    fun recordDnsResolution(hostname: String, source: String, durationMs: Long) {
        val key = hostname.trim().lowercase(Locale.ROOT)
        if (key.isBlank()) return
        lastDnsMetaByHost[key] = DnsResolutionMeta(
            source = source,
            durationMs = durationMs.coerceAtLeast(0L),
            recordedAtMs = System.currentTimeMillis()
        )
        if (lastDnsMetaByHost.size > 512) {
            lastDnsMetaByHost.clear()
        }
    }

    fun getLastDnsResolution(hostname: String): DnsResolutionMeta? {
        val key = hostname.trim().lowercase(Locale.ROOT)
        val meta = lastDnsMetaByHost[key] ?: return null
        return if (System.currentTimeMillis() - meta.recordedAtMs <= 20_000L) meta else null
    }

    fun startSession(
        providerId: String,
        providerName: String,
        serverName: String,
        streamUrl: String,
        mediaType: String,
        titleLabel: String,
        parallelStreamingEnabled: Boolean
    ): String {
        val nowMs = System.currentTimeMillis()
        val sessionId = UUID.randomUUID().toString().take(12)
        val net = captureNetworkSnapshot()
        val host = extractSafeHost(streamUrl)

        val session = DiagnosticSession(
            sessionId = sessionId,
            startedAtIso = formatIso(nowMs),
            startedAtMs = nowMs,
            scenarioTag = currentScenarioTag.id,
            manualVpnStatus = effectiveVpnLabel(net.detectedVpnActive),
            detectedVpnActive = net.detectedVpnActive,
            networkType = net.networkType,
            connectionStatus = net.connectionStatus,
            providerId = providerId.ifBlank { "unknown" },
            providerName = providerName.ifBlank { "unknown" },
            serverName = serverName.ifBlank { "unknown" },
            serverHost = host,
            mediaType = mediaType,
            titleLabel = sanitizeTitle(titleLabel),
            dnsProvider = AntiCensorshipDns.activeProvider.id,
            parallelStreamingEnabled = parallelStreamingEnabled
        )

        if (!isEnabled) {
            activeSessionId = sessionId
            return sessionId
        }

        synchronized(lock) {
            sessions.lastOrNull { it.endedAtMs == null }?.let { prev ->
                prev.endedAtMs = nowMs
                prev.endedAtIso = formatIso(nowMs)
            }
            sessions.addLast(session)
            while (sessions.size > MAX_SESSIONS) {
                sessions.removeFirst()
            }
            activeSessionId = sessionId
        }
        publishSummary()
        schedulePersist()
        return sessionId
    }

    fun endActiveSession() {
        val id = activeSessionId ?: return
        val nowMs = System.currentTimeMillis()
        synchronized(lock) {
            sessions.firstOrNull { it.sessionId == id && it.endedAtMs == null }?.let { s ->
                s.endedAtMs = nowMs
                s.endedAtIso = formatIso(nowMs)
            }
            if (activeSessionId == id) {
                activeSessionId = null
            }
        }
        publishSummary()
        schedulePersist()
    }

    fun currentSessionId(): String? = activeSessionId

    fun recordHttpMetric(
        sessionId: String?,
        provider: String,
        requestUrl: String,
        resolvedIp: String?,
        ipFamily: String?,
        dnsDurationMs: Long?,
        dnsSource: String?,
        connectDurationMs: Long?,
        tlsDurationMs: Long?,
        ttfbMs: Long?,
        downloadDurationMs: Long?,
        bytesDownloaded: Long,
        httpStatusCode: Int?,
        requestKind: String,
        errorMessage: String? = null
    ) {
        if (!isEnabled) return
        val nowMs = System.currentTimeMillis()
        val net = captureNetworkSnapshot()
        val host = extractSafeHost(requestUrl)
        val effectiveSessionId = sessionId ?: activeSessionId ?: "unscoped"
        val bps = if (downloadDurationMs != null && downloadDurationMs > 0L && bytesDownloaded > 0L) {
            (bytesDownloaded * 8_000L) / downloadDurationMs
        } else {
            null
        }
        val mbps = bps?.let { (it / 1_000_000.0) }

        val event = HttpMetricEvent(
            id = eventIdSeq.getAndIncrement(),
            sessionId = effectiveSessionId,
            timestampIso = formatIso(nowMs),
            epochMs = nowMs,
            networkType = net.networkType,
            connectionStatus = net.connectionStatus,
            vpnStatus = effectiveVpnLabel(net.detectedVpnActive),
            provider = provider.ifBlank { "unknown" },
            serverHost = host,
            resolvedIp = resolvedIp?.takeIf { it.isNotBlank() },
            ipFamily = ipFamily,
            dnsDurationMs = dnsDurationMs,
            dnsSource = dnsSource,
            connectDurationMs = connectDurationMs,
            tlsDurationMs = tlsDurationMs,
            ttfbMs = ttfbMs,
            downloadDurationMs = downloadDurationMs,
            bytesDownloaded = bytesDownloaded.coerceAtLeast(0L),
            throughputBps = bps,
            throughputMbps = mbps?.let { round2(it) },
            httpStatusCode = httpStatusCode,
            requestKind = requestKind,
            errorMessage = errorMessage?.let { sanitizeText(it) }
        )

        synchronized(lock) {
            httpEvents.addLast(event)
            while (httpEvents.size > MAX_HTTP_EVENTS) {
                httpEvents.removeFirst()
            }
        }
        publishSummary(
            lastMbps = event.throughputMbps,
            lastTtfb = event.ttfbMs,
            lastIp = event.resolvedIp
        )
        schedulePersist()
    }

    fun recordPlayerEvent(
        sessionId: String? = activeSessionId,
        provider: String,
        streamUrl: String?,
        eventType: String,
        resolution: String? = null,
        bitrateBps: Long? = null,
        codecs: String? = null,
        qualityLabel: String? = null,
        bufferLevelSec: Double? = null,
        positionSec: Double? = null,
        bufferingDurationMs: Long? = null,
        bandwidthEstimateMbps: Double? = null,
        httpStatusCode: Int? = null,
        detail: String? = null
    ) {
        if (!isEnabled) return
        val nowMs = System.currentTimeMillis()
        val net = captureNetworkSnapshot()
        val host = streamUrl?.let { extractSafeHost(it) } ?: "unknown"
        val effectiveSessionId = sessionId ?: activeSessionId ?: "unscoped"

        val event = PlayerMetricEvent(
            id = eventIdSeq.getAndIncrement(),
            sessionId = effectiveSessionId,
            timestampIso = formatIso(nowMs),
            epochMs = nowMs,
            networkType = net.networkType,
            connectionStatus = net.connectionStatus,
            vpnStatus = effectiveVpnLabel(net.detectedVpnActive),
            provider = provider.ifBlank { "unknown" },
            serverHost = host,
            eventType = eventType,
            resolution = resolution?.takeIf { it.isNotBlank() },
            bitrateBps = bitrateBps?.takeIf { it > 0L },
            codecs = codecs?.takeIf { it.isNotBlank() },
            qualityLabel = qualityLabel?.takeIf { it.isNotBlank() },
            bufferLevelSec = bufferLevelSec?.let { round2(it.coerceAtLeast(0.0)) },
            positionSec = positionSec?.let { round2(it.coerceAtLeast(0.0)) },
            bufferingDurationMs = bufferingDurationMs?.takeIf { it >= 0L },
            bandwidthEstimateMbps = bandwidthEstimateMbps?.let { round2(it.coerceAtLeast(0.0)) },
            httpStatusCode = httpStatusCode,
            detail = detail?.let { sanitizeText(it) }
        )

        synchronized(lock) {
            playerEvents.addLast(event)
            while (playerEvents.size > MAX_PLAYER_EVENTS) {
                playerEvents.removeFirst()
            }
        }
        publishSummary()
        schedulePersist()
    }

    fun buildExportPayload(): DiagnosticsExportPayload {
        val (sessionsCopy, httpCopy, playerCopy) = synchronized(lock) {
            Triple(sessions.toList(), httpEvents.toList(), playerEvents.toList())
        }

        val httpBySession = httpCopy.groupBy { it.sessionId }
        val playerBySession = playerCopy.groupBy { it.sessionId }

        val sessionSummaries = sessionsCopy.map { s ->
            val sHttp = httpBySession[s.sessionId].orEmpty()
            val sPlayer = playerBySession[s.sessionId].orEmpty()

            val ttfbs = sHttp.mapNotNull { it.ttfbMs }.sorted()
            val throughputs = sHttp.mapNotNull { it.throughputMbps }.filter { it > 0.0 }
            val bufferingEnds = sPlayer.filter { it.eventType == "BUFFERING_END" }
            val bufferingStarts = sPlayer.count { it.eventType == "BUFFERING_START" }
            val qualitySwitches = sPlayer.filter { it.eventType.startsWith("QUALITY_SWITCH") }
            val qualitySuccess = qualitySwitches.count {
                it.eventType == "QUALITY_SWITCH_SUCCESS" || it.eventType == "QUALITY_SWITCH"
            }

            val errorCounts = LinkedHashMap<String, Int>()
            sHttp.mapNotNull { it.httpStatusCode }.filter { it >= 400 }.forEach { code ->
                val key = code.toString()
                errorCounts[key] = (errorCounts[key] ?: 0) + 1
            }

            SessionComparisonSummary(
                sessionId = s.sessionId,
                scenarioTag = s.scenarioTag,
                vpnStatus = s.manualVpnStatus,
                networkType = s.networkType,
                provider = "${s.providerId}/${s.serverName}",
                serverName = s.serverName,
                serverHost = s.serverHost,
                mediaType = s.mediaType,
                dnsProvider = s.dnsProvider,
                startedAtIso = s.startedAtIso,
                httpRequestCount = sHttp.size,
                avgDnsMs = avgLong(sHttp.mapNotNull { it.dnsDurationMs }),
                avgConnectMs = avgLong(sHttp.mapNotNull { it.connectDurationMs }),
                avgTlsMs = avgLong(sHttp.mapNotNull { it.tlsDurationMs }),
                avgTtfbMs = avgLong(ttfbs),
                p95TtfbMs = if (ttfbs.isNotEmpty()) ttfbs[((ttfbs.size - 1) * 0.95).toInt()] else null,
                avgThroughputMbps = if (throughputs.isNotEmpty()) round2(throughputs.average()) else null,
                minThroughputMbps = throughputs.minOrNull()?.let { round2(it) },
                bufferingCount = maxOf(bufferingStarts, bufferingEnds.size),
                totalBufferingMs = bufferingEnds.sumOf { it.bufferingDurationMs ?: 0L },
                distinctHostnames = sHttp.map { it.serverHost }.filter { it.isNotBlank() && it != "unknown" }.distinct(),
                distinctResolvedIps = sHttp.mapNotNull { it.resolvedIp }.distinct(),
                httpErrorCounts = errorCounts,
                qualitySwitchCount = qualitySwitches.count { it.eventType == "QUALITY_SWITCH_START" || it.eventType == "QUALITY_SWITCH" },
                qualitySwitchSuccessCount = qualitySuccess,
                playerErrorCount = sPlayer.count { it.eventType == "PLAYER_ERROR" || it.eventType == "LOAD_ERROR" }
            )
        }

        val scenarioComparison = sessionSummaries
            .groupBy { it.scenarioTag }
            .map { (tag, list) ->
                val allSessionIds = list.map { it.sessionId }.toSet()
                val tagHttp = httpCopy.filter { it.sessionId in allSessionIds }
                val tagTtfb = tagHttp.mapNotNull { it.ttfbMs }
                val tagThroughput = tagHttp.mapNotNull { it.throughputMbps }.filter { it > 0.0 }
                val mergedErrors = LinkedHashMap<String, Int>()
                list.forEach { sum ->
                    sum.httpErrorCounts.forEach { (k, v) ->
                        mergedErrors[k] = (mergedErrors[k] ?: 0) + v
                    }
                }
                ScenarioComparisonSummary(
                    scenarioTag = tag,
                    sessionCount = list.size,
                    avgTtfbMs = avgLong(tagTtfb),
                    avgThroughputMbps = if (tagThroughput.isNotEmpty()) round2(tagThroughput.average()) else null,
                    totalBufferingCount = list.sumOf { it.bufferingCount },
                    totalBufferingMs = list.sumOf { it.totalBufferingMs },
                    distinctHostnames = list.flatMap { it.distinctHostnames }.distinct(),
                    distinctResolvedIps = list.flatMap { it.distinctResolvedIps }.distinct(),
                    httpErrorCounts = mergedErrors,
                    qualitySwitchCount = list.sumOf { it.qualitySwitchCount },
                    qualitySwitchSuccessCount = list.sumOf { it.qualitySwitchSuccessCount }
                )
            }

        return DiagnosticsExportPayload(
            exportedAtIso = formatIso(System.currentTimeMillis()),
            scenarioComparison = scenarioComparison,
            sessionSummaries = sessionSummaries,
            sessions = sessionsCopy,
            httpEvents = httpCopy,
            playerEvents = playerCopy
        )
    }

    fun exportJson(): String = gson.toJson(buildExportPayload())

    fun exportCsv(): String {
        val payload = buildExportPayload()
        val sessionMap = payload.sessions.associateBy { it.sessionId }
        val sb = StringBuilder()
        sb.appendLine(
            "category,session_id,scenario_tag,timestamp_iso,network_type,connection_status,vpn_status,provider,server_host,resolved_ip,ip_family,dns_source,dns_ms,connect_ms,tls_ms,ttfb_ms,download_ms,bytes,throughput_mbps,http_status,request_or_event_type,resolution,bitrate_bps,buffer_level_sec,position_sec,buffering_duration_ms,bw_est_mbps,detail"
        )
        for (e in payload.httpEvents) {
            val tag = sessionMap[e.sessionId]?.scenarioTag ?: "none"
            sb.appendLine(
                listOf(
                    "HTTP",
                    e.sessionId,
                    tag,
                    e.timestampIso,
                    e.networkType,
                    e.connectionStatus,
                    e.vpnStatus,
                    e.provider,
                    e.serverHost,
                    e.resolvedIp ?: "",
                    e.ipFamily ?: "",
                    e.dnsSource ?: "",
                    e.dnsDurationMs?.toString() ?: "",
                    e.connectDurationMs?.toString() ?: "",
                    e.tlsDurationMs?.toString() ?: "",
                    e.ttfbMs?.toString() ?: "",
                    e.downloadDurationMs?.toString() ?: "",
                    e.bytesDownloaded.toString(),
                    e.throughputMbps?.toString() ?: "",
                    e.httpStatusCode?.toString() ?: "",
                    e.requestKind,
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    e.errorMessage ?: ""
                ).joinToString(",") { csvEscape(it) }
            )
        }
        for (e in payload.playerEvents) {
            val tag = sessionMap[e.sessionId]?.scenarioTag ?: "none"
            sb.appendLine(
                listOf(
                    "PLAYER",
                    e.sessionId,
                    tag,
                    e.timestampIso,
                    e.networkType,
                    e.connectionStatus,
                    e.vpnStatus,
                    e.provider,
                    e.serverHost,
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    e.httpStatusCode?.toString() ?: "",
                    e.eventType,
                    e.resolution ?: "",
                    e.bitrateBps?.toString() ?: "",
                    e.bufferLevelSec?.toString() ?: "",
                    e.positionSec?.toString() ?: "",
                    e.bufferingDurationMs?.toString() ?: "",
                    e.bandwidthEstimateMbps?.toString() ?: "",
                    e.detail ?: e.qualityLabel ?: ""
                ).joinToString(",") { csvEscape(it) }
            )
        }
        return sb.toString()
    }

    fun saveExportToCacheFile(context: Context, format: ExportFormat): File {
        val dir = File(context.cacheDir, "diagnostics").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(dir, "zenith_stream_diag_$stamp.${format.ext}")
        val content = if (format == ExportFormat.JSON) exportJson() else exportCsv()
        outFile.writeText(content, Charsets.UTF_8)
        return outFile
    }

    fun clearAll() {
        synchronized(lock) {
            sessions.clear()
            httpEvents.clear()
            playerEvents.clear()
            activeSessionId = null
        }
        appContext?.let { ctx ->
            ioExecutor.execute {
                runCatching { File(File(ctx.filesDir, "diagnostics"), STORE_FILENAME).delete() }
            }
        }
        publishSummary()
    }

    internal fun clearForTest() {
        synchronized(lock) {
            sessions.clear()
            httpEvents.clear()
            playerEvents.clear()
            activeSessionId = null
            lastDnsMetaByHost.clear()
        }
        isEnabled = true
        currentScenarioTag = TestScenarioTag.NONE
        currentManualVpnStatus = ManualVpnStatus.AUTO
        publishSummary()
    }

    /**
     * Extracts ONLY the lowercase hostname from a URL, stripping scheme credentials, paths, and query tokens.
     */
    fun extractSafeHost(rawUrl: String?): String {
        if (rawUrl.isNullOrBlank()) return "unknown"
        return try {
            val uri = URI(rawUrl.trim())
            uri.host?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: "unknown"
        } catch (_: Exception) {
            "unknown"
        }
    }

    /**
     * Redacts any URLs, query tokens, cookies, or bearer credentials from diagnostic strings.
     */
    fun sanitizeText(raw: String): String {
        var scrubbed = raw
        scrubbed = Regex("""https?://([^\s/?#]+)[^\s]*""", RegexOption.IGNORE_CASE).replace(scrubbed) { match ->
            "https://${match.groupValues[1]}/[redacted]"
        }
        scrubbed = Regex(
            """(?i)\b(token|sig|signature|auth|authorization|cookie|password|passwd|key|apikey|api_key|expires|hash)\s*[:=]\s*[^\s,&;]+"""
        ).replace(scrubbed) { match ->
            "${match.groupValues[1]}=[redacted]"
        }
        return scrubbed.take(400)
    }

    private fun sanitizeTitle(title: String): String {
        val cleaned = sanitizeText(title).trim()
        return cleaned.take(80).ifBlank { "Stream" }
    }

    fun captureNetworkSnapshot(): NetworkSnapshot {
        val ctx = appContext ?: return NetworkSnapshot(
            networkType = "UNKNOWN",
            connectionStatus = "UNKNOWN",
            detectedVpnActive = false,
            isValidated = false,
            isMetered = false
        )
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return NetworkSnapshot("UNKNOWN", "UNKNOWN", false, false, false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val active = cm.activeNetwork
                val caps = active?.let { cm.getNetworkCapabilities(it) }
                if (caps == null) {
                    return NetworkSnapshot("NONE", "DISCONNECTED", false, false, false)
                }
                val hasVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                val type = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && hasVpn -> "WIFI+VPN"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && hasVpn -> "CELLULAR+VPN"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                    hasVpn -> "VPN"
                    else -> "OTHER"
                }
                val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                val status = when {
                    validated -> "CONNECTED"
                    hasInternet -> "CONNECTED_UNVALIDATED"
                    else -> "LIMITED"
                }
                NetworkSnapshot(type, status, hasVpn, validated, metered)
            } else {
                @Suppress("DEPRECATION")
                val info = cm.activeNetworkInfo
                if (info == null || !info.isConnected) {
                    NetworkSnapshot("NONE", "DISCONNECTED", false, false, false)
                } else {
                    @Suppress("DEPRECATION")
                    NetworkSnapshot(info.typeName ?: "OTHER", "CONNECTED", false, true, false)
                }
            }
        } catch (_: Exception) {
            NetworkSnapshot("UNKNOWN", "UNKNOWN", false, false, false)
        }
    }

    private fun effectiveVpnLabel(detectedVpn: Boolean): String = when (currentManualVpnStatus) {
        ManualVpnStatus.VPN_ON -> if (detectedVpn) "VPN_ON (Manual+Detected)" else "VPN_ON (Manual)"
        ManualVpnStatus.VPN_OFF -> if (detectedVpn) "VPN_OFF (ManualOverride)" else "VPN_OFF (Manual)"
        ManualVpnStatus.AUTO -> if (detectedVpn) "VPN_ON (Detected)" else "VPN_OFF (Detected)"
    }

    private fun publishSummary(
        lastMbps: Double? = null,
        lastTtfb: Long? = null,
        lastIp: String? = null
    ) {
        val prev = _uiSummary.value
        val (sCount, hCount, pCount, host) = synchronized(lock) {
            val activeHost = activeSessionId?.let { id -> sessions.firstOrNull { it.sessionId == id }?.serverHost }
            Quad(sessions.size, httpEvents.size, playerEvents.size, activeHost)
        }
        _uiSummary.value = UiSummary(
            enabled = isEnabled,
            scenarioTag = currentScenarioTag,
            manualVpnStatus = currentManualVpnStatus,
            sessionCount = sCount,
            httpEventCount = hCount,
            playerEventCount = pCount,
            activeSessionHost = host,
            lastThroughputMbps = lastMbps ?: prev.lastThroughputMbps,
            lastTtfbMs = lastTtfb ?: prev.lastTtfbMs,
            lastResolvedIp = lastIp ?: prev.lastResolvedIp
        )
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private fun schedulePersist() {
        val ctx = appContext ?: return
        ioExecutor.execute {
            try {
                val snapshot = synchronized(lock) {
                    PersistedStore(
                        sessions = sessions.toList(),
                        httpEvents = httpEvents.toList(),
                        playerEvents = playerEvents.toList()
                    )
                }
                val dir = File(ctx.filesDir, "diagnostics").apply { mkdirs() }
                val tmp = File(dir, "$STORE_FILENAME.tmp")
                val target = File(dir, STORE_FILENAME)
                tmp.writeText(gson.toJson(snapshot), Charsets.UTF_8)
                tmp.renameTo(target)
            } catch (e: Exception) {
                Log.w(TAG, "Failed persisting diagnostics store: ${e.message}")
            }
        }
    }

    private fun loadFromDiskSync(ctx: Context) {
        try {
            val file = File(File(ctx.filesDir, "diagnostics"), STORE_FILENAME)
            if (!file.isFile || file.length() == 0L) return
            val root = JsonParser.parseString(file.readText(Charsets.UTF_8)).asJsonObject
            val loaded = gson.fromJson(root, PersistedStore::class.java) ?: return
            synchronized(lock) {
                sessions.clear()
                loaded.sessions.takeLast(MAX_SESSIONS).forEach { sessions.addLast(it) }
                httpEvents.clear()
                loaded.httpEvents.takeLast(MAX_HTTP_EVENTS).forEach { httpEvents.addLast(it) }
                playerEvents.clear()
                loaded.playerEvents.takeLast(MAX_PLAYER_EVENTS).forEach { playerEvents.addLast(it) }
                val maxId = maxOf(
                    httpEvents.maxOfOrNull { it.id } ?: 0L,
                    playerEvents.maxOfOrNull { it.id } ?: 0L
                )
                eventIdSeq.set(maxId + 1L)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Notice loading diagnostics store: ${e.message}")
        }
    }

    private data class PersistedStore(
        val sessions: List<DiagnosticSession> = emptyList(),
        val httpEvents: List<HttpMetricEvent> = emptyList(),
        val playerEvents: List<PlayerMetricEvent> = emptyList()
    )

    private fun formatIso(epochMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(epochMs))
    }

    private fun avgLong(values: List<Long>): Double? {
        if (values.isEmpty()) return null
        return round2(values.average())
    }

    private fun round2(value: Double): Double = kotlin.math.round(value * 100.0) / 100.0

    private fun csvEscape(raw: String): String {
        if (raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')) {
            return "\"${raw.replace("\"", "\"\"")}\""
        }
        return raw
    }
}
