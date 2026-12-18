package com.oam.zenithmovies.data.update

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import com.oam.zenithmovies.BuildConfig
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigParseResult
import com.oam.zenithmovies.data.remoteconfig.RemoteUiConfig
import com.oam.zenithmovies.data.remoteconfig.RemoteUiConfigParser
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class OtaAndRemoteConfigTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class InMemorySharedPreferences : SharedPreferences {
        private val map = ConcurrentHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? =
            (map[key] as? String) ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (map[key] as? Boolean) ?: defValue

        override fun contains(key: String?): Boolean = key != null && map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = values?.toSet()
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = null
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearAll = true
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) map.clear()
                pending.forEach { (k, v) ->
                    if (v == null) map.remove(k) else map[k] = v
                }
            }
        }

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit
    }

    private inner class FakeAppContext(
        private val filesRoot: File
    ) : ContextWrapper(null) {
        private val prefsByName = ConcurrentHashMap<String, InMemorySharedPreferences>()

        override fun getApplicationContext(): Context = this
        override fun getPackageName(): String = "com.oam.zenithmovies"
        override fun getFilesDir(): File = filesRoot
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
            prefsByName.getOrPut(name ?: "default") { InMemorySharedPreferences() }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    // -------------------------------------------------------------------------
    // Manifest Validation Scenarios (Scenarios 2, 3, 4, 8)
    // -------------------------------------------------------------------------

    @Test
    fun parseAndValidateDetectsOptionalAndMandatoryUpdates() {
        val validSha = "a".repeat(64)
        val optionalJson = """
            {
              "versionCode": 2,
              "versionName": "1.0.1",
              "apkUrl": "https://github.com/oamsh/Zenith-Movies/releases/download/v1.0.1/ZenithMovies.apk",
              "sha256": "$validSha",
              "mandatory": false,
              "releaseNotes": "Bug fixes",
              "minimumSupportedVersion": 1
            }
        """.trimIndent()

        val optionalRes = UpdateManifestParser.parseAndValidate(optionalJson, installedVersionCode = 1)
        assertTrue(optionalRes is ManifestValidationResult.UpdateAvailable)
        assertFalse((optionalRes as ManifestValidationResult.UpdateAvailable).isMandatory)
        assertEquals(2, optionalRes.manifest.versionCode)

        // minimumSupportedVersion > installedVersionCode forces mandatory even when mandatory=false
        val forcedMinJson = optionalJson.replace("\"minimumSupportedVersion\": 1", "\"minimumSupportedVersion\": 2")
        val forcedRes = UpdateManifestParser.parseAndValidate(forcedMinJson, installedVersionCode = 1)
        assertTrue(forcedRes is ManifestValidationResult.UpdateAvailable)
        assertTrue((forcedRes as ManifestValidationResult.UpdateAvailable).isMandatory)

        // Same versionCode reports UpToDate (never downgrades or loops)
        val upToDateRes = UpdateManifestParser.parseAndValidate(optionalJson, installedVersionCode = 2)
        assertTrue(upToDateRes is ManifestValidationResult.UpToDate)
    }

    @Test
    fun parseAndValidateRejectsInsecureHttpUntrustedHostsBadChecksumAndMalformedJson() {
        val validSha = "b".repeat(64)
        val httpJson = """
            {
              "versionCode": 5,
              "versionName": "1.2.0",
              "apkUrl": "http://github.com/oamsh/Zenith-Movies/releases/download/v1.2.0/ZenithMovies.apk",
              "sha256": "$validSha"
            }
        """.trimIndent()
        assertTrue(UpdateManifestParser.parseAndValidate(httpJson, 1) is ManifestValidationResult.Invalid)

        val untrustedHostJson = httpJson.replace("http://github.com", "https://evil-mirror.example.com")
        assertTrue(UpdateManifestParser.parseAndValidate(untrustedHostJson, 1) is ManifestValidationResult.Invalid)

        val shortShaJson = """
            {
              "versionCode": 5,
              "versionName": "1.2.0",
              "apkUrl": "https://github.com/oamsh/Zenith-Movies/releases/download/v1.2.0/ZenithMovies.apk",
              "sha256": "deadbeef"
            }
        """.trimIndent()
        assertTrue(UpdateManifestParser.parseAndValidate(shortShaJson, 1) is ManifestValidationResult.Invalid)

        assertTrue(UpdateManifestParser.parseAndValidate("{broken json", 1) is ManifestValidationResult.Invalid)
    }

    // -------------------------------------------------------------------------
    // Security Verification Scenarios (Scenarios 7, 10, 11)
    // -------------------------------------------------------------------------

    @Test
    fun apkSecurityVerifierChecksSha256PackageIdentityDowngradeAndSigning() {
        val ctx = FakeAppContext(tempFolder.newFolder("files"))
        val fakeApk = tempFolder.newFile("ZenithMovies-v2.apk")
        val payload = "zenith-signed-apk-bytes-v2".toByteArray()
        fakeApk.writeBytes(payload)
        val expectedSha = sha256Hex(payload)
        val certDigest = "11".repeat(32)

        val matchingInspector = object : ApkSecurityVerifier.ArchiveInspector {
            override fun inspectArchive(apkFile: File) = ApkSecurityVerifier.ApkPackageInspection(
                packageName = "com.oam.zenithmovies",
                versionCode = 2L,
                signingCertSha256Digests = setOf(certDigest)
            )

            override fun getInstalledPackageInspection(packageName: String) = ApkSecurityVerifier.ApkPackageInspection(
                packageName = "com.oam.zenithmovies",
                versionCode = 1L,
                signingCertSha256Digests = setOf(certDigest)
            )
        }

        // Valid APK
        assertEquals(
            ApkSecurityVerifier.VerificationResult.Verified,
            ApkSecurityVerifier.verifyApkForInstall(
                context = ctx,
                apkFile = fakeApk,
                expectedPackageName = "com.oam.zenithmovies",
                expectedVersionCode = 2,
                installedVersionCode = 1,
                expectedSha256 = expectedSha,
                expectedCertSha256 = certDigest,
                inspector = matchingInspector
            )
        )

        // Scenario 7: Corrupted / tampered bytes
        assertTrue(
            ApkSecurityVerifier.verifyApkForInstall(
                context = ctx,
                apkFile = fakeApk,
                expectedPackageName = "com.oam.zenithmovies",
                expectedVersionCode = 2,
                installedVersionCode = 1,
                expectedSha256 = "f".repeat(64),
                inspector = matchingInspector
            ) is ApkSecurityVerifier.VerificationResult.InvalidChecksum
        )

        // Scenario 10: Wrong package ID
        val wrongPkgInspector = object : ApkSecurityVerifier.ArchiveInspector {
            override fun inspectArchive(apkFile: File) = ApkSecurityVerifier.ApkPackageInspection(
                packageName = "com.evil.clone",
                versionCode = 2L,
                signingCertSha256Digests = setOf(certDigest)
            )

            override fun getInstalledPackageInspection(packageName: String) =
                matchingInspector.getInstalledPackageInspection(packageName)
        }
        assertTrue(
            ApkSecurityVerifier.verifyApkForInstall(
                context = ctx,
                apkFile = fakeApk,
                expectedPackageName = "com.oam.zenithmovies",
                expectedVersionCode = 2,
                installedVersionCode = 1,
                expectedSha256 = expectedSha,
                inspector = wrongPkgInspector
            ) is ApkSecurityVerifier.VerificationResult.IncompatiblePackage
        )

        // Scenario 11: Signing certificate mismatch
        val mismatchedSignerInspector = object : ApkSecurityVerifier.ArchiveInspector {
            override fun inspectArchive(apkFile: File) = ApkSecurityVerifier.ApkPackageInspection(
                packageName = "com.oam.zenithmovies",
                versionCode = 2L,
                signingCertSha256Digests = setOf("22".repeat(32))
            )

            override fun getInstalledPackageInspection(packageName: String) =
                matchingInspector.getInstalledPackageInspection(packageName)
        }
        assertEquals(
            ApkSecurityVerifier.VerificationResult.SigningMismatch,
            ApkSecurityVerifier.verifyApkForInstall(
                context = ctx,
                apkFile = fakeApk,
                expectedPackageName = "com.oam.zenithmovies",
                expectedVersionCode = 2,
                installedVersionCode = 1,
                expectedSha256 = expectedSha,
                inspector = mismatchedSignerInspector
            )
        )
    }

    // -------------------------------------------------------------------------
    // End-to-End OtaUpdateManager Download + Range Resume + Offline Cache (Scenarios 5, 6, 9)
    // -------------------------------------------------------------------------

    @Test
    fun otaUpdateManagerSupportsInterruptedDownloadResumeAndCachesOffline() = runBlocking {
        val ctx = FakeAppContext(tempFolder.newFolder("ota_files"))
        val fullApkBytes = ByteArray(1024) { i -> (i % 251).toByte() }
        val apkSha = sha256Hex(fullApkBytes)
        val certDigest = "aa".repeat(32)
        val apkUrl = "https://github.com/oamsh/Zenith-Movies/releases/download/v1.1.0/ZenithMovies.apk"
        val manifestUrl = "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/update.json"

        val manifestJson = """
            {
              "versionCode": 2,
              "versionName": "1.1.0",
              "apkUrl": "$apkUrl",
              "sha256": "$apkSha",
              "mandatory": true,
              "releaseNotes": "Security update",
              "minimumSupportedVersion": 2
            }
        """.trimIndent()

        val apkAttempts = AtomicInteger(0)
        val seenRangeHeader = mutableListOf<String?>()
        var failManifestRequests = false

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.toString()) {
                    manifestUrl -> {
                        if (failManifestRequests) {
                            throw IOException("Simulated offline network")
                        }
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(manifestJson.toResponseBody("application/json".toMediaType()))
                            .build()
                    }

                    apkUrl -> {
                        val attempt = apkAttempts.incrementAndGet()
                        val rangeHeader = req.header("Range")
                        seenRangeHeader.add(rangeHeader)
                        if (attempt == 1) {
                            // First attempt fails halfway before finishing (simulated interruption after first chunk? No, test resuming pre-existing .part!)
                            throw IOException("Simulated mid-stream drop")
                        }
                        if (rangeHeader == "bytes=256-") {
                            val remaining = fullApkBytes.copyOfRange(256, fullApkBytes.size)
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(206)
                                .message("Partial Content")
                                .header("Content-Range", "bytes 256-${fullApkBytes.size - 1}/${fullApkBytes.size}")
                                .body(remaining.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                                .build()
                        } else {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body(fullApkBytes.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                                .build()
                        }
                    }

                    else -> error("Unexpected URL in test: ${req.url}")
                }
            }
            .build()

        val inspector = object : ApkSecurityVerifier.ArchiveInspector {
            override fun inspectArchive(apkFile: File) = ApkSecurityVerifier.ApkPackageInspection(
                packageName = "com.oam.zenithmovies",
                versionCode = 2L,
                signingCertSha256Digests = setOf(certDigest)
            )

            override fun getInstalledPackageInspection(packageName: String) = ApkSecurityVerifier.ApkPackageInspection(
                packageName = "com.oam.zenithmovies",
                versionCode = 1L,
                signingCertSha256Digests = setOf(certDigest)
            )
        }

        val manager = OtaUpdateManager.createForTest(ctx, mockClient, manifestUrl, inspector)

        // Online check discovers mandatory update
        val res = manager.checkForUpdates(force = true, silent = false, installedVersionCode = 1, installedVersionName = "1.0")
        assertTrue(res is ManifestValidationResult.UpdateAvailable)
        assertTrue((res as ManifestValidationResult.UpdateAvailable).isMandatory)
        assertTrue(manager.uiState.value is OtaUiState.Available)

        // Seed interrupted .part file of 256 bytes before starting download to exercise HTTP Range resume deterministically
        val updatesDir = File(ctx.filesDir, "ota_updates").apply { mkdirs() }
        File(updatesDir, "ZenithMovies-v2.apk.part").writeBytes(fullApkBytes.copyOfRange(0, 256))

        manager.startDownload(res.manifest, res.isMandatory, installedVersionCode = 1)
        manager.awaitDownloadForTest()

        assertEquals("bytes=256-", seenRangeHeader.firstOrNull())
        val finalState = manager.uiState.value
        assertTrue("Expected ReadyToInstall, got $finalState", finalState is OtaUiState.ReadyToInstall)
        val verifiedApk = (finalState as OtaUiState.ReadyToInstall).apkFile
        assertTrue(verifiedApk.isFile)
        assertEquals(apkSha, sha256Hex(verifiedApk.readBytes()))

        // Offline check preserves previously cached mandatory manifest without crashing
        failManifestRequests = true
        val offlineRes = manager.checkForUpdates(force = true, silent = true, installedVersionCode = 1, installedVersionName = "1.0")
        assertTrue(offlineRes is ManifestValidationResult.UpdateAvailable)
        assertTrue(manager.uiState.value is OtaUiState.ReadyToInstall)
    }

    // -------------------------------------------------------------------------
    // Remote Configuration Scenarios (Scenarios 14, 15)
    // -------------------------------------------------------------------------

    @Test
    fun remoteUiConfigParserAndManagerApplyValidConfigAndRejectMalformedSafely() = runBlocking {
        val ctx = FakeAppContext(tempFolder.newFolder("rc_files"))
        val rcUrl = "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/remote-config.json"

        val validConfigJson = """
            {
              "schemaVersion": 1,
              "configVersion": 4,
              "minAppVersionCode": 1,
              "maxAppVersionCode": 50,
              "theme": {
                "accentColorHex": "#00E5FF",
                "secondaryAccentHex": "not-a-color"
              },
              "sectionOrder": ["hero", "popular", "trending", "war_classics"],
              "visibleSections": {
                "popular": true,
                "genre_27": false
              },
              "categoryTitles": {
                "popular": "Top Picks Tonight"
              },
              "uiLabels": {
                "search_hint": "Search catalog..."
              },
              "promoBanner": {
                "enabled": true,
                "title": "Weekend Marathon",
                "message": "Watch top sci-fi classics in 4K.",
                "ctaLabel": "Open",
                "tmdbId": 157336,
                "isTv": false,
                "accentHex": "#FF9800"
              },
              "featuredBanners": [
                {
                  "id": 157336,
                  "title": "Interstellar",
                  "overview": "Space odyssey",
                  "backdropUrl": "https://image.tmdb.org/t/p/w1280/abc.jpg",
                  "isTv": false
                },
                {
                  "id": 99,
                  "title": "Insecure",
                  "backdropUrl": "http://insecure.example.com/bad.jpg"
                }
              ],
              "replaceHeroWithRemoteBanners": true,
              "customCategories": [
                {
                  "id": "war_classics",
                  "title": "War Classics",
                  "genreId": 10752
                }
              ],
              "features": {
                "enableMovieBoxFallback": false,
                "enableVidLinkFallback": true,
                "enableVidFastFallback": false,
                "showDownloadsTab": false,
                "showTop10Badges": false,
                "showHeroPlayButton": false,
                "showSearchBar": false
              }
            }
        """.trimIndent()

        var responseCode = 200
        var responseBody = validConfigJson
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(responseCode)
                    .message("OK")
                    .body(responseBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val rcManager = RemoteConfigManager.createForTest(ctx, client, rcUrl, installedVersionCode = 1)
        val applied = rcManager.fetchAndApply(force = true)

        assertEquals(4, applied.configVersion)
        assertEquals(Color(0xFF00E5FF), applied.resolvedAccentColor())
        assertEquals("#FF4B5C", applied.secondaryAccentHex) // invalid hex rejected safely
        assertEquals(listOf("hero", "popular", "trending", "war_classics"), applied.sectionOrder)
        assertFalse(applied.isSectionVisible("genre_27"))
        assertEquals("Top Picks Tonight", applied.categoryTitle("popular", "Popular"))
        assertEquals("Search catalog...", applied.label("search_hint", "fallback"))
        assertTrue(applied.promoBanner.enabled)
        assertEquals(1, applied.featuredBanners.size) // http:// banner dropped cleanly
        assertEquals(1, applied.customCategories.size)
        assertTrue(applied.replaceHeroWithRemoteBanners)
        assertFalse(applied.features.enableMovieBoxFallback)
        assertTrue(applied.features.enableVidLinkFallback)
        assertFalse(applied.features.enableVidFastFallback)
        assertFalse(applied.features.showDownloadsTab)

        // Scenario 15: Malformed remote config later must NOT overwrite cached valid config
        responseBody = "{invalid json"
        val afterMalformed = rcManager.fetchAndApply(force = true)
        assertEquals(4, afterMalformed.configVersion)

        // Unsupported schemaVersion & out-of-range app version rejected cleanly
        val badSchema = RemoteUiConfigParser.parseAndValidate("""{"schemaVersion":99}""", 1)
        assertTrue(badSchema is RemoteConfigParseResult.Invalid)
        val outOfRange = RemoteUiConfigParser.parseAndValidate("""{"schemaVersion":1,"minAppVersionCode":5}""", 2)
        assertTrue(outOfRange is RemoteConfigParseResult.Invalid)
    }

    @Test
    fun detectsUpdateFrom101Build2To102Build3AndHandlesDiagnosticErrors() = runBlocking {
        assertEquals(
            "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/update.json",
            BuildConfig.OTA_MANIFEST_URL
        )
        assertEquals(
            "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/remote-config.json",
            BuildConfig.REMOTE_CONFIG_URL
        )

        val ctx = FakeAppContext(tempFolder.newFolder("diag_files"))
        val manifestUrl = BuildConfig.OTA_MANIFEST_URL
        val v102Json = """
            {
              "versionCode": 3,
              "versionName": "1.0.2",
              "apkUrl": "https://github.com/oamsh/Zenith-Movies/releases/download/v1.0.2/ZenithMovies.apk",
              "sha256": "B57C17EF40E243F25D668298A7375FC71C6558A0888A93D435A5414DB0C0F976",
              "mandatory": false,
              "releaseNotes": "Zenith Movies v1.0.2 - UI improvements and bug fixes.",
              "minimumSupportedVersion": 1
            }
        """.trimIndent()

        // Malformed field types must return Invalid rather than throwing NumberFormatException
        val nonNumericCode = v102Json.replace("\"versionCode\": 3", "\"versionCode\": \"three\"")
        assertTrue(UpdateManifestParser.parseAndValidate(nonNumericCode, 2) is ManifestValidationResult.Invalid)
        val badMinVer = v102Json.replace("\"minimumSupportedVersion\": 1", "\"minimumSupportedVersion\": \"one\"")
        assertTrue(UpdateManifestParser.parseAndValidate(badMinVer, 2) is ManifestValidationResult.Invalid)

        var mode = "ok"
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (mode) {
                    "404" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("404: Not Found".toResponseBody("text/plain".toMediaType()))
                        .build()

                    "403" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Forbidden")
                        .body("Rate limit".toResponseBody("text/plain".toMediaType()))
                        .build()

                    "timeout" -> throw SocketTimeoutException("timeout")
                    "dns" -> throw UnknownHostException("raw.githubusercontent.com")
                    else -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(v102Json.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
            .build()

        val manager = OtaUpdateManager.createForTest(ctx, client, manifestUrl)

        // Exact user scenario: installed 1.0.1 (build 2) -> available 1.0.2 (build 3)
        val detected = manager.checkForUpdates(
            force = true,
            silent = false,
            installedVersionCode = 2,
            installedVersionName = "1.0.1"
        )
        assertTrue(detected is ManifestValidationResult.UpdateAvailable)
        val update = detected as ManifestValidationResult.UpdateAvailable
        assertEquals(3, update.manifest.versionCode)
        assertEquals("1.0.2", update.manifest.versionName)
        assertFalse(update.isMandatory)
        assertEquals(
            "b57c17ef40e243f25d668298a7375fc71c6558a0888a93d435a5414db0c0f976",
            update.manifest.sha256
        )
        assertTrue(manager.uiState.value is OtaUiState.Available)

        // Diagnostic error scenarios without cached higher-version manifest
        val errCtx = FakeAppContext(tempFolder.newFolder("diag_err_files"))
        val errMgr = OtaUpdateManager.createForTest(errCtx, client, manifestUrl)

        mode = "404"
        errMgr.checkForUpdates(force = true, silent = false, installedVersionCode = 2, installedVersionName = "1.0.1")
        val err404 = errMgr.uiState.value as? OtaUiState.Error
        assertNotNull(err404)
        assertTrue(err404!!.message.contains("404"))
        assertFalse(err404.canRetry)

        mode = "403"
        errMgr.checkForUpdates(force = true, silent = false, installedVersionCode = 2, installedVersionName = "1.0.1")
        val err403 = errMgr.uiState.value as? OtaUiState.Error
        assertNotNull(err403)
        assertTrue(err403!!.message.contains("403"))

        mode = "timeout"
        errMgr.checkForUpdates(force = true, silent = false, installedVersionCode = 2, installedVersionName = "1.0.1")
        val errTimeout = errMgr.uiState.value as? OtaUiState.Error
        assertNotNull(errTimeout)
        assertTrue(errTimeout!!.message.contains("timed out"))
        assertTrue(errTimeout.canRetry)

        mode = "dns"
        errMgr.checkForUpdates(force = true, silent = false, installedVersionCode = 2, installedVersionName = "1.0.1")
        val errDns = errMgr.uiState.value as? OtaUiState.Error
        assertNotNull(errDns)
        assertTrue(errDns!!.message.contains("DNS resolution failed"))
        assertTrue(errDns.canRetry)
    }

    @Test
    fun checkedInManifestAndRemoteConfigTemplatesAreValid() {
        val candidates = listOf(File("."), File("..")).distinct()
        val updateFile = candidates.map { File(it, "update.json") }.firstOrNull { it.isFile }
        val rcFile = candidates.map { File(it, "remote-config.json") }.firstOrNull { it.isFile }

        assertNotNull("Root update.json template should exist", updateFile)
        assertNotNull("Root remote-config.json template should exist", rcFile)

        val manifestRes = UpdateManifestParser.parseAndValidate(
            updateFile!!.readText(),
            installedVersionCode = BuildConfig.VERSION_CODE
        )
        assertTrue(
            "Root update.json should parse cleanly: $manifestRes",
            manifestRes is ManifestValidationResult.UpToDate || manifestRes is ManifestValidationResult.UpdateAvailable
        )

        val rcRes = RemoteUiConfigParser.parseAndValidate(
            rcFile!!.readText(),
            installedVersionCode = BuildConfig.VERSION_CODE
        )
        assertTrue("Root remote-config.json should parse cleanly: $rcRes", rcRes is RemoteConfigParseResult.Valid)
    }

    @Test
    fun remoteServerConfigPropagatesToDefaultAndOttProvidersWithoutOta() = runBlocking {
        val ctx = FakeAppContext(tempFolder.newFolder("remote_servers_files"))
        val rcUrl = BuildConfig.REMOTE_CONFIG_URL
        val remoteJson = """
            {
              "schemaVersion": 1,
              "configVersion": 9,
              "minAppVersionCode": 1,
              "servers": {
                "defaultMode": {
                  "providerUrls": {
                    "Vega": "https://vega.updated.example/",
                    "moviebox": "https://mb.updated.example",
                    "insecure": "http://insecure.example"
                  },
                  "vegaMirrors": ["https://mirror1.updated.example/", "http://bad.example"],
                  "driveMirrors": ["https://drive1.updated.example"],
                  "vidFastAllowedHosts": ["https://vidfast.new.example/path"],
                  "disabledProviders": ["vidlink"]
                },
                "ottMode": {
                  "baseUrlOverride": "https://net99.example/",
                  "forceBaseUrlOverride": true,
                  "defaultBaseUrlFallback": "https://fallback.example",
                  "discoveryDomains": ["https://disc1.example/"],
                  "userAgent": "CustomOTTAgent/2.0",
                  "extNameCookie": "ext_name=customhash123",
                  "disabledProviders": ["disneyMirror"]
                }
              }
            }
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(remoteJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        try {
            val mgr = RemoteConfigManager.createForTest(ctx, client, rcUrl, installedVersionCode = 1)
            val cfg = mgr.fetchAndApply(force = true)

            assertEquals(9, cfg.configVersion)
            assertEquals("https://vega.updated.example", cfg.servers.defaultMode.providerUrls["Vega"])
            assertFalse(cfg.servers.defaultMode.providerUrls.containsKey("insecure"))
            assertEquals(listOf("https://mirror1.updated.example"), cfg.servers.defaultMode.vegaMirrors)
            assertEquals(listOf("vidfast.new.example"), cfg.servers.defaultMode.vidFastAllowedHosts)
            assertTrue(com.oam.zenithmovies.data.provider.ProviderCloudSupport.isProviderDisabledRemotely("vidlink"))
            assertEquals(
                "https://vega.updated.example",
                com.oam.zenithmovies.data.provider.ProviderCloudSupport.getDynamicUrl("Vega", "https://fallback")
            )
            assertEquals(
                "https://mb.updated.example",
                com.oam.zenithmovies.data.provider.ProviderCloudSupport.getDynamicUrl("moviebox", "https://fallback")
            )

            assertEquals("https://net99.example", com.oam.zenithmovies.data.provider.OttMirrorClient.getBaseUrl())
            assertTrue(com.oam.zenithmovies.data.provider.OttMirrorClient.isProviderDisabledRemotely("disneyMirror"))
            assertFalse(com.oam.zenithmovies.data.provider.OttMirrorClient.isProviderDisabledRemotely("netflixMirror"))
        } finally {
            com.oam.zenithmovies.data.provider.ProviderCloudSupport.resetForTest()
            com.oam.zenithmovies.data.provider.OttMirrorClient.resetForTest()
        }
    }
}
