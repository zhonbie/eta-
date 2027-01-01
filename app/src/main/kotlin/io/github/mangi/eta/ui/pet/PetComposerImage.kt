package io.github.mangi.eta.ui.pet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import io.github.mangi.eta.ui.model.PendingImageUi
import java.io.ByteArrayOutputStream
import java.util.UUID

/** Samples private screenshots before encoding them for Codex's supported image user input. */
internal fun loadPetComposerImage(context: Context, value: String): PendingImageUi {
    val uri = Uri.parse(value)
    require(uri.scheme == "content" && uri.authority == "${context.packageName}.fileprovider")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "图片无法读取" }
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 2048) inSampleSize *= 2
    }
    val bitmap = context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
        ?: error("图片无法读取")
    val encoded = try {
        ByteArrayOutputStream().use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            require(output.size() <= 12_000_000) { "图片过大" }
            Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
        }
    } finally { bitmap.recycle() }
    return PendingImageUi(UUID.randomUUID().toString(), value, "data:image/png;base64,$encoded", "image/png")
}
