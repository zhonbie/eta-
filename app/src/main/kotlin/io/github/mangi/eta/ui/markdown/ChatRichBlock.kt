package io.github.mangi.eta.ui.markdown

import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.markdown.rich.*
import top.yukonga.miuix.kmp.basic.Text

internal val LocalChatAnswer = compositionLocalOf<((String) -> Unit)?> { null }

@Composable
internal fun ChatRichBlock(language: String?, source: String, style: MarkdownStyle): Boolean {
    if (source.isBlank()) return false
    when (language?.lowercase()) {
        "mermaid" -> {
            var state by remember(source) { mutableStateOf<MermaidInlineRenderState>(MermaidInlineRenderState.Rendering) }
            val height = (state as? MermaidInlineRenderState.Rendered)?.heightDp ?: 220f
            MermaidInlineWebView(source, isSystemInDarkTheme(), style.codeBackground, { state = it },
                Modifier.fillMaxWidth().height(height.dp))
            return state !is MermaidInlineRenderState.Failed
        }
        "eta-question" -> {
            val submit = LocalChatAnswer.current ?: return false
            val lines = source.trim().lines().map(String::trim).filter(String::isNotEmpty)
            if (lines.size !in 2..13) return false
            Column(Modifier.padding(12.dp)) {
                Text(lines.first())
                for (option in lines.drop(1)) {
                    Text(option, modifier = Modifier.fillMaxWidth().clickable {
                        submit(lines.first() + "\n" + option)
                    }.padding(vertical = 12.dp))
                }
            }
        }
        "eta-progress" -> {
            val steps = source.trim().lines().map(String::trim)
            if (steps.any { !it.startsWith("[x] ") && !it.startsWith("[>] ") && !it.startsWith("[ ] ") }) return false
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${steps.count { it.startsWith("[x]") }} / ${steps.size}")
                for (step in steps) {
                    val mark = when (step.take(3)) {
                        "[x]" -> "✓"
                        "[>]" -> "▶"
                        else -> "○"
                    }
                    Text("$mark  ${step.drop(4)}")
                }
            }
        }
        else -> return false
    }
    return true
}
