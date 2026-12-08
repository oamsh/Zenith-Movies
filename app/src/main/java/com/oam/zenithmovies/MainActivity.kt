package com.oam.zenithmovies

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.ui.screens.main.MainScreen
import com.oam.zenithmovies.ui.screens.player.PipSessionStore
import com.oam.zenithmovies.ui.screens.player.PlayerActivity
import androidx.compose.runtime.collectAsState
import com.oam.zenithmovies.data.remoteconfig.RemoteConfigManager
import com.oam.zenithmovies.ui.common.OtaUpdateModalHost
import com.oam.zenithmovies.ui.theme.ZenithMoviesTheme

class MainActivity : ComponentActivity() {

    private val requestNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            // Notification permission result handled
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CookieSyncManager.initialize()
        enableEdgeToEdge()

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
            val accentColor = remoteConfigState.value.resolvedAccentColor()
            ZenithMoviesTheme(accentColorOverride = accentColor) {
                MainScreen()
                com.oam.zenithmovies.ui.common.WafSolverDialog()
                OtaUpdateModalHost(
                    accentColor = accentColor,
                    showUpToDateModal = true
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isMainForeground = true
        restorePlayerIfMinimizedFromPip()
    }

    override fun onPause() {
        isMainForeground = false
        super.onPause()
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

    companion object {
        @Volatile
        var isMainForeground: Boolean = false
    }
}