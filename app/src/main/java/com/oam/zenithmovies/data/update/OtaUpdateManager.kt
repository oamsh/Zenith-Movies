package com.oam.zenithmovies.data.update

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.google.gson.Gson
import com.oam.zenithmovies.BuildConfig
import com.oam.zenithmovies.core.network.NetworkClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * Production OTA update manager for Zenith Movies.
 *
 * Responsibilities:
 * - Periodically/startup check HTTPS `update.json` without blocking UI thread.
 * - Validate update metadata cleanly (`versionCode`, HTTPS URL, SHA-256 checksum).
 * - Support resumable APK download via HTTP `Range` into internal `filesDir/ota_updates/`.
 * - Verify SHA-256 digest, package identity, version monotonicity, and signing certificate match.
 * - Hand off verified APK cleanly to Android's official system package installer.
 */
class OtaUpdateManager private constructor(
    context: Context,
    private val httpClient: OkHttpClient = defaultOtaClient(),
    private val manifestUrlProvider: () -> String = { BuildConfig.OTA_MANIFEST_URL },
    private val archiveInspectorOverride: ApkSecurityVerifier.ArchiveInspector? = null
) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checkMutex = Mutex()

    private val _uiState = MutableStateFlow<OtaUiState>(OtaUiState.Idle)
    val uiState: StateFlow<OtaUiState> = _uiState.asStateFlow()

    private val _autoCheckEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_CHECK_ENABLED, true))
    val autoCheckEnabled: StateFlow<Boolean> = _autoCheckEnabled.asStateFlow()

    @Volatile
    private var downloadJob: Job? = null

    @Volatile
    private var dismissedVersionInSession: Int = -1

    fun setAutoCheckEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK_ENABLED, enabled).apply()
        _autoCheckEnabled.value = enabled
    }

    fun getLastCheckedAtMs(): Long = prefs.getLong(KEY_LAST_CHECK_AT_MS, 0L)

    fun getCachedManifest(): UpdateManifest? {
        val json = prefs.getString(KEY_CACHED_MANIFEST_JSON, null) ?: return null
        return runCatching { gson.fromJson(json, UpdateManifest::class.java) }.getOrNull()
    }

    /**
     * Checks `update.json` asynchronously.
     *
     * @param force Bypass cooldown (used when user taps "Check for Updates" in Settings).
     * @param silent Suppress updating UI state for `UpToDate` / transient network errors (startup/background).
     */
    suspend fun checkForUpdates(
        force: Boolean = false,
        silent: Boolean = false,
        installedVersionCode: Int = BuildConfig.VERSION_CODE,
        installedVersionName: String = BuildConfig.VERSION_NAME,
        allowCachedFallbackOnError: Boolean = true
    ): ManifestValidationResult? = withContext(Dispatchers.IO) {
        if (!force && !autoCheckEnabled.value) return@withContext null

        val currentState = _uiState.value
        if (currentState is OtaUiState.Downloading || currentState is OtaUiState.Verifying) {
            return@withContext null
        }

        val now = System.currentTimeMillis()
        val lastCheck = getLastCheckedAtMs()
        if (!force && (now - lastCheck) < CHECK_COOLDOWN_MS) {
            val cached = getCachedManifest()
            if (cached != null && cached.versionCode > installedVersionCode && cached.versionCode != dismissedVersionInSession) {
                val isMandatory = cached.mandatory || installedVersionCode < cached.minimumSupportedVersion
                emitCachedOrReadyState(cached, isMandatory, installedVersionCode)
                return@withContext ManifestValidationResult.UpdateAvailable(cached, isMandatory)
            }
            return@withContext null
        }

        checkMutex.withLock {
            if (!silent) {
                _uiState.value = OtaUiState.Checking
            }

            val targetUrl = manifestUrlProvider().trim()
            if (!UpdateManifestParser.isValidHttpsUrl(targetUrl)) {
                val msg = "Update endpoint must use HTTPS."
                if (!silent) _uiState.value = OtaUiState.Error(msg, canRetry = false)
                return@withLock ManifestValidationResult.Invalid(msg)
            }

            val rawJson = when (val fetchResult = fetchManifestWithRetry(targetUrl)) {
                is ManifestFetchOutcome.Success -> fetchResult.body
                is ManifestFetchOutcome.Failure -> {
                    // Offline fallback: evaluate cached manifest for mandatory enforcement or surface exact diagnostic error
                    if (allowCachedFallbackOnError) {
                        val cached = getCachedManifest()
                        if (cached != null && cached.versionCode > installedVersionCode) {
                            val isMandatory = cached.mandatory || installedVersionCode < cached.minimumSupportedVersion
                            if (!silent || isMandatory) {
                                emitCachedOrReadyState(cached, isMandatory, installedVersionCode)
                            }
                            return@withLock ManifestValidationResult.UpdateAvailable(cached, isMandatory)
                        }
                    }
                    if (!silent) {
                        _uiState.value = OtaUiState.Error(
                            message = fetchResult.userMessage,
                            canRetry = fetchResult.canRetry
                        )
                    }
                    return@withLock null
                }
            }

            prefs.edit().putLong(KEY_LAST_CHECK_AT_MS, System.currentTimeMillis()).apply()

            return@withLock when (val validation = UpdateManifestParser.parseAndValidate(
                rawJson = rawJson,
                installedVersionCode = installedVersionCode
            )) {
                is ManifestValidationResult.UpdateAvailable -> {
                    prefs.edit().putString(KEY_CACHED_MANIFEST_JSON, gson.toJson(validation.manifest)).apply()
                    if (force || validation.isMandatory || validation.manifest.versionCode != dismissedVersionInSession) {
                        emitCachedOrReadyState(validation.manifest, validation.isMandatory, installedVersionCode)
                    }
                    validation
                }

                is ManifestValidationResult.UpToDate -> {
                    prefs.edit().putString(KEY_CACHED_MANIFEST_JSON, gson.toJson(validation.manifest)).apply()
                    cleanupStaleUpdates(keepVersionCode = null)
                    if (!silent) {
                        _uiState.value = OtaUiState.UpToDate(
                            currentVersionCode = installedVersionCode,
                            currentVersionName = installedVersionName,
                            checkedAtMs = System.currentTimeMillis()
                        )
                    } else if (_uiState.value is OtaUiState.Available) {
                        _uiState.value = OtaUiState.Idle
                    }
                    validation
                }

                is ManifestValidationResult.Invalid -> {
                    Log.w(TAG, "Rejected invalid update manifest: ${validation.reason}")
                    if (!silent) {
                        _uiState.value = OtaUiState.Error(validation.reason, canRetry = true)
                    }
                    validation
                }
            }
        }
    }

    private fun emitCachedOrReadyState(
        manifest: UpdateManifest,
        isMandatory: Boolean,
        installedVersionCode: Int
    ) {
        val targetApk = targetApkFile(manifest.versionCode)
        if (targetApk.isFile) {
            val verification = ApkSecurityVerifier.verifyApkForInstall(
                context = appContext,
                apkFile = targetApk,
                expectedPackageName = appContext.packageName,
                expectedVersionCode = manifest.versionCode,
                installedVersionCode = installedVersionCode,
                expectedSha256 = manifest.sha256,
                expectedCertSha256 = manifest.signatureSha256,
                inspector = archiveInspectorOverride
            )
            if (verification is ApkSecurityVerifier.VerificationResult.Verified) {
                _uiState.value = OtaUiState.ReadyToInstall(manifest, isMandatory, targetApk)
                return
            } else {
                targetApk.delete()
            }
        }
        _uiState.value = OtaUiState.Available(manifest, isMandatory)
    }

    /**
     * Downloads and cryptographically verifies the APK described by [manifest].
     * Supports resuming interrupted downloads via `.part` files + HTTP `Range`.
     */
    fun startDownload(
        manifest: UpdateManifest,
        isMandatory: Boolean,
        installedVersionCode: Int = BuildConfig.VERSION_CODE
    ) {
        if (!UpdateManifestParser.isValidHttpsUrl(manifest.apkUrl)) {
            _uiState.value = OtaUiState.Error(
                message = "Refusing insecure non-HTTPS download URL.",
                canRetry = false,
                isMandatory = isMandatory,
                manifest = manifest
            )
            return
        }

        val existingFinal = targetApkFile(manifest.versionCode)
        if (existingFinal.isFile) {
            val cachedVerify = ApkSecurityVerifier.verifyApkForInstall(
                context = appContext,
                apkFile = existingFinal,
                expectedPackageName = appContext.packageName,
                expectedVersionCode = manifest.versionCode,
                installedVersionCode = installedVersionCode,
                expectedSha256 = manifest.sha256,
                expectedCertSha256 = manifest.signatureSha256,
                inspector = archiveInspectorOverride
            )
            if (cachedVerify is ApkSecurityVerifier.VerificationResult.Verified) {
                _uiState.value = OtaUiState.ReadyToInstall(manifest, isMandatory, existingFinal)
                return
            }
            existingFinal.delete()
        }

        if (downloadJob?.isActive == true) return

        downloadJob = scope.launch {
            val updatesDir = getUpdatesDir().apply { mkdirs() }
            cleanupStaleUpdates(keepVersionCode = manifest.versionCode)

            val partFile = File(updatesDir, "ZenithMovies-v${manifest.versionCode}.apk.part")
            val finalFile = targetApkFile(manifest.versionCode)

            _uiState.value = OtaUiState.Downloading(manifest, isMandatory, partFile.length(), -1L, 0f)

            var downloadedOk = false
            var lastErrorMsg = "Download failed. Please retry."

            for (attempt in 1..3) {
                try {
                    val existingBytes = if (partFile.isFile) partFile.length() else 0L
                    val reqBuilder = Request.Builder().url(manifest.apkUrl)
                    if (existingBytes > 0L) {
                        reqBuilder.header("Range", "bytes=$existingBytes-")
                    }

                    httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        if (resp.code == 416) {
                            // Server range exhausted; restart cleanly
                            partFile.delete()
                            throw IOException("Range mismatch; retrying full download")
                        }
                        if (!resp.isSuccessful) {
                            val code = resp.code
                            val retryable = code == 429 || code >= 500
                            val msg = describeHttpError("APK download", code)
                            Log.w(TAG, "OTA APK download failed with HTTP $code for ${manifest.apkUrl}")
                            if (!retryable) {
                                lastErrorMsg = msg
                                break
                            }
                            throw IOException(msg)
                        }

                        val body = resp.body ?: throw IOException("Empty download response body")
                        val isPartial = resp.code == 206 && existingBytes > 0L
                        val append = isPartial
                        val startOffset = if (isPartial) existingBytes else 0L
                        val remainingLen = body.contentLength()
                        val totalBytes = if (remainingLen > 0L) startOffset + remainingLen else -1L

                        if (!isPartial && partFile.exists()) {
                            partFile.delete()
                        }

                        var currentBytes = startOffset
                        var lastEmitAt = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(partFile, append).use { output ->
                                val buf = ByteArray(32 * 1024)
                                while (true) {
                                    val read = input.read(buf)
                                    if (read == -1) break
                                    output.write(buf, 0, read)
                                    currentBytes += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmitAt >= 120L) {
                                        lastEmitAt = now
                                        val frac = if (totalBytes > 0L) {
                                            (currentBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                        } else {
                                            -1f
                                        }
                                        _uiState.value = OtaUiState.Downloading(
                                            manifest = manifest,
                                            isMandatory = isMandatory,
                                            downloadedBytes = currentBytes,
                                            totalBytes = totalBytes,
                                            progressFraction = frac
                                        )
                                    }
                                }
                                output.flush()
                            }
                        }
                        downloadedOk = true
                    }
                    if (downloadedOk) break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastErrorMsg = describeNetworkException("APK download", e)
                    Log.w(TAG, "OTA download attempt $attempt/3 failed: ${e.javaClass.simpleName}: ${e.message}")
                    if (attempt < 3) {
                        delay(1_000L * attempt)
                    }
                }
            }

            if (!downloadedOk) {
                _uiState.value = OtaUiState.Error(
                    message = "$lastErrorMsg (You can resume where it left off.)",
                    canRetry = true,
                    isMandatory = isMandatory,
                    manifest = manifest
                )
                return@launch
            }

            _uiState.value = OtaUiState.Verifying(manifest, isMandatory)

            val verifyResult = ApkSecurityVerifier.verifyApkForInstall(
                context = appContext,
                apkFile = partFile,
                expectedPackageName = appContext.packageName,
                expectedVersionCode = manifest.versionCode,
                installedVersionCode = installedVersionCode,
                expectedSha256 = manifest.sha256,
                expectedCertSha256 = manifest.signatureSha256,
                inspector = archiveInspectorOverride
            )

            when (verifyResult) {
                is ApkSecurityVerifier.VerificationResult.Verified -> {
                    if (finalFile.exists()) finalFile.delete()
                    val moved = partFile.renameTo(finalFile)
                    if (!moved) {
                        partFile.copyTo(finalFile, overwrite = true)
                        partFile.delete()
                    }
                    _uiState.value = OtaUiState.ReadyToInstall(manifest, isMandatory, finalFile)
                }

                is ApkSecurityVerifier.VerificationResult.InvalidChecksum -> {
                    partFile.delete()
                    _uiState.value = OtaUiState.Error(
                        message = "Security check failed: APK SHA-256 checksum does not match manifest.",
                        canRetry = true,
                        isMandatory = isMandatory,
                        manifest = manifest
                    )
                }

                is ApkSecurityVerifier.VerificationResult.IncompatiblePackage -> {
                    partFile.delete()
                    _uiState.value = OtaUiState.Error(
                        message = "Downloaded APK belongs to '${verifyResult.actualPackage}' instead of '${verifyResult.expectedPackage}'.",
                        canRetry = false,
                        isMandatory = isMandatory,
                        manifest = manifest
                    )
                }

                is ApkSecurityVerifier.VerificationResult.VersionDowngrade -> {
                    partFile.delete()
                    _uiState.value = OtaUiState.Error(
                        message = "Rejected downgrade APK (versionCode ${verifyResult.archiveVersionCode}).",
                        canRetry = false,
                        isMandatory = isMandatory,
                        manifest = manifest
                    )
                }

                is ApkSecurityVerifier.VerificationResult.SigningMismatch -> {
                    partFile.delete()
                    _uiState.value = OtaUiState.Error(
                        message = "APK signing certificate does not match installed Zenith Movies signature. Installation blocked.",
                        canRetry = false,
                        isMandatory = isMandatory,
                        manifest = manifest
                    )
                }

                is ApkSecurityVerifier.VerificationResult.CorruptArchive -> {
                    partFile.delete()
                    _uiState.value = OtaUiState.Error(
                        message = "Downloaded APK package appears corrupted.",
                        canRetry = true,
                        isMandatory = isMandatory,
                        manifest = manifest
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        val cur = _uiState.value
        when (cur) {
            is OtaUiState.Downloading -> {
                _uiState.value = if (cur.isMandatory) {
                    OtaUiState.Available(cur.manifest, true)
                } else {
                    OtaUiState.Idle
                }
            }
            is OtaUiState.Verifying -> {
                _uiState.value = if (cur.isMandatory) {
                    OtaUiState.Available(cur.manifest, true)
                } else {
                    OtaUiState.Idle
                }
            }
            else -> _uiState.value = OtaUiState.Idle
        }
    }

    fun dismissOptionalUpdate() {
        val current = _uiState.value
        val manifest = when (current) {
            is OtaUiState.Available -> if (!current.isMandatory) current.manifest else null
            is OtaUiState.ReadyToInstall -> if (!current.isMandatory) current.manifest else null
            is OtaUiState.Error -> if (!current.isMandatory) current.manifest else null
            else -> null
        }
        if (current is OtaUiState.Available && current.isMandatory) return
        if (current is OtaUiState.ReadyToInstall && current.isMandatory) return
        if (current is OtaUiState.Error && current.isMandatory) return

        manifest?.let { dismissedVersionInSession = it.versionCode }
        _uiState.value = OtaUiState.Idle
    }

    fun resetErrorOrUpToDateState() {
        val cur = _uiState.value
        if (cur is OtaUiState.UpToDate || (cur is OtaUiState.Error && !cur.isMandatory)) {
            _uiState.value = OtaUiState.Idle
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { appContext.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun buildUnknownSourcesSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}")
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun buildInstallIntent(apkFile: File): Intent {
        val contentUri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }
    }

    private sealed class ManifestFetchOutcome {
        data class Success(val body: String) : ManifestFetchOutcome()
        data class Failure(val userMessage: String, val canRetry: Boolean) : ManifestFetchOutcome()
    }

    private fun describeHttpError(operation: String, code: Int): String = when (code) {
        404 -> "$operation failed: GitHub returned HTTP 404 (file not found)."
        403 -> "$operation failed: GitHub returned HTTP 403 (access denied or rate limit)."
        429 -> "$operation failed: GitHub rate-limited the request (HTTP 429)."
        in 500..599 -> "$operation failed: GitHub server error (HTTP $code)."
        else -> "$operation failed: Server returned HTTP $code."
    }

    private fun describeNetworkException(operation: String, error: Exception): String = when (error) {
        is UnknownHostException -> "DNS resolution failed during $operation. Check DNS or internet settings."
        is SocketTimeoutException -> "Connection timed out during $operation. Please retry."
        is SSLException -> "Secure HTTPS handshake failed during $operation."
        is ConnectException -> "Network connection refused or unavailable during $operation."
        is IOException -> error.message?.takeIf { it.isNotBlank() }
            ?: "Network unavailable during $operation."
        else -> "$operation error: ${error.message ?: error.javaClass.simpleName}"
    }

    private fun fetchManifestWithRetry(url: String): ManifestFetchOutcome {
        var lastFailure = ManifestFetchOutcome.Failure(
            userMessage = "Unable to reach GitHub update server.",
            canRetry = true
        )
        for (attempt in 1..3) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val bodyStr = resp.body?.string()
                        if (!bodyStr.isNullOrBlank()) {
                            return ManifestFetchOutcome.Success(bodyStr)
                        }
                        Log.w(TAG, "OTA manifest response body empty (HTTP ${resp.code}) from $url")
                        return ManifestFetchOutcome.Failure(
                            userMessage = "Invalid update JSON: GitHub returned an empty response.",
                            canRetry = true
                        )
                    }
                    val code = resp.code
                    val msg = describeHttpError("Update check", code)
                    Log.w(TAG, "OTA manifest HTTP $code on attempt $attempt for $url")
                    val retryable = code == 429 || code >= 500
                    lastFailure = ManifestFetchOutcome.Failure(userMessage = msg, canRetry = retryable)
                    if (!retryable) {
                        return lastFailure
                    }
                }
            } catch (e: Exception) {
                val msg = describeNetworkException("update check", e)
                Log.w(TAG, "OTA manifest fetch attempt $attempt/3 failed for $url: ${e.javaClass.simpleName}: ${e.message}")
                lastFailure = ManifestFetchOutcome.Failure(
                    userMessage = msg,
                    canRetry = e !is SSLException
                )
            }
            if (attempt < 3) {
                try {
                    Thread.sleep(500L * attempt)
                } catch (_: InterruptedException) {
                    return lastFailure
                }
            }
        }
        return lastFailure
    }

    private fun getUpdatesDir(): File = File(appContext.filesDir, "ota_updates")

    private fun targetApkFile(versionCode: Int): File =
        File(getUpdatesDir(), "ZenithMovies-v$versionCode.apk")

    private fun cleanupStaleUpdates(keepVersionCode: Int?) {
        val dir = getUpdatesDir()
        if (!dir.isDirectory) return
        val keepPrefix = keepVersionCode?.let { "ZenithMovies-v$it.apk" }
        dir.listFiles()?.forEach { f ->
            if (keepPrefix == null || !f.name.startsWith(keepPrefix)) {
                runCatching { f.delete() }
            }
        }
    }

    internal fun setStateForTest(state: OtaUiState) {
        _uiState.value = state
    }

    internal suspend fun awaitDownloadForTest() {
        downloadJob?.join()
    }

    companion object {
        private const val TAG = "OtaUpdateManager"
        private const val PREFS_NAME = "zenith_ota_prefs"
        private const val KEY_AUTO_CHECK_ENABLED = "auto_check_enabled"
        private const val KEY_LAST_CHECK_AT_MS = "last_check_at_ms"
        private const val KEY_CACHED_MANIFEST_JSON = "cached_manifest_json"
        private const val CHECK_COOLDOWN_MS = 30 * 60 * 1000L

        @Volatile
        private var instance: OtaUpdateManager? = null

        fun getInstance(context: Context): OtaUpdateManager {
            return instance ?: synchronized(this) {
                instance ?: OtaUpdateManager(context).also { instance = it }
            }
        }

        internal fun createForTest(
            context: Context,
            client: OkHttpClient,
            manifestUrl: String,
            archiveInspector: ApkSecurityVerifier.ArchiveInspector? = null
        ): OtaUpdateManager = OtaUpdateManager(
            context = context,
            httpClient = client,
            manifestUrlProvider = { manifestUrl },
            archiveInspectorOverride = archiveInspector
        )

        private fun defaultOtaClient(): OkHttpClient =
            NetworkClient.buildBaseClient()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
    }
}
