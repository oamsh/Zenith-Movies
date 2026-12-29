# Diagnostics

## Overview
Captures privacy-sanitized streaming network and ExoPlayer telemetry across tagged test scenarios, aggregates per-session and per-scenario performance summaries, and exports diagnostics reports in JSON and CSV formats.

## Interface
- [StreamingDiagnostics.kt:StreamingDiagnostics]: Singleton telemetry store exposing `TestScenarioTag`, `ManualVpnStatus`, `ExportFormat`, `NetworkSnapshot`, `DiagnosticSession`, `HttpMetricEvent`, `PlayerMetricEvent`, `SessionComparisonSummary`, `ScenarioComparisonSummary`, `DiagnosticsExportPayload`, `UiSummary`, `DnsResolutionMeta`, `uiSummary`, `isEnabled`, `currentScenarioTag`, `currentManualVpnStatus`, `init(context)`, `setEnabled(enabled)`, `setScenarioTag(tag)`, `setManualVpnStatus(status)`, `recordDnsResolution(hostname, source, durationMs)`, `getLastDnsResolution(hostname)`, `startSession(...)`, `endActiveSession()`, `currentSessionId()`, `recordHttpMetric(...)`, `recordPlayerEvent(...)`, `buildExportPayload()`, `exportJson()`, `exportCsv()`, `saveExportToCacheFile(context, format)`, `clearAll()`, `extractSafeHost(rawUrl)`, `sanitizeText(raw)`, `captureNetworkSnapshot()`, and internal `clearForTest()`.
- [StreamingDiagnosticsOkHttp.kt:MediaTelemetryContext]: Attribution context (`sessionIdProvider`, `providerLabel`) attached to media streaming `OkHttpClient` instances.
- [StreamingDiagnosticsOkHttp.kt:StreamingDiagnosticsEventListenerFactory]: `EventListener.Factory` measuring per-call DNS, TCP connect, TLS handshake, TTFB, download duration, byte count, resolved IP/family, and HTTP status, forwarding metrics to `StreamingDiagnostics.recordHttpMetric`.
- Subdirectories: None.

## Invariants
- [StreamingDiagnostics.kt:StreamingDiagnostics.extractSafeHost] and [StreamingDiagnostics.kt:StreamingDiagnostics.sanitizeText] enforce privacy redaction: URLs are stripped to hostnames or `https://<host>/[redacted]`, sensitive key-value pairs (`token`, `sig`, `signature`, `auth`, `authorization`, `cookie`, `password`, `passwd`, `key`, `apikey`, `api_key`, `expires`, `hash`) are redacted, and sanitized strings are capped at 400 characters (titles at 80).
- [StreamingDiagnostics.kt:StreamingDiagnostics] bounds in-memory history under `lock` to `MAX_SESSIONS = 24`, `MAX_HTTP_EVENTS = 2500`, and `MAX_PLAYER_EVENTS = 2000`; `lastDnsMetaByHost` clears if it exceeds 512 entries and expires entries after 20,000 ms.
- [StreamingDiagnostics.kt:StreamingDiagnostics.startSession] closes any previously open session before opening the new one; when `isEnabled` is `false`, `recordHttpMetric` and `recordPlayerEvent` do not record events.
- [StreamingDiagnosticsOkHttp.kt:StreamingDiagnosticsEventListenerFactory] emits at most one metric per call (`recorded` flag) and records `canceled` calls only when `httpStatusCode >= 400`.

## Side Effects
- [StreamingDiagnostics.kt:StreamingDiagnostics.init], [StreamingDiagnostics.kt:StreamingDiagnostics.setEnabled], [StreamingDiagnostics.kt:StreamingDiagnostics.setScenarioTag], and [StreamingDiagnostics.kt:StreamingDiagnostics.setManualVpnStatus] read and write `SharedPreferences` (`"zenith_diagnostics_prefs"`).
- [StreamingDiagnostics.kt:StreamingDiagnostics.captureNetworkSnapshot] queries Android `ConnectivityManager` and `NetworkCapabilities`.
- [StreamingDiagnostics.kt:StreamingDiagnostics] persists `diagnostics_store_v1.json` atomically (`tmp` + `renameTo`) under `context.filesDir/diagnostics` via a single-threaded daemon `ExecutorService` (`"Zenith-Diagnostics-IO"`), deletes it in `clearAll()`, and writes exported `.json`/`.csv` files to `context.cacheDir/diagnostics` in `saveExportToCacheFile`.

## Verification
- Run: `./gradlew testDebugUnitTest`
