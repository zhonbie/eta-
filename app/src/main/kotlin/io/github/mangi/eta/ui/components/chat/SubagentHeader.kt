package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.subagent.AgentSubagentToolCatalog
import io.github.mangi.eta.agent.subagent.SubagentActivitySnapshot
import io.github.mangi.eta.agent.subagent.SubagentRun
import io.github.mangi.eta.agent.subagent.SubagentRunStatus
import io.github.mangi.eta.agent.subagent.SubagentStopReason
import io.github.mangi.eta.agent.subagent.SubagentSessionStore
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.glassSurface
import io.github.mangi.eta.ui.layout.rememberWindowWidthDp
import io.github.mangi.eta.ui.model.AgentChatUiState
import io.github.mangi.eta.ui.model.SubagentLineageRow
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.subagentLineage
import io.github.mangi.eta.ui.model.withMessageStatus
import io.github.mangi.eta.ui.state.AgentConversationStore
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.SharedMembers
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun SubagentHeader(conversationId: String?, state: AgentChatUiState) {
    if (!state.isConversationLoaded) return
    val context = LocalContext.current
    var earlier by remember(conversationId) { mutableStateOf(emptyList<SubagentActivitySnapshot>()) }
    val before = if (state.hasEarlierMessages) state.messageStartIndex else 0
    LaunchedEffect(conversationId, before) {
        earlier = if (conversationId != null && before > 0) {
            AgentConversationStore.earlierSubagents(context.applicationContext, conversationId, before)
        } else {
            emptyList()
        }
    }

    // Decode only the one changed tool card during streaming.
    val cards = remember(state.messages) {
        state.messages.filterIsInstance<ToolActivityMessageUi>().filter { it.toolName == AgentSubagentToolCatalog.TOOL_NAME }
    }
    if (cards.isEmpty() && earlier.isEmpty()) return
    val current = mutableListOf<SubagentActivitySnapshot>()
    for (card in cards) {
        val snapshot = key(card.id) {
            remember(card.command, card.status) {
                SubagentActivitySnapshot.decode(card.command)?.withMessageStatus(card.status)
            }
        }
        if (snapshot != null) current.add(snapshot)
    }
    var open by rememberSaveable(conversationId) { mutableStateOf(false) }
    var selectedId by rememberSaveable(conversationId) { mutableStateOf<String?>(null) }
    var restored by remember(conversationId) { mutableStateOf(emptyMap<String, SubagentActivitySnapshot>()) }
    val roots = earlier + current
    // Room stores the latest activation for each agent. Older resumptions remain
    // in the timeline, so querying them again cannot add historical children.
    val completed = roots.asReversed()
        .distinctBy { "${it.sessionScopeKey}::${it.subagentId}" }
        .filter { !it.isActive && it.sessionScopeKey.isNotBlank() }
    val archiveKeys = completed.map { "${it.sessionScopeKey}::${it.subagentId}::${it.parentToolCallId}" }
    LaunchedEffect(open, archiveKeys) {
        if (!open) return@LaunchedEffect
        suspend fun restore(node: SubagentActivitySnapshot, remainingDepth: Int): SubagentActivitySnapshot {
            if (remainingDepth <= 0 || node.isActive || node.sessionScopeKey.isBlank()) return node
            val loaded = SubagentSessionStore.loadFullSnapshot(
                context.applicationContext, node.sessionScopeKey, node.subagentId,
            )
            val matching = loaded != null && (node.parentToolCallId.isBlank() || loaded.parentToolCallId == node.parentToolCallId)
            val children = if (matching) loaded!!.children else node.children
            return node.copy(children = children.map { restore(it, remainingDepth - 1) }).summary()
        }
        for ((index, node) in completed.withIndex()) {
            val id = archiveKeys[index]
            if (id !in restored) restored = restored + (id to restore(node, 3))
        }
    }
    val rows = remember(roots, restored) {
        subagentLineage(roots.map { node ->
            val id = "${node.sessionScopeKey}::${node.subagentId}::${node.parentToolCallId}"
            restored[id]?.takeUnless { node.isActive } ?: node
        })
    }
    if (rows.isEmpty()) return

    val title = pluralStringResource(R.plurals.subagent_tree_count, rows.size, rows.size)
    val compact = rememberWindowWidthDp() < 380.dp
    val tint = if (rows.any { it.snapshot.isActive }) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .padding(end = 6.dp)
            .widthIn(max = if (compact) 78.dp else 122.dp)
            .glassSurface()
            .clip(CircleShape)
            .clickable(role = Role.Button) {
                selectedId = null
                open = true
            }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.SharedMembers),
            contentDescription = if (compact) title else null,
            modifier = Modifier.size(18.dp),
            tint = tint,
        )
        Text(
            text = if (compact) rows.size.toString() else title,
            color = tint,
            style = MiuixTheme.textStyles.footnote1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val selected = rows.firstOrNull { it.id == selectedId }
    GlassBottomSheet(
        show = open,
        backdrop = currentGlassOverlayBackdrop(),
        progressiveBlur = LocalAppearanceSettings.current.progressiveBlurEnabled,
        title = selected?.snapshot?.description?.ifBlank { selected.snapshot.subagentId } ?: title,
        onDismissRequest = { open = false },
    ) { padding ->
        val listState = rememberLazyListState()
        if (selected == null) {
            val limit = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.75f
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().heightIn(max = limit).navigationBarsPadding(),
                contentPadding = padding,
            ) {
                items(rows, key = { it.id }) { row ->
                    SubagentTreeItem(row) { selectedId = row.id }
                }
            }
        } else {
            Text(
                text = stringResource(R.string.subagent_tree_back),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable(role = Role.Button) { selectedId = null }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            )
            key(selected.id, selected.snapshot.parentToolCallId) {
                SubagentInspector(selected.id, selected.snapshot, padding)
            }
        }
    }
}

@Composable
private fun SubagentTreeItem(row: SubagentLineageRow, onClick: () -> Unit) {
    val snapshot = row.snapshot
    val run = SubagentRun(snapshot)
    val status = when {
        run.status is SubagentRunStatus.Queued -> R.string.subagent_status_queued
        run.isActive -> R.string.subagent_status_running
        run.status is SubagentRunStatus.Cancelled -> R.string.subagent_status_stopped
        run.status is SubagentRunStatus.Failed -> R.string.subagent_status_incomplete
        run.stopReason is SubagentStopReason.MaxSteps -> R.string.subagent_limit_reached
        else -> R.string.subagent_status_completed
    }
    val color = when {
        run.isActive -> MiuixTheme.colorScheme.primary
        run.status is SubagentRunStatus.Failed -> StatusError
        status == R.string.subagent_status_completed -> StatusSuccess
        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    val metadata = buildList {
        add(snapshot.subagentId)
        if (snapshot.model.isNotBlank()) add(snapshot.model)
        if (snapshot.maxSteps > 0) add(stringResource(R.string.subagent_rounds, snapshot.rounds, snapshot.maxSteps))
        snapshot.usage?.let { usage ->
            val total = usage.inputTokens.toLong() + usage.outputTokens
            add(stringResource(R.string.subagent_tree_tokens, formatExactTokenCount(total)))
            if (snapshot.children.isNotEmpty()) add(stringResource(R.string.subagent_includes_children))
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = (12 + 20 * row.indent).dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = snapshot.description.ifBlank { snapshot.subagentId },
                    style = MiuixTheme.textStyles.body2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(text = stringResource(status), style = MiuixTheme.textStyles.footnote2, color = color)
            }
            Text(
                text = metadata.joinToString(" · "),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward),
            contentDescription = stringResource(R.string.subagent_view_details),
            modifier = Modifier.size(14.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
        )
    }
}
