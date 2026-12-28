package com.ggtech.scultastudio.ui.components

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream

private const val PREVIEW_HOST = "sculta.local"
private const val PREVIEW_VIEWER_URL = "https://$PREVIEW_HOST/viewer.html"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ScultaWebPreview(
    glbFile: File?,
    workspacePath: String,
    previewVersion: Long,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var pageLoaded by remember { mutableStateOf(false) }
    var lastPushedVersion by remember { mutableLongStateOf(-1L) }
    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    val currentWorkspace by rememberUpdatedState(workspacePath)

    AndroidView(
        modifier = modifier,
        factory = {
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        pageLoaded = true
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest
                    ): WebResourceResponse? {
                        val url = request.url
                        if (url.host != PREVIEW_HOST) return null
                        val path = url.path ?: return null

                        val headers = mapOf(
                            "Access-Control-Allow-Origin" to "*",
                            "Cache-Control" to "no-store"
                        )

                        if (path == "/viewer.html") {
                            return WebResourceResponse(
                                "text/html",
                                "utf-8",
                                200,
                                "OK",
                                headers,
                                context.assets.open("sculta_viewer.html")
                            )
                        }

                        if (path == "/model-viewer.min.js") {
                            return try {
                                WebResourceResponse(
                                    "application/javascript",
                                    "utf-8",
                                    200,
                                    "OK",
                                    headers,
                                    context.assets.open("model-viewer.min.js")
                                )
                            } catch (_: Exception) {
                                null
                            }
                        }

                        if (path.startsWith("/models/")) {
                            val requestedName = path.removePrefix("/models/")
                            val baseDir = File(currentWorkspace)
                            val target = File(baseDir, requestedName)
                            if (target.exists() &&
                                target.canonicalPath.startsWith(baseDir.canonicalPath)
                            ) {
                                return WebResourceResponse(
                                    "model/gltf-binary",
                                    null,
                                    200,
                                    "OK",
                                    headers,
                                    FileInputStream(target)
                                )
                            }
                        }
                        return null
                    }
                }
                loadUrl(PREVIEW_VIEWER_URL)
                webViewRef.value = this
            }
        }
    )

    LaunchedEffect(pageLoaded, glbFile, previewVersion) {
        val wv = webViewRef.value ?: return@LaunchedEffect
        if (!pageLoaded) return@LaunchedEffect

        if (glbFile == null || previewVersion == 0L) {
            if (lastPushedVersion != 0L) {
                lastPushedVersion = 0L
                wv.evaluateJavascript("window.clearGlb();", null)
            }
        } else if (previewVersion != lastPushedVersion) {
            lastPushedVersion = previewVersion
            val modelUrl = "https://$PREVIEW_HOST/models/${glbFile.name}?v=$previewVersion"
            val quotedUrl = JSONObject.quote(modelUrl)
            wv.evaluateJavascript("window.loadGlb($quotedUrl);", null)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef.value?.destroy()
            webViewRef.value = null
        }
    }
}
