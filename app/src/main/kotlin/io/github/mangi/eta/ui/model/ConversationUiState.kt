package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable

@Immutable
data class ConversationPaneUiState(
    val conversations: List<ConversationSummaryUi>,
    val selectedConversationId: String?,
    val searchQuery: String,
    val projects: List<ProjectSummaryUi> = emptyList(),
    val activeProjectId: String? = null,
    val proactiveDispatches: List<ProactiveDispatchUi> = emptyList(),
    val onOpenProactiveDispatch: (ProactiveDispatchUi) -> Unit = {},
    val onDismissProactiveDispatch: (String) -> Unit = {},
)

@Immutable
data class ProjectSummaryUi(
    val id: String,
    val name: String,
    val workingDirLabel: String? = null,
    val hasInstructions: Boolean = false,
    val conversationCount: Int = 0,
)

@Immutable
data class ConversationSummaryUi(
    val id: String,
    val title: String,
    val preview: String,
    val timeLabel: String,
    val updatedAtMillis: Long = 0L,
    val mode: ConversationModeUi,
    val isPinned: Boolean = false,
    val isActiveRun: Boolean = false,
    val runStatus: String? = null,
    val characterName: String? = null,
    val characterAvatarPath: String? = null,
    val projectId: String? = null,
    val projectName: String? = null,
    /** 归属主机 ID；null = 本机。侧栏已按当前主机过滤，此字段供后续标识/操作使用。 */
    val hostId: String? = null,
)

@Immutable
enum class ConversationModeUi {
    Chat,
    PhoneAgent,
    Terminal,
    Automation,
}
