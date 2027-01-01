package io.github.mangi.eta.ui.screens.spaces

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.mangi.eta.agent.spaces.SpaceStore
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField

/** 空间列表：Agent 生成的本地 HTML 小应用。 */
@Composable
internal fun SpacesScreen(
    onBack: () -> Unit,
    onOpenSpace: (String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember { SpaceStore(context) }
    var spaces by remember { mutableStateOf(store.list()) }
    var renamingId by remember { mutableStateOf<String?>(null) }
    var deletingId by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        spaces = store.list()
    }

    ScaffoldPage(title = "空间", onBack = onBack) {
        item(key = "spaces_hint") {
            Text(
                text = "让白泽在对话里做小工具（计算器、清单、计时器等），会保存到这里，数据只存本机。",
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (spaces.isEmpty()) {
            item(key = "spaces_empty") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "还没有空间。去对话里跟白泽说「给我做一个记账小工具，保存成空间」试试。",
                        fontSize = 14.sp,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
        spaces.forEach { meta ->
            item(key = meta.id) {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        BasicComponent(
                            title = meta.title,
                            summary = "版本 v${meta.currentVersion} · ${formatTime(meta.updatedAt)}",
                            onClick = { onOpenSpace(meta.id) },
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            BasicComponent(
                                title = "重命名",
                                onClick = {
                                    renamingId = if (renamingId == meta.id) null else meta.id
                                    deletingId = null
                                },
                                modifier = Modifier.weight(1f),
                            )
                            BasicComponent(
                                title = "删除",
                                onClick = {
                                    deletingId = if (deletingId == meta.id) null else meta.id
                                    renamingId = null
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (renamingId == meta.id) {
                            key(meta.id, "rename") {
                                TextField(
                                    state = rememberDraftTextFieldState(meta.title) { value ->
                                        if (value.isNotBlank()) {
                                            store.rename(meta.id, value)
                                            refresh()
                                        }
                                    },
                                    lineLimits = TextFieldLineLimits.SingleLine,
                                    label = "空间名称",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                        }
                        if (deletingId == meta.id) {
                            BasicComponent(
                                title = "确认删除「${meta.title}」？",
                                summary = "空间和它的本地状态会一起删掉，不能恢复",
                                onClick = {
                                    store.delete(meta.id)
                                    deletingId = null
                                    refresh()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 空间运行页：受限 WebView，只暴露该空间自己的状态存取。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun SpaceDetailScreen(
    spaceId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val store = remember { SpaceStore(context) }
    var meta by remember(spaceId) { mutableStateOf(store.get(spaceId)) }
    val html = remember(spaceId, meta?.currentVersion) { store.currentHtml(spaceId) }

    ScaffoldPage(title = meta?.title ?: "空间", onBack = onBack) {
        val currentMeta = meta
        if (currentMeta == null || html == null) {
            item(key = "space_missing") {
                Text(
                    text = "这个空间不存在或已被删除。",
                    fontSize = 14.sp,
                    modifier = Modifier.padding(16.dp),
                )
            }
            return@ScaffoldPage
        }
        item(key = "space_webview") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                key(spaceId, currentMeta.currentVersion) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(560.dp),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                @Suppress("DEPRECATION")
                                settings.allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                settings.allowUniversalAccessFromFileURLs = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.safeBrowsingEnabled = true
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean {
                                        val url = request?.url?.toString().orEmpty()
                                        // 空间页面不允许跳转到外部地址，默认离线运行。
                                        return !(url.startsWith("about:") || url.startsWith("data:"))
                                    }
                                }
                                addJavascriptInterface(
                                    SpaceStateBridge(store, spaceId),
                                    "BaizeSpaceNative",
                                )
                                loadDataWithBaseURL(
                                    null,
                                    wrapHtml(html),
                                    "text/html",
                                    "UTF-8",
                                    null,
                                )
                            }
                        },
                        onRelease = { webView ->
                            webView.removeJavascriptInterface("BaizeSpaceNative")
                            webView.destroy()
                        },
                    )
                }
            }
        }
        item(key = "space_versions_title") {
            SmallTitle(text = "版本历史")
        }
        item(key = "space_versions") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    store.versions(spaceId).asReversed().forEach { version ->
                        BasicComponent(
                            title = "v$version" + if (version == currentMeta.currentVersion) "（当前）" else "",
                            summary = if (version == currentMeta.currentVersion) "" else "点此回滚到这个版本",
                            onClick = {
                                if (version != currentMeta.currentVersion) {
                                    meta = store.rollback(spaceId, version)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

private class SpaceStateBridge(
    private val store: SpaceStore,
    private val spaceId: String,
) {
    @JavascriptInterface
    fun getState(): String = store.readState(spaceId)

    @JavascriptInterface
    fun setState(stateJson: String): Boolean = store.writeState(spaceId, stateJson)
}

private fun wrapHtml(html: String): String {
    val bridge = """
        <script>
        window.BaizeSpace = {
          getState: function() {
            try { return JSON.parse(window.BaizeSpaceNative.getState() || '{}'); }
            catch (e) { return {}; }
          },
          setState: function(state) {
            try { return window.BaizeSpaceNative.setState(JSON.stringify(state || {})); }
            catch (e) { return false; }
          }
        };
        </script>
    """.trimIndent()
    val headEnd = html.indexOf("</head>", ignoreCase = true)
    return if (headEnd >= 0) {
        html.substring(0, headEnd) + bridge + html.substring(headEnd)
    } else {
        bridge + html
    }
}

private fun formatTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
