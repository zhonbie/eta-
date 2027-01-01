package io.github.mangi.eta.ui.pet

import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A targeted draft remains pending until the matching Codex composer acknowledges it. */
internal data class PetComposerDraft(
    val conversationId: String,
    val text: String? = null,
    val imageUri: String? = null,
    val submit: Boolean = false,
    val id: String = UUID.randomUUID().toString(),
)

internal object PetComposerInbox {
    private val mutable = MutableStateFlow<PetComposerDraft?>(null)
    val draft = mutable.asStateFlow()
    fun put(value: PetComposerDraft) { mutable.value = value }
    fun acknowledge(id: String) { mutable.compareAndSet(mutable.value?.takeIf { it.id == id }, null) }
}
