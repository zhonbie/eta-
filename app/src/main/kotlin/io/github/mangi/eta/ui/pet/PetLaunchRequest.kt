package io.github.mangi.eta.ui.pet

import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.util.UUID

/** Explicit, authenticated handoff from this application's pet to its chat UI. */
data class PetLaunchRequest(
    val action: String,
    val engine: String = "eta",
    val conversationId: String? = null,
    val text: String? = null,
    val imageUri: String? = null,
    val requestId: String = UUID.randomUUID().toString(),
) {
    internal fun toBundle() = Bundle().apply {
        putString("action", action)
        putString("engine", engine)
        putString("conversation", conversationId)
        putString("text", text)
        putString("image", imageUri)
        putString("id", requestId)
    }

    companion object {
        const val ACTION = "io.github.mangi.eta.action.PET"
        private const val AUTH_EXTRA = "pet_handoff_auth"
        private val actions = setOf("open", "ask", "new", "screenshot", "settings", "voice")

        internal fun authorize(context: Context, intent: Intent): Intent =
            intent.putExtra(AUTH_EXTRA, token(context))

        internal fun fromIntent(context: Context, intent: Intent?): PetLaunchRequest? {
            if (intent?.action != ACTION || intent.getStringExtra(AUTH_EXTRA) != token(context)) return null
            val action = intent.getStringExtra("pet_action")?.takeIf { it in actions } ?: return null
            val uri = intent.getStringExtra("pet_image_uri")?.takeIf {
                it.startsWith("content://${context.packageName}.fileprovider/pet_captures/")
            }
            return PetLaunchRequest(
                action = action,
                engine = if (intent.getStringExtra("pet_engine") == "codex") "codex" else "eta",
                conversationId = intent.getStringExtra("pet_conversation_id")?.take(256)?.takeIf(String::isNotBlank)
                    ?.takeUnless { action == "screenshot" && !intent.getBooleanExtra("pet_screenshot_current", false) },
                text = intent.getStringExtra("pet_text")?.take(32_000)?.takeIf(String::isNotBlank),
                imageUri = uri,
            )
        }

        internal fun fromBundle(bundle: Bundle?): PetLaunchRequest? {
            bundle ?: return null
            val action = bundle.getString("action")?.takeIf { it in actions } ?: return null
            return PetLaunchRequest(action, bundle.getString("engine") ?: "eta", bundle.getString("conversation"),
                bundle.getString("text"), bundle.getString("image"), bundle.getString("id") ?: UUID.randomUUID().toString())
        }

        @Synchronized
        private fun token(context: Context): String {
            val prefs = context.applicationContext.getSharedPreferences("pet_handoff", Context.MODE_PRIVATE)
            return prefs.getString("token", null) ?: UUID.randomUUID().toString().also {
                prefs.edit().putString("token", it).commit()
            }
        }
    }
}
