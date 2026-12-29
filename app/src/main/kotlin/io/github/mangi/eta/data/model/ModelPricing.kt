package io.github.mangi.eta.data.model

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/** 单价币种。[symbol] 用于聊天小字与设置页展示，[code] 为持久化 JSON 里的币种代码。 */
enum class PricingCurrency(val code: String, val symbol: String) {
    CNY("CNY", "¥"),
    USD("USD", "$"),
    ;

    companion object {
        fun fromCode(code: String?): PricingCurrency =
            entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) } ?: CNY
    }
}

/**
 * 单个模型的单价，单位均为「每百万 token」。
 *
 * [cachedInputPerMillion] 为缓存命中输入价；为 null 表示该模型没有单独的缓存价
 * （或内置表未收录），估算时缓存 token 按普通输入价计。
 */
data class ModelPrice(
    val inputPerMillion: Double,
    val outputPerMillion: Double,
    val cachedInputPerMillion: Double? = null,
    val currency: PricingCurrency = PricingCurrency.CNY,
) {
    val isValid: Boolean
        get() = inputPerMillion.isFinite() && inputPerMillion >= 0.0 &&
            outputPerMillion.isFinite() && outputPerMillion >= 0.0 &&
            (cachedInputPerMillion == null ||
                (cachedInputPerMillion.isFinite() && cachedInputPerMillion >= 0.0))
}

/** 一次用量估算的结果：[amount] 为 [currency] 计价的金额（未四舍五入）。 */
data class CostEstimate(
    val amount: Double,
    val currency: PricingCurrency,
) {
    /** 形如 `¥0.0123`；金额过小时显示 `¥<0.0001`，避免误读为免费。 */
    fun formatted(): String = when {
        amount <= 0.0 -> "${currency.symbol}0.0000"
        amount < 0.0001 -> "${currency.symbol}<0.0001"
        else -> String.format(Locale.US, "%s%.4f", currency.symbol, amount)
    }
}

/**
 * 模型单价表与费用估算（仅用于界面小字展示的粗略估算，不作为账单依据）。
 *
 * 单价来源优先级：用户自定义单价（SharedPreferences [PREFS_NAME] 中 key
 * [KEY_CUSTOM_PRICING] 的 JSON）> 内置公开价表。两者都查不到时 [estimateCost]
 * 返回 null，界面只显示 token 数、不显示金额，绝不编造价格。
 *
 * 自定义 JSON 格式（modelId -> 单价对象，单位为每百万 token）：
 * ```json
 * {
 *   "deepseek-chat": {"input": 2.0, "output": 8.0, "cached": 0.5, "currency": "CNY"},
 *   "my-model": {"input": 1.0, "output": 4.0}
 * }
 * ```
 * `cached` 可省略（省略时缓存按输入价计），`currency` 可省略（默认 CNY，
 * 也可填 "USD"）。设置页通过 [customPrices] / [saveCustomPrice] /
 * [removeCustomPrice] / [saveCustomPrices] 读写。
 *
 * token 口径与应用内统计一致：[estimateCost] 的 inputTokens 为提示词总输入
 * （含缓存命中部分），未缓存输入 = input - cached（下限 0）。
 */
object ModelPricing {

    /** 自定义单价所在的 SharedPreferences 文件名。 */
    const val PREFS_NAME = "eta_model_pricing"

    /** [PREFS_NAME] 中存放自定义单价 JSON 的 key。 */
    const val KEY_CUSTOM_PRICING = "custom_pricing_json"

    /**
     * 内置公开价（每百万 token）。只收录确知的官方公开价；不确定或易变的
     * 模型不收录，用户可在设置里自定义覆盖。键为规范化后的 modelId
     * （小写、`.`/`_` 转 `-`），匹配规则见 [matchPrice]。
     */
    private val builtinPrices: Map<String, ModelPrice> = mapOf(
        // DeepSeek 官方 API（CNY）：缓存命中 / 未命中 / 输出。
        "deepseek-chat" to ModelPrice(2.0, 8.0, 0.5, PricingCurrency.CNY),
        "deepseek-reasoner" to ModelPrice(4.0, 16.0, 1.0, PricingCurrency.CNY),
        // OpenAI 官方 API（USD）。
        "gpt-5" to ModelPrice(1.25, 10.0, 0.125, PricingCurrency.USD),
        "gpt-5-mini" to ModelPrice(0.25, 2.0, 0.025, PricingCurrency.USD),
        "gpt-5-nano" to ModelPrice(0.05, 0.40, 0.005, PricingCurrency.USD),
        "gpt-4-1" to ModelPrice(2.0, 8.0, 0.50, PricingCurrency.USD),
        "gpt-4-1-mini" to ModelPrice(0.40, 1.60, 0.10, PricingCurrency.USD),
        "gpt-4-1-nano" to ModelPrice(0.10, 0.40, 0.025, PricingCurrency.USD),
        "gpt-4o" to ModelPrice(2.50, 10.0, 1.25, PricingCurrency.USD),
        "gpt-4o-mini" to ModelPrice(0.15, 0.60, 0.075, PricingCurrency.USD),
        "o3" to ModelPrice(2.0, 8.0, 0.50, PricingCurrency.USD),
        "o4-mini" to ModelPrice(1.10, 4.40, 0.275, PricingCurrency.USD),
        // Anthropic 官方 API（USD），cached 为缓存读取价。
        "claude-opus-4-5" to ModelPrice(5.0, 25.0, 0.50, PricingCurrency.USD),
        "claude-opus-4-1" to ModelPrice(15.0, 75.0, 1.50, PricingCurrency.USD),
        "claude-opus-4" to ModelPrice(15.0, 75.0, 1.50, PricingCurrency.USD),
        "claude-sonnet-4-5" to ModelPrice(3.0, 15.0, 0.30, PricingCurrency.USD),
        "claude-sonnet-4" to ModelPrice(3.0, 15.0, 0.30, PricingCurrency.USD),
        "claude-haiku-4-5" to ModelPrice(1.0, 5.0, 0.10, PricingCurrency.USD),
        "claude-3-5-sonnet" to ModelPrice(3.0, 15.0, 0.30, PricingCurrency.USD),
        "claude-3-5-haiku" to ModelPrice(0.80, 4.0, 0.08, PricingCurrency.USD),
        // Google Gemini 官方 API（USD，标准档；缓存价未确知故不填，按输入价计）。
        "gemini-2-5-pro" to ModelPrice(1.25, 10.0, null, PricingCurrency.USD),
        "gemini-2-5-flash" to ModelPrice(0.30, 2.50, null, PricingCurrency.USD),
        "gemini-2-0-flash" to ModelPrice(0.10, 0.40, null, PricingCurrency.USD),
        // xAI 官方 API（USD）。
        "grok-4" to ModelPrice(3.0, 15.0, 0.75, PricingCurrency.USD),
    )

    /** 内置表中 [modelId] 的公开价；查不到返回 null。不读自定义单价。 */
    fun builtinPrice(modelId: String?): ModelPrice? = matchPrice(builtinPrices, modelId)

    /** 读取全部自定义单价（modelId 原样为键）；无记录或 JSON 损坏时返回空表。 */
    fun customPrices(context: Context): Map<String, ModelPrice> {
        val json = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_PRICING, null)
        return parseCustomPricingJson(json)
    }

    /** [modelId] 的生效单价：自定义优先，其次内置表；都查不到返回 null。 */
    fun priceFor(context: Context, modelId: String?): ModelPrice? =
        priceFor(modelId, customPrices(context))

    /** 同 [priceFor]，但自定义单价由调用方传入（便于设置页预览与测试）。 */
    fun priceFor(modelId: String?, customPrices: Map<String, ModelPrice>): ModelPrice? =
        matchPrice(customPrices, modelId) ?: builtinPrice(modelId)

    /**
     * 按生效单价估算一次用量费用；查不到单价返回 null。
     * token 参数为 null 时按 0 计；三者皆空/为 0 时仍返回金额 0 的估算，
     * 是否展示由调用方决定。
     */
    fun estimateCost(
        context: Context,
        modelId: String?,
        inputTokens: Int?,
        outputTokens: Int?,
        cachedTokens: Int?,
    ): CostEstimate? = estimateCost(
        modelId = modelId,
        inputTokens = inputTokens,
        outputTokens = outputTokens,
        cachedTokens = cachedTokens,
        customPrices = customPrices(context),
    )

    /** 同 [estimateCost]，但自定义单价由调用方传入。 */
    fun estimateCost(
        modelId: String?,
        inputTokens: Int?,
        outputTokens: Int?,
        cachedTokens: Int?,
        customPrices: Map<String, ModelPrice> = emptyMap(),
    ): CostEstimate? {
        val price = priceFor(modelId, customPrices) ?: return null
        val input = (inputTokens ?: 0).coerceAtLeast(0).toLong()
        val output = (outputTokens ?: 0).coerceAtLeast(0).toLong()
        val cached = (cachedTokens ?: 0).coerceAtLeast(0).toLong()
        // input 缺失但 cached 有值时仍按缓存价计 cached，未缓存部分下限为 0。
        val uncached = (input - cached).coerceAtLeast(0L)
        val cachedRate = price.cachedInputPerMillion ?: price.inputPerMillion
        val amount = (uncached * price.inputPerMillion +
            cached * cachedRate +
            output * price.outputPerMillion) / 1_000_000.0
        return CostEstimate(amount = amount, currency = price.currency)
    }

    /** 保存/覆盖单个模型的自定义单价（modelId 原样为键）。单价不合法时不写入并返回 false。 */
    fun saveCustomPrice(context: Context, modelId: String, price: ModelPrice): Boolean {
        val key = modelId.trim()
        if (key.isEmpty() || !price.isValid) return false
        val updated = customPrices(context).toMutableMap()
        updated[key] = price
        return saveCustomPrices(context, updated)
    }

    /** 删除单个模型的自定义单价（恢复内置价/无价）；原本不存在时返回 false。 */
    fun removeCustomPrice(context: Context, modelId: String): Boolean {
        val current = customPrices(context)
        val key = current.keys.firstOrNull { normalizeModelId(it) == normalizeModelId(modelId) }
            ?: return false
        return saveCustomPrices(context, current - key)
    }

    /** 整体写入自定义单价表（过滤掉空键与不合法单价）；空表等价于清空。 */
    fun saveCustomPrices(context: Context, prices: Map<String, ModelPrice>): Boolean {
        val cleaned = prices.filterKeys { it.isNotBlank() }.filterValues { it.isValid }
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_PRICING, customPricingToJson(cleaned))
            .commit()
    }

    /** 清空全部自定义单价。 */
    fun clearCustomPrices(context: Context): Boolean = saveCustomPrices(context, emptyMap())

    /** 解析自定义单价 JSON；null/空白/损坏/条目不合法时跳过对应条目，不抛异常。 */
    fun parseCustomPricingJson(json: String?): Map<String, ModelPrice> {
        if (json.isNullOrBlank()) return emptyMap()
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyMap()
        val result = linkedMapOf<String, ModelPrice>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val modelId = keys.next()
            if (modelId.isBlank()) continue
            val entry = root.optJSONObject(modelId) ?: continue
            val input = entry.optDoubleOrNull("input") ?: continue
            val output = entry.optDoubleOrNull("output") ?: continue
            val price = ModelPrice(
                inputPerMillion = input,
                outputPerMillion = output,
                cachedInputPerMillion = entry.optDoubleOrNull("cached"),
                currency = PricingCurrency.fromCode(entry.optString("currency").ifBlank { null }),
            )
            if (price.isValid) result[modelId] = price
        }
        return result
    }

    /** 把自定义单价表序列化为持久化 JSON（与 [parseCustomPricingJson] 互逆）。 */
    fun customPricingToJson(prices: Map<String, ModelPrice>): String {
        val root = JSONObject()
        prices.forEach { (modelId, price) ->
            val entry = JSONObject()
                .put("input", price.inputPerMillion)
                .put("output", price.outputPerMillion)
                .put("currency", price.currency.code)
            price.cachedInputPerMillion?.let { entry.put("cached", it) }
            root.put(modelId, entry)
        }
        return root.toString()
    }

    /**
     * 规范化 modelId 用于匹配：去掉 `provider/` 前缀与 `:后缀`（如 OpenRouter 的
     * `:free`），转小写，`.`/`_` 转 `-`（`claude-sonnet-4.5` 与
     * `claude-sonnet-4-5` 等价）。
     */
    internal fun normalizeModelId(modelId: String?): String =
        modelId.orEmpty().trim().lowercase(Locale.US)
            .substringAfterLast('/')
            .substringBefore(':')
            .replace('.', '-')
            .replace('_', '-')
            .trim('-')

    /**
     * 在 [table] 中匹配 [modelId]：先精确匹配规范化键；否则取最长的前缀键，
     * 且剩余后缀必须是日期/`latest`/`preview` 等版本后缀
     * （如 `gpt-4o-2024-08-06`、`claude-sonnet-4-5-20250929`），
     * 避免把未知的新变体（如 `claude-opus-4-6`）误套旧价。
     */
    private fun matchPrice(table: Map<String, ModelPrice>, modelId: String?): ModelPrice? {
        val normalized = normalizeModelId(modelId)
        if (normalized.isEmpty() || table.isEmpty()) return null
        val normalizedTable = table.entries.associate { (key, price) ->
            normalizeModelId(key) to price
        }
        normalizedTable[normalized]?.let { return it }
        return normalizedTable.entries
            .filter { (key, _) ->
                normalized.startsWith("$key-") &&
                    isVersionSuffix(normalized.removePrefix("$key-"))
            }
            .maxByOrNull { (key, _) -> key.length }
            ?.value
    }

    private fun isVersionSuffix(suffix: String): Boolean =
        suffix == "latest" ||
            suffix.startsWith("preview") ||
            suffix.matches(Regex("""20\d{6}.*""")) ||
            suffix.matches(Regex("""20\d{2}-\d{2}-\d{2}.*"""))

    private fun JSONObject.optDoubleOrNull(name: String): Double? {
        if (!has(name) || isNull(name)) return null
        val value = opt(name)
        return when (value) {
            is Number -> value.toDouble()
            is String -> value.trim().toDoubleOrNull()
            else -> null
        }?.takeIf { it.isFinite() }
    }
}
