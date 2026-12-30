package io.github.mangi.eta.agent.connector

import android.content.Context
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.agent.tool.device.InvalidToolArgumentException
import io.github.mangi.eta.agent.tool.requiredText
import java.io.IOException
import java.util.Base64
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** GitHub API 调用失败；[message] 为可直接展示给用户/模型的中文说明，不含 Token。 */
internal class GitHubApiException(
    val code: String,
    message: String,
    /** GitHub 返回的 HTTP 状态码；网络层失败时为 null。 */
    val httpStatus: Int? = null,
) : Exception(message)

/**
 * GitHub REST API 客户端：读工具走 GET，写工具（建/改/删文件、建分支、Issue）
 * 走 PUT/POST/PATCH/DELETE。刻意不提供删仓库、改仓库设置等高危端点。
 * Token 以 Bearer 方式只发往 api.github.com，永不写入日志与提交内容。
 */
internal class GitHubApiClient(
    private val token: String,
    private val httpClient: OkHttpClient = AgentHttpClient.client,
    private val baseUrl: String = "https://api.github.com",
) {

    /** GET 并解析 JSON；失败抛 [GitHubApiException]（中文原因）。 */
    fun get(pathSegments: List<String>, query: Map<String, String> = emptyMap()): Any =
        request("GET", pathSegments, query)

    /**
     * 发起请求并解析 JSON 响应；[jsonBody] 为写操作的 JSON 请求体（GET 传 null）。
     * 失败抛 [GitHubApiException]，携带 HTTP 状态码与 GitHub 返回的原因。
     */
    fun request(
        method: String,
        pathSegments: List<String>,
        query: Map<String, String> = emptyMap(),
        jsonBody: JSONObject? = null,
    ): Any {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            pathSegments.forEach { addPathSegment(it) }
            query.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()
        val body = jsonBody?.toString()?.toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(url)
            .method(method, body)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Eta-Android")
            .build()
        val response = try {
            httpClient.newCall(request).execute()
        } catch (failure: IOException) {
            throw GitHubApiException(
                "GITHUB_NETWORK_ERROR",
                "连接 GitHub 失败（网络异常：${failure.message ?: "未知"}），请检查网络后重试",
            )
        }
        response.use { httpResponse ->
            val responseBody = readBounded(httpResponse.body?.byteStream(), MAX_RESPONSE_BYTES)
            if (!httpResponse.isSuccessful) {
                throw GitHubApiException(
                    code = errorCode(httpResponse.code, httpResponse.header("X-RateLimit-Remaining")),
                    message = errorMessage(
                        httpResponse.code,
                        httpResponse.header("X-RateLimit-Remaining"),
                        responseBody,
                    ),
                    httpStatus = httpResponse.code,
                )
            }
            val text = responseBody.toString(Charsets.UTF_8)
            if (text.isBlank()) return JSONObject()
            return runCatching {
                if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text)
            }.getOrElse {
                throw GitHubApiException(
                    "GITHUB_BAD_RESPONSE",
                    "GitHub 返回了无法解析的数据，请稍后重试",
                    httpStatus = httpResponse.code,
                )
            }
        }
    }

    /** 测试连接：GET /user，成功返回登录名。 */
    fun fetchLogin(): String {
        val user = get(listOf("user")) as? JSONObject
            ?: throw GitHubApiException("GITHUB_BAD_RESPONSE", "GitHub 返回了无法解析的数据，请稍后重试")
        return user.optString("login").ifBlank {
            throw GitHubApiException("GITHUB_BAD_RESPONSE", "GitHub 未返回账号信息，请确认 Token 是否有效")
        }
    }

    private fun readBounded(input: java.io.InputStream?, maxBytes: Int): ByteArray {
        if (input == null) return ByteArray(0)
        val buffer = ByteArray(maxBytes + 1)
        var size = 0
        input.use { stream ->
            while (size < buffer.size) {
                val count = stream.read(buffer, size, buffer.size - size)
                if (count < 0) break
                size += count
            }
        }
        if (size > maxBytes) {
            throw GitHubApiException(
                "GITHUB_RESPONSE_TOO_LARGE",
                "GitHub 返回数据过大，已中止读取；请缩小查询范围（如指定子目录或减少条数）",
            )
        }
        return buffer.copyOf(size)
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun errorCode(status: Int, rateLimitRemaining: String?): String = when {
            status == 401 -> "GITHUB_UNAUTHORIZED"
            status == 403 && rateLimitRemaining == "0" -> "GITHUB_RATE_LIMITED"
            status == 403 -> "GITHUB_FORBIDDEN"
            status == 404 -> "GITHUB_NOT_FOUND"
            status == 409 -> "GITHUB_CONFLICT"
            status == 422 -> "GITHUB_INVALID_QUERY"
            status >= 500 -> "GITHUB_SERVER_ERROR"
            else -> "GITHUB_HTTP_$status"
        }

        fun errorMessage(status: Int, rateLimitRemaining: String?, body: ByteArray): String {
            val payload = runCatching { JSONObject(body.toString(Charsets.UTF_8)) }.getOrNull()
            val detail = payload?.optString("message").orEmpty().take(200)
            // 写操作校验失败时 GitHub 在 errors 数组里给出字段级原因，一并透传给智能体。
            val fieldErrors = payload?.optJSONArray("errors")?.let { errors ->
                (0 until errors.length()).mapNotNull { index ->
                    val error = errors.optJSONObject(index) ?: return@mapNotNull null
                    listOf(
                        error.optString("resource"),
                        error.optString("field"),
                        error.optString("code"),
                        error.optString("message"),
                    ).filter { it.isNotBlank() }.joinToString(" ").ifBlank { null }
                }.joinToString("；").take(300)
            }.orEmpty()
            val base = when {
                status == 401 -> "GitHub Token 无效或已过期，请到「设置 → 扩展 → 连接器与插件」重新填写"
                status == 403 && rateLimitRemaining == "0" ->
                    "GitHub API 调用次数已达上限（限流），请稍后再试"
                status == 403 ->
                    "GitHub 拒绝访问（HTTP 403）：Token 权限不足。写操作需要 Fine-grained Token 对该仓库的 " +
                        "Contents / Issues 为 Read and write，只读 Token 只能读不能写"
                status == 404 -> "未找到该仓库/文件/Issue，或当前 Token 无权访问（私有仓库需 Token 授权该仓库）"
                status == 409 ->
                    "GitHub 冲突（HTTP 409）：文件已被他人修改（sha 不匹配）或分支状态冲突，" +
                        "请先用 github_read_file 重新读取最新内容再重试"
                status == 422 -> "GitHub 校验不通过（HTTP 422）：参数不合法，或目标已存在/不存在"
                status >= 500 -> "GitHub 服务暂时异常（HTTP $status），请稍后重试"
                else -> "GitHub 请求失败（HTTP $status）"
            }
            val suffix = listOf(detail, fieldErrors).filter { it.isNotBlank() }
                .joinToString("；")
            return if (suffix.isBlank()) base else "$base（GitHub：$suffix）"
        }
    }
}

/**
 * GitHub 连接器智能体工具执行器：检索仓库/代码、列我的仓库、读文件与目录树、
 * 看 Issue，以及写操作（建/改/删文件、建分支、建/评/关 Issue）。
 * 未启用或未填 Token 时返回中文引导，不发请求；写工具的权限档位拦截在
 * 执行入口（Prefs.isToolEnabled）完成，本类不重复判断。
 */
internal class GitHubConnectorTools(
    private val context: Context,
    private val clientFactory: (String) -> GitHubApiClient = { token -> GitHubApiClient(token) },
) {

    fun execute(name: String, args: JSONObject): String {
        if (!GitHubConnectorStore.isEnabled()) {
            return errorResult(
                "GITHUB_CONNECTOR_DISABLED",
                "GitHub 连接器未启用。请到「设置 → 扩展 → 连接器与插件」启用 GitHub 并填写 Token 后再试",
            )
        }
        val token = GitHubConnectorStore.readToken(context)
        if (token.isBlank()) {
            return errorResult(
                "GITHUB_TOKEN_MISSING",
                "尚未填写 GitHub Token。请到「设置 → 扩展 → 连接器与插件 → GitHub」粘贴 Token 并保存",
            )
        }
        val client = clientFactory(token)
        return try {
            val result = when (name) {
                "github_search_repositories" -> searchRepositories(client, args)
                "github_list_my_repositories" -> listMyRepositories(client, args)
                "github_search_code" -> searchCode(client, args)
                "github_read_file" -> readFile(client, args)
                "github_list_tree" -> listTree(client, args)
                "github_list_issues" -> listIssues(client, args)
                "github_get_issue" -> getIssue(client, args)
                "github_write_file" -> writeFile(client, args)
                "github_delete_file" -> deleteFile(client, args)
                "github_create_branch" -> createBranch(client, args)
                "github_create_issue" -> createIssue(client, args)
                "github_comment_issue" -> commentIssue(client, args)
                "github_close_issue" -> closeIssue(client, args)
                else -> return errorResult("UNKNOWN_TOOL", "未知 GitHub 工具：$name")
            }
            result.put("ok", true).toString()
        } catch (failure: GitHubApiException) {
            errorResult(failure.code, failure.message ?: "GitHub 请求失败", failure.httpStatus)
        } catch (failure: InvalidToolArgumentException) {
            throw failure
        } catch (failure: Exception) {
            errorResult("GITHUB_TOOL_ERROR", "GitHub 工具执行失败：${failure.message ?: failure.javaClass.simpleName}")
        }
    }

    private fun searchRepositories(client: GitHubApiClient, args: JSONObject): JSONObject {
        val query = args.requiredText("query").trim().ifBlank {
            throw InvalidToolArgumentException("query 不能为空")
        }
        val maxResults = args.optInt("max_results", 10).coerceIn(1, 30)
        val payload = client.get(
            listOf("search", "repositories"),
            mapOf("q" to query, "per_page" to maxResults.toString()),
        ) as JSONObject
        return JSONObject()
            .put("total_count", payload.optInt("total_count"))
            .put("repositories", shapeRepositories(payload.optJSONArray("items")))
    }

    private fun listMyRepositories(client: GitHubApiClient, args: JSONObject): JSONObject {
        val maxResults = args.optInt("max_results", 30).coerceIn(1, 100)
        val payload = client.get(
            listOf("user", "repos"),
            mapOf("sort" to "updated", "per_page" to maxResults.toString()),
        ) as JSONArray
        return JSONObject().put("repositories", shapeRepositories(payload))
    }

    private fun searchCode(client: GitHubApiClient, args: JSONObject): JSONObject {
        val query = args.requiredText("query").trim().ifBlank {
            throw InvalidToolArgumentException("query 不能为空")
        }
        val maxResults = args.optInt("max_results", 10).coerceIn(1, 30)
        val payload = client.get(
            listOf("search", "code"),
            mapOf("q" to query, "per_page" to maxResults.toString()),
        ) as JSONObject
        val items = payload.optJSONArray("items") ?: JSONArray()
        val shaped = JSONArray()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            shaped.put(
                JSONObject()
                    .put("repository", item.optJSONObject("repository")?.optString("full_name").orEmpty())
                    .put("path", item.optString("path"))
                    .put("html_url", item.optString("html_url")),
            )
        }
        return JSONObject()
            .put("total_count", payload.optInt("total_count"))
            .put("results", shaped)
    }

    private fun readFile(client: GitHubApiClient, args: JSONObject): JSONObject {
        val (owner, repo) = ownerRepo(args)
        val path = args.optString("path").trim().trim('/')
        val ref = args.optString("ref").trim()
        val maxChars = args.optInt("max_chars", 12_000).coerceIn(1_000, 60_000)
        val segments = mutableListOf("repos", owner, repo, "contents")
        if (path.isNotEmpty()) segments += validatedPathSegments(path)
        val payload = client.get(
            segments,
            if (ref.isBlank()) emptyMap() else mapOf("ref" to ref),
        )
        return when (payload) {
            is JSONArray -> {
                val entries = JSONArray()
                for (index in 0 until payload.length()) {
                    val entry = payload.optJSONObject(index) ?: continue
                    entries.put(
                        JSONObject()
                            .put("name", entry.optString("name"))
                            .put("path", entry.optString("path"))
                            .put("type", entry.optString("type"))
                            .put("size", entry.optLong("size")),
                    )
                }
                JSONObject()
                    .put("repository", "$owner/$repo")
                    .put("path", path)
                    .put("type", "dir")
                    .put("entries", entries)
            }
            is JSONObject -> shapeFileContent(owner, repo, payload, maxChars)
            else -> throw GitHubApiException("GITHUB_BAD_RESPONSE", "GitHub 返回了无法解析的数据")
        }
    }

    private fun listTree(client: GitHubApiClient, args: JSONObject): JSONObject {
        val (owner, repo) = ownerRepo(args)
        var ref = args.optString("ref").trim()
        val pathPrefix = args.optString("path_prefix").trim().trim('/')
        val maxEntries = args.optInt("max_entries", 300).coerceIn(1, 1_000)
        if (ref.isBlank()) {
            val repository = client.get(listOf("repos", owner, repo)) as JSONObject
            ref = repository.optString("default_branch").ifBlank { "HEAD" }
        }
        // 分支名可含斜杠（如 feature/foo），按段拼路径避免被编码成 %2F。
        val payload = client.get(
            listOf("repos", owner, repo, "git", "trees") + ref.split('/').filter { it.isNotEmpty() },
            mapOf("recursive" to "1"),
        ) as JSONObject
        val tree = payload.optJSONArray("tree") ?: JSONArray()
        val entries = JSONArray()
        var matched = 0
        for (index in 0 until tree.length()) {
            val entry = tree.optJSONObject(index) ?: continue
            val entryPath = entry.optString("path")
            if (pathPrefix.isNotEmpty() && entryPath != pathPrefix &&
                !entryPath.startsWith("$pathPrefix/")
            ) {
                continue
            }
            matched++
            if (entries.length() < maxEntries) {
                entries.put(
                    JSONObject()
                        .put("path", entryPath)
                        .put("type", entry.optString("type"))
                        .put("size", entry.optLong("size")),
                )
            }
        }
        return JSONObject()
            .put("repository", "$owner/$repo")
            .put("ref", ref)
            .put("total_entries", matched)
            .put("truncated", payload.optBoolean("truncated") || matched > entries.length())
            .put("entries", entries)
    }

    private fun listIssues(client: GitHubApiClient, args: JSONObject): JSONObject {
        val (owner, repo) = ownerRepo(args)
        val state = args.optString("state", "open").trim().lowercase()
        if (state !in setOf("open", "closed", "all")) {
            throw InvalidToolArgumentException("state 只能是 open、closed 或 all")
        }
        val maxResults = args.optInt("max_results", 20).coerceIn(1, 100)
        val payload = client.get(
            listOf("repos", owner, repo, "issues"),
            mapOf("state" to state, "per_page" to maxResults.toString()),
        ) as JSONArray
        val issues = JSONArray()
        for (index in 0 until payload.length()) {
            val issue = payload.optJSONObject(index) ?: continue
            issues.put(shapeIssueSummary(issue))
        }
        return JSONObject()
            .put("repository", "$owner/$repo")
            .put("issues", issues)
    }

    private fun getIssue(client: GitHubApiClient, args: JSONObject): JSONObject {
        val (owner, repo) = ownerRepo(args)
        val number = args.optInt("number", 0)
        if (number <= 0) throw InvalidToolArgumentException("number 必须是正整数 Issue 编号")
        val issue = client.get(
            listOf("repos", owner, repo, "issues", number.toString()),
        ) as JSONObject
        val result = shapeIssueSummary(issue)
            .put("repository", "$owner/$repo")
            .put("body", truncate(issue.optString("body"), MAX_ISSUE_BODY_CHARS))
        if (args.optBoolean("include_comments", true) && issue.optInt("comments") > 0) {
            val comments = client.get(
                listOf("repos", owner, repo, "issues", number.toString(), "comments"),
                mapOf("per_page" to MAX_ISSUE_COMMENTS.toString()),
            ) as JSONArray
            val shaped = JSONArray()
            for (index in 0 until comments.length()) {
                val comment = comments.optJSONObject(index) ?: continue
                shaped.put(
                    JSONObject()
                        .put("user", comment.optJSONObject("user")?.optString("login").orEmpty())
                        .put("created_at", comment.optString("created_at"))
                        .put("body", truncate(comment.optString("body"), MAX_COMMENT_CHARS)),
                )
            }
            result.put("comments_list", shaped)
        }
        return result
    }

    // ---------- 写操作（受权限档位拦截：仅完全访问档可达，见 Prefs） ----------

    /**
     * 创建或更新文件：文件已存在时必须带其当前 blob sha（乐观锁校验，
     * 期间被他人改动会返回 409 而不是覆盖）。未传 sha 时先读取现有文件自动补齐；
     * 传了 sha 则原样使用，让调用方能做严格的并发校验。
     */
    private fun writeFile(client: GitHubApiClient, args: JSONObject): JSONObject {
        val (owner, repo) = ownerRepo(args)
        val path = args.requiredText("path").trim().trim('/')
        if (path.isBlank()) throw InvalidToolArgumentException("path 不能为空")
        val segments = validatedPathSegments(path)
        val content = args.requiredText("content")
        if (content.length > MAX_WRITE_CONTENT_CHARS) {
            throw InvalidToolArgumentException(
                "content 过长（${content.length} 字，上限 $MAX_WRITE_CONTENT_CHARS 字），请拆分后分次写入",
            )
        }
        val message = args.optString("message").trim()
            .ifBlank { "Update $path via 白泽" }
        val branch = validatedBranch(args.optString("branch"))
        val providedSha = args.optString("sha").trim()
        val existingSha = providedSha.ifBlank {
            fetchExistingFileSha(client, owner, repo, segments, branch).orEmpty()
        }
        val body = JSONObject()
            .put("message", message)
            .put(
                "content",
                Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8)),
            )
        if (branch.isNotBlank()) body.put("branch", branch)
        if (existingSha.isNotBlank()) body.put("sha", existingSha)
        val payload = client.request(
            "PUT",
            listOf("repos", owner, repo, "contents") + segments,
            jsonBody = body,
        ) as JSONObject
        val commit = payload.optJSONObject("commit")
        val written = payload.optJSONObject("content")
        return JSONObject()
            .put("repository", "$owner/$repo")
            .put("path", path)
            .put("branch", branch.ifBlank { "默认分支" })
            .put("action", if (existingSha.isBlank()) "created" else "updated")
            .put("commit_sha", commit?.optString("sha").orEmpty())
            .put("commit_html_url", commit?.optString("html_url").orEmpty())
            .put("content_sha", written?.optString("sha").orEmpty())
            .put("html_url", written?.optString("html_url").orEmpty())
    }

    /** 删除文件：与更新一样需要当前 blob sha 校验，未传时自动读取补齐。 */
    private fun deleteFile(client: GitHubApiClient, args: JSONObject): JSONObject {
        val (owner, repo) = ownerRepo(args)
        val path = args.requiredText("path").trim().trim('/')
        if (path.isBlank()) throw InvalidToolArgumentException("path 不能为空")
        val segments = validatedPathSegments(path)
        val message = args.optString("message").trim()
            .ifBlank { "Delete $path via 白泽" }
        val branch = validatedBranch(args.optString("branch"))
        val sha = args.optString("sha").trim().ifBlank {
            fetchExistingFileSha(client, owner, repo, segments, branch).orEmpty()
        }
        if (sha.isBlank()) {
            throw GitHubApiException(
                "GITHUB_NOT_FOUND",
                "文件 $path 不存在（或不在分支 ${branch.ifBlank { "默认分支" }} 上），无需删除",
                httpStatus = 404,
            )
        }
        val body = JSONObject().put("message", message).put("sha", sha)
        if (branch.isNotBlank()) body.put("branch", branch)
        val payload = client.request(
            "DELETE",
            listOf("repos", owner, repo, "contents") + segments,
            jsonBody = body,
        ) as JSONObject
        val commit = payload.optJSONObject("commit")
        return JSONObject()
            .put("repository", "$owner/$repo")
            .put("path", path)
            .put("branch", branch.ifBlank { "默认分支" })
            .put("action", "deleted")
            .put("commit_sha", commit?.optString("sha").orEmpty())
            .put("commit_html_url", commit?.optString("html_url").orEmpty())
    }

    /** 从已有分支（默认默认分支）或提交 SHA 创建新分支。 */
    private fun createBranch(client: GitHubApiClient, args: JSONObject): JSONObject {
        val (owner, repo) = ownerRepo(args)
        val branch = validatedBranch(args.requiredText("branch"))
        if (branch.isBlank()) throw InvalidToolArgumentException("branch 不能为空")
        var fromRef = args.optString("from_ref").trim()
        val sha = if (COMMIT_SHA_PATTERN.matches(fromRef)) {
            fromRef
        } else {
            if (fromRef.isBlank()) {
                val repository = client.get(listOf("repos", owner, repo)) as JSONObject
                fromRef = repository.optString("default_branch").ifBlank { "HEAD" }
            }
            validatedBranch(fromRef)
            val ref = client.get(
                listOf("repos", owner, repo, "git", "ref", "heads") +
                    fromRef.split('/').filter { it.isNotEmpty() },
            ) as JSONObject
            ref.optJSONObject("object")?.optString("sha").orEmpty().ifBlank {
                throw GitHubApiException(
                    "GITHUB_BAD_RESPONSE",
                    "GitHub 未返回分支 $fromRef 的提交 SHA，无法创建新分支",
                )
            }
        }
        val payload = client.request(
            "POST",
            listOf("repos", owner, repo, "git", "refs"),
            jsonBody = JSONObject()
                .put("ref", "refs/heads/$branch")
                .put("sha", sha),
        ) as JSONObject
        return JSONObject()
            .put("repository", "$owner/$repo")
            .put("branch", branch)
            .put("ref", payload.optString("ref").ifBlank { "refs/heads/$branch" })
            .put("sha", payload.optJSONObject("object")?.optString("sha").orEmpty().ifBlank { sha })
            .put("from_ref", fromRef)
    }

    private fun createIssue(client: GitHubApiClient, args: JSONObject): JSONObject {
        val (owner, repo) = ownerRepo(args)
        val title = args.requiredText("title").trim()
        if (title.isBlank()) throw InvalidToolArgumentException("title 不能为空")
        val body = JSONObject().put("title", title)
        val issueBody = args.optString("body")
        if (issueBody.isNotBlank()) body.put("body", issueBody)
        val labels = args.optJSONArray("labels")
        if (labels != null && labels.length() > 0) {
            val cleaned = JSONArray()
            for (index in 0 until labels.length()) {
                val label = labels.optString(index).trim()
                if (label.isNotBlank()) cleaned.put(label)
            }
            if (cleaned.length() > 0) body.put("labels", cleaned)
        }
        val payload = client.request(
            "POST",
            listOf("repos", owner, repo, "issues"),
            jsonBody = body,
        ) as JSONObject
        return shapeIssueSummary(payload).put("repository", "$owner/$repo")
    }

    private fun commentIssue(client: GitHubApiClient, args: JSONObject): JSONObject {
        val (owner, repo) = ownerRepo(args)
        val number = issueNumber(args)
        val commentBody = args.requiredText("body").trim()
        if (commentBody.isBlank()) throw InvalidToolArgumentException("body 不能为空")
        val payload = client.request(
            "POST",
            listOf("repos", owner, repo, "issues", number.toString(), "comments"),
            jsonBody = JSONObject().put("body", commentBody),
        ) as JSONObject
        return JSONObject()
            .put("repository", "$owner/$repo")
            .put("number", number)
            .put("comment_id", payload.optLong("id"))
            .put("user", payload.optJSONObject("user")?.optString("login").orEmpty())
            .put("created_at", payload.optString("created_at"))
            .put("html_url", payload.optString("html_url"))
    }

    /** 关闭 Issue；可选先发一条说明评论，再以 completed / not_planned 原因关闭。 */
    private fun closeIssue(client: GitHubApiClient, args: JSONObject): JSONObject {
        val (owner, repo) = ownerRepo(args)
        val number = issueNumber(args)
        val stateReason = args.optString("state_reason").trim().lowercase()
        if (stateReason.isNotBlank() && stateReason !in setOf("completed", "not_planned")) {
            throw InvalidToolArgumentException("state_reason 只能是 completed 或 not_planned")
        }
        val comment = args.optString("comment").trim()
        if (comment.isNotBlank()) {
            client.request(
                "POST",
                listOf("repos", owner, repo, "issues", number.toString(), "comments"),
                jsonBody = JSONObject().put("body", comment),
            )
        }
        val body = JSONObject().put("state", "closed")
        if (stateReason.isNotBlank()) body.put("state_reason", stateReason)
        val payload = client.request(
            "PATCH",
            listOf("repos", owner, repo, "issues", number.toString()),
            jsonBody = body,
        ) as JSONObject
        return shapeIssueSummary(payload).put("repository", "$owner/$repo")
    }

    private fun issueNumber(args: JSONObject): Int {
        val number = args.optInt("number", 0)
        if (number <= 0) throw InvalidToolArgumentException("number 必须是正整数 Issue 编号")
        return number
    }

    /**
     * 读取现有文件的 blob sha；文件不存在返回 null（可新建），
     * 路径指向目录则报错，避免把目录当文件覆盖/删除。
     */
    private fun fetchExistingFileSha(
        client: GitHubApiClient,
        owner: String,
        repo: String,
        segments: List<String>,
        branch: String,
    ): String? {
        val payload = try {
            client.get(
                listOf("repos", owner, repo, "contents") + segments,
                if (branch.isBlank()) emptyMap() else mapOf("ref" to branch),
            )
        } catch (failure: GitHubApiException) {
            if (failure.httpStatus == 404) return null
            throw failure
        }
        if (payload is JSONArray) {
            throw InvalidToolArgumentException("path 指向的是目录，不能按文件写入或删除")
        }
        val file = payload as? JSONObject
            ?: throw GitHubApiException("GITHUB_BAD_RESPONSE", "GitHub 返回了无法解析的数据")
        if (file.optString("type") != "file") {
            throw InvalidToolArgumentException(
                "path 不是普通文件（类型 ${file.optString("type")}），不能写入或删除",
            )
        }
        return file.optString("sha").ifBlank { null }
    }

    /** 分支名校验：拒绝空格与 Git 引用非法字符，空串表示用默认分支。 */
    private fun validatedBranch(raw: String): String {
        val branch = raw.trim()
        if (branch.isBlank()) return ""
        val invalid = branch.any { it.isWhitespace() || it in "~^:?*[\\" } ||
            branch.contains("..") || branch.contains("//") ||
            branch.startsWith("/") || branch.endsWith("/") ||
            branch.startsWith(".") || branch.endsWith(".") ||
            branch.endsWith(".lock")
        if (invalid) {
            throw InvalidToolArgumentException("分支名不合法：$branch")
        }
        return branch
    }

    private fun ownerRepo(args: JSONObject): Pair<String, String> {
        // 允许模型直接传 full_name（owner/repo）或分开传 owner + repo。
        val fullName = args.optString("repository").trim().trim('/')
        val owner: String
        val repo: String
        if (fullName.isNotBlank()) {
            val parts = fullName.split('/')
            if (parts.size != 2) {
                throw InvalidToolArgumentException("repository 需为 owner/repo 形式，例如 zhonbie/eta-")
            }
            owner = parts[0]
            repo = parts[1]
        } else {
            owner = args.optString("owner").trim()
            repo = args.optString("repo").trim()
        }
        if (!NAME_PATTERN.matches(owner) || !NAME_PATTERN.matches(repo) ||
            owner in setOf(".", "..") || repo in setOf(".", "..")
        ) {
            throw InvalidToolArgumentException("owner/repo 不合法：只能包含字母、数字、-、_、.，且不能为空")
        }
        return owner to repo
    }

    private fun validatedPathSegments(path: String): List<String> {
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.any { it == "." || it == ".." }) {
            throw InvalidToolArgumentException("path 不能包含 . 或 .. 段")
        }
        return segments
    }

    private fun errorResult(code: String, message: String, httpStatus: Int? = null): String =
        JSONObject().put("ok", false).put("code", code).put("message", message)
            .apply { if (httpStatus != null) put("http_status", httpStatus) }
            .toString()

    private companion object {
        val NAME_PATTERN = Regex("[A-Za-z0-9_.-]+")
        val COMMIT_SHA_PATTERN = Regex("[0-9a-fA-F]{40}")
        const val MAX_ISSUE_BODY_CHARS = 8_000
        const val MAX_COMMENT_CHARS = 2_000
        const val MAX_ISSUE_COMMENTS = 20
        const val MAX_WRITE_CONTENT_CHARS = 200_000
    }
}

internal fun shapeRepositories(items: JSONArray?): JSONArray {
    val shaped = JSONArray()
    if (items == null) return shaped
    for (index in 0 until items.length()) {
        val repo = items.optJSONObject(index) ?: continue
        shaped.put(
            JSONObject()
                .put("full_name", repo.optString("full_name"))
                .put("description", repo.optString("description"))
                .put("private", repo.optBoolean("private"))
                .put("language", repo.optString("language"))
                .put("stars", repo.optInt("stargazers_count"))
                .put("forks", repo.optInt("forks_count"))
                .put("default_branch", repo.optString("default_branch"))
                .put("updated_at", repo.optString("updated_at"))
                .put("html_url", repo.optString("html_url")),
        )
    }
    return shaped
}

internal fun shapeIssueSummary(issue: JSONObject): JSONObject {
    val labels = JSONArray()
    val rawLabels = issue.optJSONArray("labels")
    if (rawLabels != null) {
        for (index in 0 until rawLabels.length()) {
            val label = rawLabels.optJSONObject(index)
            labels.put(label?.optString("name") ?: rawLabels.optString(index))
        }
    }
    return JSONObject()
        .put("number", issue.optInt("number"))
        .put("title", issue.optString("title"))
        .put("state", issue.optString("state"))
        .put("is_pull_request", issue.has("pull_request"))
        .put("labels", labels)
        .put("user", issue.optJSONObject("user")?.optString("login").orEmpty())
        .put("comments", issue.optInt("comments"))
        .put("created_at", issue.optString("created_at"))
        .put("updated_at", issue.optString("updated_at"))
        .put("html_url", issue.optString("html_url"))
}

internal fun shapeFileContent(
    owner: String,
    repo: String,
    payload: JSONObject,
    maxChars: Int,
): JSONObject {
    val result = JSONObject()
        .put("repository", "$owner/$repo")
        .put("path", payload.optString("path"))
        .put("type", payload.optString("type").ifBlank { "file" })
        .put("size", payload.optLong("size"))
        .put("html_url", payload.optString("html_url"))
    val encoding = payload.optString("encoding")
    val rawContent = payload.optString("content")
    if (encoding != "base64" || rawContent.isBlank()) {
        // 大文件（>1MB）contents 接口不返回正文；如实说明，不编造。
        return result.put(
            "content_note",
            "GitHub 未返回该文件正文（文件过大或非普通文件），请改用 github_list_tree 查看结构，或缩小到具体小文件",
        )
    }
    val bytes = runCatching {
        Base64.getMimeDecoder().decode(rawContent)
    }.getOrElse {
        return result.put("content_note", "文件内容解码失败，无法展示")
    }
    if (bytes.any { it == 0.toByte() }) {
        return result.put("content_note", "该文件疑似二进制文件，不展示正文（大小 ${bytes.size} 字节）")
    }
    val text = bytes.toString(Charsets.UTF_8)
    return result
        .put("total_chars", text.length)
        .put("truncated", text.length > maxChars)
        .put("content", text.take(maxChars))
}

internal fun truncate(text: String, maxChars: Int): String =
    if (text.length <= maxChars) text else text.take(maxChars) + "\n…（已截断，共 ${text.length} 字）"

