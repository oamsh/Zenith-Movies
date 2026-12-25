package com.oam.zenithmovies.data.provider

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.oam.zenithmovies.BuildConfig
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.data.provider.vega.VegaProviderSandbox
import com.oam.zenithmovies.data.update.UpdateManifestParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit

data class RemoteProviderModuleSpec(
    val name: String,
    val url: String,
    val sha256: String
)

data class RemoteProviderEntry(
    val id: String,
    val version: Int,
    val displayName: String = "",
    val mode: String = "extract",
    val minAppVersionCode: Int = 1,
    val disabled: Boolean = false,
    val modules: List<RemoteProviderModuleSpec>,
    val signature: String = ""
)

data class RemoteProvidersManifest(
    val schemaVersion: Int = 1,
    val minAppVersionCode: Int = 1,
    val providers: List<RemoteProviderEntry> = emptyList()
)

sealed class RemoteProvidersParseResult {
    data class Valid(val manifest: RemoteProvidersManifest) : RemoteProvidersParseResult()
    data class Invalid(val reason: String) : RemoteProvidersParseResult()
}

data class RemoteProviderSyncSummary(
    val updatedProviders: List<String> = emptyList(),
    val removedProviders: List<String> = emptyList(),
    val failedProviders: List<String> = emptyList()
)

internal object RemoteProviderManifestParser {

    private val SAFE_ID_REGEX = Regex("""^[a-z0-9_]{1,48}$""")
    private val SAFE_MODULE_REGEX = Regex("""^[a-zA-Z0-9_]{1,40}$""")
    private val SHA256_HEX_REGEX = Regex("""^[0-9a-f]{64}$""")

    fun isSafeId(id: String): Boolean = SAFE_ID_REGEX.matches(id)
    fun isSafeModuleName(name: String): Boolean = SAFE_MODULE_REGEX.matches(name)

    fun canonicalPayload(entry: RemoteProviderEntry): ByteArray {
        val modSpec = entry.modules
            .sortedBy { it.name }
            .joinToString(",") { "${it.name}:${it.sha256.lowercase()}" }
        return "${entry.id}|${entry.version}|${entry.mode}|$modSpec".toByteArray(StandardCharsets.UTF_8)
    }

    fun verifyEcdsaSignature(
        entry: RemoteProviderEntry,
        spkiPublicKeyBase64: String
    ): Boolean {
        val sigText = entry.signature.trim()
        if (sigText.isBlank() || spkiPublicKeyBase64.isBlank()) return false
        return runCatching {
            val pubBytes = decodeBase64(spkiPublicKeyBase64)
            val sigBytes = decodeBase64(sigText)
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pubBytes))
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(key)
            verifier.update(canonicalPayload(entry))
            verifier.verify(sigBytes)
        }.getOrDefault(false)
    }

    fun parseAndValidate(
        rawJson: String,
        installedVersionCode: Int,
        signingPublicKeySpkiBase64: String = "",
        requireSignature: Boolean = false
    ): RemoteProvidersParseResult {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull()
            ?: return RemoteProvidersParseResult.Invalid("Malformed JSON manifest")

        val schemaVersion = root.get("schemaVersion")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
        if (schemaVersion < 1) {
            return RemoteProvidersParseResult.Invalid("Unsupported schemaVersion: $schemaVersion")
        }
        val globalMinApp = root.get("minAppVersionCode")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
        if (installedVersionCode < globalMinApp) {
            return RemoteProvidersParseResult.Invalid("Manifest requires app versionCode >= $globalMinApp")
        }

        val providersArr = root.getAsJsonArray("providers")
            ?: return RemoteProvidersParseResult.Valid(RemoteProvidersManifest(schemaVersion, globalMinApp, emptyList()))

        val parsedProviders = mutableListOf<RemoteProviderEntry>()
        val seenIds = mutableSetOf<String>()

        for (elem in providersArr) {
            val obj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val id = obj.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.lowercase().orEmpty()
            if (!isSafeId(id) || !seenIds.add(id)) {
                return RemoteProvidersParseResult.Invalid("Invalid or duplicate provider id: '$id'")
            }
            val version = obj.get("version")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
            if (version < 1) {
                return RemoteProvidersParseResult.Invalid("Invalid version for '$id': $version")
            }
            val minApp = obj.get("minAppVersionCode")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
            if (installedVersionCode < minApp) {
                continue
            }
            val disabled = obj.get("disabled")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            val displayName = obj.get("displayName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val mode = obj.get("mode")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.lowercase()
                ?.takeIf { it == "extract" || it == "catalog" } ?: "extract"
            val signature = obj.get("signature")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

            val modsArr = obj.getAsJsonArray("modules") ?: JsonArray()
            if (!disabled && modsArr.size() == 0) {
                return RemoteProvidersParseResult.Invalid("Provider '$id' has empty modules list")
            }
            val modules = mutableListOf<RemoteProviderModuleSpec>()
            val seenModNames = mutableSetOf<String>()
            for (mElem in modsArr) {
                val mObj = mElem.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val mName = mObj.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val mUrl = mObj.get("url")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val mSha = mObj.get("sha256")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.lowercase().orEmpty()
                if (!isSafeModuleName(mName) || !seenModNames.add(mName)) {
                    return RemoteProvidersParseResult.Invalid("Invalid or duplicate module name '$mName' in '$id'")
                }
                if (!UpdateManifestParser.isValidHttpsUrl(mUrl)) {
                    return RemoteProvidersParseResult.Invalid("Non-HTTPS module URL in '$id/$mName'")
                }
                if (!SHA256_HEX_REGEX.matches(mSha)) {
                    return RemoteProvidersParseResult.Invalid("Invalid SHA-256 in '$id/$mName'")
                }
                modules.add(RemoteProviderModuleSpec(name = mName, url = mUrl, sha256 = mSha))
            }

            val entry = RemoteProviderEntry(
                id = id,
                version = version,
                displayName = displayName,
                mode = mode,
                minAppVersionCode = minApp,
                disabled = disabled,
                modules = modules,
                signature = signature
            )
            val shouldVerifySig = requireSignature ||
                (signingPublicKeySpkiBase64.isNotBlank() && signature.isNotBlank())
            if (shouldVerifySig && !verifyEcdsaSignature(entry, signingPublicKeySpkiBase64)) {
                return RemoteProvidersParseResult.Invalid("Invalid signature for provider '$id'")
            }

            parsedProviders.add(entry)
        }

        return RemoteProvidersParseResult.Valid(
            RemoteProvidersManifest(
                schemaVersion = schemaVersion,
                minAppVersionCode = globalMinApp,
                providers = parsedProviders
            )
        )
    }

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    internal fun decodeBase64(input: String): ByteArray {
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
}

/**
 * Syncs verified remote JavaScript provider modules from `providers-manifest.json`
 * into `<filesDir>/remote_providers/<providerId>/` atomically with SHA-256 (and optional ECDSA)
 * integrity verification, allowing provider fixes without APK OTA releases.
 */
class RemoteProviderSyncManager internal constructor(
    private val filesRoot: File,
    private val prefs: SharedPreferences?,
    private val httpClient: OkHttpClient = defaultSyncClient(),
    private val manifestUrlProvider: () -> String = { BuildConfig.REMOTE_PROVIDERS_MANIFEST_URL },
    private val installedVersionCode: Int = BuildConfig.VERSION_CODE,
    private val signingPublicKeySpkiBase64: String = PINNED_ECDSA_SPKI_BASE64,
    private val requireSignature: Boolean = false
) {

    private data class StoredProviderMeta(
        val id: String = "",
        val version: Int = 0,
        val mode: String = "extract",
        val modules: Map<String, String> = emptyMap()
    )

    private val syncMutex = Mutex()
    private val gson = Gson()
    private val rootDir: File = File(filesRoot, ROOT_DIR_NAME)

    fun getLastSyncedAtMs(): Long = prefs?.getLong(KEY_LAST_SYNC_AT_MS, 0L) ?: 0L

    fun hasOverrideModule(providerId: String, moduleName: String): Boolean {
        return readVerifiedOverrideModule(providerId, moduleName) != null
    }

    fun readVerifiedOverrideModule(providerId: String, moduleName: String): String? {
        val safeId = providerId.trim().lowercase()
        val safeModule = moduleName.trim()
        if (!RemoteProviderManifestParser.isSafeId(safeId) ||
            !RemoteProviderManifestParser.isSafeModuleName(safeModule)
        ) {
            return null
        }

        val providerDir = File(rootDir, safeId)
        val meta = readStoredMeta(providerDir) ?: return null
        val expectedSha = meta.modules[safeModule]?.lowercase() ?: return null
        val jsFile = File(providerDir, "$safeModule.js")
        if (!jsFile.isFile) return null

        val bytes = runCatching { jsFile.readBytes() }.getOrNull() ?: return null
        val actualSha = RemoteProviderManifestParser.sha256Hex(bytes)
        if (actualSha != expectedSha) {
            Log.w(TAG, "Tampered or stale remote module '$safeId/$safeModule'; rejecting override")
            return null
        }
        return String(bytes, StandardCharsets.UTF_8)
    }

    suspend fun syncProviders(force: Boolean = false): RemoteProviderSyncSummary = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && (now - getLastSyncedAtMs()) < REFRESH_COOLDOWN_MS) {
            return@withContext RemoteProviderSyncSummary()
        }

        syncMutex.withLock {
            val targetUrl = manifestUrlProvider().trim()
            if (!UpdateManifestParser.isValidHttpsUrl(targetUrl)) {
                Log.w(TAG, "Ignoring non-HTTPS providers manifest URL: $targetUrl")
                return@withContext RemoteProviderSyncSummary()
            }

            val rawManifest = fetchText(targetUrl, MAX_MANIFEST_BYTES)
                ?: return@withContext RemoteProviderSyncSummary()

            val parsed = when (val res = RemoteProviderManifestParser.parseAndValidate(
                rawJson = rawManifest,
                installedVersionCode = installedVersionCode,
                signingPublicKeySpkiBase64 = signingPublicKeySpkiBase64,
                requireSignature = requireSignature
            )) {
                is RemoteProvidersParseResult.Valid -> res.manifest
                is RemoteProvidersParseResult.Invalid -> {
                    Log.w(TAG, "Rejected invalid providers-manifest.json: ${res.reason}")
                    return@withContext RemoteProviderSyncSummary()
                }
            }

            rootDir.mkdirs()

            val updated = mutableListOf<String>()
            val removed = mutableListOf<String>()
            val failed = mutableListOf<String>()

            val activeIds = parsed.providers.filter { !it.disabled }.map { it.id }.toSet()
            rootDir.listFiles()?.forEach { child ->
                if (child.isDirectory && !child.name.startsWith(".") && child.name !in activeIds) {
                    if (child.deleteRecursively()) {
                        removed.add(child.name)
                        runCatching { VegaProviderSandbox.invalidateProviderCache(child.name) }
                    }
                }
            }

            for (entry in parsed.providers) {
                if (entry.disabled) continue
                val targetDir = File(rootDir, entry.id)
                val existingMeta = readStoredMeta(targetDir)
                val allVerifiedLocally = existingMeta != null &&
                    existingMeta.version == entry.version &&
                    existingMeta.mode == entry.mode &&
                    entry.modules.all { mod ->
                        val f = File(targetDir, "${mod.name}.js")
                        f.isFile && RemoteProviderManifestParser.sha256Hex(f.readBytes()) == mod.sha256
                    }
                if (allVerifiedLocally) continue

                val ok = downloadAndCommitAtomically(entry, targetDir)
                if (ok) {
                    updated.add(entry.id)
                    runCatching { VegaProviderSandbox.invalidateProviderCache(entry.id) }
                } else {
                    failed.add(entry.id)
                }
            }

            prefs?.edit()?.putLong(KEY_LAST_SYNC_AT_MS, System.currentTimeMillis())?.apply()
            RemoteProviderSyncSummary(
                updatedProviders = updated,
                removedProviders = removed,
                failedProviders = failed
            )
        }
    }

    private fun downloadAndCommitAtomically(entry: RemoteProviderEntry, targetDir: File): Boolean {
        val stamp = System.nanoTime()
        val stagingDir = File(rootDir, ".staging_${entry.id}_$stamp")
        val backupDir = File(rootDir, ".backup_${entry.id}_$stamp")

        return try {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            if (!stagingDir.mkdirs()) return false

            val shaMap = LinkedHashMap<String, String>()
            for (mod in entry.modules) {
                val bytes = fetchBytes(mod.url, MAX_MODULE_BYTES) ?: return false
                val actualSha = RemoteProviderManifestParser.sha256Hex(bytes)
                if (actualSha != mod.sha256) {
                    Log.w(TAG, "SHA-256 mismatch for ${entry.id}/${mod.name}: expected=${mod.sha256} actual=$actualSha")
                    return false
                }
                File(stagingDir, "${mod.name}.js").writeBytes(bytes)
                shaMap[mod.name] = actualSha
            }

            val meta = StoredProviderMeta(
                id = entry.id,
                version = entry.version,
                mode = entry.mode,
                modules = shaMap
            )
            File(stagingDir, META_FILE_NAME).writeText(gson.toJson(meta), StandardCharsets.UTF_8)

            if (backupDir.exists()) backupDir.deleteRecursively()
            val hadExisting = targetDir.exists()
            if (hadExisting && !targetDir.renameTo(backupDir)) {
                return false
            }
            if (!stagingDir.renameTo(targetDir)) {
                if (hadExisting && backupDir.exists()) {
                    backupDir.renameTo(targetDir)
                }
                return false
            }
            if (backupDir.exists()) backupDir.deleteRecursively()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Atomic provider commit failed for ${entry.id}: ${e.message}")
            false
        } finally {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
        }
    }

    private fun readStoredMeta(dir: File): StoredProviderMeta? {
        val metaFile = File(dir, META_FILE_NAME)
        if (!metaFile.isFile) return null
        return runCatching {
            gson.fromJson(metaFile.readText(StandardCharsets.UTF_8), StoredProviderMeta::class.java)
        }.getOrNull()
    }

    private fun fetchText(url: String, maxBytes: Int): String? {
        val bytes = fetchBytes(url, maxBytes) ?: return null
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun fetchBytes(url: String, maxBytes: Int): ByteArray? {
        for (attempt in 1..2) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "*/*")
                    .header("Cache-Control", "no-cache")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        if (resp.code == 401 || resp.code == 403 || resp.code == 404) return null
                        return@use
                    }
                    val stream = resp.body?.byteStream() ?: return null
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = stream.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) {
                            Log.w(TAG, "Download exceeded ${maxBytes}B cap: $url")
                            return null
                        }
                        out.write(buf, 0, read)
                    }
                    return out.toByteArray()
                }
            } catch (e: Exception) {
                if (attempt == 2) {
                    Log.w(TAG, "Download failed for $url: ${e.message}")
                }
            }
        }
        return null
    }

    companion object {
        private const val TAG = "RemoteProviderSync"
        private const val PREFS_NAME = "zenith_remote_providers_prefs"
        private const val KEY_LAST_SYNC_AT_MS = "last_sync_at_ms"
        private const val ROOT_DIR_NAME = "remote_providers"
        private const val META_FILE_NAME = ".meta.json"
        private const val REFRESH_COOLDOWN_MS = 6L * 60L * 60L * 1000L
        private const val MAX_MANIFEST_BYTES = 512 * 1024
        private const val MAX_MODULE_BYTES = 2 * 1024 * 1024
        private const val PINNED_ECDSA_SPKI_BASE64 = ""

        @Volatile
        private var instance: RemoteProviderSyncManager? = null

        private fun defaultSyncClient(): OkHttpClient =
            NetworkClient.buildBaseClient()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .build()

        fun getInstance(context: Context): RemoteProviderSyncManager {
            return instance ?: synchronized(this) {
                instance ?: RemoteProviderSyncManager(
                    filesRoot = context.applicationContext.filesDir,
                    prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ).also { instance = it }
            }
        }

        internal fun currentInstanceOrNull(): RemoteProviderSyncManager? = instance

        internal fun setInstanceForTest(override: RemoteProviderSyncManager?) {
            instance = override
        }

        fun readOverrideModule(providerId: String, moduleName: String): String? =
            instance?.readVerifiedOverrideModule(providerId, moduleName)

        fun hasOverrideModule(providerId: String, moduleName: String): Boolean =
            instance?.hasOverrideModule(providerId, moduleName) == true
    }
}
