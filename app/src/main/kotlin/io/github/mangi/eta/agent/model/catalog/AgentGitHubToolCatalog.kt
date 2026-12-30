package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * GitHub 连接器只读工具目录：仅在用户于「连接器与插件」启用 GitHub 后宣告。
 * 全部为只读（检索/读文件/看 Issue），不存在提交、推送等写操作。
 */
internal object AgentGitHubToolCatalog {

    val names: Set<String> = setOf(
        "github_search_repositories",
        "github_list_my_repositories",
        "github_search_code",
        "github_read_file",
        "github_list_tree",
        "github_list_issues",
        "github_get_issue",
    )

    fun appendTo(tools: JSONArray) {
        tools.put(AgentToolSchema.function(
            name = "github_search_repositories",
            description = "用已连接的 GitHub Token 检索仓库（支持 GitHub 搜索语法，如 user:zhonbie、language:kotlin）。只读。",
            parameters = params(
                "query" to text("检索关键词或 GitHub 搜索语法。", 500),
                "max_results" to integer("最多返回仓库数，默认 10。", 1, 30, 10),
                required = listOf("query"),
            ),
        ))
        tools.put(AgentToolSchema.function(
            name = "github_list_my_repositories",
            description = "列出当前 GitHub Token 账号可访问的仓库（自己的、协作者与组织仓库，按最近更新排序）。用户说「我的仓库」时先用它确认 full_name。只读。",
            parameters = params(
                "max_results" to integer("最多返回仓库数，默认 30。", 1, 100, 30),
            ),
        ))
        tools.put(AgentToolSchema.function(
            name = "github_search_code",
            description = "用已连接的 GitHub Token 检索代码（支持 repo:owner/repo、path:、language: 等语法），返回命中文件路径；看正文再调 github_read_file。只读。",
            parameters = params(
                "query" to text("代码检索关键词或 GitHub 代码搜索语法。", 500),
                "max_results" to integer("最多返回结果数，默认 10。", 1, 30, 10),
                required = listOf("query"),
            ),
        ))
        tools.put(AgentToolSchema.function(
            name = "github_read_file",
            description = "读取 GitHub 仓库文件正文；path 为空或指向目录时返回目录条目。只读，不会修改仓库。",
            parameters = params(
                "repository" to text("仓库 full_name，owner/repo 形式。", 200),
                "path" to text("文件或目录路径，如 app/src/main/Main.kt；留空看根目录。", 1_000),
                "ref" to text("分支、标签或提交 SHA；留空用默认分支。", 200),
                "max_chars" to integer("正文最多返回字符数，默认 12000，超出截断并标注。", 1_000, 60_000, 12_000),
                required = listOf("repository"),
            ),
        ))
        tools.put(AgentToolSchema.function(
            name = "github_list_tree",
            description = "递归列出 GitHub 仓库文件树（可按 path_prefix 缩小范围），用于先看清结构再读具体文件。只读。",
            parameters = params(
                "repository" to text("仓库 full_name，owner/repo 形式。", 200),
                "ref" to text("分支、标签或提交 SHA；留空用默认分支。", 200),
                "path_prefix" to text("只看该目录前缀下的条目，如 app/src。", 1_000),
                "max_entries" to integer("最多返回条目数，默认 300。", 1, 1_000, 300),
                required = listOf("repository"),
            ),
        ))
        tools.put(AgentToolSchema.function(
            name = "github_list_issues",
            description = "列出 GitHub 仓库的 Issue（结果含 Pull Request，用 is_pull_request 区分）。只读。",
            parameters = params(
                "repository" to text("仓库 full_name，owner/repo 形式。", 200),
                "state" to JSONObject()
                    .put("type", "string")
                    .put("enum", JSONArray().put("open").put("closed").put("all"))
                    .put("default", "open")
                    .put("description", "Issue 状态，默认 open。"),
                "max_results" to integer("最多返回条数，默认 20。", 1, 100, 20),
                required = listOf("repository"),
            ),
        ))
        tools.put(AgentToolSchema.function(
            name = "github_get_issue",
            description = "读取单个 GitHub Issue 的标题、正文与评论。只读。",
            parameters = params(
                "repository" to text("仓库 full_name，owner/repo 形式。", 200),
                "number" to integer("Issue 编号。", 1, Int.MAX_VALUE, null),
                "include_comments" to JSONObject()
                    .put("type", "boolean")
                    .put("default", true)
                    .put("description", "是否附带评论（最多 20 条），默认 true。"),
                required = listOf("repository", "number"),
            ),
        ))
    }

    private fun params(
        vararg properties: Pair<String, JSONObject>,
        required: List<String> = emptyList(),
    ): JSONObject {
        val props = JSONObject()
        properties.forEach { (name, schema) -> props.put(name, schema) }
        return JSONObject()
            .put("type", "object")
            .put("properties", props)
            .apply {
                if (required.isNotEmpty()) {
                    put("required", JSONArray(required))
                }
            }
            .put("additionalProperties", false)
    }

    private fun text(description: String, maxLength: Int): JSONObject =
        JSONObject().put("type", "string").put("maxLength", maxLength)
            .put("description", description)

    private fun integer(
        description: String,
        minimum: Int,
        maximum: Int,
        default: Int?,
    ): JSONObject = JSONObject()
        .put("type", "integer")
        .put("minimum", minimum)
        .put("maximum", maximum)
        .put("description", description)
        .apply { if (default != null) put("default", default) }
}
