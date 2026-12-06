package com.martinhammer.tickdroid.ui.auth

import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/** True when the device has a usable Android System WebView. */
internal fun isWebViewAvailable(): Boolean =
    runCatching { WebView.getCurrentWebViewPackage() }.getOrNull() != null

/**
 * In-app browser for the Login Flow v2 grant URL. Keeping the flow in a WebView we own
 * means the sign-in UI disappears as soon as the poll returns a grant (the Nextcloud
 * "Account connected" page has no way to close a regular browser tab itself).
 *
 * The user can hand off to the system browser if needed (e.g. for passkey/WebAuthn SSO
 * that WebView can't complete); the auth screen then shows its waiting card instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserLoginScreen(
    grantUrl: String,
    onOpenExternal: () -> Unit,
    onCancel: () -> Unit,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }

    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onCancel()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sign in") },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel sign-in")
                    }
                },
                actions = {
                    TextButton(onClick = onOpenExternal) {
                        Text("Open in browser")
                    }
                },
            )
        },
    ) { padding ->
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            factory = { context ->
                val view = WebView(context)
                view.layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                view.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                }
                CookieManager.getInstance().apply {
                    setAcceptCookie(true)
                    setAcceptThirdPartyCookies(view, true)
                }
                view.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        webView: WebView,
                        request: WebResourceRequest,
                    ): Boolean {
                        // Stay on HTTPS inside the WebView and don't hand off to
                        // other apps/schemes. Invalid certs still fail closed.
                        return request.url.scheme != "https"
                    }
                }
                view.webChromeClient = WebChromeClient()
                view.loadUrl(grantUrl)
                webView = view
                view
            },
            onRelease = { it.destroy() },
        )
    }
}
