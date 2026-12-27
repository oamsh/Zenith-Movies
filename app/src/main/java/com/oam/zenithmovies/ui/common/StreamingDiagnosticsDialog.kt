package com.oam.zenithmovies.ui.common

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.core.content.FileProvider
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnostics
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StreamingDiagnosticsDialog(
    backdrop: LayerBackdrop? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFFB4B4C6) else zenithColors.textSecondary
    val subCardBg = if (isDark) Color(0xFF1C1C28) else zenithColors.surfaceVariant
    val summary by StreamingDiagnostics.uiSummary.collectAsState()
    val netSnapshot = remember(summary) { StreamingDiagnostics.captureNetworkSnapshot() }
    val exportPayload = remember(summary) { StreamingDiagnostics.buildExportPayload() }

    val saveJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    val json = StreamingDiagnostics.exportJson()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        if (ok) "Diagnostics JSON saved" else "Failed to save JSON",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val saveCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    val csv = StreamingDiagnostics.exportCsv()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        if (ok) "Diagnostics CSV saved" else "Failed to save CSV",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        shape = RoundedCornerShape(22.dp),
        overlayPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 20.dp),
        blurRadius = 24.dp,
        refractionHeight = 14.dp,
        refractionAmount = 28.dp,
        surfaceTint = zenithColors.glassModalTint,
        fallbackTint = zenithColors.glassModalFallbackTint,
        cardModifier = Modifier
            .fillMaxWidth(0.94f)
            .heightIn(max = 640.dp)
    ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.BugReport,
                        contentDescription = null,
                        tint = zenithColors.accent,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Streaming Diagnostics",
                        color = modalTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = modalTextSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Enable switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Capture Telemetry", color = modalTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Logs DNS, TLS, TTFB, throughput, buffer & switches (no credentials)",
                            color = modalTextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                    Switch(
                        checked = summary.enabled,
                        onCheckedChange = { StreamingDiagnostics.setEnabled(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = zenithColors.accent
                        )
                    )
                }

                HorizontalDivider(color = zenithColors.divider, modifier = Modifier.padding(vertical = 10.dp))

                // Live summary box
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(subCardBg)
                        .padding(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Network: ${netSnapshot.networkType} (${netSnapshot.connectionStatus}) · VPN detected: ${if (netSnapshot.detectedVpnActive) "YES" else "NO"}",
                            color = modalTextPrimary,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "Recorded: ${summary.sessionCount} sessions · ${summary.httpEventCount} HTTP · ${summary.playerEventCount} Player events",
                            color = modalTextSecondary,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "Host: ${summary.activeSessionHost ?: "-"} · IP: ${summary.lastResolvedIp ?: "-"} · TTFB: ${summary.lastTtfbMs?.let { "${it}ms" } ?: "-"} · Speed: ${summary.lastThroughputMbps?.let { "$it Mbps" } ?: "-"}",
                            color = if (isDark) Color(0xFF8CD9A8) else Color(0xFF15803D),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text("Test Scenario Tag (A / B / C)", color = modalTextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                StreamingDiagnostics.TestScenarioTag.entries.forEach { tag ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { StreamingDiagnostics.setScenarioTag(tag) }
                            .padding(vertical = 4.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = summary.scenarioTag == tag,
                            onClick = { StreamingDiagnostics.setScenarioTag(tag) },
                            colors = RadioButtonDefaults.colors(selectedColor = zenithColors.accent)
                        )
                        Text(tag.label, color = modalTextPrimary, fontSize = 13.sp)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("VPN Test Status Override", color = modalTextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StreamingDiagnostics.ManualVpnStatus.entries.forEach { vpn ->
                        val selected = summary.manualVpnStatus == vpn
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) zenithColors.accent else zenithColors.chipUnselected,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { StreamingDiagnostics.setManualVpnStatus(vpn) }
                        ) {
                            Text(
                                text = when (vpn) {
                                    StreamingDiagnostics.ManualVpnStatus.AUTO -> "Auto"
                                    StreamingDiagnostics.ManualVpnStatus.VPN_OFF -> "VPN OFF"
                                    StreamingDiagnostics.ManualVpnStatus.VPN_ON -> "VPN ON"
                                },
                                color = if (selected) zenithColors.onAccent else modalTextPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
                            )
                        }
                    }
                }

                if (exportPayload.scenarioComparison.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Scenario Comparison Summary", color = modalTextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    exportPayload.scenarioComparison.forEach { sc ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(subCardBg)
                                .padding(10.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(sc.scenarioTag, color = modalTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "Sessions: ${sc.sessionCount} · Avg TTFB: ${sc.avgTtfbMs?.let { "${it}ms" } ?: "-"} · Avg Speed: ${sc.avgThroughputMbps?.let { "$it Mbps" } ?: "-"}",
                                    color = modalTextSecondary,
                                    fontSize = 11.5.sp
                                )
                                Text(
                                    "Stalls: ${sc.totalBufferingCount} (${sc.totalBufferingMs}ms) · IPs: ${sc.distinctResolvedIps.size} · Errors: ${if (sc.httpErrorCounts.isEmpty()) "0" else sc.httpErrorCounts}",
                                    color = modalTextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { shareExportFile(context, StreamingDiagnostics.ExportFormat.JSON) },
                        colors = ButtonDefaults.buttonColors(containerColor = zenithColors.accent, contentColor = zenithColors.onAccent),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share JSON", fontSize = 12.sp)
                    }
                    Button(
                        onClick = { shareExportFile(context, StreamingDiagnostics.ExportFormat.CSV) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = zenithColors.chipUnselected,
                            contentColor = modalTextPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share CSV", fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                val stamp = remember { SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { saveJsonLauncher.launch("zenith_diag_$stamp.json") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, tint = modalTextPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save JSON", color = modalTextPrimary, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { saveCsvLauncher.launch("zenith_diag_$stamp.csv") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, tint = modalTextPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save CSV", color = modalTextPrimary, fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        StreamingDiagnostics.clearAll()
                        Toast.makeText(context, "Diagnostic logs cleared", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val clearColor = if (isDark) Color(0xFFFF7A7A) else Color(0xFFB91C1C)
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = clearColor, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear Recorded Logs", color = clearColor, fontSize = 12.sp)
                }
            }
    }
}

private fun shareExportFile(context: Context, format: StreamingDiagnostics.ExportFormat) {
    runCatching {
        val file = StreamingDiagnostics.saveExportToCacheFile(context, format)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "ZenithMovies Streaming Diagnostics (${format.ext.uppercase()})")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Export Streaming Diagnostics"))
    }.onFailure {
        Toast.makeText(context, "Unable to export diagnostics: ${it.message}", Toast.LENGTH_SHORT).show()
    }
}
