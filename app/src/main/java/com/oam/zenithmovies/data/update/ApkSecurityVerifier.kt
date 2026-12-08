package com.oam.zenithmovies.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Cryptographic and Android package identity verification for downloaded OTA APKs.
 */
object ApkSecurityVerifier {

    data class ApkPackageInspection(
        val packageName: String,
        val versionCode: Long,
        val signingCertSha256Digests: Set<String>
    )

    interface ArchiveInspector {
        fun inspectArchive(apkFile: File): ApkPackageInspection?
        fun getInstalledPackageInspection(packageName: String): ApkPackageInspection?
    }

    sealed class VerificationResult {
        data object Verified : VerificationResult()
        data class InvalidChecksum(val expected: String, val actual: String) : VerificationResult()
        data object CorruptArchive : VerificationResult()
        data class IncompatiblePackage(val actualPackage: String, val expectedPackage: String) : VerificationResult()
        data class VersionDowngrade(val archiveVersionCode: Long, val minVersionCode: Int) : VerificationResult()
        data object SigningMismatch : VerificationResult()
    }

    fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifySha256(file: File, expectedHex: String): Pair<Boolean, String> {
        if (!file.isFile || file.length() <= 0L) return false to ""
        val actual = runCatching { computeSha256Hex(file) }.getOrDefault("")
        if (actual.length != 64 || expectedHex.length != 64) return false to actual
        val matches = MessageDigest.isEqual(
            actual.lowercase().toByteArray(Charsets.US_ASCII),
            expectedHex.lowercase().toByteArray(Charsets.US_ASCII)
        )
        return matches to actual
    }

    fun verifyApkForInstall(
        context: Context,
        apkFile: File,
        expectedPackageName: String,
        expectedVersionCode: Int,
        installedVersionCode: Int,
        expectedSha256: String,
        expectedCertSha256: String? = null,
        inspector: ArchiveInspector? = null
    ): VerificationResult {
        val (checksumOk, actualSha) = verifySha256(apkFile, expectedSha256)
        if (!checksumOk) {
            return VerificationResult.InvalidChecksum(expectedSha256.lowercase(), actualSha)
        }

        val resolvedInspector = inspector ?: AndroidArchiveInspector(context.packageManager)
        val archiveInfo = resolvedInspector.inspectArchive(apkFile) ?: return VerificationResult.CorruptArchive
        if (archiveInfo.packageName != expectedPackageName) {
            return VerificationResult.IncompatiblePackage(archiveInfo.packageName, expectedPackageName)
        }

        if (archiveInfo.versionCode <= installedVersionCode.toLong() ||
            archiveInfo.versionCode < expectedVersionCode.toLong()
        ) {
            return VerificationResult.VersionDowngrade(archiveInfo.versionCode, expectedVersionCode)
        }

        if (archiveInfo.signingCertSha256Digests.isEmpty()) {
            return VerificationResult.SigningMismatch
        }

        if (!expectedCertSha256.isNullOrBlank()) {
            val normalizedPinned = expectedCertSha256.replace(":", "").lowercase()
            if (normalizedPinned !in archiveInfo.signingCertSha256Digests) {
                return VerificationResult.SigningMismatch
            }
        }

        val installedInfo = resolvedInspector.getInstalledPackageInspection(expectedPackageName)
        if (installedInfo != null && installedInfo.signingCertSha256Digests.isNotEmpty()) {
            val hasMatchingSigner = archiveInfo.signingCertSha256Digests.any {
                it in installedInfo.signingCertSha256Digests
            }
            if (!hasMatchingSigner) {
                return VerificationResult.SigningMismatch
            }
        }

        return VerificationResult.Verified
    }

    private class AndroidArchiveInspector(
        private val pm: PackageManager
    ) : ArchiveInspector {

        override fun inspectArchive(apkFile: File): ApkPackageInspection? {
            if (!apkFile.isFile) return null
            val flags = signingFlags()
            @Suppress("DEPRECATION")
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            } ?: return null
            return toInspection(info)
        }

        override fun getInstalledPackageInspection(packageName: String): ApkPackageInspection? {
            val flags = signingFlags()
            @Suppress("DEPRECATION")
            val info = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
                } else {
                    pm.getPackageInfo(packageName, flags)
                }
            }.getOrNull() ?: return null
            return toInspection(info)
        }

        private fun signingFlags(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

        private fun toInspection(info: PackageInfo): ApkPackageInspection? {
            val pkg = info.packageName ?: return null
            val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            val digests = extractSigningDigests(info)
            return ApkPackageInspection(
                packageName = pkg,
                versionCode = vCode,
                signingCertSha256Digests = digests
            )
        }

        private fun extractSigningDigests(info: PackageInfo): Set<String> {
            val md = MessageDigest.getInstance("SHA-256")
            val out = linkedSetOf<String>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = info.signingInfo
                val sigs = if (signingInfo != null) {
                    if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
                } else {
                    null
                }
                sigs?.forEach { sig ->
                    out.add(md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) })
                }
            } else {
                @Suppress("DEPRECATION")
                info.signatures?.forEach { sig ->
                    out.add(md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) })
                }
            }
            return out
        }
    }
}
