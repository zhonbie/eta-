package io.github.mangi.eta.agent.connector

import android.content.Context
import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import io.github.mangi.eta.agent.tool.device.InvalidToolArgumentException
import io.github.mangi.eta.agent.tool.requiredText
import java.io.IOException
import java.util.Base64
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** GitHub API 调用失败；[message] 为可直接展示给用户/模型的中文说明，不含 Token。 */
internal class GitHubApiException(
    val code: String,
    message: String,
) : Exception(message)

/**
 * GitHub REST API 只读客户端：所有请求都是 GET，结构上不存在写操作，
 * 避免误改用户仓库。Token 以 Bearer 方式只发往 api.github.com。
 */
internal class GitHubApiClient(
    private val token: String,
    private val httpClient: OkHttpClient = AgentHttpClient.client,
    private val baseUrl: String = "https://api.github.com",
) {

    /** GET 并解析 JSON；失败抛 [GitHubApiException]（中文原因）。 */
    fun get(pathSegments: List<String>, query: Map<String, String> = emptyMap()): Any {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            pathSegments.forEach { addPathSegment(it) }
            query.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()
        val request = Request.Builder()
            .url(url)
            .get()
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
        response.use {
            val body = readBounded(it.body?.byteStream(), MAX_RESPONSE_BYTES)
            if (!it.isSuccessful) {
                throw GitHubApiException(
                    code = errorCode(it.code, it.header("X-RateLimit-Remaining")),
                    message = errorMessage(it.code, it.header("X-RateLimit-Remaining"), body),
                )
            }
            val text = body.toString(Charsets.UTF_8)
            return runCatching {
                if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text)
            }.getOrElse {
                throw GitHubApiException("GITHUB_BAD_RESPONSE", "GitHub 返回了无法解析的数据，请稍后重试")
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

        fun errorCode(status: Int, rateLimitRemaining: String?): String = when {
            status == 401 -> "GITHUB_UNAUTHORIZED"
            status == 403 && rateLimitRemaining == "0" -> "GITHUB_RATE_LIMITED"
            status == 403 -> "GITHUB_FORBIDDEN"
            status == 404 -> "GITHUB_NOT_FOUND"
            status == 422 -> "GITHUB_INVALID_QUERY"
            status >= 500 -> "GITHUB_SERVER_ERROR"
            else -> "GITHUB_HTTP_$status"
        }

        fun errorMessage(status: Int, rateLimitRemaining: String?, body: ByteArray): String {
            val detail = runCatching {
                JSONObject(body.toString(Charsets.UTF_8)).optString("message")
            }.getOrDefault("").take(200)
            val base = when {
                status == 401 -> "GitHub Token 无效或已过期，请到「设置 → 扩展 → 连接器与插件」重新填写"
                status == 403 && rateLimitRemaining == "0" ->
                    "GitHub API 调用次数已达上限（限流），请稍后再试"
                status == 403 -> "GitHub 拒绝访问：Token 权限不足或该资源不允许当前 Token 读取"
                status == 404 -> "未找到该仓库/文件/Issue，或当前 Token 无权访问（私有仓库需 Token 授权该仓库）"
                status == 422 -> "GitHub 查询参数不合法，请调整检索条件后重试"
                status >= 500 -> "GitHub 服务暂时异常（HTTP $status），请稍后重试"
                else -> "GitHub 请求失败（HTTP $status）"
            }
            return if (detail.isBlank()) base else "$base（GitHub：$detail）"
        }
    }
}

/**
 * GitHub 连接器智能体工具执行器（只读）：检索仓库/代码、列我的仓库、
 * 读文件与目录树、看 Issue。未启用或未填 Token 时返回中文引导，不发请求。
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
                else -> return errorResult("UNKNOWN_TOOL", "未知 GitHub 工具：$name")
            }
            result.put("ok", true).toString()
        } catch (failure: GitHubApiException) {
            errorResult(failure.code, failure.message ?: "GitHub 请求失败")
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

    private fun errorResult(code: String, message: String): String =
        JSONObject().put("ok", false).put("code", code).put("message", message).toString()

    private companion object {
        val NAME_PATTERN = Regex("[A-Za-z0-9_.-]+")
        const val MAX_ISSUE_BODY_CHARS = 8_000
        const val MAX_COMMENT_CHARS = 2_000
        const val MAX_ISSUE_COMMENTS = 20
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

