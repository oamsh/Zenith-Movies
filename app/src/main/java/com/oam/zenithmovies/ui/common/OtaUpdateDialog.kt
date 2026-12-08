package com.oam.zenithmovies.ui.common

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.oam.zenithmovies.BuildConfig
import com.oam.zenithmovies.data.update.OtaUiState
import com.oam.zenithmovies.data.update.OtaUpdateManager
import com.oam.zenithmovies.data.update.UpdateManifest
import java.io.File
import java.util.Locale

/**
 * Global OTA Update dialog host rendering optional, mandatory, progress, verification,
 * permission-guidance, and ready-to-install screens consistently with Zenith Movies' UI.
 */
@Composable
fun OtaUpdateModalHost(
    accentColor: Color = Color(0xFFE50914),
    showUpToDateModal: Boolean = false,
    onDismissUpToDateModal: () -> Unit = {}
) {
    val context = LocalContext.current
    val otaManager = remember { OtaUpdateManager.getInstance(context) }
    val state by otaManager.uiState.collectAsState()

    var pendingInstallFile by remember { mutableStateOf<File?>(null) }
    var showUnknownSourcePrompt by remember { mutableStateOf(false) }

    val installResultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_CANCELED) {
            Toast.makeText(
                context,
                "Installation cancelled. You can install the verified update anytime.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        showUnknownSourcePrompt = false
        val targetFile = pendingInstallFile
        pendingInstallFile = null
        if (targetFile != null && otaManager.canRequestPackageInstalls()) {
            runCatching {
                installResultLauncher.launch(otaManager.buildInstallIntent(targetFile))
            }.onFailure { err ->
                Toast.makeText(context, "Could not open installer: ${err.message}", Toast.LENGTH_LONG).show()
            }
        } else if (targetFile != null) {
            Toast.makeText(
                context,
                "Allow 'Install unknown apps' for Zenith Movies to install this update.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun triggerSafeSystemInstall(apkFile: File) {
        if (!otaManager.canRequestPackageInstalls()) {
            pendingInstallFile = apkFile
            showUnknownSourcePrompt = true
            return
        }
        runCatching {
            installResultLauncher.launch(otaManager.buildInstallIntent(apkFile))
        }.onFailure { err ->
            Toast.makeText(context, "Unable to launch package installer: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    if (showUnknownSourcePrompt) {
        Dialog(
            onDismissRequest = {
                showUnknownSourcePrompt = false
                pendingInstallFile = null
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            OtaCardSurface(accentColor = accentColor) {
                IconHeaderRow(
                    icon = Icons.Default.Security,
                    accentColor = accentColor,
                    title = "Allow App Updates",
                    badgeText = "ANDROID PERMISSION"
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Android requires your permission to let Zenith Movies install verified APK updates. Tap below to open App Install Settings, enable 'Allow from this source', then return.",
                    color = Color(0xFFB4B6C4),
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Spacer(modifier = Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            showUnknownSourcePrompt = false
                            pendingInstallFile = null
                        },
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Not Now", color = Color.White)
                    }
                    Button(
                        onClick = {
                            runCatching {
                                unknownSourcesLauncher.launch(otaManager.buildUnknownSourcesSettingsIntent())
                            }.onFailure {
                                showUnknownSourcePrompt = false
                                Toast.makeText(context, "Open Settings -> Apps -> Zenith Movies -> Install unknown apps", Toast.LENGTH_LONG).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Open Settings", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    when (val cur = state) {
        is OtaUiState.Available -> {
            UpdatePromptDialog(
                manifest = cur.manifest,
                isMandatory = cur.isMandatory,
                accentColor = accentColor,
                onDownload = { otaManager.startDownload(cur.manifest, cur.isMandatory) },
                onLater = { otaManager.dismissOptionalUpdate() }
            )
        }

        is OtaUiState.Downloading -> {
            val dismissable = !cur.isMandatory
            Dialog(
                onDismissRequest = {},
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false
                )
            ) {
                BackHandler(enabled = true) {
                    if (dismissable) otaManager.cancelDownload()
                }
                OtaCardSurface(accentColor = accentColor) {
                    IconHeaderRow(
                        icon = Icons.Default.Download,
                        accentColor = accentColor,
                        title = "Downloading Update v${cur.manifest.versionName}",
                        badgeText = if (cur.isMandatory) "REQUIRED" else "OTA"
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    if (cur.progressFraction >= 0f) {
                        LinearProgressIndicator(
                            progress = { cur.progressFraction },
                            color = accentColor,
                            trackColor = Color.White.copy(alpha = 0.14f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        val pct = (cur.progressFraction * 100f).toInt().coerceIn(0, 100)
                        Text(
                            text = "${formatMb(cur.downloadedBytes)} / ${formatMb(cur.totalBytes)} ($pct%)",
                            color = Color(0xFFB4B6C4),
                            fontSize = 12.sp
                        )
                    } else {
                        LinearProgressIndicator(
                            color = accentColor,
                            trackColor = Color.White.copy(alpha = 0.14f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${formatMb(cur.downloadedBytes)} downloaded...",
                            color = Color(0xFFB4B6C4),
                            fontSize = 12.sp
                        )
                    }
                    if (!cur.isMandatory) {
                        Spacer(modifier = Modifier.height(14.dp))
                        OutlinedButton(
                            onClick = { otaManager.cancelDownload() },
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Cancel Download", color = Color.White)
                        }
                    }
                }
            }
        }

        is OtaUiState.Verifying -> {
            Dialog(
                onDismissRequest = {},
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false
                )
            ) {
                OtaCardSurface(accentColor = accentColor) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = accentColor,
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = "Verifying APK Security...",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Checking SHA-256 checksum & signing certificate",
                                color = Color(0xFFA5A8B8),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        is OtaUiState.ReadyToInstall -> {
            Dialog(
                onDismissRequest = { if (!cur.isMandatory) otaManager.dismissOptionalUpdate() },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    dismissOnBackPress = !cur.isMandatory,
                    dismissOnClickOutside = !cur.isMandatory
                )
            ) {
                BackHandler(enabled = cur.isMandatory) {}
                OtaCardSurface(accentColor = accentColor) {
                    IconHeaderRow(
                        icon = Icons.Default.InstallMobile,
                        accentColor = accentColor,
                        title = "Ready to Install v${cur.manifest.versionName}",
                        badgeText = "VERIFIED"
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "SHA-256 checksum and app signature verified. Installing preserves all your watch history, servers, and downloads.",
                        color = Color(0xFFB4B6C4),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!cur.isMandatory) {
                            OutlinedButton(
                                onClick = { otaManager.dismissOptionalUpdate() },
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Later", color = Color.White)
                            }
                        }
                        Button(
                            onClick = { triggerSafeSystemInstall(cur.apkFile) },
                            colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Install Update", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        is OtaUiState.Error -> {
            val manifest = cur.manifest
            val showModal = cur.isMandatory || manifest != null
            if (showModal) {
                Dialog(
                    onDismissRequest = { if (!cur.isMandatory) otaManager.resetErrorOrUpToDateState() },
                    properties = DialogProperties(
                        usePlatformDefaultWidth = false,
                        dismissOnBackPress = !cur.isMandatory,
                        dismissOnClickOutside = !cur.isMandatory
                    )
                ) {
                    BackHandler(enabled = cur.isMandatory) {}
                    OtaCardSurface(accentColor = accentColor) {
                        IconHeaderRow(
                            icon = Icons.Default.ErrorOutline,
                            accentColor = Color(0xFFFF6B6B),
                            title = "Update Failed",
                            badgeText = if (cur.isMandatory) "REQUIRED" else "ERROR"
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = cur.message,
                            color = Color(0xFFD0D2DC),
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (!cur.isMandatory) {
                                OutlinedButton(
                                    onClick = { otaManager.resetErrorOrUpToDateState() },
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Close", color = Color.White)
                                }
                            }
                            if (cur.canRetry && manifest != null) {
                                Button(
                                    onClick = { otaManager.startDownload(manifest, cur.isMandatory) },
                                    colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Retry Download", color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        is OtaUiState.UpToDate -> {
            if (showUpToDateModal) {
                Dialog(
                    onDismissRequest = {
                        otaManager.resetErrorOrUpToDateState()
                        onDismissUpToDateModal()
                    },
                    properties = DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    OtaCardSurface(accentColor = accentColor) {
                        IconHeaderRow(
                            icon = Icons.Default.CheckCircle,
                            accentColor = Color(0xFF46D369),
                            title = "You're Up to Date",
                            badgeText = "v${cur.currentVersionName}"
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Zenith Movies v${cur.currentVersionName} (build ${cur.currentVersionCode}) is already the latest version available.",
                            color = Color(0xFFB4B6C4),
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = {
                                otaManager.resetErrorOrUpToDateState()
                                onDismissUpToDateModal()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("OK", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        OtaUiState.Idle, OtaUiState.Checking -> Unit
    }
}

@Composable
private fun UpdatePromptDialog(
    manifest: UpdateManifest,
    isMandatory: Boolean,
    accentColor: Color,
    onDownload: () -> Unit,
    onLater: () -> Unit
) {
    Dialog(
        onDismissRequest = { if (!isMandatory) onLater() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isMandatory,
            dismissOnClickOutside = !isMandatory
        )
    ) {
        BackHandler(enabled = isMandatory) {}
        OtaCardSurface(accentColor = accentColor) {
            IconHeaderRow(
                icon = Icons.Default.SystemUpdate,
                accentColor = accentColor,
                title = "New Version Available",
                badgeText = if (isMandatory) "MANDATORY" else "v${manifest.versionName}"
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Current: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})  →  Latest: v${manifest.versionName} (${manifest.versionCode})",
                color = Color(0xFF9EA2B3),
                fontSize = 12.sp
            )
            if (isMandatory) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "This update is required to continue using Zenith Movies smoothly.",
                    color = accentColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (manifest.releaseNotes.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White.copy(alpha = 0.05f),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.1f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "What's New",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = manifest.releaseNotes,
                            color = Color(0xFFC5C7D4),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!isMandatory) {
                    TextButton(
                        onClick = onLater,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Update Later", color = Color(0xFFB4B6C4), fontWeight = FontWeight.Medium)
                    }
                }
                Button(
                    onClick = onDownload,
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Download & Install", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun OtaCardSurface(
    accentColor: Color,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF13141E),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        shadowElevation = 24.dp,
        modifier = Modifier
            .fillMaxWidth(0.90f)
            .padding(vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun IconHeaderRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accentColor: Color,
    title: String,
    badgeText: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(accentColor.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.weight(1f)
        )
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = accentColor.copy(alpha = 0.16f)
        ) {
            Text(
                text = badgeText,
                color = accentColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

private fun formatMb(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
