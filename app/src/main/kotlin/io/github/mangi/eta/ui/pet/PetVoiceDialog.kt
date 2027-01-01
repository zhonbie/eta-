package io.github.mangi.eta.ui.pet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.rememberSpeechInput
import io.github.mangi.eta.ui.components.rememberSpeechPermission
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog

@Composable
internal fun PetVoiceDialog(onDismiss: () -> Unit, onResult: (String) -> Unit) {
    val input = rememberSpeechInput(onResult = onResult)
    val state by input.state.collectAsState()
    val start = rememberSpeechPermission { input.start() }
    LaunchedEffect(Unit) { start() }
    GlassDialog(show = true, backdrop = io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop(), onDismissRequest = { input.cancel(); onDismiss() },
        title = stringResource(R.string.pet_runtime_voice_title)) {
        Column(Modifier.padding(16.dp)) {
            Text(state.error ?: state.preview.takeIf(String::isNotBlank) ?: stringResource(R.string.pet_runtime_listening))
            Row {
                TextButton(stringResource(R.string.pet_runtime_cancel), onClick = { input.cancel(); onDismiss() })
                TextButton(stringResource(R.string.pet_runtime_voice_finish), onClick = { input.finish() }, enabled = state.active)
            }
        }
    }
}
