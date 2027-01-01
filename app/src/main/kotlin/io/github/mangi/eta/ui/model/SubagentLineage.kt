package io.github.mangi.eta.ui.model

import io.github.mangi.eta.agent.subagent.SubagentActivitySnapshot

internal data class SubagentLineageRow(
    val id: String,
    val indent: Int,
    val snapshot: SubagentActivitySnapshot,
)

/**
 * A resumed agent keeps its place and previously created children. Names are local
 * to a parent scope, so two branches may both have an "agent-1".
 */
internal fun subagentLineage(roots: List<SubagentActivitySnapshot>): List<SubagentLineageRow> {
    val latest = linkedMapOf<String, SubagentActivitySnapshot>()
    val branches = mutableMapOf<String?, MutableSet<String>>()
    fun visit(node: SubagentActivitySnapshot, parent: String?, live: Boolean) {
        if (node.subagentId.isBlank()) return
        val id = "${node.sessionScopeKey}::${node.subagentId}"
        branches.getOrPut(parent) { linkedSetOf() }.add(id)
        val active = live && node.isActive
        latest[id] = if (!active && node.isActive) {
            node.copy(status = SubagentActivitySnapshot.STATUS_CANCELLED)
        } else {
            node
        }
        for (child in node.children) visit(child, id, active)
    }
    for (root in roots) visit(root, null, true)
    return buildList {
        val seen = hashSetOf<String>()
        fun appendBranch(parent: String?, indent: Int) {
            for (id in branches[parent].orEmpty()) {
                if (!seen.add(id)) continue
                add(SubagentLineageRow(id, indent, latest.getValue(id)))
                appendBranch(id, indent + 1)
            }
        }
        appendBranch(null, 0)
    }
}

/** Restored interrupted calls must never offer a stop action for a different run. */
internal fun SubagentActivitySnapshot.withMessageStatus(status: ToolActivityStatusUi): SubagentActivitySnapshot =
    if (!isActive || status == ToolActivityStatusUi.Running) {
        this
    } else {
        copy(
            status = when (status) {
                ToolActivityStatusUi.Failed -> SubagentActivitySnapshot.STATUS_FAILED
                ToolActivityStatusUi.Success -> SubagentActivitySnapshot.STATUS_COMPLETED
                else -> SubagentActivitySnapshot.STATUS_CANCELLED
            },
        )
    }
