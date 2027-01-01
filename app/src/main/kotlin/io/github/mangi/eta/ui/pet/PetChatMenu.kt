package io.github.mangi.eta.ui.pet

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.MainActivity
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog

@Composable
internal fun PetChatMenu(onDismiss: () -> Unit) {
    val context = LocalContext.current
    GlassDialog(show = true, backdrop = io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop(), onDismissRequest = onDismiss, title = stringResource(R.string.pet_title)) {
        Column {
            TextButton(stringResource(R.string.pet_runtime_settings), onClick = {
                onDismiss()
                context.startActivity(PetLaunchRequest.authorize(context,
                    Intent(context, MainActivity::class.java).setAction(PetLaunchRequest.ACTION)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("pet_action", "settings")))
            })
            TextButton(stringResource(R.string.pet_runtime_hide_hour), onClick = {
                PetPrefs.update(context) { it.copy(hiddenUntil = System.currentTimeMillis() + 3_600_000L) }
                onDismiss()
            })
        }
    }
}
