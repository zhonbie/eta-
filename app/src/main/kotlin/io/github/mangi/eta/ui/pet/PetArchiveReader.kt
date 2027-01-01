package io.github.mangi.eta.ui.pet

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipInputStream

/** Bounded, path-safe archive reader. Images remain local and never load remote resources. */
internal object PetArchiveReader {
    const val MAX_MANIFEST_BYTES = 512 * 1024
    private const val MAX_FILE_BYTES = 12 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 64 * 1024 * 1024
    private const val MAX_ENTRIES = 1024

    fun read(input: InputStream): Map<String, ByteArray> {
        val files = linkedMapOf<String, ByteArray>()
        val seen = hashSetOf<String>()
        var total = 0L
        var entries = 0
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES) fail("宠物包文件太多，最多 $MAX_ENTRIES 个条目")
                val name = entry.name
                validatePath(name, directory = entry.isDirectory)
                val normalized = Normalizer.normalize(name.trimEnd('/'), Normalizer.Form.NFC).lowercase(Locale.ROOT)
                if (!seen.add(normalized)) fail("宠物包存在重名文件：$name")
                if (entry.isDirectory) continue
                val leaf = name.substringAfterLast('/').lowercase(Locale.ROOT)
                val manifest = leaf == "pack.json" || leaf == "pet.json"
                val text = leaf.endsWith(".txt") || leaf.endsWith(".md") || leaf.startsWith("license") || leaf.startsWith("notice")
                if (!manifest && !isImage(name) && !text) fail("不支持的宠物包文件：$name")
                val limit = if (manifest || text) MAX_MANIFEST_BYTES else MAX_FILE_BYTES
                if (entry.size > limit) fail("文件过大：$name")
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    total += n
                    if (out.size() + n > limit) fail("文件过大：$name")
                    if (total > MAX_TOTAL_BYTES) fail("宠物包解压后超过 64MB")
                    out.write(buffer, 0, n)
                }
                val bytes = out.toByteArray()
                if (isImage(name)) validateImage(name, bytes)
                files[name] = bytes
            }
        }
        return files
    }

    fun validatePath(name: String, directory: Boolean = false) {
        val path = if (directory) name.removeSuffix("/") else name
        if (path.isBlank() || path.length > 240 || path.startsWith('/') || path.contains('\\') || path.contains(':') ||
            path.any { it.code < 32 || it.code == 127 } || path.split('/').any { it.isBlank() || it == "." || it == ".." }
        ) fail("非法的宠物包路径：$name")
    }

    fun isImage(name: String): Boolean = name.lowercase(Locale.ROOT).let { it.endsWith(".png") || it.endsWith(".webp") }

    private fun validateImage(name: String, bytes: ByteArray) {
        if (name.lowercase(Locale.ROOT).endsWith(".png")) {
            val magic = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
            if (bytes.size < 33 || !bytes.copyOfRange(0, 8).contentEquals(magic)) fail("不是有效 PNG：$name")
            return
        }
        fun tag(at: Int) = String(bytes, at, 4, Charsets.US_ASCII)
        fun uint(at: Int): Long = (0..3).fold(0L) { result, i -> result or ((bytes[at + i].toLong() and 255L) shl (i * 8)) }
        if (bytes.size < 20 || tag(0) != "RIFF" || tag(8) != "WEBP" || uint(4) != bytes.size.toLong() - 8) fail("不是有效 WebP：$name")
        var at = 12
        var streams = 0
        while (at < bytes.size) {
            if (bytes.size - at < 8) fail("WebP 数据不完整：$name")
            val type = tag(at)
            val size = uint(at + 4)
            val end = at.toLong() + 8 + size + (size and 1)
            if (end > bytes.size) fail("WebP 数据不完整：$name")
            if (type == "ANIM" || type == "ANMF" || type == "VP8X" && size >= 1 && bytes[at + 8].toInt() and 2 != 0) {
                fail("图集需为静态 WebP，请先转换动画：$name")
            }
            if (type == "VP8 " || type == "VP8L") streams++
            at = end.toInt()
        }
        if (streams != 1) fail("WebP 图集内容无效：$name")
    }

    private fun fail(message: String): Nothing = throw PetImportException(message)
}
