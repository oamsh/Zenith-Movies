package com.oam.zenithmovies.ui.common

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.core.network.UserAgent
import com.oam.zenithmovies.core.network.WafResolver
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlinx.coroutines.delay

/**
 * Interactive Cloudflare & WAF Solver Dialog.
 *
 * Implements Vega's `WafWebViewDialog.tsx` in Jetpack Compose:
 * - Loads the target page inside an isolated WebView.
 * - Monitors for Cloudflare `cf_clearance` cookie issuance in real-time.
 * - Automatically auto-resolves and dismisses as soon as the anti-bot challenge passes.
 * - Allows manual "Done" confirmation if required.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WafSolverDialog() {
    val context = LocalContext.current
    val challenge by WafResolver.activeChallenge.collectAsState()
    val activeChallenge = challenge ?: return

    var isLoading by remember(activeChallenge.id) { mutableStateOf(true) }
    var webViewInstance by remember(activeChallenge.id) { mutableStateOf<WebView?>(null) }
    var hasResolved by remember(activeChallenge.id) { mutableStateOf(false) }

    var pageFinishedAtMs by remember(activeChallenge.id) { mutableStateOf(0L) }

    fun checkAndResolve(forceManual: Boolean = false) {
        if (hasResolved) return
        CookieSyncManager.flush()
        val cookies = CookieManager.getInstance().getCookie(activeChallenge.url) ?: ""
        val targetCookie = activeChallenge.waitForCookie

        if (cookies.contains(targetCookie)) {
            webViewInstance?.evaluateJavascript(
                "(function(){return JSON.stringify({title:document.title||'',html:document.documentElement?document.documentElement.outerHTML:''});})();"
            ) { rawJson ->
                if (hasResolved) return@evaluateJavascript
                val unescaped = rawJson
                    ?.takeIf { it != "null" }
                    ?.removeSurrounding("\"")
                    ?.replace("\\\\", "\\")
                    ?.replace("\\\"", "\"")
                    ?.replace("\\n", "\n")
                    .orEmpty()
                val lower = unescaped.lowercase()
                val stillOnChallenge = lower.contains("just a moment") ||
                    lower.contains("attention required") ||
                    lower.contains("challenge-form") ||
                    lower.contains("cf-challenge-running")
                // Do not tear down the WebView mid-reload while Cloudflare is still transitioning to the target page
                if (!forceManual && (stillOnChallenge || (isLoading && lower.isBlank()))) {
                    return@evaluateJavascript
                }
                // Let verification hosts finish executing post-Turnstile JS beacons/redirects briefly
                if (!forceManual && activeChallenge.host.startsWith("userver.", ignoreCase = true)) {
                    val settledMs = if (pageFinishedAtMs > 0L) System.currentTimeMillis() - pageFinishedAtMs else 0L
                    if (isLoading || settledMs < 900L) {
                        return@evaluateJavascript
                    }
                }
                hasResolved = true
                CookieSyncManager.storeWafCookies(activeChallenge.url, cookies)
                ZenithHaptics.success(context)
                val ua = webViewInstance?.settings?.userAgentString ?: UserAgent.MODERN_MOBILE_CHROME
                WafResolver.completeChallenge(
                    challengeId = activeChallenge.id,
                    result = WafResolver.WafResult(
                        url = activeChallenge.url,
                        userAgent = ua,
                        cookies = cookies,
                        html = unescaped
                    )
                )
            }
        }
    }

    // Auto-polling for background cookie updates (every 800ms matching Vega)
    LaunchedEffect(activeChallenge.id) {
        while (!hasResolved) {
            delay(800)
            checkAndResolve()
        }
    }

    Dialog(
        onDismissRequest = {
            WafResolver.cancelChallenge(activeChallenge.id)
        },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = ZenithTheme.colors.surface,
            border = BorderStroke(1.dp, ZenithTheme.colors.cardBorder),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .height(520.dp)
                .padding(vertical = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(ZenithTheme.colors.accentSoft, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = ZenithTheme.colors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeChallenge.title,
                            color = ZenithTheme.colors.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = activeChallenge.description,
                            color = ZenithTheme.colors.textSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }

                    if (isLoading) {
                        CircularProgressIndicator(
                            color = ZenithTheme.colors.accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier
                                .size(20.dp)
                                .padding(end = 6.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            ZenithHaptics.click(context)
                            WafResolver.cancelChallenge(activeChallenge.id)
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel",
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // WebView Container
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                CookieSyncManager.attachToWebView(this)
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    useWideViewPort = true
                                    loadWithOverviewMode = true
                                    cacheMode = WebSettings.LOAD_DEFAULT
                                    userAgentString = activeChallenge.headers["User-Agent"] ?: UserAgent.MODERN_MOBILE_CHROME
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        isLoading = true
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        isLoading = false
                                        pageFinishedAtMs = System.currentTimeMillis()
                                        checkAndResolve()
                                    }

                                    override fun onLoadResource(view: WebView?, url: String?) {
                                        super.onLoadResource(view, url)
                                    }
                                }

                                val headers = HashMap<String, String>()
                                headers.putAll(activeChallenge.headers)
                                loadUrl(activeChallenge.url, headers)
                                webViewInstance = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Bottom Action Button
                Button(
                    onClick = {
                        ZenithHaptics.click(context)
                        checkAndResolve(forceManual = true)
                        if (!hasResolved) {
                            // Force resolve with whatever cookies are present
                            val cookies = CookieManager.getInstance().getCookie(activeChallenge.url) ?: ""
                            webViewInstance?.evaluateJavascript("(function(){return document.documentElement.outerHTML;})();") { html ->
                                val cleanHtml = html?.removeSurrounding("\"")
                                    ?.replace("\\\"", "\"")
                                    ?.replace("\\n", "\n")
                                    ?: ""
                                val ua = webViewInstance?.settings?.userAgentString ?: UserAgent.MODERN_MOBILE_CHROME
                                WafResolver.completeChallenge(
                                    challengeId = activeChallenge.id,
                                    result = WafResolver.WafResult(
                                        url = activeChallenge.url,
                                        userAgent = ua,
                                        cookies = cookies,
                                        html = cleanHtml
                                    )
                                )
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ZenithTheme.colors.accent,
                        contentColor = ZenithTheme.colors.onAccent
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = ZenithTheme.colors.onAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Done & Continue",
                        color = ZenithTheme.colors.onAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }

    DisposableEffect(activeChallenge.id) {
        onDispose {
            webViewInstance?.stopLoading()
            webViewInstance?.destroy()
        }
    }
}
