package com.oam.zenithmovies.streaming.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import com.oam.zenithmovies.core.network.CookieSyncManager
import com.oam.zenithmovies.core.network.UserAgent
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.ui.common.ZenithToastManager

/**
 * Launches the active stream inside an external video player app (e.g. VLC, MX Player, MPV)
 * forwarding custom HTTP headers and cookies, matching Vega's external player fallback.
 */
object ExternalPlayerLauncher {

    private const val TAG = "ExternalPlayerLauncher"

    fun openStreamInExternalPlayer(
        context: Context,
        stream: StreamItem,
        displayTitle: String? = null
    ): Boolean {
        val rawUrl = stream.url.trim()
        if (rawUrl.isBlank()) {
            ZenithToastManager.show(context, "No stream URL available for external player.")
            return false
        }

        return try {
            val uri = Uri.parse(rawUrl)
            val resolvedHeaders = LinkedHashMap<String, String>()
            stream.headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) {
                    resolvedHeaders[k] = v
                }
            }
            if (resolvedHeaders.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                resolvedHeaders["User-Agent"] = UserAgent.MODERN_MOBILE_CHROME
            }
            val cookie = stream.cookie?.takeIf { it.isNotBlank() } ?: CookieSyncManager.getCookie(rawUrl)
            if (!cookie.isNullOrBlank() && resolvedHeaders.keys.none { it.equals("Cookie", ignoreCase = true) }) {
                resolvedHeaders["Cookie"] = cookie
            }

            val title = displayTitle?.takeIf { it.isNotBlank() }
                ?: stream.title.takeIf { it.isNotBlank() }
                ?: stream.serverName

            val headersArray = ArrayList<String>(resolvedHeaders.size * 2)
            val headersBundle = Bundle()
            resolvedHeaders.forEach { (k, v) ->
                headersBundle.putString(k, v)
                headersArray.add(k)
                headersArray.add(v)
            }

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra("title", title)
                putExtra("android.media.intent.extra.HTTP_HEADERS", headersBundle)
                putExtra("headers", headersArray.toTypedArray())
            }

            val chooser = Intent.createChooser(intent, "Open with External Player (VLC / MX Player)").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            Log.i(TAG, "Launched external player chooser for [$title] (${stream.serverName})")
            true
        } catch (e: Exception) {
            Log.w(TAG, "No external video player available: ${e.message}")
            ZenithToastManager.show(
                context,
                "No external player installed (try installing VLC or MX Player).",
                isLong = true
            )
            false
        }
    }
}
