package io.github.mangi.eta.ui.markdown.rich

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** 内联 Mermaid WebView 加载的本地受信任页面。 */
internal const val MERMAID_INLINE_HTML_URL = "file:///android_asset/mermaid/mermaid_inline.html"

/** 只允许访问 assets/mermaid/ 下的离线资源。 */
internal const val MERMAID_ASSET_PREFIX = "file:///android_asset/mermaid/"

internal const val MERMAID_BRIDGE_NAME = "EtaMermaidBridge"

internal const val MERMAID_INLINE_MIN_HEIGHT_DP = 140f
internal const val MERMAID_INLINE_MAX_HEIGHT_DP = 460f
internal const val MERMAID_INLINE_DEFAULT_HEIGHT_DP = 220f
internal const val MERMAID_INLINE_RENDER_TIMEOUT_MS = 6_000L

/** 页面回报的原始渲染尺寸（单位与 WebView CSS 像素一致，等于 dp）。 */
internal data class MermaidInlineRenderReport(
    val ok: Boolean,
    val width: Float = 0f,
    val height: Float = 0f,
    val error: String? = null,
)

/** 内联卡片的渲染状态机：渲染中、成功（含自适应高度）、失败。 */
internal sealed interface MermaidInlineRenderState {
    data object Rendering : MermaidInlineRenderState
    data class Rendered(val heightDp: Float) : MermaidInlineRenderState
    data class Failed(val message: String) : MermaidInlineRenderState
}

internal fun clampMermaidInlineHeightDp(heightDp: Float): Float {
    if (heightDp.isNaN()) return MERMAID_INLINE_DEFAULT_HEIGHT_DP
    return heightDp.coerceIn(MERMAID_INLINE_MIN_HEIGHT_DP, MERMAID_INLINE_MAX_HEIGHT_DP)
}

internal fun parseMermaidInlineRenderReport(raw: String?): MermaidInlineRenderReport? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty() || !text.startsWith("{")) return null
    return try {
        val obj = Json.parseToJsonElement(text) as? JsonObject ?: return null
        val ok = (obj["ok"] as? JsonPrimitive)?.booleanOrNull ?: return null
        val width = (obj["width"] as? JsonPrimitive)?.doubleOrNull
            ?.toFloat()
            ?.takeIf { it.isFinite() && it >= 0f }
            ?: 0f
        val height = (obj["height"] as? JsonPrimitive)?.doubleOrNull
            ?.toFloat()
            ?.takeIf { it.isFinite() && it >= 0f }
            ?: 0f
        val error = (obj["error"] as? JsonPrimitive)?.contentOrNull
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(300)
        MermaidInlineRenderReport(ok = ok, width = width, height = height, error = error)
    } catch (_: Exception) {
        null
    }
}

internal fun resolveMermaidInlineRenderState(raw: String?): MermaidInlineRenderState {
    val report = parseMermaidInlineRenderReport(raw)
        ?: return MermaidInlineRenderState.Failed("Invalid Mermaid render response.")
    if (!report.ok) {
        return MermaidInlineRenderState.Failed(report.error ?: "Mermaid render failed.")
    }
    return MermaidInlineRenderState.Rendered(clampMermaidInlineHeightDp(report.height))
}

/** 生成调用内联页面的 JS 脚本；字符串统一按 JSON 字面量转义，避免源码注入。 */
internal fun buildMermaidInlineRenderScript(
    code: String,
    isDark: Boolean,
    backgroundColorCss: String,
): String = "window.renderMermaid(" +
    "${JsonPrimitive(code)}, $isDark, ${JsonPrimitive(backgroundColorCss)});"

internal fun mermaidInlineBackgroundCss(argb: Int): String {
    val alpha = (argb ushr 24) and 0xFF
    val red = (argb ushr 16) and 0xFF
    val green = (argb ushr 8) and 0xFF
    val blue = argb and 0xFF
    return if (alpha == 0xFF) {
        String.format(Locale.US, "#%02x%02x%02x", red, green, blue)
    } else {
        String.format(Locale.US, "rgba(%d, %d, %d, %.3f)", red, green, blue, alpha / 255f)
    }
}
