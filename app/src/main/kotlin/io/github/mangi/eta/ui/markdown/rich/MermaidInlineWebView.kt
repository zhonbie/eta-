package io.github.mangi.eta.ui.markdown.rich

import android.annotation.SuppressLint
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 聊天流内联 Mermaid 渲染 WebView：
 * - 仅加载本地 `assets/mermaid/mermaid_inline.html`，复用离线 mermaid.min.js；
 * - 与全屏预览一致的离线安全策略：禁网络、禁 DOM storage、禁图片、禁跨源文件访问；
 * - 只允许访问 `file:///android_asset/mermaid/`，其余请求一律返回空响应；
 * - JS 桥仅在本地受信任页面生命周期内挂载，销毁时移除并释放 WebView。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MermaidInlineWebView(
    code: String,
    isDark: Boolean,
    backgroundColor: Color,
    onRenderStateChange: (MermaidInlineRenderState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnRenderStateChange = rememberUpdatedState(onRenderStateChange)
    val backgroundArgb = backgroundColor.toArgb()
    val backgroundCss = remember(backgroundArgb) { mermaidInlineBackgroundCss(backgroundArgb) }
    val destroyed = remember { AtomicBoolean(false) }
    var pageLoaded by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(pageLoaded, code, isDark, backgroundCss, webViewRef) {
        val view = webViewRef ?: return@LaunchedEffect
        if (!pageLoaded || destroyed.get()) return@LaunchedEffect
        currentOnRenderStateChange.value(MermaidInlineRenderState.Rendering)
        view.evaluateJavascript(
            buildMermaidInlineRenderScript(code, isDark, backgroundCss),
            null,
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            destroyed.set(true)
            val view = webViewRef
            webViewRef = null
            if (view != null) {
                view.stopLoading()
                view.removeJavascriptInterface(MERMAID_BRIDGE_NAME)
                view.loadUrl("about:blank")
                view.removeAllViews()
                view.destroy()
            }
        }
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            val webView = WebView(context)
            webView.apply {
                setBackgroundColor(backgroundArgb)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                isClickable = false
                isFocusable = false
                isFocusableInTouchMode = false
                setOnTouchListener { _, _ -> false }
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    // Assets are still reachable via file:///android_asset without file system access.
                    allowFileAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    blockNetworkLoads = true
                    loadsImagesAutomatically = false
                    builtInZoomControls = false
                    displayZoomControls = false
                    setSupportZoom(false)
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    mediaPlaybackRequiresUserGesture = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val url = request?.url?.toString().orEmpty()
                        if (url.startsWith(MERMAID_ASSET_PREFIX)) return null
                        return blockedEmptyResponse()
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val url = request?.url?.toString().orEmpty()
                        return !url.startsWith(MERMAID_ASSET_PREFIX)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (destroyed.get()) return
                        pageLoaded = true
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: android.webkit.WebResourceError?,
                    ) {
                        if (destroyed.get()) return
                        if (request?.isForMainFrame == true) {
                            val detail = error?.description?.toString().orEmpty()
                            currentOnRenderStateChange.value(
                                MermaidInlineRenderState.Failed(
                                    detail.ifBlank { "Failed to load Mermaid page." },
                                ),
                            )
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?,
                    ): Boolean {
                        if (!destroyed.get()) {
                            currentOnRenderStateChange.value(
                                MermaidInlineRenderState.Failed("WebView renderer exited."),
                            )
                        }
                        return true
                    }
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onResult(payload: String?) {
                            post {
                                if (destroyed.get()) return@post
                                currentOnRenderStateChange.value(
                                    resolveMermaidInlineRenderState(payload),
                                )
                            }
                        }
                    },
                    MERMAID_BRIDGE_NAME,
                )
                webViewRef = this
                loadUrl(MERMAID_INLINE_HTML_URL)
            }
        },
        update = { view ->
            view.setBackgroundColor(backgroundArgb)
        },
    )
}

private fun blockedEmptyResponse(): WebResourceResponse = WebResourceResponse(
    "text/plain",
    "UTF-8",
    ByteArrayInputStream(ByteArray(0)),
)
