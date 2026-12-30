package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * GitHub 连接器工具目录：仅在用户于「连接器与插件」启用 GitHub 后宣告，
 * 未启用时一个都不宣告。读工具检索/读文件/看 Issue；写工具建/改/删文件、
 * 建分支、建/评/关 Issue——写工具属受限类，权限档位「只查看」与
 * 「工作区内修改」下都会被拦截（见 Prefs.WORKSPACE_BLOCKED_TOOL_NAMES），
 * 仅「完全访问」可用。不提供删仓库、改仓库设置等高危操作。
 */
internal object AgentGitHubToolCatalog {

    val readNames: Set<String> = setOf(
        "github_search_repositories",
        "github_list_my_repositories",
        "github_search_code",
        "github_read_file",
        "github_list_tree",
        "github_list_issues",
        "github_get_issue",
    )

    /** 写工具（受限类）：修改用户仓库内容，仅完全访问档可用。 */
    val writeNames: Set<String> = setOf(
        "github_write_file",
        "github_delete_file",
        "github_create_branch",
        "github_create_issue",
        "github_comment_issue",
        "github_close_issue",
    )

    val names: Set<String> = readNames + writeNames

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
        tools.put(AgentToolSchema.function(
            name = "github_write_file",
            description = "在 GitHub 仓库创建或更新文件并提交（写操作，仅完全访问档可用）。" +
                "更新已有文件时自动读取当前 sha 做并发校验，期间被他人改动会报错而不是覆盖；" +
                "也可传 sha 做严格校验。改代码前先用 github_read_file 看清现有内容。",
            parameters = params(
                "repository" to text("仓库 full_name，owner/repo 形式。", 200),
                "path" to text("文件路径，如 app/src/main/Main.kt。", 1_000),
                "content" to text("文件完整新内容（不是增量补丁）。", 200_000),
                "message" to text("提交信息，说明本次改动。", 500),
                "branch" to text("目标分支；留空用默认分支。", 200),
                "sha" to text("已有文件的 blob sha（严格并发校验）；留空自动读取。", 100),
                required = listOf("repository", "path", "content", "message"),
            ),
        ))
        tools.put(AgentToolSchema.function(
            name = "github_delete_file",
            description = "删除 GitHub 仓库中的文件并提交（写操作，仅完全访问档可用）。" +
                "自动读取当前 sha 做校验；仅在用户明确要求删除时使用。",
            parameters = params(
                "repository" to text("仓库 full_name，owner/repo 形式。", 200),
                "path" to text("要删除的文件路径。", 1_000),
                "message" to text("提交信息，说明删除原因。", 500),
                "branch" to text("目标分支；留空用默认分支。", 200),
                "sha" to text("已有文件的 blob sha（严格并发校验）；留空自动读取。", 100),
                required = listOf("repository", "path", "message"),
            ),
        ))
        tools.put(AgentToolSchema.function(
            name = "github_create_branch",
            description = "在 GitHub 仓库创建新分支（写操作，仅完全访问档可用）。" +
                "from_ref 可为已有分支名或 40 位提交 SHA，留空从默认分支创建。",
            parameters = params(
                "repository" to text("仓库 full_name，owner/repo 形式。", 200),
                "branch" to text("新分支名，如 fix/login-crash。", 200),
                "from_ref" to text("来源分支名或提交 SHA；留空用默认分支。", 200),
                required = listOf("repository", "branch"),
            ),
        ))
        tools.put(AgentToolSchema.function(
            name = "github_create_issue",
            description = "在 GitHub 仓库创建 Issue（写操作，仅完全访问档可用）。",
            parameters = params(
                "repository" to text("仓库 full_name，owner/repo 形式。", 200),
                "title" to text("Issue 标题。", 500),
                "body" to text("Issue 正文（Markdown），可留空。", 20_000),
                "labels" to stringArray("标签名列表，如 [\"bug\"]，须为仓库已有标签。"),
                required = listOf("repository", "title"),
            ),
        ))
        tools.put(AgentToolSchema.function(
            name = "github_comment_issue",
            description = "给 GitHub Issue（或 Pull Request）发表评论（写操作，仅完全访问档可用）。",
            parameters = params(
                "repository" to text("仓库 full_name，owner/repo 形式。", 200),
                "number" to integer("Issue 编号。", 1, Int.MAX_VALUE, null),
                "body" to text("评论正文（Markdown）。", 20_000),
                required = listOf("repository", "number", "body"),
            ),
        ))
        tools.put(AgentToolSchema.function(
            name = "github_close_issue",
            description = "关闭 GitHub Issue（写操作，仅完全访问档可用）。" +
                "可先发一条说明评论，再以 completed（已解决）或 not_planned（不打算做）原因关闭；" +
                "仅在用户明确要求关闭时使用。",
            parameters = params(
                "repository" to text("仓库 full_name，owner/repo 形式。", 200),
                "number" to integer("Issue 编号。", 1, Int.MAX_VALUE, null),
                "comment" to text("关闭前发表的说明评论，可留空。", 20_000),
                "state_reason" to JSONObject()
                    .put("type", "string")
                    .put("enum", JSONArray().put("completed").put("not_planned"))
                    .put("description", "关闭原因：completed 已解决，not_planned 不打算做。"),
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

    private fun stringArray(description: String): JSONObject =
        JSONObject().put("type", "array")
            .put("items", JSONObject().put("type", "string"))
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
