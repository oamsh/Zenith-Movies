# data\update

## Overview
Manages over-the-air (OTA) application updates and periodic background synchronization. Handles `update.json` manifest validation, resumable HTTPS APK downloads, SHA-256 and package/signing verification, Android package-installer intent construction, and WorkManager scheduling for config/provider/update checks.

## Interface
- `[OtaModels.kt:UpdateManifest]`: Typed OTA manifest DTO (`versionCode`, `versionName`, `apkUrl`, `sha256`, `mandatory`, `releaseNotes`, `minimumSupportedVersion`, `signatureSha256`).
- `[OtaModels.kt:ManifestValidationResult]`: Sealed manifest check result (`UpdateAvailable`, `UpToDate`, `Invalid`).
- `[OtaModels.kt:OtaUiState]`: Sealed observable download/install lifecycle state (`Idle`, `Checking`, `UpToDate`, `Available`, `Downloading`, `Verifying`, `ReadyToInstall`, `Error`).
- `[OtaModels.kt:UpdateManifestParser]`: Safe JSON parser and host/URL validator exposing `isValidHttpsUrl`, `isTrustedReleaseApkUrl`, and `parseAndValidate`.
- `[ApkSecurityVerifier.kt:ApkSecurityVerifier]`: Cryptographic and package-identity verifier exposing `ApkPackageInspection`, `ArchiveInspector`, `VerificationResult` (`Verified`, `InvalidChecksum`, `CorruptArchive`, `IncompatiblePackage`, `VersionDowngrade`, `SigningMismatch`), `computeSha256Hex`, `verifySha256`, and `verifyApkForInstall`.
- `[OtaUpdateManager.kt:OtaUpdateManager]`: Singleton (`getInstance(context)`) exposing `uiState: StateFlow<OtaUiState>`, `autoCheckEnabled: StateFlow<Boolean>`, `setAutoCheckEnabled`, `getLastCheckedAtMs`, `getCachedManifest`, `checkForUpdates`, `startDownload`, `cancelDownload`, `dismissOptionalUpdate`, `resetErrorOrUpToDateState`, `canRequestPackageInstalls`, `buildUnknownSourcesSettingsIntent`, and `buildInstallIntent` (plus internal test helpers `createForTest`, `setStateForTest`, `awaitDownloadForTest`).
- `[OtaAndConfigSyncWorker.kt:OtaAndConfigSyncWorker]`: `CoroutineWorker` executing periodic config, provider, and OTA checks (`doWork`), with `companion object` `schedule(context)`.
- Subdirectories: None.

## Invariants
- `[OtaModels.kt:UpdateManifestParser.parseAndValidate]` requires HTTPS URLs, trusted GitHub release hosts when `enforceTrustedApkHost = true`, `versionCode > 0`, non-blank `versionName`, 64-hex `sha256`, `minimumSupportedVersion >= 1`, and flags `isMandatory = true` when `mandatory == true` or `installedVersionCode < minimumSupportedVersion`.
- `[ApkSecurityVerifier.kt:ApkSecurityVerifier.verifyApkForInstall]` enforces constant-time SHA-256 verification (`MessageDigest.isEqual`), exact `expectedPackageName` match, strict version increase (`archiveInfo.versionCode > installedVersionCode` and `>= expectedVersionCode`), non-empty signing certificate digests, pinned `expectedCertSha256` match if specified, and signer overlap with the installed package.
- `[OtaUpdateManager.kt:OtaUpdateManager]` serializes manifest checks with `checkMutex`, skips non-forced checks within the 30-minute `CHECK_COOLDOWN_MS` window (while still surfacing eligible cached updates), and prevents `dismissOptionalUpdate` or `resetErrorOrUpToDateState` from clearing mandatory update states.
- `[OtaAndConfigSyncWorker.kt:OtaAndConfigSyncWorker.schedule]` registers unique periodic work (`zenith_ota_and_config_sync`, 12-hour interval) with `ExistingPeriodicWorkPolicy.KEEP`, `NetworkType.CONNECTED`, and `setRequiresBatteryNotLow(true)`.

## Side Effects
- `[OtaUpdateManager.kt:OtaUpdateManager]` reads and writes `SharedPreferences` (`zenith_ota_prefs`), performs HTTPS manifest fetches and HTTP `Range`-resumable APK downloads on `Dispatchers.IO`, writes `.part` and `.apk` files under `filesDir/ota_updates/`, deletes stale or failed update files, mutates `uiState`/`autoCheckEnabled`, and creates `FileProvider` package-installer/settings `Intent`s.
- `[OtaAndConfigSyncWorker.kt:OtaAndConfigSyncWorker]` calls `RemoteConfigManager.fetchAndApply(force = true)`, `RemoteProviderSyncManager.syncProviders(force = true)`, and `OtaUpdateManager.checkForUpdates`, updates `zenith_ota_prefs`, creates notification channel `zenith_ota_updates`, and posts update notifications via `NotificationManager` when `POST_NOTIFICATIONS` is granted.

## Verification
- Run: `./gradlew testDebugUnitTest`
