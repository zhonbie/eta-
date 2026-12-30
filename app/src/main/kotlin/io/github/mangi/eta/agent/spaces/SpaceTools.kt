package io.github.mangi.eta.agent.spaces

import android.content.Context
import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import org.json.JSONArray
import org.json.JSONObject

/**
 * 空间工具：创建/更新/列出本地 HTML 小应用。
 * 权限档位由 AgentModelClient 统一拦截（只查看档不宣告、不执行）。
 */
internal object SpaceToolCatalog {
    const val CREATE = "create_space"
    const val UPDATE = "update_space"
    const val LIST = "list_spaces"
    val names: Set<String> = setOf(CREATE, UPDATE, LIST)

    fun appendTo(target: JSONArray) {
        target.put(
            AgentToolSchema.function(
                name = CREATE,
                description = "创建一个「空间」：把一段完整自包含的 HTML 小应用（单文件，内联 CSS/JS）保存到用户手机本地，用户可在「设置 → 内置功能 → 空间」打开运行。适合做小工具、计算器、清单、计时器等。页面可用 window.BaizeSpace.getState()/setState(jsonString) 存取该空间自己的本地状态。不要引用外部文件；联网请求默认被拦截，页面应能离线运行。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put("title", JSONObject().put("type", "string").put("description", "空间标题"))
                            .put("html", JSONObject().put("type", "string").put("description", "完整 HTML 文档源码（单文件自包含）")),
                    )
                    .put("required", JSONArray(listOf("title", "html"))),
            ),
        )
        target.put(
            AgentToolSchema.function(
                name = UPDATE,
                description = "更新已有空间的 HTML（生成新版本，旧版本可回滚）。先用 list_spaces 拿到空间 id。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put("space_id", JSONObject().put("type", "string").put("description", "空间 id"))
                            .put("html", JSONObject().put("type", "string").put("description", "新的完整 HTML 文档源码"))
                            .put("title", JSONObject().put("type", "string").put("description", "可选的新标题")),
                    )
                    .put("required", JSONArray(listOf("space_id", "html"))),
            ),
        )
        target.put(
            AgentToolSchema.function(
                name = LIST,
                description = "列出用户手机上已有的空间（id、标题、版本）。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put("properties", JSONObject()),
            ),
        )
    }
}

internal class SpaceTools(context: Context) {
    private val store = SpaceStore(context.applicationContext)

    fun execute(name: String, args: JSONObject): JSONObject = when (name) {
        SpaceToolCatalog.CREATE -> {
            val title = args.optString("title").trim()
            val html = args.optString("html")
            when {
                title.isEmpty() -> error("INVALID_ARGUMENT", "缺少 title")
                html.isBlank() -> error("INVALID_ARGUMENT", "缺少 html")
                html.length > MAX_HTML_CHARS -> error("SPACE_TOO_LARGE", "HTML 太大（超过 2MB），请精简后再创建")
                else -> {
                    val meta = store.create(title, html)
                    JSONObject()
                        .put("ok", true)
                        .put("space_id", meta.id)
                        .put("title", meta.title)
                        .put("version", meta.currentVersion)
                        .put("note", "已保存到本地空间，用户可在「设置 → 内置功能 → 空间」打开")
                }
            }
        }
        SpaceToolCatalog.UPDATE -> {
            val id = args.optString("space_id").trim()
            val html = args.optString("html")
            when {
                id.isEmpty() -> error("INVALID_ARGUMENT", "缺少 space_id")
                html.isBlank() -> error("INVALID_ARGUMENT", "缺少 html")
                html.length > MAX_HTML_CHARS -> error("SPACE_TOO_LARGE", "HTML 太大（超过 2MB），请精简后再更新")
                else -> {
                    val meta = store.update(id, html, args.optString("title").trim().ifEmpty { null })
                    if (meta == null) {
                        error("SPACE_NOT_FOUND", "找不到空间 $id，请先用 list_spaces 确认")
                    } else {
                        JSONObject()
                            .put("ok", true)
                            .put("space_id", meta.id)
                            .put("title", meta.title)
                            .put("version", meta.currentVersion)
                    }
                }
            }
        }
        SpaceToolCatalog.LIST -> {
            val arr = JSONArray()
            store.list().forEach { meta ->
                arr.put(
                    JSONObject()
                        .put("space_id", meta.id)
                        .put("title", meta.title)
                        .put("version", meta.currentVersion)
                        .put("latest_version", meta.latestVersion)
                        .put("updated_at", meta.updatedAt),
                )
            }
            JSONObject().put("ok", true).put("spaces", arr)
        }
        else -> error("UNKNOWN_TOOL", "未知空间工具：$name")
    }

    private fun error(code: String, message: String): JSONObject =
        JSONObject().put("ok", false).put("code", code).put("message", message)

    companion object {
        private const val MAX_HTML_CHARS = 2 * 1024 * 1024
    }
}
