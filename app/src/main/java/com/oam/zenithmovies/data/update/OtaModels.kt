package com.oam.zenithmovies.data.update

import com.google.gson.JsonParser
import java.io.File
import java.net.URI

/**
 * Strongly typed representation of the remotely hosted `update.json` OTA manifest.
 */
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val mandatory: Boolean = false,
    val releaseNotes: String = "",
    val minimumSupportedVersion: Int = 1,
    val signatureSha256: String? = null
)

sealed class ManifestValidationResult {
    data class UpdateAvailable(
        val manifest: UpdateManifest,
        val isMandatory: Boolean
    ) : ManifestValidationResult()

    data class UpToDate(val manifest: UpdateManifest) : ManifestValidationResult()

    data class Invalid(val reason: String) : ManifestValidationResult()
}

/**
 * Observable UI/download lifecycle state exposed by [OtaUpdateManager].
 */
sealed class OtaUiState {
    data object Idle : OtaUiState()
    data object Checking : OtaUiState()

    data class UpToDate(
        val currentVersionCode: Int,
        val currentVersionName: String,
        val checkedAtMs: Long
    ) : OtaUiState()

    data class Available(
        val manifest: UpdateManifest,
        val isMandatory: Boolean
    ) : OtaUiState()

    data class Downloading(
        val manifest: UpdateManifest,
        val isMandatory: Boolean,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val progressFraction: Float
    ) : OtaUiState()

    data class Verifying(
        val manifest: UpdateManifest,
        val isMandatory: Boolean
    ) : OtaUiState()

    data class ReadyToInstall(
        val manifest: UpdateManifest,
        val isMandatory: Boolean,
        val apkFile: File
    ) : OtaUiState()

    data class Error(
        val message: String,
        val canRetry: Boolean,
        val isMandatory: Boolean = false,
        val manifest: UpdateManifest? = null
    ) : OtaUiState()
}

/**
 * Validates and parses `update.json` safely before any download or UI prompt occurs.
 */
object UpdateManifestParser {

    private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")

    private val DEFAULT_TRUSTED_RELEASE_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
        "raw.githubusercontent.com"
    )

    fun isValidHttpsUrl(url: String): Boolean {
        if (!url.startsWith("https://", ignoreCase = true)) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }

    fun isTrustedReleaseApkUrl(
        url: String,
        additionalTrustedHosts: Set<String> = emptySet()
    ): Boolean {
        if (!isValidHttpsUrl(url)) return false
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
        if (host.isBlank()) return false
        val allTrusted = DEFAULT_TRUSTED_RELEASE_HOSTS + additionalTrustedHosts.map { it.lowercase() }
        return allTrusted.any { trusted -> host == trusted || host.endsWith(".$trusted") }
    }

    fun parseAndValidate(
        rawJson: String,
        installedVersionCode: Int,
        enforceTrustedApkHost: Boolean = true,
        additionalTrustedHosts: Set<String> = emptySet()
    ): ManifestValidationResult {
        if (rawJson.isBlank()) {
            return ManifestValidationResult.Invalid("Empty update manifest")
        }

        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull()
            ?: return ManifestValidationResult.Invalid("Malformed update manifest JSON")

        val versionCode = root.get("versionCode")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.let { runCatching { it.asInt }.getOrNull() }
            ?: 0
        if (versionCode <= 0) {
            return ManifestValidationResult.Invalid("Invalid versionCode in update manifest")
        }

        val versionName = root.get("versionName")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString?.trim().orEmpty()
        if (versionName.isBlank()) {
            return ManifestValidationResult.Invalid("Missing versionName in update manifest")
        }

        val apkUrl = root.get("apkUrl")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString?.trim().orEmpty()
        if (!isValidHttpsUrl(apkUrl)) {
            return ManifestValidationResult.Invalid("Update APK URL must use valid HTTPS")
        }
        if (enforceTrustedApkHost && !isTrustedReleaseApkUrl(apkUrl, additionalTrustedHosts)) {
            return ManifestValidationResult.Invalid("Untrusted APK download host")
        }

        val sha256 = root.get("sha256")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString?.trim().orEmpty()
        if (!SHA256_REGEX.matches(sha256)) {
            return ManifestValidationResult.Invalid("Invalid or missing SHA-256 checksum in update manifest")
        }

        val mandatoryEl = root.get("mandatory")
        val mandatoryFlag = if (mandatoryEl != null && mandatoryEl.isJsonPrimitive && mandatoryEl.asJsonPrimitive.isBoolean) {
            mandatoryEl.asBoolean
        } else {
            false
        }
        val releaseNotes = root.get("releaseNotes")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString?.trim().orEmpty()
        val minSupportedEl = root.get("minimumSupportedVersion")
        val minSupported = if (minSupportedEl == null || minSupportedEl.isJsonNull) {
            1
        } else {
            minSupportedEl
                .takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                ?.let { runCatching { it.asInt }.getOrNull() }
                ?: -1
        }
        if (minSupported < 1) {
            return ManifestValidationResult.Invalid("Invalid minimumSupportedVersion in update manifest")
        }

        val rawSigSha = root.get("signatureSha256")?.takeIf { it.isJsonPrimitive }?.asString
            ?.replace(":", "")?.trim()?.takeIf { it.isNotBlank() }
        if (rawSigSha != null && !SHA256_REGEX.matches(rawSigSha)) {
            return ManifestValidationResult.Invalid("Malformed signatureSha256 in update manifest")
        }

        val manifest = UpdateManifest(
            versionCode = versionCode,
            versionName = versionName,
            apkUrl = apkUrl,
            sha256 = sha256.lowercase(),
            mandatory = mandatoryFlag,
            releaseNotes = releaseNotes,
            minimumSupportedVersion = minSupported,
            signatureSha256 = rawSigSha?.lowercase()
        )

        if (versionCode <= installedVersionCode) {
            return ManifestValidationResult.UpToDate(manifest)
        }

        val isMandatory = mandatoryFlag || installedVersionCode < minSupported
        return ManifestValidationResult.UpdateAvailable(manifest, isMandatory = isMandatory)
    }
}
