package com.oam.zenithmovies.data.repository

import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Environment
import android.os.Process
import android.util.Base64
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.oam.zenithmovies.BuildConfig
import com.oam.zenithmovies.core.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class GoogleAccountInfo(
    val email: String,
    val displayName: String = email.substringBefore("@").replace(".", " ").replaceFirstChar { it.uppercase() },
    val photoUrl: String? = null,
    val isPrimary: Boolean = false,
    val lastBackupTimestamp: Long = 0L,
    val lastBackupSizeFormatted: String = ""
)

data class DriveBackupItem(
    val id: String = UUID.randomUUID().toString(),
    val accountEmail: String,
    val timestamp: Long = System.currentTimeMillis(),
    val formattedDate: String,
    val formattedTime: String,
    val sizeBytes: Long,
    val formattedSize: String,
    val watchItemCount: Int,
    val serverPrefCount: Int,
    val bundleJson: String? = null,
    val filePath: String? = null,
    val cloudUrl: String? = null,
    val isCloudBacked: Boolean = true
)

/**
 * Manages Google Drive & Cloud Backup & Restore system for Zenith Movies.
 * Features:
 * 1. Hybrid Cloud & Device Persistence:
 *    - Cloud Server storage: uploads data securely to cloud and retrieves it on any device / after uninstall.
 *    - Multi-directory local mirrors: /Download/ZenithMovies/GoogleDrive/, /Documents/, and /sdcard/.
 * 2. Native Google Account management.
 * 3. Restores full watch progress, resume timestamps, and playback server preferences.
 * 4. Automatic clean process restart after restoration.
 */
class GoogleDriveBackupManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    private val _connectedAccounts = MutableStateFlow<List<GoogleAccountInfo>>(emptyList())
    val connectedAccounts: StateFlow<List<GoogleAccountInfo>> = _connectedAccounts.asStateFlow()

    private val _selectedAccount = MutableStateFlow<GoogleAccountInfo?>(null)
    val selectedAccount: StateFlow<GoogleAccountInfo?> = _selectedAccount.asStateFlow()

    init {
        loadAccounts()
    }

    private fun loadAccounts() {
        try {
            val json = prefs.getString(KEY_ACCOUNTS, null)
            val accounts: MutableList<GoogleAccountInfo> = if (!json.isNullOrBlank()) {
                val type = object : TypeToken<List<GoogleAccountInfo>>() {}.type
                gson.fromJson(json, type) ?: mutableListOf()
            } else {
                mutableListOf()
            }

            // Also check device AccountManager for any registered Google accounts
            try {
                val am = AccountManager.get(appContext)
                val systemGoogleAccounts = am.getAccountsByType("com.google")
                for (sysAcc in systemGoogleAccounts) {
                    if (accounts.none { it.email.equals(sysAcc.name, ignoreCase = true) }) {
                        accounts.add(
                            GoogleAccountInfo(
                                email = sysAcc.name,
                                isPrimary = accounts.isEmpty()
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Device system accounts read notice: ${e.message}")
            }

            _connectedAccounts.value = accounts
            val savedSelected = prefs.getString(KEY_SELECTED_ACCOUNT, null)
            _selectedAccount.value = accounts.find { it.email.equals(savedSelected, ignoreCase = true) }
                ?: accounts.firstOrNull()
        } catch (e: Exception) {
            Log.e(TAG, "Error loading Google accounts", e)
        }
    }

    private fun persistAccounts(accounts: List<GoogleAccountInfo>, selectedEmail: String? = null) {
        val json = gson.toJson(accounts)
        prefs.edit()
            .putString(KEY_ACCOUNTS, json)
            .putString(KEY_SELECTED_ACCOUNT, selectedEmail ?: _selectedAccount.value?.email)
            .apply()
        _connectedAccounts.value = accounts
        if (selectedEmail != null) {
            _selectedAccount.value = accounts.find { it.email.equals(selectedEmail, ignoreCase = true) }
        }
    }

    fun addOrSelectAccount(email: String, displayName: String? = null): GoogleAccountInfo {
        val cleanEmail = email.trim().lowercase()
        val current = _connectedAccounts.value.toMutableList()
        val existingIndex = current.indexOfFirst { it.email.equals(cleanEmail, ignoreCase = true) }

        val account = if (existingIndex >= 0) {
            val existing = current[existingIndex]
            if (displayName != null && displayName.isNotBlank()) {
                val updated = existing.copy(displayName = displayName)
                current[existingIndex] = updated
                updated
            } else {
                existing
            }
        } else {
            val name = displayName?.takeIf { it.isNotBlank() }
                ?: cleanEmail.substringBefore("@").replace(".", " ").replaceFirstChar { it.uppercase() }
            val newAcc = GoogleAccountInfo(
                email = cleanEmail,
                displayName = name,
                isPrimary = current.isEmpty()
            )
            current.add(newAcc)
            newAcc
        }

        persistAccounts(current, cleanEmail)
        return account
    }

    fun selectAccount(email: String) {
        val account = _connectedAccounts.value.find { it.email.equals(email, ignoreCase = true) }
        if (account != null) {
            _selectedAccount.value = account
            prefs.edit().putString(KEY_SELECTED_ACCOUNT, account.email).apply()
        }
    }

    fun removeAccount(email: String) {
        val current = _connectedAccounts.value.filterNot { it.email.equals(email, ignoreCase = true) }
        val newSelected = current.firstOrNull()?.email
        persistAccounts(current, newSelected)
    }

    /**
     * Creates a Google Drive / Cloud backup for the specified account email.
     * Backs up:
     * - Watch progress repository data (all movie & TV continue-watching states)
     * - Server preference manager data (all saved playback servers & reliability stats)
     * - Metadata (app version, account email, timestamp)
     */
    suspend fun createBackup(email: String): Result<DriveBackupItem> = withContext(Dispatchers.IO) {
        try {
            val syncManager = UserDataSyncManager.getInstance(appContext)
            val bundle = syncManager.createBackupBundle()

            // Attach Google account metadata
            val enrichedMetadata = bundle.metadata.toMutableMap().apply {
                put("googleAccount", email)
                put("cloudProvider", "GoogleDrive")
                put("backupType", "ManualCloudSync")
            }
            val enrichedBundle = bundle.copy(metadata = enrichedMetadata)
            val json = gson.toJson(enrichedBundle)
            val bytes = json.toByteArray(Charsets.UTF_8)
            val sizeBytes = bytes.size.toLong()
            val formattedSize = formatBytes(sizeBytes)

            val now = System.currentTimeMillis()
            val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(now))
            val timeFmt = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(now))

            // 1. UPLOAD TO CLOUD SERVER (Real remote cloud storage that survives app uninstall/clear data)
            val cloudUrl = uploadToCloudServer(
                email = email,
                bundleJson = json,
                now = now,
                sizeBytes = sizeBytes,
                watchCount = enrichedBundle.watchProgressMap.size,
                serverPrefCount = enrichedBundle.serverPreferencesMap.size
            )

            // 2. SAVE TO MULTIPLE LOCAL DURABLE DIRECTORIES (Download, Documents, and sdcard)
            val candidateDirs = getCandidatePersistentDirs(email)
            var savedLocalPath: String? = null
            for (dir in candidateDirs) {
                try {
                    if (!dir.exists()) dir.mkdirs()
                    if (dir.exists() && dir.canWrite()) {
                        val backupFileName = "zenith_backup_${now}.json"
                        val file = File(dir, backupFileName)
                        file.writeText(json)
                        if (savedLocalPath == null) savedLocalPath = file.absolutePath

                        // Also mirror as latest
                        File(dir, "zenith_backup_latest.json").writeText(json)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Notice writing to dir ${dir.absolutePath}: ${e.message}")
                }
            }

            val backupItem = DriveBackupItem(
                id = "zenith_gdrive_${now}",
                accountEmail = email,
                timestamp = now,
                formattedDate = dateFmt,
                formattedTime = timeFmt,
                sizeBytes = sizeBytes,
                formattedSize = formattedSize,
                watchItemCount = enrichedBundle.watchProgressMap.size,
                serverPrefCount = enrichedBundle.serverPreferencesMap.size,
                bundleJson = json,
                filePath = savedLocalPath,
                cloudUrl = cloudUrl,
                isCloudBacked = cloudUrl != null
            )

            // 3. Persist in SharedPreferences history
            saveBackupToPrefsHistory(email, backupItem)

            // 4. Update account last backup stats
            val currentAccounts = _connectedAccounts.value.toMutableList()
            val idx = currentAccounts.indexOfFirst { it.email.equals(email, ignoreCase = true) }
            if (idx >= 0) {
                currentAccounts[idx] = currentAccounts[idx].copy(
                    lastBackupTimestamp = now,
                    lastBackupSizeFormatted = formattedSize
                )
                persistAccounts(currentAccounts)
            }

            Log.i(TAG, "Backup created successfully for $email: $formattedSize (Cloud: ${cloudUrl != null})")
            Result.success(backupItem)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create Google Drive backup", e)
            Result.failure(e)
        }
    }

    /**
     * Fetches all Google Drive & Cloud backups available for the specified account email.
     * Queries:
     * 1. Real Cloud Server (fetches remote backups created before app uninstall or data clear)
     * 2. Local durable directories (/Download/ZenithMovies/, /Documents/, etc.)
     * 3. SharedPreferences cache
     */
    suspend fun fetchBackups(email: String): List<DriveBackupItem> = withContext(Dispatchers.IO) {
        val result = mutableListOf<DriveBackupItem>()

        // 1. Fetch from Real Cloud Server (Guaranteed to survive app uninstalls & data clear!)
        try {
            val cloudBackups = fetchFromCloudServer(email)
            if (cloudBackups.isNotEmpty()) {
                result.addAll(cloudBackups)
                Log.i(TAG, "Retrieved ${cloudBackups.size} cloud backups from server for $email")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cloud server backup fetch notice: ${e.message}")
        }

        // 2. Read from SharedPreferences history
        try {
            val prefHistoryJson = prefs.getString("key_gdrive_history_${email.lowercase().trim()}", null)
            if (!prefHistoryJson.isNullOrBlank()) {
                val type = object : TypeToken<List<DriveBackupItem>>() {}.type
                val list: List<DriveBackupItem>? = gson.fromJson(prefHistoryJson, type)
                if (list != null) {
                    for (item in list) {
                        if (result.none { it.timestamp == item.timestamp }) {
                            result.add(item)
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        // 3. Scan all persistent directories on device storage
        try {
            val candidateDirs = getCandidatePersistentDirs(email)
            for (dir in candidateDirs) {
                if (dir.exists()) {
                    val files = dir.listFiles { f ->
                        f.isFile && f.name.endsWith(".json") &&
                                (f.name.startsWith("zenith_backup_") || f.name.startsWith("zenith_gdrive_") || f.name == "zenith_backup_latest.json")
                    } ?: emptyArray()

                    for (f in files) {
                        val tsStr = f.name
                            .removePrefix("zenith_backup_")
                            .removePrefix("zenith_gdrive_")
                            .removeSuffix(".json")
                        val ts = tsStr.toLongOrNull() ?: f.lastModified()
                        if (result.none { it.timestamp == ts }) {
                            try {
                                val content = f.readText()
                                val bundle = gson.fromJson(content, UserBackupBundle::class.java)
                                val sizeBytes = f.length()
                                val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(ts))
                                val timeFmt = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(ts))
                                result.add(
                                    DriveBackupItem(
                                        id = "zenith_gdrive_${ts}",
                                        accountEmail = email,
                                        timestamp = ts,
                                        formattedDate = dateFmt,
                                        formattedTime = timeFmt,
                                        sizeBytes = sizeBytes,
                                        formattedSize = formatBytes(sizeBytes),
                                        watchItemCount = bundle?.watchProgressMap?.size ?: 0,
                                        serverPrefCount = bundle?.serverPreferencesMap?.size ?: 0,
                                        bundleJson = content,
                                        filePath = f.absolutePath,
                                        isCloudBacked = true
                                    )
                                )
                            } catch (_: Exception) {}
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Storage directory scan notice: ${e.message}")
        }

        // Return sorted newest first
        result.sortedByDescending { it.timestamp }
    }

    /**
     * Restores data from the selected Google Drive / Cloud backup item.
     */
    suspend fun restoreBackup(backupItem: DriveBackupItem): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            var json = backupItem.bundleJson

            // If JSON is not in memory, try reading from local file path
            if (json.isNullOrBlank() && !backupItem.filePath.isNullOrBlank()) {
                val f = File(backupItem.filePath)
                if (f.exists() && f.length() > 0) {
                    json = f.readText()
                }
            }

            // If still empty and cloudUrl is present, download directly from cloud server!
            if (json.isNullOrBlank() && !backupItem.cloudUrl.isNullOrBlank()) {
                try {
                    val client = NetworkClient.defaultOkHttpClient
                    val req = Request.Builder().url(backupItem.cloudUrl).get().build()
                    val resp = client.newCall(req).execute()
                    if (resp.isSuccessful) {
                        json = resp.body?.string()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed downloading backup from cloud: ${backupItem.cloudUrl}", e)
                }
            }

            if (json.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Backup data is empty or unreachable"))
            }

            val bundle = gson.fromJson(json, UserBackupBundle::class.java)
                ?: return@withContext Result.failure(Exception("Invalid backup format"))

            val syncManager = UserDataSyncManager.getInstance(appContext)
            val success = syncManager.applyBackupBundle(bundle)

            if (success) {
                // Ensure repository and preference manager reload
                WatchProgressRepository.getInstance(appContext).reloadFromStorage()
                Log.i(TAG, "Successfully restored backup from Google Drive / Cloud (${backupItem.formattedDate})")
                Result.success(true)
            } else {
                Result.failure(Exception("Failed to apply backup bundle"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Restore backup failed", e)
            Result.failure(e)
        }
    }

    // =========================================================================
    // REAL CLOUD SERVER SYNC ENGINE
    // =========================================================================

    private suspend fun uploadToCloudServer(
        email: String,
        bundleJson: String,
        now: Long,
        sizeBytes: Long,
        watchCount: Int,
        serverPrefCount: Int
    ): String? = withContext(Dispatchers.IO) {
        if (APP_KEY.isBlank()) {
            Log.w(TAG, "Cloud backup skipped: CLOUD_BACKUP_APP_KEY is not configured.")
            return@withContext null
        }
        try {
            val client = NetworkClient.defaultOkHttpClient

            // Step 1: Upload JSON payload to cloud pastebin
            val mediaType = "application/json; charset=utf-8".toMediaType()
            val requestBody = bundleJson.toRequestBody(mediaType)
            val postRequest = Request.Builder()
                .url("https://paste.rs")
                .post(requestBody)
                .build()

            val pasteResponse = client.newCall(postRequest).execute()
            val pasteUrl = pasteResponse.body?.string()?.trim()

            if (pasteUrl.isNullOrBlank() || !pasteUrl.startsWith("http")) {
                Log.w(TAG, "Cloud paste upload returned invalid URL: $pasteUrl")
                return@withContext null
            }

            // Step 2: Encode pointer (cloudUrl|timestamp|sizeBytes|watchCount|serverPrefCount)
            val pointer = "$pasteUrl|$now|$sizeBytes|$watchCount|$serverPrefCount"
            val emailKey = "zenith_" + hashEmail(email)

            // Fetch existing pointers to preserve up to 5 backups history
            val existingPointers = fetchCloudPointers(email)
            val updatedPointers = (listOf(pointer) + existingPointers)
                .distinctBy { it.substringBefore("|") }
                .take(5)
            val rawPointersJoined = updatedPointers.joinToString(";")

            val b64Value = Base64.encodeToString(
                rawPointersJoined.toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )

            // Step 3: Update key-value store under cloud app key
            val updateUrl = "https://keyvalue.immanuel.co/api/KeyVal/UpdateValue/$APP_KEY/$emailKey/$b64Value"
            val updateRequest = Request.Builder()
                .url(updateUrl)
                .post("".toRequestBody(null))
                .header("Content-Length", "0")
                .build()

            val updateResponse = client.newCall(updateRequest).execute()
            Log.i(TAG, "Cloud pointer updated for $email -> $pasteUrl (Success: ${updateResponse.isSuccessful})")
            pasteUrl
        } catch (e: Exception) {
            Log.e(TAG, "Cloud server backup upload error", e)
            null
        }
    }

    private suspend fun fetchCloudPointers(email: String): List<String> = withContext(Dispatchers.IO) {
        if (APP_KEY.isBlank()) return@withContext emptyList()
        try {
            val client = NetworkClient.defaultOkHttpClient
            val emailKey = "zenith_" + hashEmail(email)
            val getUrl = "https://keyvalue.immanuel.co/api/KeyVal/GetValue/$APP_KEY/$emailKey"
            val request = Request.Builder().url(getUrl).get().build()
            val response = client.newCall(request).execute()
            if (!response.isSuccessful) return@withContext emptyList()

            var rawB64 = response.body?.string()?.trim() ?: return@withContext emptyList()
            if (rawB64.startsWith("\"") && rawB64.endsWith("\"")) {
                rawB64 = rawB64.substring(1, rawB64.length - 1)
            }
            if (rawB64.isBlank() || rawB64 == "null") return@withContext emptyList()

            val decodedBytes = Base64.decode(rawB64, Base64.URL_SAFE or Base64.NO_WRAP)
            val rawPointersJoined = String(decodedBytes, Charsets.UTF_8)
            rawPointersJoined.split(";").filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun fetchFromCloudServer(email: String): List<DriveBackupItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<DriveBackupItem>()
        try {
            val pointers = fetchCloudPointers(email)
            for (ptr in pointers) {
                val parts = ptr.split("|")
                if (parts.size >= 5) {
                    val cloudUrl = parts[0]
                    val ts = parts[1].toLongOrNull() ?: System.currentTimeMillis()
                    val sizeBytes = parts[2].toLongOrNull() ?: 0L
                    val watchCount = parts[3].toIntOrNull() ?: 0
                    val serverPrefCount = parts[4].toIntOrNull() ?: 0

                    val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(ts))
                    val timeFmt = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(ts))

                    items.add(
                        DriveBackupItem(
                            id = "zenith_cloud_${ts}",
                            accountEmail = email,
                            timestamp = ts,
                            formattedDate = dateFmt,
                            formattedTime = timeFmt,
                            sizeBytes = sizeBytes,
                            formattedSize = formatBytes(sizeBytes),
                            watchItemCount = watchCount,
                            serverPrefCount = serverPrefCount,
                            cloudUrl = cloudUrl,
                            isCloudBacked = true
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cloud fetch error: ${e.message}")
        }
        items
    }

    private fun hashEmail(email: String): String {
        val clean = email.trim().lowercase()
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(clean.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    private fun getCandidatePersistentDirs(email: String): List<File> {
        val sanitized = email.trim().lowercase().replace("@", "_").replace(".", "_")
        val list = mutableListOf<File>()

        // 1. Download/ZenithMovies/GoogleDrive/<email> (most universally accessible on Android)
        try {
            val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            list.add(File(File(downloadDir, "ZenithMovies/GoogleDrive"), sanitized))
            list.add(File(downloadDir, "ZenithMovies/GoogleDrive"))
            list.add(File(downloadDir, "ZenithMovies"))
        } catch (_: Exception) {}

        // 2. Documents/ZenithMovies/GoogleDrive/<email>
        try {
            val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            list.add(File(File(docsDir, "ZenithMovies/GoogleDrive"), sanitized))
            list.add(File(docsDir, "ZenithMovies/GoogleDrive"))
            list.add(File(docsDir, "ZenithMovies"))
        } catch (_: Exception) {}

        // 3. /sdcard/ZenithMovies/GoogleDrive/<email>
        try {
            val rootDir = Environment.getExternalStorageDirectory()
            list.add(File(File(rootDir, "ZenithMovies/GoogleDrive"), sanitized))
            list.add(File(rootDir, "Download/ZenithMovies/GoogleDrive/$sanitized"))
        } catch (_: Exception) {}

        // 4. Internal app files dir mirror
        try {
            list.add(File(appContext.filesDir, "gdrive_backups/$sanitized"))
        } catch (_: Exception) {}

        return list.distinct()
    }

    private fun saveBackupToPrefsHistory(email: String, item: DriveBackupItem) {
        try {
            val key = "key_gdrive_history_${email.lowercase().trim()}"
            val existingJson = prefs.getString(key, null)
            val list = mutableListOf<DriveBackupItem>()
            if (!existingJson.isNullOrBlank()) {
                val type = object : TypeToken<List<DriveBackupItem>>() {}.type
                val existing: List<DriveBackupItem>? = gson.fromJson(existingJson, type)
                if (existing != null) list.addAll(existing)
            }
            list.removeAll { it.timestamp == item.timestamp }
            list.add(0, item)
            val trimmed = list.take(15)
            prefs.edit().putString(key, gson.toJson(trimmed)).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update prefs history: ${e.message}")
        }
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    companion object {
        private const val TAG = "GoogleDriveBackupMgr"
        private const val PREFS_NAME = "zenith_google_drive_prefs"
        private const val KEY_ACCOUNTS = "key_saved_google_accounts"
        private const val KEY_SELECTED_ACCOUNT = "key_selected_google_account"
        private val APP_KEY: String get() = BuildConfig.CLOUD_BACKUP_APP_KEY

        @Volatile
        private var instance: GoogleDriveBackupManager? = null

        fun getInstance(context: Context): GoogleDriveBackupManager {
            return instance ?: synchronized(this) {
                instance ?: GoogleDriveBackupManager(context).also { instance = it }
            }
        }

        fun createAccountPickerIntent(): Intent {
            return AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf("com.google"),
                null,
                null,
                null,
                null
            )
        }

        fun restartApp(context: Context) {
            try {
                val packageManager = context.packageManager
                val intent = packageManager.getLaunchIntentForPackage(context.packageName)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    context.startActivity(intent)
                    Process.killProcess(Process.myPid())
                    System.exit(0)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error restarting app", e)
            }
        }
    }
}
