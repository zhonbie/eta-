package io.github.mangi.eta.data.repository

import io.github.mangi.eta.agent.model.provider.AgentHttpClient
import java.io.IOException
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 余额查询结果；查不到就是 [Failure]，绝不编造数字。 */
internal sealed interface BalanceResult {
    /**
     * @param displayText 胶囊悬浮窗用的短文本，如「$2.47」「¥110.00」「不限额」。
     * @param detailText 设置页用的完整说明，含来源接口与原始额度等。
     */
    data class Success(val displayText: String, val detailText: String) : BalanceResult

    /**
     * @param reason 面向用户的失败原因：多行逐条诊断（接口路径 + 状态码 +
     *   服务端 message），绝不含密码、token、cookie 或请求头。
     */
    data class Failure(val reason: String) : BalanceResult
}

/**
 * 按中转站地址依次尝试常见余额接口并解析。凭据严格按用途拆分，互不混用：
 *
 * - 供应商 API Key（[fetch] 的 fallbackApiKey；用户填写的 secret 若以 `sk-`
 *   开头也可作候选）：只用于令牌用量 `GET /api/usage/token/` 以及
 *   DeepSeek / OpenRouter / OpenAI billing 探测。
 * - 账号 + 密码：只用于 `POST /api/user/login`，密码绝不进 Authorization 头。
 *   此前把密码当 Bearer 打所有接口、又忽略供应商 sk- Key，令牌用量接口
 *   必然 401，表现为词元站等中转站余额查不到。
 * - 访问令牌：secret 像访问令牌（长、无空白、令牌字符集）且账号为空或为
 *   纯数字用户 ID 时，才以 Bearer 查 `GET /api/user/self`
 *   （纯数字 ID 时带 `New-Api-User` 头）。
 *
 * 先 `GET /api/status` 探测是否为 new-api 并读 `quota_per_unit` 换算额度；
 * 确认是 new-api 后跳过 DeepSeek/OpenRouter/billing 等无关探测。
 * 全部失败返回 [BalanceResult.Failure]，reason 逐条列出每个接口的结果与
 * 跳过原因；单请求超时 10 秒，任何异常都不向上抛。
 */
internal object ProviderBalanceFetcher {
    private const val TIMEOUT_SECONDS = 10L
    private const val MAX_BODY_BYTES = 256L * 1024L
    private const val USER_AGENT = "Eta Android"

    /** new-api 默认 QuotaPerUnit：500000 额度 = 1 美元（/api/status 有值时以它为准）。 */
    private const val NEW_API_QUOTA_PER_UNIT = 500_000.0

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        AgentHttpClient.client.newBuilder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    /**
     * @param credential 用户为该供应商保存的中转站配置；null 表示未配置，
     *   此时用 [fallbackBaseUrl] + [fallbackApiKey] 尝试。
     */
    suspend fun fetch(
        credential: BalanceCredential?,
        fallbackBaseUrl: String,
        fallbackApiKey: String,
    ): BalanceResult = withContext(Dispatchers.IO) {
        val rawBase = credential?.baseUrl?.trim().takeUnless { it.isNullOrBlank() }
            ?: fallbackBaseUrl.trim()
        val base = normalizeBase(rawBase)
            ?: return@withContext BalanceResult.Failure("中转站地址无效，请检查后重试")
        val account = credential?.account?.trim().orEmpty()
        val secret = credential?.secret?.trim().orEmpty()
        val providerApiKey = fallbackApiKey.trim()

        // API Key 候选：供应商 Key 优先；填写的 secret 若是 sk- Key 也可作候选。
        val apiKeys = buildList {
            if (providerApiKey.isNotBlank()) add(ApiKeyCandidate(providerApiKey, "供应商 API Key"))
            if (secret.startsWith("sk-") && secret != providerApiKey) {
                add(ApiKeyCandidate(secret, "填写的 sk- Key"))
            }
        }
        if (apiKeys.isEmpty() && secret.isBlank()) {
            return@withContext BalanceResult.Failure(
                if (account.isBlank()) {
                    "未配置账号密码/Token，供应商也没有 API Key，无法查询"
                } else {
                    "只填了账号，未填密码/Token，供应商也没有 API Key，无法查询"
                },
            )
        }

        // 诊断脱敏名单：服务端 message 里若回显了这些值，一律抹掉。
        val attempts = Attempts(sensitive = listOf(secret, providerApiKey))
        try {
            val status = probeStatus(base, attempts)
            val quotaPerUnit = status.quotaPerUnit ?: NEW_API_QUOTA_PER_UNIT
            // 不限额 Key 且令牌接口没给账号额度时不能直接报「不限额」了事：
            // 先放行到登录 / /api/user/self 查账号真余额，查不到才回退该提示。
            var unlimitedFallback: BalanceResult.Success? = null
            when (val tokenOutcome = fetchTokenUsage(base, apiKeys, quotaPerUnit, attempts)) {
                is TokenUsageOutcome.Immediate -> return@withContext tokenOutcome.result
                is TokenUsageOutcome.UnlimitedFallback -> unlimitedFallback = tokenOutcome.result
                TokenUsageOutcome.None -> Unit
            }
            fetchNewApi(base, account, secret, quotaPerUnit, attempts)?.let { return@withContext it }
            unlimitedFallback?.let { return@withContext it }
            if (status.isNewApi) {
                // 已确认 new-api，其余风格的接口不会存在，跳过并记录原因。
                attempts.skipped("DeepSeek 余额", "/user/balance", "已确认该站为 new-api，跳过无关探测")
                attempts.skipped("OpenRouter 余额", "/api/v1/auth/key", "已确认该站为 new-api，跳过无关探测")
                attempts.skipped(
                    "OpenAI 计费", "/v1/dashboard/billing/subscription",
                    "已确认该站为 new-api，跳过无关探测",
                )
            } else {
                fetchDeepSeek(base, apiKeys, attempts)?.let { return@withContext it }
                fetchOpenRouter(base, apiKeys, attempts)?.let { return@withContext it }
                fetchOpenAiBilling(base, apiKeys, attempts)?.let { return@withContext it }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 单个接口的解析/网络异常已在 Attempts 中记录；这里兜底不崩溃。
        }
        BalanceResult.Failure(attempts.failureReason())
    }

    /** API Key 候选及其来源说明（只用于诊断标签，绝不回显 Key 本身）。 */
    private data class ApiKeyCandidate(val value: String, val sourceLabel: String)

    /**
     * 逐条诊断记录：每条为「标签 路径：结果」。结果只含状态码、服务端
     * message（截断 120 字并脱敏）或跳过/网络错误原因，
     * 绝不含密码、token、cookie、请求头，也不回显 HTML 原文。
     */
    private class Attempts(sensitive: List<String>) {
        private val entries = mutableListOf<String>()
        private val sensitiveValues = sensitive.filter { it.isNotBlank() }.toMutableList()

        /** 登录换到的 token/cookie 也加入脱敏名单，防止服务端 message 回显。 */
        fun addSensitive(value: String?) {
            if (!value.isNullOrBlank()) sensitiveValues += value
        }

        fun entry(label: String, path: String, detail: String) {
            entries += "· $label $path：${sanitize(detail)}"
        }

        fun skipped(label: String, path: String, reason: String) {
            entry(label, path, "已跳过，$reason")
        }

        /** 非 2xx：HTML 标注疑似 WAF/人机验证不回显原文；JSON 只取 message。 */
        fun httpFailure(label: String, path: String, code: Int, root: JsonObject?, isHtml: Boolean) {
            val detail = when {
                isHtml -> "HTTP $code，返回 HTML 页面，疑似 WAF/人机验证拦截（未回显原文）"
                root != null -> "HTTP $code${messageSuffix(root)}"
                else -> "HTTP $code"
            }
            entry(label, path, detail)
        }

        /** 2xx 但没有可用的余额字段（含 success=false）。 */
        fun unusable(label: String, path: String, code: Int, root: JsonObject, expectation: String) {
            val failed = booleanField(root, "success") == false || booleanField(root, "code") == false
            val detail = if (failed) {
                "HTTP $code，success=false${messageSuffix(root)}"
            } else {
                "HTTP $code，但未返回$expectation${messageSuffix(root)}"
            }
            entry(label, path, detail)
        }

        fun networkError(label: String, path: String, error: IOException) {
            entry(label, path, "网络错误或超时（${error.javaClass.simpleName}）")
        }

        fun failureReason(): String = buildString {
            append("查询失败，未能获取余额。逐条诊断：")
            if (entries.isEmpty()) append("\n· 无可用接口可尝试")
            entries.forEach { append('\n').append(it) }
            append(
                "\n提示：中转站地址请填站点根地址；令牌用量只需供应商 sk- API Key；" +
                    "账号+密码用于登录查询；访问令牌需配纯数字用户 ID。",
            )
        }

        /** 服务端 message 后缀：脱敏、去换行、截断到 120 字。 */
        fun messageSuffix(root: JsonObject): String {
            val message = extractMessage(root) ?: return ""
            val cleaned = sanitize(message)
            if (cleaned.isBlank()) return ""
            val truncated = if (cleaned.length > 120) cleaned.take(120) + "…" else cleaned
            return "，服务端 message：$truncated"
        }

        // 以下两个小工具自包含实现，不依赖外层 object 的成员扩展，避免嵌套类接收者问题。
        private fun booleanField(root: JsonObject, key: String): Boolean? =
            (root[key] as? JsonPrimitive)?.booleanOrNull

        private fun stringField(root: JsonObject, key: String): String? =
            (root[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

        private fun extractMessage(root: JsonObject): String? =
            stringField(root, "message")
                ?: stringField(root, "msg")
                ?: (root["error"] as? JsonObject)?.let { stringField(it, "message") }
                ?: stringField(root, "error")
                ?: stringField(root, "detail")

        private fun sanitize(text: String): String {
            var result = text
            // 长的先替换，避免短值先把长值切碎后残留片段。
            for (value in sensitiveValues.sortedByDescending { it.length }) {
                result = result.replace(value, "***")
            }
            return result.replace(Regex("\\s+"), " ").trim()
        }
    }

    // ---- 站点探测 ----

    private data class StatusProbe(val isNewApi: Boolean, val quotaPerUnit: Double?)

    /**
     * `GET /api/status`（公开接口，不带任何凭据）：读到 quota_per_unit，
     * 或同时有 system_name 与 version，即确认 new-api 并用其额度换算率。
     * 探测失败不阻断后续接口，只在诊断里留一条。
     */
    private fun probeStatus(base: String, attempts: Attempts): StatusProbe {
        val label = "站点状态探测"
        val path = "/api/status"
        val response = getJson(label, "${rootOf(base)}$path", token = null, emptyMap(), attempts)
            ?: return StatusProbe(isNewApi = false, quotaPerUnit = null)
        val data = response.root.obj("data")
        val quotaPerUnit = data?.double("quota_per_unit")?.takeIf { it > 0 }
        val isNewApi = quotaPerUnit != null ||
            (data?.string("system_name") != null && data?.string("version") != null)
        if (isNewApi) {
            val rate = quotaPerUnit?.let { "，quota_per_unit=${formatQuota(it)}" }.orEmpty()
            attempts.entry(label, path, "HTTP ${response.code}，识别为 new-api$rate")
        } else {
            attempts.entry(
                label, path,
                "HTTP ${response.code}，未识别为 new-api，继续其它接口探测" +
                    attempts.messageSuffix(response.root),
            )
        }
        return StatusProbe(isNewApi = isNewApi, quotaPerUnit = quotaPerUnit)
    }

    // ---- 各接口实现 ----

    /**
     * 令牌用量接口的三种结局：[Immediate] 可直接报数（账号额度或限额 Key
     * 可用额度）；[UnlimitedFallback] 是不限额 Key 且没拿到账号额度，
     * 须先让登录 / /api/user/self 查真余额，查不到才回退显示；
     * [None] 无可用信息，继续其它接口。
     */
    private sealed interface TokenUsageOutcome {
        data class Immediate(val result: BalanceResult.Success) : TokenUsageOutcome
        data class UnlimitedFallback(val result: BalanceResult.Success) : TokenUsageOutcome
        data object None : TokenUsageOutcome
    }

    /**
     * new-api/one-api 令牌用量接口：只用 API Key（绝不用账号密码）。
     * 字段语义必须分清，否则余额会算反：
     * - `data.user_quota.total_available` 才是账号可用额度，可直接报余额；
     * - `data.total_granted/total_used/total_available` 是该 Key 自身的额度，
     *   限额 Key 时只能标注「该 Key 可用额度」，不能冒充账号余额；
     * - `unlimited_quota=true` 只表示该 Key 本身不限额，此时 Key 的
     *   total_available 常为 -total_used（如已用 60,869 时为 -60,869），
     *   绝不能换算成账号余额显示（曾因此显示 $-0.12）；无 user_quota 时
     *   放行到登录 / /api/user/self 查 quota/used_quota 真余额，
     *   查不到才回退「不限额」提示。
     * 额度换算统一按 quota_per_unit（读 /api/status，未返回时默认 500,000）。
     */
    private fun fetchTokenUsage(
        base: String,
        apiKeys: List<ApiKeyCandidate>,
        quotaPerUnit: Double,
        attempts: Attempts,
    ): TokenUsageOutcome {
        val path = "/api/usage/token/"
        if (apiKeys.isEmpty()) {
            attempts.skipped("令牌用量", path, "无供应商 API Key（账号密码不能用于此接口）")
            return TokenUsageOutcome.None
        }
        for (candidate in apiKeys) {
            val label = "令牌用量（${candidate.sourceLabel}）"
            val response = getJson(label, "${rootOf(base)}$path", candidate.value, emptyMap(), attempts)
                ?: continue
            val root = response.root
            val data = root.obj("data")
            if (data == null || root.boolean("success") == false || root.boolean("code") == false) {
                attempts.unusable(label, path, response.code, root, "data 余额字段")
                continue
            }
            val unlimited = data.boolean("unlimited_quota") == true
            val keyGranted = data.double("total_granted")
            val keyUsed = data.double("total_used")
            val keyAvailable = data.double("total_available")

            // 1) 只有 user_quota.total_available 才是账号余额，可直接报。
            val userQuota = data.obj("user_quota")
            val userAvailable = userQuota?.double("total_available")
            if (userAvailable != null) {
                val userUsed = userQuota?.double("total_used")
                val dollars = userAvailable / quotaPerUnit
                val detail = buildString {
                    append("余额 \$${formatMoney(dollars)}")
                    append("（账号可用额度 user_quota.total_available=${formatQuota(userAvailable)}")
                    if (userUsed != null) append("，账号已用额度 ${formatQuota(userUsed)}")
                    if (unlimited) append("；该 Key 本身不限额（unlimited_quota），此处为账号可用额度")
                    append(rateSuffix(quotaPerUnit))
                    append("，来源 $path）")
                }
                return TokenUsageOutcome.Immediate(
                    BalanceResult.Success(displayText = "\$${formatMoney(dollars)}", detailText = detail),
                )
            }

            // 2) 不限额 Key 且无账号额度：不报 Key 的 total_available（多为
            //    -total_used），放行查账号真余额，查不到回退此提示。
            if (unlimited) {
                attempts.entry(
                    label, path,
                    "HTTP ${response.code}，该 Key 不限额（unlimited_quota）且未返回 " +
                        "user_quota.total_available，继续登录查询账号余额",
                )
                val detail = buildString {
                    append("该 Key 不限额，账号余额需登录查询（")
                    if (keyUsed != null) append("已用额度 ${formatQuota(keyUsed)}，")
                    append("来源 $path）")
                }
                return TokenUsageOutcome.UnlimitedFallback(
                    BalanceResult.Success(displayText = "不限额", detailText = detail),
                )
            }

            // 3) 限额 Key：报的是该 Key 可用额度，不是账号余额，原始额度全给出。
            if (keyAvailable != null) {
                val dollars = keyAvailable / quotaPerUnit
                val detail = buildString {
                    append("该 Key 可用额度 \$${formatMoney(dollars)}")
                    append("（total_available=${formatQuota(keyAvailable)}")
                    if (keyGranted != null) append("，total_granted=${formatQuota(keyGranted)}")
                    if (keyUsed != null) append("，total_used=${formatQuota(keyUsed)}")
                    append(rateSuffix(quotaPerUnit))
                    append("，来源 $path；此为该 Key 的额度，不是账号余额）")
                }
                return TokenUsageOutcome.Immediate(
                    BalanceResult.Success(displayText = "\$${formatMoney(dollars)}", detailText = detail),
                )
            }
            attempts.unusable(
                label, path, response.code, root,
                "user_quota.total_available / total_available",
            )
        }
        return TokenUsageOutcome.None
    }

    /**
     * new-api 账号余额：secret 像访问令牌时先 Bearer 查 /api/user/self；
     * 填了账号+密码时再登录换会话/token 查。密码只进登录请求体，
     * 绝不进 Authorization 头。
     */
    private fun fetchNewApi(
        base: String,
        account: String,
        secret: String,
        quotaPerUnit: Double,
        attempts: Attempts,
    ): BalanceResult.Success? {
        val selfPath = "/api/user/self"
        val selfUrl = "${rootOf(base)}$selfPath"
        val secretIsApiKey = secret.startsWith("sk-")

        // 1) 访问令牌路径：仅当 secret 像令牌、且账号为空或纯数字 ID。
        val bearerSkipReason = when {
            secret.isBlank() -> "未填写密码/Token"
            secretIsApiKey -> "填写的是 sk- API Key，不用于此接口（已用于令牌用量）"
            !looksLikeAccessToken(secret) -> "secret 不像访问令牌，按登录密码处理，未放入 Authorization 头"
            account.isNotEmpty() && !account.all(Char::isDigit) ->
                "账号不是纯数字用户 ID，无法带 New-Api-User 头，secret 按登录密码处理"
            else -> null
        }
        if (bearerSkipReason == null) {
            val label = "账号余额（访问令牌）"
            // new-api 用 access token 访问时要求 New-Api-User 头带用户 ID（数字）。
            val extraHeaders = if (account.isNotEmpty()) {
                mapOf("New-Api-User" to account)
            } else {
                emptyMap()
            }
            getJson(label, selfUrl, secret, extraHeaders, attempts)?.let { response ->
                parseNewApiSelf(response.root, quotaPerUnit)?.let { return it }
                attempts.unusable(label, selfPath, response.code, response.root, "data.quota")
            }
        } else {
            attempts.skipped("账号余额（访问令牌）", selfPath, bearerSkipReason)
        }

        // 2) 账号+密码登录路径。
        val loginSkipReason = when {
            account.isBlank() -> "未填写账号"
            secret.isBlank() -> "未填写密码"
            secretIsApiKey -> "填写的是 sk- API Key，不是登录密码"
            else -> null
        }
        if (loginSkipReason != null) {
            attempts.skipped("登录", "/api/user/login", loginSkipReason)
            return null
        }
        return loginAndFetch(base, account, secret, quotaPerUnit, attempts)
    }

    /**
     * `POST /api/user/login` 多形态兼容，依次处理：
     * require_2fa 明确记录；`data.quota` / `data.user.quota` 直接返回余额；
     * `data.token` / `data.access_token` 带 Bearer + New-Api-User 查 self；
     * session cookie 带 Cookie（+ New-Api-User）查 self。
     * 登录失败读响应体 message 记录，绝不回显密码/token/cookie。
     */
    private fun loginAndFetch(
        base: String,
        account: String,
        password: String,
        quotaPerUnit: Double,
        attempts: Attempts,
    ): BalanceResult.Success? {
        val label = "登录"
        val path = "/api/user/login"
        val root = rootOf(base)
        val body = buildString {
            append("{\"username\":")
            append(JsonPrimitive(account).toString())
            append(",\"password\":")
            append(JsonPrimitive(password).toString())
            append('}')
        }
        val request = try {
            Request.Builder()
                .url("$root$path")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                // 部分站点校验来源，带站点根的 Origin/Referer 模拟网页登录。
                .header("Origin", originOf(base))
                .header("Referer", "${originOf(base)}/")
                .post(body.toRequestBody(jsonMediaType))
                .build()
        } catch (_: IllegalArgumentException) {
            attempts.entry(label, path, "地址无效，未发出请求")
            return null
        }
        val login = try {
            client.newCall(request).execute().use { response ->
                val text = readBounded(response)
                val parsed = parseObject(text)
                LoginResponse(
                    code = response.code,
                    isSuccessful = response.isSuccessful,
                    isHtml = isHtml(response.header("Content-Type"), text),
                    root = parsed,
                    cookies = response.headers("Set-Cookie")
                        .map { it.substringBefore(';').trim() }
                        .filter { it.contains('=') },
                )
            }
        } catch (error: IOException) {
            attempts.networkError(label, path, error)
            return null
        }

        if (login.isHtml) {
            attempts.httpFailure(label, path, login.code, root = null, isHtml = true)
            return null
        }
        val rootJson = login.root
        if (rootJson == null) {
            attempts.entry(label, path, "HTTP ${login.code}，返回非 JSON 内容")
            return null
        }
        val data = rootJson.obj("data")
        // 两步验证：明确记录原因，不再笼统报凭据被拒绝。
        val message = serverMessage(rootJson).orEmpty()
        val require2fa = data?.boolean("require_2fa") == true ||
            rootJson.boolean("require_2fa") == true ||
            message.contains("2fa", ignoreCase = true) ||
            message.contains("两步验证") || message.contains("二次验证")
        if (require2fa) {
            attempts.entry(
                label, path,
                "HTTP ${login.code}，站点要求两步验证（require_2fa），无法自动登录，" +
                    "请改用访问令牌（配纯数字用户 ID）或供应商 API Key 查询" +
                    attempts.messageSuffix(rootJson),
            )
            return null
        }
        if (!login.isSuccessful || rootJson.boolean("success") == false) {
            attempts.httpFailure(label, path, login.code, rootJson, isHtml = false)
            return null
        }

        // 形态一：登录响应直接带额度。
        val directQuota = data?.double("quota") ?: data?.obj("user")?.double("quota")
        if (directQuota != null) {
            val used = data?.double("used_quota") ?: data?.obj("user")?.double("used_quota")
            return quotaBalance(directQuota, used, quotaPerUnit, source = path)
        }

        val userId = data?.double("id")?.toLong()?.toString()
            ?: data?.obj("user")?.double("id")?.toLong()?.toString()
            ?: account.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
        val selfPath = "/api/user/self"
        val selfUrl = "$root$selfPath"

        // 形态二：登录返回 token，带 Bearer + New-Api-User 查 self。
        val loginToken = data?.string("token")?.takeIf { it.isNotBlank() }
            ?: data?.string("access_token")?.takeIf { it.isNotBlank() }
        if (loginToken != null) {
            attempts.addSensitive(loginToken)
            val tokenLabel = "账号余额（登录令牌）"
            val headers = userId?.let { mapOf("New-Api-User" to it) } ?: emptyMap()
            getJson(tokenLabel, selfUrl, loginToken, headers, attempts)?.let { response ->
                parseNewApiSelf(response.root, quotaPerUnit)?.let { return it }
                attempts.unusable(tokenLabel, selfPath, response.code, response.root, "data.quota")
            }
        }

        // 形态三：session cookie，带 Cookie（部分版本还要 New-Api-User）查 self。
        val cookie = login.cookies.takeIf { it.isNotEmpty() }?.joinToString("; ")
        if (cookie != null) {
            attempts.addSensitive(cookie)
            login.cookies.forEach { attempts.addSensitive(it.substringAfter('=', "")) }
            val cookieLabel = "账号余额（登录会话）"
            val headers = buildMap {
                put("Cookie", cookie)
                userId?.let { put("New-Api-User", it) }
            }
            getJson(cookieLabel, selfUrl, token = null, extraHeaders = headers, attempts)
                ?.let { response ->
                    parseNewApiSelf(response.root, quotaPerUnit)?.let { return it }
                    attempts.unusable(cookieLabel, selfPath, response.code, response.root, "data.quota")
                }
            return null
        }

        if (loginToken == null) {
            attempts.entry(
                label, path,
                "HTTP ${login.code}，登录响应未返回 quota、token 或 session cookie" +
                    attempts.messageSuffix(rootJson),
            )
        }
        return null
    }

    private data class LoginResponse(
        val code: Int,
        val isSuccessful: Boolean,
        val isHtml: Boolean,
        val root: JsonObject?,
        val cookies: List<String>,
    )

    private fun parseNewApiSelf(root: JsonObject, quotaPerUnit: Double): BalanceResult.Success? {
        if (root.boolean("success") == false) return null
        val data = root.obj("data") ?: return null
        val quota = data.double("quota") ?: data.obj("user")?.double("quota") ?: return null
        val used = data.double("used_quota") ?: data.obj("user")?.double("used_quota")
        return quotaBalance(quota, used, quotaPerUnit, source = "/api/user/self")
    }

    private fun quotaBalance(
        quota: Double,
        used: Double?,
        quotaPerUnit: Double,
        source: String,
    ): BalanceResult.Success {
        val dollars = quota / quotaPerUnit
        val detail = buildString {
            append("余额 \$${formatMoney(dollars)}（额度 ${formatQuota(quota)}")
            if (used != null) append("，已用额度 ${formatQuota(used)}")
            append(rateSuffix(quotaPerUnit))
            append("，来源 $source）")
        }
        return BalanceResult.Success(displayText = "\$${formatMoney(dollars)}", detailText = detail)
    }

    /**
     * 详情里始终注明换算率：quota_per_unit 读 /api/status，
     * 未返回时用默认 500,000；数字对不上时能一眼看出按什么换算。
     */
    private fun rateSuffix(quotaPerUnit: Double): String =
        "，按 quota_per_unit=${formatQuota(quotaPerUnit)} 换算"

    private fun fetchDeepSeek(
        base: String,
        apiKeys: List<ApiKeyCandidate>,
        attempts: Attempts,
    ): BalanceResult.Success? {
        val path = "/user/balance"
        if (apiKeys.isEmpty()) {
            attempts.skipped("DeepSeek 余额", path, "无 API Key（账号密码不用于此接口）")
            return null
        }
        for (candidate in apiKeys) {
            val label = "DeepSeek 余额（${candidate.sourceLabel}）"
            val response = getJson(label, "${rootOf(base)}$path", candidate.value, emptyMap(), attempts)
                ?: continue
            val root = response.root
            val first = root.array("balance_infos")?.firstOrNull() as? JsonObject
            val total = first?.double("total_balance")
            if (first == null || total == null) {
                attempts.unusable(label, path, response.code, root, "balance_infos[].total_balance")
                continue
            }
            val currency = first.string("currency")?.uppercase(Locale.US).orEmpty()
            val symbol = when (currency) {
                "CNY", "RMB" -> "¥"
                "USD" -> "\$"
                else -> if (currency.isBlank()) "" else "$currency "
            }
            val granted = first.double("granted_balance")
            val toppedUp = first.double("topped_up_balance")
            val detail = buildString {
                append("余额 $symbol${formatMoney(total)}")
                if (granted != null || toppedUp != null) {
                    append("（赠送 $symbol${formatMoney(granted ?: 0.0)}，充值 $symbol${formatMoney(toppedUp ?: 0.0)}）")
                }
                append("，来源 $path")
            }
            return BalanceResult.Success(displayText = "$symbol${formatMoney(total)}", detailText = detail)
        }
        return null
    }

    private fun fetchOpenRouter(
        base: String,
        apiKeys: List<ApiKeyCandidate>,
        attempts: Attempts,
    ): BalanceResult.Success? {
        val path = "/api/v1/auth/key"
        if (apiKeys.isEmpty()) {
            attempts.skipped("OpenRouter 余额", path, "无 API Key（账号密码不用于此接口）")
            return null
        }
        val url = if (base.endsWith("/api/v1")) "$base/auth/key" else "${rootOf(base)}$path"
        for (candidate in apiKeys) {
            val label = "OpenRouter 余额（${candidate.sourceLabel}）"
            val response = getJson(label, url, candidate.value, emptyMap(), attempts) ?: continue
            val root = response.root
            val data = root.obj("data")
            val usage = data?.double("usage")
            val remaining = data?.double("limit_remaining")
            if (remaining != null) {
                val detail = buildString {
                    append("余额 \$${formatMoney(remaining)}")
                    if (usage != null) append("（已用 \$${formatMoney(usage)}）")
                    append("，来源 $path")
                }
                return BalanceResult.Success(displayText = "\$${formatMoney(remaining)}", detailText = detail)
            }
            // limit 为 null 且有 usage：不限额的 Key，如实说明而不是编造余额。
            if (data != null && usage != null && data["limit"] is JsonNull) {
                return BalanceResult.Success(
                    displayText = "不限额",
                    detailText = "该 Key 不限额（指 Key 本身不限额），已用 \$${formatMoney(usage)}，来源 $path",
                )
            }
            attempts.unusable(label, path, response.code, root, "data.limit_remaining")
        }
        return null
    }

    private fun fetchOpenAiBilling(
        base: String,
        apiKeys: List<ApiKeyCandidate>,
        attempts: Attempts,
    ): BalanceResult.Success? {
        val subscriptionPath = "/v1/dashboard/billing/subscription"
        val usagePath = "/v1/dashboard/billing/usage"
        if (apiKeys.isEmpty()) {
            attempts.skipped("OpenAI 计费", subscriptionPath, "无 API Key（账号密码不用于此接口）")
            return null
        }
        val v1Base = if (base.endsWith("/v1")) base else "${rootOf(base)}/v1"
        for (candidate in apiKeys) {
            val label = "OpenAI 计费（${candidate.sourceLabel}）"
            val subscription = getJson(
                label, "$v1Base/dashboard/billing/subscription", candidate.value, emptyMap(), attempts,
            ) ?: continue
            val hardLimit = subscription.root.double("hard_limit_usd")
                ?: subscription.root.double("system_hard_limit_usd")
            if (hardLimit == null) {
                attempts.unusable(label, subscriptionPath, subscription.code, subscription.root, "hard_limit_usd")
                continue
            }
            val today = LocalDate.now()
            val usageUrl = "$v1Base/dashboard/billing/usage" +
                "?start_date=${today.withDayOfMonth(1)}&end_date=${today.plusDays(1)}"
            val usage = getJson(label, usageUrl, candidate.value, emptyMap(), attempts) ?: continue
            // total_usage 单位为美分。
            val usedCents = usage.root.double("total_usage")
            if (usedCents == null) {
                attempts.unusable(label, usagePath, usage.code, usage.root, "total_usage")
                continue
            }
            val used = usedCents / 100.0
            val remaining = hardLimit - used
            return BalanceResult.Success(
                displayText = "\$${formatMoney(remaining)}",
                detailText = "余额 \$${formatMoney(remaining)}（总额度 \$${formatMoney(hardLimit)}，" +
                    "本月已用 \$${formatMoney(used)}，来源 /v1/dashboard/billing）",
            )
        }
        return null
    }

    // ---- HTTP 与解析工具 ----

    private data class JsonResponse(val root: JsonObject, val code: Int)

    /**
     * GET JSON；非 2xx、网络错误、HTML/非 JSON 一律返回 null 并逐条记录。
     * [token] 只应传 API Key / 访问令牌 / 登录令牌，绝不传登录密码。
     */
    private fun getJson(
        label: String,
        url: String,
        token: String?,
        extraHeaders: Map<String, String>,
        attempts: Attempts,
    ): JsonResponse? {
        val path = pathOf(url)
        val request = try {
            Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .apply {
                    if (!token.isNullOrBlank()) header("Authorization", "Bearer $token")
                    extraHeaders.forEach { (name, value) -> header(name, value) }
                }
                .get()
                .build()
        } catch (_: IllegalArgumentException) {
            attempts.entry(label, path, "地址无效，未发出请求")
            return null
        }
        return try {
            client.newCall(request).execute().use { response ->
                val text = readBounded(response)
                val root = parseObject(text)
                when {
                    isHtml(response.header("Content-Type"), text) -> {
                        attempts.httpFailure(label, path, response.code, root = null, isHtml = true)
                        null
                    }
                    !response.isSuccessful -> {
                        attempts.httpFailure(label, path, response.code, root, isHtml = false)
                        null
                    }
                    root == null -> {
                        attempts.entry(label, path, "HTTP ${response.code}，返回非 JSON 内容")
                        null
                    }
                    else -> JsonResponse(root = root, code = response.code)
                }
            }
        } catch (error: IOException) {
            attempts.networkError(label, path, error)
            null
        }
    }

    /** HTML 判定：Content-Type 或正文以 `<` 开头（JSON 不会如此）。 */
    private fun isHtml(contentType: String?, text: String): Boolean =
        contentType?.contains("text/html", ignoreCase = true) == true ||
            text.trimStart().startsWith("<")

    /** 服务端 message：兼容 message / msg / error.message / error 字符串 / detail。 */
    private fun serverMessage(root: JsonObject): String? =
        root.string("message")?.takeIf { it.isNotBlank() }
            ?: root.string("msg")?.takeIf { it.isNotBlank() }
            ?: root.obj("error")?.string("message")?.takeIf { it.isNotBlank() }
            ?: root.string("error")?.takeIf { it.isNotBlank() }
            ?: root.string("detail")?.takeIf { it.isNotBlank() }

    /**
     * secret 是否像访问令牌：至少 16 字符、无空白、令牌字符集，且含
     * 字母+数字混合或为 JWT 形态（两个 `.`）。普通登录密码多半不满足，
     * 不满足时只走登录路径，绝不把密码放进 Authorization 头。
     */
    private fun looksLikeAccessToken(secret: String): Boolean {
        if (secret.length < 16) return false
        if (secret.any { it.isWhitespace() }) return false
        if (!secret.all { it.isLetterOrDigit() || it in "._~+/=-" }) return false
        val mixed = secret.any(Char::isDigit) && secret.any(Char::isLetter)
        return mixed || secret.count { it == '.' } >= 2
    }

    private fun readBounded(response: okhttp3.Response): String {
        val body = response.body ?: return ""
        val bytes = body.byteStream().use { input ->
            val buffer = ByteArray((MAX_BODY_BYTES + 1).toInt())
            var size = 0
            while (size < buffer.size) {
                val count = input.read(buffer, size, buffer.size - size)
                if (count < 0) break
                size += count
            }
            buffer.copyOf(minOf(size, MAX_BODY_BYTES.toInt()))
        }
        return bytes.toString(Charsets.UTF_8)
    }

    private fun parseObject(text: String): JsonObject? = try {
        json.parseToJsonElement(text) as? JsonObject
    } catch (_: Exception) {
        null
    }

    /** 补协议、去尾斜杠；明显无效（无主机名）返回 null。 */
    private fun normalizeBase(raw: String): String? {
        if (raw.isBlank()) return null
        val withScheme = if (raw.contains("://")) raw else "https://$raw"
        val trimmed = withScheme.trimEnd('/')
        val host = trimmed.substringAfter("://").substringBefore('/').substringBefore(':')
        // 域名、局域网 IP（含点）或 localhost 才算有效；纯单词多半是填错了。
        if (host.isBlank() || host.contains(' ') || (!host.contains('.') && host != "localhost")) {
            return null
        }
        return trimmed
    }

    /** 去掉常见的 API 路径后缀，得到站点根地址（中转站接口多挂在根下）。 */
    private fun rootOf(base: String): String {
        var root = base
        // 用户可能把完整接口地址粘进来，先剥掉接口段再剥版本段。
        for (suffix in listOf("/chat/completions", "/completions", "/messages", "/responses", "/models")) {
            if (root.endsWith(suffix)) root = root.removeSuffix(suffix)
        }
        return when {
            root.endsWith("/api/v1") -> root.removeSuffix("/api/v1")
            root.endsWith("/v1") -> root.removeSuffix("/v1")
            root.endsWith("/api") -> root.removeSuffix("/api")
            else -> root
        }
    }

    /** 站点根 Origin：scheme://host[:port]，不带路径。 */
    private fun originOf(base: String): String {
        val scheme = base.substringBefore("://", missingDelimiterValue = "https")
        val authority = base.substringAfter("://", missingDelimiterValue = base).substringBefore('/')
        return "$scheme://$authority"
    }

    /** 诊断里只显示路径，不显示完整 URL 与查询串。 */
    private fun pathOf(url: String): String {
        val afterAuthority = url.substringAfter("://", missingDelimiterValue = url)
            .substringAfter('/', missingDelimiterValue = "")
        val path = "/$afterAuthority".substringBefore('?')
        return path.ifBlank { "/" }
    }

    private fun formatMoney(value: Double): String =
        String.format(Locale.US, "%,.2f", value)

    private fun formatQuota(value: Double): String =
        if (value == value.toLong().toDouble()) {
            String.format(Locale.US, "%,d", value.toLong())
        } else {
            String.format(Locale.US, "%,.0f", value)
        }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.boolean(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    /** 数字字段：兼容 JSON number 与数字字符串（如 DeepSeek 的 "110.00"）。 */
    private fun JsonObject.double(key: String): Double? {
        val element: JsonElement = this[key] ?: return null
        val primitive = element as? JsonPrimitive ?: return null
        return primitive.doubleOrNull ?: primitive.contentOrNull?.trim()?.toDoubleOrNull()
    }
}
