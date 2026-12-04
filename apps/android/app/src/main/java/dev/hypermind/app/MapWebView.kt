package dev.hypermind.app

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URI
import java.net.URLEncoder

/** Port of the HyperMind web app next to the API (apps/web/vite.config.ts serves it on 3000). */
private const val WEB_PORT = 3000

/**
 * Address of the web app's map page for this session, or null if the API address cannot be read.
 * The web app runs on the same host as the API (USB phone: `adb reverse tcp:3000 tcp:3000`;
 * emulator: 10.0.2.2). The session travels in the URL fragment, which is never sent to a server;
 * the web app stores it and removes it from the address (apps/web/src/main.tsx).
 */
internal fun embedMapUrl(apiUrl: String, token: String, teamId: String): String? {
    val api = runCatching { URI(apiUrl.trim()) }.getOrNull() ?: return null
    val host = api.host ?: return null
    if (api.scheme !in setOf("http", "https") || token.isBlank() || teamId.isBlank()) return null
    val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
    return "${api.scheme}://$host:$WEB_PORT/embed/map#token=${enc(token)}&team=${enc(teamId)}"
}

/**
 * The web app's 3D map (three.js) inside the app, so phone and web show the same map.
 * Calls [onUnavailable] if the page cannot be loaded, so the caller can show the native map.
 */
@SuppressLint("SetJavaScriptEnabled") // the page is our own web app; other sites open in the browser
@Composable
internal fun WebMap(url: String, onUnavailable: (String) -> Unit, modifier: Modifier = Modifier) {
    val origin = remember(url) { URI(url).let { "${it.scheme}://${it.host}:${it.port}" } }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true // three.js and the React app
                settings.domStorageEnabled = true // the web app keeps the session in sessionStorage
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val target = request.url.toString()
                        if (target.startsWith(origin)) return false
                        // Saved items link to other sites: open those in the browser, not in the map.
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                        } catch (_: ActivityNotFoundException) {
                            // no browser installed: stay on the map
                        }
                        return true
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) onUnavailable(error.description?.toString() ?: "Map page unavailable")
                    }
                }
                loadUrl(url)
            }
        },
        onRelease = { it.destroy() },
    )
}
