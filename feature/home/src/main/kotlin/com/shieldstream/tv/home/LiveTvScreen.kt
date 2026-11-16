package com.shieldstream.tv.home

import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private const val LIVE_TV_PORTAL_URL = "https://www.fctv33go.monster/es"

/**
 * Carga el portal deportivo original dentro de D+. Los eventos y sus destinos
 * se obtienen directamente de la web, por lo que no mantenemos enlaces estáticos.
 */
@Composable
internal fun LiveTvScreen() {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
    }

    AndroidView(
        modifier = Modifier.fillMaxSize().background(Color(0xFF080D16)),
        factory = { viewContext ->
            WebView(viewContext).apply {
                webView = this
                isFocusable = true
                isFocusableInTouchMode = true

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    javaScriptCanOpenWindowsAutomatically = true
                    setSupportMultipleWindows(true)
                    mediaPlaybackRequiresUserGesture = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    allowFileAccess = false
                    allowContentAccess = false
                    loadsImagesAutomatically = true
                }

                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean {
                        val scheme = request.url.scheme?.lowercase()
                        // Mantiene la navegación web dentro de D+ y bloquea esquemas externos.
                        return scheme != "https" && scheme != "http"
                    }

                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        isLoading = true
                        loadFailed = false
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        isLoading = false
                        canGoBack = view.canGoBack()
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        if (request.isForMainFrame) {
                            isLoading = false
                            loadFailed = true
                        }
                    }

                    override fun onReceivedSslError(
                        view: WebView,
                        handler: SslErrorHandler,
                        error: SslError,
                    ) {
                        // No se ignoran errores de certificado.
                        handler.cancel()
                        isLoading = false
                        loadFailed = true
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView, newProgress: Int) {
                        isLoading = newProgress < 100
                    }

                    // Algunos botones del portal abren el reproductor mediante
                    // target="_blank" o window.open(). Redirigimos esa ventana
                    // al WebView principal para mantener el vídeo dentro de D+.
                    override fun onCreateWindow(
                        view: WebView,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: android.os.Message,
                    ): Boolean {
                        val mainWebView = webView ?: return false
                        val popup = WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    popupView: WebView,
                                    request: WebResourceRequest,
                                ): Boolean {
                                    val scheme = request.url.scheme?.lowercase()
                                    if (scheme == "https" || scheme == "http") {
                                        mainWebView.post {
                                            mainWebView.loadUrl(request.url.toString())
                                        }
                                    }
                                    return true
                                }

                                override fun onPageStarted(
                                    popupView: WebView,
                                    url: String?,
                                    favicon: Bitmap?,
                                ) {
                                    if (!url.isNullOrBlank() && url != "about:blank") {
                                        mainWebView.post { mainWebView.loadUrl(url) }
                                    }
                                }
                            }
                        }
                        val transport = resultMsg.obj as WebView.WebViewTransport
                        transport.webView = popup
                        resultMsg.sendToTarget()
                        return true
                    }
                }

                loadUrl(LIVE_TV_PORTAL_URL)
            }
        },
        update = { view ->
            if (webView !== view) webView = view
        },
    )

    if (isLoading && !loadFailed) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0x66080D16)),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = Color(0xFFF5B942))
        }
    }

    if (loadFailed) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0xEE080D16)).padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "No se ha podido cargar el portal deportivo.",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                )
                Button(onClick = {
                    loadFailed = false
                    isLoading = true
                    webView?.reload()
                }) {
                    Text("Reintentar")
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                webChromeClient = null
                destroy()
            }
            webView = null
        }
    }
}
