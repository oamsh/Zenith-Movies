package com.oam.zenithmovies

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import com.oam.zenithmovies.data.update.ManifestValidationResult
import com.oam.zenithmovies.data.update.OtaUiState
import com.oam.zenithmovies.data.update.OtaUpdateManager
import com.oam.zenithmovies.ui.common.LiquidGlassToastHost
import com.oam.zenithmovies.ui.common.OtaUpdateModalHost
import com.oam.zenithmovies.ui.common.ZenithToastManager
import com.oam.zenithmovies.ui.screens.main.MainScreen
import com.oam.zenithmovies.ui.screens.player.PipSessionStore
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import com.oam.zenithmovies.ui.theme.ZenithMoviesTheme

class MainActivity : ComponentActivity() {

    private val requestNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            // Notification permission result handled
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        CookieSyncManager.initialize()
        enableEdgeToEdge()
        val launchedFromDeepLink = dispatchDeepLinkIntent(intent)

        // Explicitly request notification permission on Android 13+ (Android 14, 15, 16 & HyperOS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            val remoteConfigState = RemoteConfigManager.getInstance(this@MainActivity)
                .config
                .collectAsState()
            val remoteAccent = remoteConfigState.value.resolvedAccentColor()
            ZenithMoviesTheme(accentColorOverride = remoteAccent) {
                val zenithColors = com.oam.zenithmovies.ui.theme.ZenithTheme.colors
                val themeAccent = zenithColors.accent
                val perfModeActive = zenithColors.performanceMode
                val isDarkTheme = zenithColors.isDark
                LaunchedEffect(isDarkTheme) {
                    enableEdgeToEdge(
                        statusBarStyle = if (isDarkTheme) {
                            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT
                            )
                        },
                        navigationBarStyle = if (isDarkTheme) {
                            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT
                            )
                        }
                    )
                }
                LaunchedEffect(perfModeActive) {
                    com.oam.zenithmovies.core.display.DisplayRefreshManager.applyUiRefreshCap(
                        this@MainActivity,
                        performanceMode = perfModeActive
                    )
                }
                val appBackdrop = rememberLayerBackdrop()
                val otaManager = remember { OtaUpdateManager.getInstance(this@MainActivity) }

                LaunchedEffect(Unit) {
                    if (launchedFromDeepLink) return@LaunchedEffect
                    val activeState = otaManager.uiState.value
                    var startupToastShown = false
                    if (activeState !is OtaUiState.Downloading &&
                        activeState !is OtaUiState.Verifying &&
                        activeState !is OtaUiState.ReadyToInstall
                    ) {
                        val result = runCatching {
                            otaManager.checkForUpdates(
                                force = true,
                                silent = true,
                                allowCachedFallbackOnError = false
                            )
                        }.getOrNull()
                        when (result) {
                            is ManifestValidationResult.UpToDate -> {
                                ZenithToastManager.show(this@MainActivity, "No update available")
                                startupToastShown = true
                            }
                            is ManifestValidationResult.UpdateAvailable -> Unit
                            is ManifestValidationResult.Invalid, null -> {
                                ZenithToastManager.show(this@MainActivity, "Check for update failed")
                                startupToastShown = true
                            }
                        }
                    }

                    val pendingProviders = com.oam.zenithmovies.data.provider.RemoteProviderSyncManager
                        .consumePendingUiBannerNames()
                    if (pendingProviders.isNotEmpty()) {
                        if (startupToastShown) delay(2400L)
                        val msg = com.oam.zenithmovies.data.provider.RemoteProviderSyncManager
                            .formatUpdatedBannerText(pendingProviders)
                        ZenithToastManager.show(this@MainActivity, msg, isLong = true)
                    }
                    launch {
                        com.oam.zenithmovies.data.provider.RemoteProviderSyncManager.providerUpdatedEvents
                            .collect { names ->
                                val drained = com.oam.zenithmovies.data.provider.RemoteProviderSyncManager
                                    .consumePendingUiBannerNames()
                                val finalNames = if (drained.isNotEmpty()) drained else names
                                val msg = com.oam.zenithmovies.data.provider.RemoteProviderSyncManager
                                    .formatUpdatedBannerText(finalNames)
                                if (msg.isNotBlank()) {
                                    ZenithToastManager.show(this@MainActivity, msg, isLong = true)
                                }
                            }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(appBackdrop)
                    ) {
                        MainScreen()
                    }
                    com.oam.zenithmovies.ui.common.WafSolverDialog()
                    OtaUpdateModalHost(
                        backdrop = appBackdrop,
                        accentColor = themeAccent,
                        showUpToDateModal = false
                    )
                    LiquidGlassToastHost(
                        backdrop = appBackdrop,
                        bottomPadding = 92.dp
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchDeepLinkIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        isMainForeground = true
        restorePlayerIfMinimizedFromPip()
        lifecycleScope.launch {
            runCatching {
                com.oam.zenithmovies.data.provider.RemoteProviderSyncManager
                    .getInstance(this@MainActivity)
                    .syncProviders(force = false)
            }
        }
    }

    override fun onPause() {
        isMainForeground = false
        super.onPause()
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) {
            runCatching {
                com.oam.zenithmovies.watchtogether.WatchTogetherManager
                    .getInstance(this)
                    .onAppClosing()
            }
        }
        super.onDestroy()
    }

    private fun restorePlayerIfMinimizedFromPip() {
        val activePlayer = PlayerActivity.activePlayerRef?.get()
        if (activePlayer != null && activePlayer.isInPictureInPictureMode) {
            PlayerActivity.wasPipClosedInBackground = false
            PipSessionStore.clearPendingRestore(this)
            return
        }

        val hadMemoryFlag = PlayerActivity.wasPipClosedInBackground
        val persistedSnapshot = PipSessionStore.consumePendingRestore(this)
        if (!hadMemoryFlag && persistedSnapshot == null) return

        PlayerActivity.wasPipClosedInBackground = false

        if (activePlayer != null && !activePlayer.isFinishing && !activePlayer.isDestroyed) {
            try {
                val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val targetTask = am?.appTasks?.firstOrNull { appTask ->
                    val info = appTask.taskInfo
                    val tid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        info.taskId
                    } else {
                        @Suppress("DEPRECATION")
                        info.id
                    }
                    val hasActivities = info.numActivities > 0
                    val isRunning = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.isRunning else true
                    tid != this.taskId && hasActivities && isRunning && (
                        tid == activePlayer.taskId ||
                            info.topActivity?.className == PlayerActivity::class.java.name
                        )
                }
                if (targetTask != null) {
                    targetTask.moveToFront()
                    return
                }
            } catch (_: Exception) {}

            // Clean up dormant background PlayerActivity and re-launch cleanly so only 1 instance exists
            val resumeIntent = persistedSnapshot?.toPlayerIntent(this)
                ?: activePlayer.buildLatestResumeIntent()
            activePlayer.finish()
            try {
                startActivity(resumeIntent)
                return
            } catch (_: Exception) {}
        }

        val restoreIntent = persistedSnapshot?.toPlayerIntent(this)
            ?: PlayerActivity.lastPlayerResumeIntent?.let { Intent(it) }
        if (restoreIntent != null) {
            try {
                startActivity(restoreIntent)
            } catch (_: Exception) {}
        }
    }

    private fun dispatchDeepLinkIntent(targetIntent: Intent?): Boolean {
        if (targetIntent == null) return false
        val dataUri = targetIntent.data
        if (dataUri != null &&
            dataUri.scheme.equals("zenithmovies", ignoreCase = true) &&
            dataUri.host.equals("watch", ignoreCase = true)
        ) {
            val rawRoom = dataUri.path?.trim('/')
                ?.takeIf { it.isNotBlank() }
                ?: dataUri.getQueryParameter("code")
                ?: dataUri.toString()
            val parsed = com.oam.zenithmovies.watchtogether.WatchTogetherRoomCodec.parseRoomInput(rawRoom)
            if (parsed != null) {
                pendingDeepLinkFlow.value = DeepLinkTarget.WatchTogetherRoom(parsed.displayCode)
                targetIntent.data = null
                return true
            }
        }
        val personId = targetIntent.getIntExtra(EXTRA_OPEN_PERSON_ID, -1)
        val personName = targetIntent.getStringExtra(EXTRA_OPEN_PERSON_NAME)?.takeIf { it.isNotBlank() }
        if (personId > 0 && personName != null) {
            pendingDeepLinkFlow.value = DeepLinkTarget.PersonFilmography(
                personId = personId,
                personName = personName,
                profileUrl = targetIntent.getStringExtra(EXTRA_OPEN_PERSON_PROFILE),
                roleHint = targetIntent.getStringExtra(EXTRA_OPEN_PERSON_ROLE)
            )
            targetIntent.removeExtra(EXTRA_OPEN_PERSON_ID)
            return true
        }
        val tmdbId = targetIntent.getIntExtra(EXTRA_OPEN_MEDIA_TMDB_ID, -1)
        if (tmdbId > 0) {
            val isTv = targetIntent.getBooleanExtra(EXTRA_OPEN_MEDIA_IS_TV, false)
            pendingDeepLinkFlow.value = DeepLinkTarget.TitleDetails(tmdbId = tmdbId, isTv = isTv)
            targetIntent.removeExtra(EXTRA_OPEN_MEDIA_TMDB_ID)
            return true
        }
        return false
    }

    sealed interface DeepLinkTarget {
        data class TitleDetails(val tmdbId: Int, val isTv: Boolean) : DeepLinkTarget
        data class PersonFilmography(
            val personId: Int,
            val personName: String,
            val profileUrl: String?,
            val roleHint: String?
        ) : DeepLinkTarget
        data class WatchTogetherRoom(val roomCode: String) : DeepLinkTarget
    }

    companion object {
        const val EXTRA_OPEN_MEDIA_TMDB_ID = "extra_open_media_tmdb_id"
        const val EXTRA_OPEN_MEDIA_IS_TV = "extra_open_media_is_tv"
        const val EXTRA_OPEN_PERSON_ID = "extra_open_person_id"
        const val EXTRA_OPEN_PERSON_NAME = "extra_open_person_name"
        const val EXTRA_OPEN_PERSON_PROFILE = "extra_open_person_profile"
        const val EXTRA_OPEN_PERSON_ROLE = "extra_open_person_role"

        val pendingDeepLinkFlow = kotlinx.coroutines.flow.MutableStateFlow<DeepLinkTarget?>(null)

        @Volatile
        var isMainForeground: Boolean = false
    }
}