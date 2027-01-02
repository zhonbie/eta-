package io.github.mangi.eta.agent.plugin

import android.content.Context
import java.io.InputStream
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

/** Persistence and validation for declaration-only .etaplugin packages. */
internal object PluginStore {
    private const val MAX_PACKAGE_BYTES = 2 * 1024 * 1024
    private const val MAX_TOOLS = 64
    private const val MAX_TEXT = 4_000
    private const val MAX_ID = 64

    fun list(context: Context): List<EtaPlugin> = synchronized(this) {
        root(context).listFiles { file -> file.isFile && file.extension == "json" }
            .orEmpty()
            .mapNotNull { file -> runCatching { parse(file.readText()) }.getOrNull() }
            .sortedBy { it.name.lowercase() }
    }

    fun findTool(context: Context, alias: String): EtaPluginTool? =
        list(context).asSequence().filter { it.enabled }.flatMap { it.tools.asSequence() }
            .firstOrNull { it.alias == alias }

    fun setEnabled(context: Context, id: String, enabled: Boolean): Boolean = synchronized(this) {
        val file = pluginFile(context, id)
        if (!file.isFile) return@synchronized false
        val parsed = runCatching { parse(file.readText()) }.getOrNull() ?: return@synchronized false
        writeAtomically(file, toJson(parsed.copy(enabled = enabled)).toString())
        true
    }

    fun delete(context: Context, id: String): Boolean = synchronized(this) {
        val file = pluginFile(context, id)
        !file.exists() || file.delete()
    }

    /** Imports either raw JSON or a ZIP containing plugin.json. Returns the validated plugin. */
    fun importPackage(context: Context, input: InputStream): EtaPlugin = synchronized(this) {
        val bytes = input.use { source ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_PACKAGE_BYTES) { "插件包超过 2 MiB" }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val preview = bytes.copyOfRange(0, minOf(bytes.size, 64)).toString(Charsets.UTF_8).trimStart()
        val jsonBytes = if (preview.startsWith("{")) bytes else extractZip(bytes)
        val plugin = parse(jsonBytes.toString(Charsets.UTF_8))
        writeAtomically(pluginFile(context, plugin.id), toJson(plugin).toString())
        plugin
    }

    private fun extractZip(bytes: ByteArray): ByteArray {
        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.isDirectory) {
                    entry = zip.nextEntry
                    continue
                }
                val name = entry.name.replace('\\', '/')
                require(!name.startsWith("/") && !name.split('/').any { it == ".." }) { "插件包路径不安全" }
                if (name.substringAfterLast('/') == "plugin.json") {
                    val result = zip.readBytes()
                    require(result.size <= MAX_PACKAGE_BYTES) { "plugin.json 过大" }
                    return result
                }
                entry = zip.nextEntry
            }
        }
        error("插件包必须包含 plugin.json")
    }

    private fun parse(raw: String): EtaPlugin {
        require(raw.toByteArray().size <= MAX_PACKAGE_BYTES) { "插件描述过大" }
        val json = JSONObject(raw)
        require(json.optInt("schemaVersion", 1) == 1) { "不支持的插件格式版本" }
        val id = json.optString("id").trim()
        require(id.matches(Regex("[A-Za-z][A-Za-z0-9_.-]{0,63}"))) { "插件 id 无效" }
        val name = json.optString("name", id).trim().take(MAX_TEXT)
        require(name.isNotBlank()) { "插件名称不能为空" }
        val toolsArray = json.optJSONArray("tools") ?: JSONArray()
        require(toolsArray.length() in 1..MAX_TOOLS) { "插件工具数量必须在 1–$MAX_TOOLS 之间" }
        val tools = (0 until toolsArray.length()).map { index ->
            val item = toolsArray.getJSONObject(index)
            val toolName = item.optString("name").trim()
            require(toolName.matches(Regex("[A-Za-z][A-Za-z0-9_.-]{0,63}"))) { "插件工具名称无效" }
            val kind = when (item.optString("kind", "local").lowercase()) {
                "mcp" -> EtaPluginTool.Kind.MCP
                "local", "builtin" -> EtaPluginTool.Kind.LOCAL
                else -> error("插件工具 $toolName 的 kind 只支持 mcp 或 local")
            }
            val target = item.optString("target", item.optString("tool")).trim()
            val targetValid = if (kind == EtaPluginTool.Kind.MCP) {
                target.isNotBlank() && target.length <= 128 && !target.any { it == '\r' || it == '\n' }
            } else {
                target.matches(Regex("[A-Za-z][A-Za-z0-9_.-]{0,127}"))
            }
            require(targetValid) { "插件工具 $toolName 缺少有效 target" }
            val parameters = item.optJSONObject("parameters") ?: item.optJSONObject("input_schema")
                ?: JSONObject().put("type", "object").put("properties", JSONObject())
            require(parameters.optString("type", "object") == "object") { "插件工具 $toolName 参数必须为 object" }
            EtaPluginTool(id, toolName, item.optString("description").trim().take(MAX_TEXT), parameters.toString(), target, kind, item.optString("mcp_server_id").trim().takeIf { it.isNotBlank() })
        }.also { parsed ->
            require(parsed.map { it.alias }.toSet().size == parsed.size) { "插件工具名称重复" }
        }
        return EtaPlugin(id, name, json.optString("description").trim().take(MAX_TEXT), json.optString("version", "1").trim().take(32), tools, json.optBoolean("enabled", true))
    }

    private fun toJson(plugin: EtaPlugin): JSONObject = JSONObject()
        .put("schemaVersion", 1).put("id", plugin.id).put("name", plugin.name)
        .put("description", plugin.description).put("version", plugin.version).put("enabled", plugin.enabled)
        .put("tools", JSONArray(plugin.tools.map { tool ->
            JSONObject().put("name", tool.name).put("description", tool.description)
                .put("parameters", JSONObject(tool.parametersJson)).put("target", tool.target)
                .put("kind", if (tool.kind == EtaPluginTool.Kind.MCP) "mcp" else "local")
                .also { tool.mcpServerId?.let { id -> it.put("mcp_server_id", id) } }
        }))

    private fun root(context: Context): java.io.File = java.io.File(context.applicationContext.noBackupFilesDir, "eta-plugins").also { it.mkdirs() }
    private fun pluginFile(context: Context, id: String): java.io.File = java.io.File(root(context), "$id.json")
    private fun writeAtomically(file: java.io.File, text: String) {
        file.parentFile?.mkdirs()
        val temp = java.io.File(file.parentFile, ".${file.name}.tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) {
            file.writeText(text)
            temp.delete()
        }
    }
}
