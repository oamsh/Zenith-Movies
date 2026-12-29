# Core Network Layer (`com.oam.zenithmovies.core.network`)

## Overview
Resilient networking, anti-censorship DNS-over-HTTPS (with NAT64 synthesis and parallel TCP reachability ranking), persistent WAF/WebView cookie synchronization, host rate-limit/denial cooldown tracking, and Cloudflare challenge resolution shared across API clients, scrapers, WebViews, and ExoPlayer.

## Interface
- `[AntiCensorshipDns.kt:AntiCensorshipDns]` — `okhttp3.Dns` implementation and manager exposing `DnsProvider` (`CLOUDFLARE`, `GOOGLE`, `ADGUARD`, `SYSTEM`), `DnsSpeedResult`, `dualStackIpv6FirstDns`, `activeProvider`, `measureAllProvidersSpeed`, `setDnsProvider`, `clearCache`, `invalidateHost`, `initFromPreferences`, `saveDnsProvider`, `lookup`, and `lookupDualStack`.
- `[Nat64Dns.kt:Nat64Dns]` — Internal RFC 7050 NAT64 prefix discovery/synthesis (`discover`, `order`, `networkAddresses`) and SSRF/non-public IP filter (`isBlockedExternalAddress`).
- `[CookieSyncManager.kt:CookieSyncManager]` — SharedPreferences + Android `CookieManager` + OkHttp `CookieJar` synchronizer (`StoredHostCookie`, `initialize`, `attachToWebView`, `flush`, `storeWafCookies`, `getCookie`, `mergeCookieHeaders`, `setCookie`, `removeHostCookie`, `clearAll`, `okHttpCookieJar`).
- `[NetworkClient.kt:NetworkClient]` — Shared OkHttp client factory exposing `connectionPool`, `ipv4PreferringDns`, `defaultOkHttpClient`, `buildBaseClient`, `evictConnections`, and `createMediaOkHttpClient`.
- `[RemoteSourceFailures.kt:RemoteSourceFailures]` — Internal HTTP `403`/`429` and unreachable-host cooldown tracker (`Denied`, `STATUS_UNREACHABLE`, `record`, `recordHostUnreachable`, `isHostUnreachable`, `check`, `isConnectFailure`, `isDeniedError`, `clearUrl`, `clearUnreachableHosts`).
- `[UserAgent.kt:UserAgent]` — Shared `MODERN_MOBILE_CHROME` User-Agent constant.
- `[WafResolver.kt:WafResolver]` — Coroutine-based WAF challenge queue/coalescer (`WafChallenge`, `WafResult`, `activeChallenge`, `resolve`, `completeChallenge`, `cancelChallenge`).

## Invariants
- `[AntiCensorshipDns.kt:AntiCensorshipDns]` — `localhost` and `*.local` always bypass DoH via `Dns.SYSTEM`; DoH responses filter out private/loopback/CGNAT/ULA addresses via `Nat64Dns.isBlockedExternalAddress`, clamp cached TTLs to `[60_000L, 3_600_000L]` ms (`MAX_CACHE_ENTRIES = 512`), rank multi-IP candidates by parallel port-443 TCP reachability (preferring native addresses over NAT64 when reachable), and fall back to `HARDCODED_FALLBACKS` only for `api.themoviedb.org`, `image.tmdb.org`, and `tmdb-image-prod.b-cdn.net`.
- `[Nat64Dns.kt:Nat64Dns]` — `isBlockedExternalAddress` rejects unspecified, loopback, link-local, site-local, multicast, RFC 1918 (`10/8`, `172.16/12`, `192.168/16`), CGNAT (`100.64/10`), `0/8`, `169.254/16`, and IPv6 ULA (`fc00::/7`).
- `[NetworkClient.kt:NetworkClient]` — Injects `UserAgent.MODERN_MOBILE_CHROME` when `User-Agent` is absent; `createMediaOkHttpClient` switches to `Dns.SYSTEM` when `useSystemDns = true`, switches to `ipv4PreferringDns` + `CookieJar.NO_COOKIES` when explicit session cookies (`preferIpv4Dns`, `t_hash_t=`, or `hd=on`) are present, or uses `dualStackIpv6FirstDns` when `preferDualStackIpv6 = true`.
- `[CookieSyncManager.kt:CookieSyncManager]` — Persisted cookies expire after their stored `expiresAtMs` (default `DEFAULT_SESSION_TTL_MS = 12h`); `mergeCookieHeaders` merges jar cookies with caller-supplied cookies such that caller cookies override on name clashes.
- `[RemoteSourceFailures.kt:RemoteSourceFailures]` — Bounded to `MAX_ENTRIES = 128`; tracks `429` per host (default `30s`, minimum `1s`), `403` per URL (`15s`), and `STATUS_UNREACHABLE` per host (`5m`), throwing `Denied` in `check` until expiration.
- `[WafResolver.kt:WafResolver]` — Coalesces concurrent `resolve` calls sharing `"$host:$waitForCookie"` onto a single queued `WafChallenge`, queues distinct keys FIFO, cleans up cancelled waiters, and enforces a `DISMISS_COOLDOWN_MS` (`60_000L` ms) cooldown after `cancelChallenge`.

## Side Effects
- `[AntiCensorshipDns.kt:AntiCensorshipDns]` — Issues HTTPS DoH requests (`1.1.1.1`, `1.0.0.1`, `8.8.8.8`, `94.140.14.14`), opens TCP probe sockets to port 443, reads/writes `SharedPreferences` (`"zenith_dns_prefs"`), logs to Android `Log`, and reports metrics to `StreamingDiagnostics.recordDnsResolution`.
- `[Nat64Dns.kt:Nat64Dns]` — Resolves `"ipv4only.arpa"` on a background daemon thread (`Zenith-NAT64-discovery`) to refresh NAT64 prefixes.
- `[CookieSyncManager.kt:CookieSyncManager]` — Reads/writes `SharedPreferences` (`"zenith_waf_cookie_jar_v1"`) and mutates Android `android.webkit.CookieManager` storage.
- `[NetworkClient.kt:NetworkClient]` — Maintains/evicts a shared `ConnectionPool` and executes HTTP requests via OkHttp.
- `[WafResolver.kt:WafResolver]` — Updates `_activeChallenge` `StateFlow` and stores resolved cookies in `CookieSyncManager`.

## Verification
- Run: `./gradlew testDebugUnitTest`
