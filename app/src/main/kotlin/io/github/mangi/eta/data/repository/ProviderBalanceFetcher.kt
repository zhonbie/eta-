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

    /** @param reason 面向用户的失败原因（不含任何凭据与响应正文）。 */
    data class Failure(val reason: String) : BalanceResult
}

/**
 * 按中转站地址依次尝试常见余额接口并解析：
 *
 * 1. new-api/one-api 令牌用量 `GET /api/usage/token/`（data.total_available）：
 *    只需供应商的 sk- API Key 即可查询，是中转站最常见的可用接口；此前缺了它，
 *    只填 API Key 时其余接口（需账号访问令牌）必然全部失败，表现为「查询没效果」。
 * 2. new-api 风格 `GET /api/user/self`（data.quota）；Bearer 失败且填了账号时，
 *    再尝试 `POST /api/user/login` 用账号+密码换会话 Cookie 后重试。
 * 3. DeepSeek 风格 `GET /user/balance`（balance_infos[].total_balance）。
 * 4. OpenRouter 风格 `GET /api/v1/auth/key`（data.limit_remaining）。
 * 5. OpenAI 风格 `GET /v1/dashboard/billing/subscription` + `usage`（总额度减已用）。
 *
 * 认证统一带 `Authorization: Bearer <token>`：优先用用户填写的密码/Token，
 * 未填时回退到供应商本身的 API Key（只发往用户配置的同一地址）。
 * 全部失败返回 [BalanceResult.Failure]；单请求超时 10 秒，任何异常都不向上抛。
 */
internal object ProviderBalanceFetcher {
    private const val TIMEOUT_SECONDS = 10L
    private const val MAX_BODY_BYTES = 256L * 1024L

    /** new-api 默认 QuotaPerUnit：500000 额度 = 1 美元。 */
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
        val token = credential?.secret?.trim().takeUnless { it.isNullOrBlank() }
            ?: fallbackApiKey.trim().takeIf { it.isNotBlank() }
        val account = credential?.account?.trim().orEmpty()
        if (token == null && account.isBlank()) {
            return@withContext BalanceResult.Failure("未配置密码/Token，供应商也没有 API Key，无法查询")
        }

        val attempts = Attempts()
        try {
            fetchTokenUsage(base, token, attempts)?.let { return@withContext it }
            fetchNewApi(base, account, token, credential?.secret?.trim(), attempts)?.let { return@withContext it }
            fetchDeepSeek(base, token, attempts)?.let { return@withContext it }
            fetchOpenRouter(base, token, attempts)?.let { return@withContext it }
            fetchOpenAiBilling(base, token, attempts)?.let { return@withContext it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 单个接口的解析/网络异常已在 Attempts 中记录；这里兜底不崩溃。
        }
        BalanceResult.Failure(attempts.failureReason())
    }

    /** 记录尝试过的接口与最后状态，用于生成明确的失败原因。 */
    private class Attempts {
        var lastHttpCode: Int? = null
        var sawNetworkError: Boolean = false
        var sawUnauthorized: Boolean = false

        fun failureReason(): String = when {
            sawUnauthorized ->
                "查询失败：凭据被拒绝（HTTP 401/403），请检查账号、密码/Token 是否正确"
            lastHttpCode != null ->
                "查询失败：该地址的常见余额接口均未返回余额（最后响应 HTTP $lastHttpCode）。" +
                    "中转站请确认地址填站点根地址、密码/Token 填访问令牌或账号密码"
            sawNetworkError ->
                "查询失败：网络错误或超时，请检查地址与网络后重试"
            else ->
                "查询失败：该地址的常见余额接口均未返回余额"
        }
    }

    // ---- 各接口实现 ----

    /**
     * new-api/one-api 令牌用量接口：Bearer sk- Key 即可，返回额度单位的
     * total_granted / total_used / total_available（500000 额度 = 1 美元）。
     * unlimited_quota 为 true 时如实显示不限额，不编造数字。
     */
    private fun fetchTokenUsage(
        base: String,
        token: String?,
        attempts: Attempts,
    ): BalanceResult.Success? {
        if (token.isNullOrBlank()) return null
        val root = getJson("${rootOf(base)}/api/usage/token/", token, emptyMap(), attempts)
            ?: return null
        if (root.boolean("success") == false || root.boolean("code") == false) return null
        val data = root.obj("data") ?: return null
        val used = data.double("total_used")
        if (data.boolean("unlimited_quota") == true) {
            val detail = buildString {
                append("该 Key 不限额")
                if (used != null) append("，已用 \$${formatMoney(used / NEW_API_QUOTA_PER_UNIT)}")
                append("，来源 /api/usage/token/")
            }
            return BalanceResult.Success(displayText = "不限额", detailText = detail)
        }
        val available = data.double("total_available") ?: return null
        val dollars = available / NEW_API_QUOTA_PER_UNIT
        val detail = buildString {
            append("余额 \$${formatMoney(dollars)}（可用额度 ${formatQuota(available)}")
            if (used != null) append("，已用额度 ${formatQuota(used)}")
            append("，来源 /api/usage/token/）")
        }
        return BalanceResult.Success(displayText = "\$${formatMoney(dollars)}", detailText = detail)
    }

    private fun fetchNewApi(
        base: String,
        account: String,
        token: String?,
        password: String?,
        attempts: Attempts,
    ): BalanceResult.Success? {
        val url = "${rootOf(base)}/api/user/self"
        // new-api 用 access token 访问时要求 New-Api-User 头带用户 ID（数字）。
        val extraHeaders = if (account.isNotEmpty() && account.all(Char::isDigit)) {
            mapOf("New-Api-User" to account)
        } else {
            emptyMap()
        }
        getJson(url, token, extraHeaders, attempts)?.let { root ->
            parseNewApiSelf(root)?.let { return it }
        }
        // Bearer 没查到且填了账号+密码：尝试登录换会话再查（典型中转站只有账号密码）。
        if (account.isNotBlank() && !password.isNullOrBlank()) {
            val session = loginNewApi(base, account, password, attempts)
            if (session != null) {
                val headers = buildMap {
                    put("Cookie", session.cookie)
                    // new-api 部分版本会话查询也要求 New-Api-User 带用户 ID。
                    session.userId?.let { put("New-Api-User", it) }
                }
                getJson(url, token = null, extraHeaders = headers, attempts = attempts)
                    ?.let { root -> parseNewApiSelf(root)?.let { return it } }
            }
        }
        return null
    }

    private fun parseNewApiSelf(root: JsonObject): BalanceResult.Success? {
        if (root.boolean("success") == false) return null
        val data = root.obj("data") ?: return null
        val quota = data.double("quota") ?: return null
        val used = data.double("used_quota")
        val dollars = quota / NEW_API_QUOTA_PER_UNIT
        val detail = buildString {
            append("余额 \$${formatMoney(dollars)}（额度 ${formatQuota(quota)}")
            if (used != null) append("，已用额度 ${formatQuota(used)}")
            append("，来源 /api/user/self）")
        }
        return BalanceResult.Success(displayText = "\$${formatMoney(dollars)}", detailText = detail)
    }

    private data class NewApiSession(val cookie: String, val userId: String?)

    /** new-api 登录：成功返回会话 Cookie 与响应里的用户 ID，失败返回 null。 */
    private fun loginNewApi(
        base: String,
        account: String,
        password: String,
        attempts: Attempts,
    ): NewApiSession? {
        val body = buildString {
            append("{\"username\":")
            append(JsonPrimitive(account).toString())
            append(",\"password\":")
            append(JsonPrimitive(password).toString())
            append('}')
        }
        val request = Request.Builder()
            .url("${rootOf(base)}/api/user/login")
            .header("Accept", "application/json")
            .post(body.toRequestBody(jsonMediaType))
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    attempts.record(response.code)
                    return null
                }
                val text = readBounded(response)
                val root = parseObject(text) ?: return null
                if (root.boolean("success") == false) return null
                val cookies = response.headers("Set-Cookie")
                    .map { it.substringBefore(';').trim() }
                    .filter { it.contains('=') }
                val cookie = cookies.takeIf { it.isNotEmpty() }?.joinToString("; ")
                    ?: return null
                val userId = root.obj("data")?.double("id")?.toLong()?.toString()
                NewApiSession(cookie = cookie, userId = userId)
            }
        } catch (_: IOException) {
            attempts.sawNetworkError = true
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun fetchDeepSeek(base: String, token: String?, attempts: Attempts): BalanceResult.Success? {
        val root = getJson("${rootOf(base)}/user/balance", token, emptyMap(), attempts) ?: return null
        val infos = root.array("balance_infos") ?: return null
        val first = infos.firstOrNull() as? JsonObject ?: return null
        val total = first.double("total_balance") ?: return null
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
            append("，来源 /user/balance")
        }
        return BalanceResult.Success(displayText = "$symbol${formatMoney(total)}", detailText = detail)
    }

    private fun fetchOpenRouter(base: String, token: String?, attempts: Attempts): BalanceResult.Success? {
        val url = if (base.endsWith("/api/v1")) {
            "$base/auth/key"
        } else {
            "${rootOf(base)}/api/v1/auth/key"
        }
        val root = getJson(url, token, emptyMap(), attempts) ?: return null
        val data = root.obj("data") ?: return null
        val usage = data.double("usage")
        val remaining = data.double("limit_remaining")
        if (remaining != null) {
            val detail = buildString {
                append("余额 \$${formatMoney(remaining)}")
                if (usage != null) append("（已用 \$${formatMoney(usage)}）")
                append("，来源 /api/v1/auth/key")
            }
            return BalanceResult.Success(displayText = "\$${formatMoney(remaining)}", detailText = detail)
        }
        // limit 为 null 且有 usage：不限额的 Key，如实说明而不是编造余额。
        if (usage != null && data["limit"] is JsonNull) {
            return BalanceResult.Success(
                displayText = "不限额",
                detailText = "该 Key 不限额，已用 \$${formatMoney(usage)}，来源 /api/v1/auth/key",
            )
        }
        return null
    }

    private fun fetchOpenAiBilling(base: String, token: String?, attempts: Attempts): BalanceResult.Success? {
        val v1Base = if (base.endsWith("/v1")) base else "${rootOf(base)}/v1"
        val subscription = getJson(
            "$v1Base/dashboard/billing/subscription", token, emptyMap(), attempts,
        ) ?: return null
        val hardLimit = subscription.double("hard_limit_usd")
            ?: subscription.double("system_hard_limit_usd")
            ?: return null
        val today = LocalDate.now()
        val usageUrl = "$v1Base/dashboard/billing/usage" +
            "?start_date=${today.withDayOfMonth(1)}&end_date=${today.plusDays(1)}"
        val usage = getJson(usageUrl, token, emptyMap(), attempts) ?: return null
        // total_usage 单位为美分。
        val usedCents = usage.double("total_usage") ?: return null
        val used = usedCents / 100.0
        val remaining = hardLimit - used
        return BalanceResult.Success(
            displayText = "\$${formatMoney(remaining)}",
            detailText = "余额 \$${formatMoney(remaining)}（总额度 \$${formatMoney(hardLimit)}，" +
                "本月已用 \$${formatMoney(used)}，来源 /v1/dashboard/billing）",
        )
    }

    // ---- HTTP 与解析工具 ----

    private fun Attempts.record(code: Int) {
        lastHttpCode = code
        if (code == 401 || code == 403) sawUnauthorized = true
    }

    /** GET JSON；非 2xx、网络错误、非 JSON 对象一律返回 null 并记录状态。 */
    private fun getJson(
        url: String,
        token: String?,
        extraHeaders: Map<String, String>,
        attempts: Attempts,
    ): JsonObject? {
        val request = try {
            Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .apply {
                    if (!token.isNullOrBlank()) header("Authorization", "Bearer $token")
                    extraHeaders.forEach { (name, value) -> header(name, value) }
                }
                .get()
                .build()
        } catch (_: IllegalArgumentException) {
            return null
        }
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    attempts.record(response.code)
                    return null
                }
                parseObject(readBounded(response))
            }
        } catch (_: IOException) {
            attempts.sawNetworkError = true
            null
        }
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
