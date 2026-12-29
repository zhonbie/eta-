package io.github.mangi.eta.ui.screens.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.db.TokenUsageRow
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.repository.BalanceCredentialStore
import io.github.mangi.eta.data.repository.BalanceResult
import io.github.mangi.eta.data.repository.ProviderBalanceFetcher
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.CacheUsageDiagnostics
import io.github.mangi.eta.ui.model.TokenUsageUi
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.mangi.eta.ui.components.GlassCard
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTextField
import org.json.JSONObject
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val PREFS_NAME = "eta_token_usage"
private const val KEY_DAILY_BUDGET = "daily_budget_tokens"

/**
 * 模型单价存储：SharedPreferences 文件 "eta_model_pricing"，键 [KEY_PRICING_JSON]
 * 存一个 JSON map：modelId -> {input, output, cached, currency}，单价为每百万
 * token 的价格（¥），字段缺失/留空表示用内置价或未知，不参与费用估算。
 * modelId 优先取模型配置里的接口模型名（Model.modelId），配置已删除时退回
 * 会话记录里的原始 model_id。
 */
private const val PRICING_PREFS_NAME = "eta_model_pricing"
private const val KEY_PRICING_JSON = "custom_pricing_json"

/** 每日趋势图最多画多少根柱子（全部范围时只画最近这些天，总量仍按全部统计）。 */
private const val MAX_CHART_DAYS = 60

private val ColorUncachedInput = Color(0xFF4C8DFF)
private val ColorCachedInput = Color(0xFF2FB8A6)
private val ColorOutput = Color(0xFFFF9500)

/** 柱状图按模型分色的调色板；用量前 7 个模型各占一色，其余合并为灰色「其他模型」。 */
private val ModelPalette = listOf(
    Color(0xFF4C8DFF),
    Color(0xFFFF9500),
    Color(0xFF2FB8A6),
    Color(0xFFAF52DE),
    Color(0xFFFF3B30),
    Color(0xFF34C759),
    Color(0xFFFFCC00),
)
private val ColorOtherModels = Color(0xFF8E8E93)
private const val MAX_COLORED_MODELS = 7
private const val UNKNOWN_MODEL_KEY = "__unknown_model__"
private const val OTHER_MODELS_KEY = "__other_models__"

/** 柱子的一段：某个模型当天的 token 总量与颜色。 */
private data class DaySegment(
    val label: String,
    val color: Color,
    val tokens: Long,
)

/** 图例一行：模型名、颜色与该范围内总量。 */
private data class ModelLegendEntry(
    val label: String,
    val color: Color,
    val tokens: Long,
)

/** 时间范围；[days] 为 null 表示全部。 */
private enum class TokenRange(val label: String, val days: Int?) {
    TODAY("今天", 1),
    WEEK("近7天", 7),
    MONTH("近30天", 30),
    ALL("全部", null),
}

private data class DayUsage(
    val date: LocalDate,
    val uncachedInput: Long,
    val cached: Long,
    val output: Long,
    /** 按实际模型分色的堆叠段（顺序与图例一致），总量与三段口径一致。 */
    val segments: List<DaySegment> = emptyList(),
) {
    val total: Long get() = uncachedInput + cached + output
}

/**
 * 单条记录的统一聚合口径（总量、柱高、分布、费用共用，保证互相一致）：
 * 经 [CacheUsageDiagnostics.resolvePromptBreakdown] 归一——input 含缓存时
 * prompt=input；cached(+cacheWrite) 超过 input 时按 Anthropic 口径
 * prompt=input+cached+cacheWrite，未缓存段不再被压成 0。各段均 >= 0。
 * 缓存写入段并入未缓存输入段展示与计价。
 */
private data class RowUsage(
    val uncachedInput: Long,
    val cached: Long,
    val output: Long,
) {
    val prompt: Long get() = uncachedInput + cached
    val total: Long get() = prompt + output
}

private fun TokenUsageRow.usage(): RowUsage {
    val breakdown = CacheUsageDiagnostics.resolvePromptBreakdown(
        TokenUsageUi(
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            cachedTokens = cachedTokens,
            cacheWriteTokens = cacheWriteTokens,
        ),
    )
    return RowUsage(
        uncachedInput = (breakdown.uncachedInputTokens + breakdown.cacheWriteTokens)
            .coerceAtLeast(0L),
        cached = breakdown.cacheReadTokens.coerceAtLeast(0L),
        output = (outputTokens ?: 0).coerceAtLeast(0).toLong(),
    )
}

/** 自定义单价（每百万 token，¥）；字段为 null 表示留空（用内置价/未知）。 */
private data class ModelPrice(
    val input: Double? = null,
    val output: Double? = null,
    val cached: Double? = null,
    val currency: String = "CNY",
) {
    val isEmpty: Boolean get() = input == null && output == null && cached == null
}

/** 分布区一行：名称、token 总量与（能查到单价时的）估算费用。 */
private data class DistributionEntry(
    val name: String,
    val tokens: Long,
    val estimatedCost: Double?,
    val color: Color? = null,
)

/** 本地模型配置的归属信息（供应商名、展示名、单价键）。 */
private data class ModelOwner(
    val providerName: String,
    val displayName: String,
    val pricingKey: String,
)

/** 单价设置区一行：有记录的模型。 */
private data class PricingModel(
    val pricingKey: String,
    val displayName: String,
    val subtitle: String,
    val tokens: Long,
)

/**
 * Token 与性能监控页。
 *
 * 数据近似说明：conversation_messages 没有时间戳，归日用所属会话的 updated_at，
 * 老会话隔天续聊时历史用量会整体记到最新一天（已知近似，页面底部明示）。
 * 归模型用消息落盘时记录的实际模型，旧消息才回退会话 model_id（见 TokenUsageRow），
 * 切换模型不再把历史用量串到新模型名下。柱状图按实际模型分色堆叠。
 *
 * 口径：见 [RowUsage]——经 resolvePromptBreakdown 归一后 prompt 为总输入，
 * 缓存命中率 = cached / prompt；总量、柱高、分布、费用共用同一口径。
 * 无日期（updated_at<=0）的记录只计入「全部」总量、不进趋势，页面明示条数；
 * 未来日期钳到今天归日。
 */
@Composable
internal fun TokenUsageScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val initialProviders = remember { ProviderRepository.cachedProviders() }
    val providers by ProviderRepository.providersFlow()
        .collectAsStateWithLifecycle(initialValue = initialProviders)

    var rows by remember { mutableStateOf<List<TokenUsageRow>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var reloadTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(reloadTrigger) {
        loadFailed = false
        rows = null
        try {
            rows = withContext(Dispatchers.IO) {
                EtaDatabase.get(context.applicationContext).conversationDao().tokenUsageRows()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 查询异常不能伪装成空数据：明确报错并提供重试。
            loadFailed = true
        }
    }

    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    var dailyBudget by remember { mutableLongStateOf(prefs.getLong(KEY_DAILY_BUDGET, 0L)) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    val budgetInputState = remember { TextFieldState("") }

    val pricingPrefs = remember(context) {
        context.applicationContext.getSharedPreferences(PRICING_PREFS_NAME, Context.MODE_PRIVATE)
    }
    var pricing by remember { mutableStateOf(loadPricing(pricingPrefs)) }

    var range by remember { mutableStateOf(TokenRange.WEEK) }
    var byProvider by remember { mutableStateOf(false) }
    var selectedDay by remember(range) { mutableStateOf<LocalDate?>(null) }

    val today = remember { LocalDate.now() }
    val zone = remember { ZoneId.systemDefault() }
    val allRows = rows.orEmpty()

    // 每行配上近似归日：updated_at 缺失（老数据为 0）的行无日期，只计入「全部」
    // 总量、不进趋势（页面在图表卡下明示条数）；未来日期钳到今天归日。
    val rowDays = remember(allRows, zone, today) {
        allRows.map { row ->
            val rawDay = if (row.updatedAt > 0L) {
                Instant.ofEpochMilli(row.updatedAt).atZone(zone).toLocalDate()
            } else {
                null
            }
            val day = rawDay?.let { if (it.isAfter(today)) today else it }
            Triple(row, day, rawDay != null && rawDay.isAfter(today))
        }
    }
    val undatedCount = rowDays.count { it.second == null }
    val futureClampedCount = rowDays.count { it.third }
    val rangeStart = range.days?.let { today.minusDays((it - 1).toLong()) }
    val filtered = remember(rowDays, rangeStart, today) {
        if (rangeStart == null) {
            rowDays
        } else {
            rowDays.filter { (_, day, _) ->
                day != null && !day.isBefore(rangeStart) && !day.isAfter(today)
            }
        }
    }
    val filteredRows = filtered.map { it.first }
    val filteredUsages = remember(filteredRows) { filteredRows.map { it to it.usage() } }

    val todayTotal = remember(rowDays, today) {
        rowDays.filter { it.second == today }.sumOf { it.first.usage().total }
    }

    val totalInput = filteredUsages.sumOf { it.second.prompt }
    val totalOutput = filteredUsages.sumOf { it.second.output }
    val totalCached = filteredUsages.sumOf { it.second.cached }
    val cacheHitRate = if (totalInput > 0L) {
        (totalCached.toDouble() / totalInput.toDouble()).coerceIn(0.0, 1.0)
    } else {
        0.0
    }
    val requestCount = filteredRows.size
    val stepCount = filteredRows.sumOf { (it.stepCount ?: 0).coerceAtLeast(0).toLong() }

    val decodeRows = filteredRows.filter { (it.decodeMs ?: 0L) > 0L && it.decodeTokens != null }
    val decodeTokensSum = decodeRows.sumOf { (it.decodeTokens ?: 0).coerceAtLeast(0).toLong() }
    val decodeMsSum = decodeRows.sumOf { (it.decodeMs ?: 0L).coerceAtLeast(0L) }
    val avgDecodeRate = if (decodeMsSum > 0L) decodeTokensSum * 1000.0 / decodeMsSum else null
    val ttftRows = filteredRows.filter { (it.ttftMs ?: 0L) > 0L }
    val avgTtftMs = if (ttftRows.isNotEmpty()) {
        ttftRows.sumOf { it.ttftMs ?: 0L }.toDouble() / ttftRows.size
    } else {
        null
    }

    // 模型归属：按消息实际模型 id 匹配本地模型配置（含已停用的，历史用量照常归属）。
    // pricingKey 优先接口模型名，配置已删除时退回原始 model_id；无 model_id 的记录无法计价。
    val modelOwnerById = remember(providers) {
        providers.flatMap { provider ->
            provider.models.map { model ->
                model.id to ModelOwner(
                    providerName = provider.name,
                    displayName = model.displayName,
                    pricingKey = model.modelId.ifBlank { model.id },
                )
            }
        }.toMap()
    }
    fun pricingKeyOf(row: TokenUsageRow): String? =
        row.modelId?.let { modelOwnerById[it]?.pricingKey ?: it }
    fun modelKeyOf(row: TokenUsageRow): String = row.modelId ?: UNKNOWN_MODEL_KEY
    fun modelLabelOf(key: String): String = when (key) {
        UNKNOWN_MODEL_KEY -> "未知模型"
        OTHER_MODELS_KEY -> "其他模型"
        else -> modelOwnerById[key]?.displayName ?: key
    }

    // 按模型分色：该范围内用量前 7 个模型各占一色，其余合并灰色「其他模型」。
    val modelLegend = remember(filteredUsages, modelOwnerById) {
        val totals = filteredUsages
            .groupBy { (row, _) -> modelKeyOf(row) }
            .mapValues { (_, group) -> group.sumOf { it.second.total } }
            .filterValues { it > 0L }
            .entries.sortedByDescending { it.value }
        val colored = totals.take(MAX_COLORED_MODELS)
        val otherTokens = totals.drop(MAX_COLORED_MODELS).sumOf { it.value }
        buildList {
            colored.forEachIndexed { index, (key, tokens) ->
                add(ModelLegendEntry(modelLabelOf(key), ModelPalette[index], tokens))
            }
            if (otherTokens > 0L) {
                add(ModelLegendEntry(modelLabelOf(OTHER_MODELS_KEY), ColorOtherModels, otherTokens))
            }
        }
    }
    val colorKeyByModelKey = remember(filteredUsages) {
        val ranked = filteredUsages
            .groupBy { (row, _) -> modelKeyOf(row) }
            .mapValues { (_, group) -> group.sumOf { it.second.total } }
            .filterValues { it > 0L }
            .entries.sortedByDescending { it.value }
            .map { it.key }
        ranked.mapIndexed { index, key ->
            key to if (index < MAX_COLORED_MODELS) key else OTHER_MODELS_KEY
        }.toMap()
    }
    val colorByModelKey = remember(modelLegend, colorKeyByModelKey, modelOwnerById) {
        // 图例顺序即排名顺序；用标签反查颜色时同名模型会撞，故按排名重建 key->颜色。
        val rankedKeys = colorKeyByModelKey.entries
            .filter { it.value != OTHER_MODELS_KEY }
            .map { it.key }
        buildMap {
            rankedKeys.forEachIndexed { index, key ->
                put(key, ModelPalette.getOrElse(index) { ColorOtherModels })
            }
            put(OTHER_MODELS_KEY, ColorOtherModels)
        }
    }

    // 每日趋势：按日聚合，柱内按实际模型分色堆叠，缺失日期补零柱（零柱也占位渲染）。
    val chartDays = remember(filtered, rangeStart, today, colorKeyByModelKey, colorByModelKey, modelOwnerById) {
        val byDay = filtered.mapNotNull { (row, day, _) -> day?.let { Triple(it, row, row.usage()) } }
            .groupBy { it.first }
        val start = when {
            rangeStart != null -> rangeStart
            byDay.isEmpty() -> today.minusDays((TokenRange.WEEK.days!! - 1).toLong())
            else -> maxOf(byDay.keys.minOrNull() ?: today, today.minusDays((MAX_CHART_DAYS - 1).toLong()))
        }
        generateSequence(start) { it.plusDays(1) }
            .takeWhile { !it.isAfter(today) }
            .map { date ->
                val dayRows = byDay[date].orEmpty()
                val dayUsages = dayRows.map { it.third }
                val segmentTotals = dayRows
                    .groupBy { (_, row, _) -> colorKeyByModelKey[modelKeyOf(row)] ?: OTHER_MODELS_KEY }
                    .mapValues { (_, group) -> group.sumOf { it.third.total } }
                    .filterValues { it > 0L }
                DayUsage(
                    date = date,
                    uncachedInput = dayUsages.sumOf { it.uncachedInput.coerceAtLeast(0L) },
                    cached = dayUsages.sumOf { it.cached.coerceAtLeast(0L) },
                    output = dayUsages.sumOf { it.output.coerceAtLeast(0L) },
                    segments = segmentTotals.entries
                        .sortedByDescending { it.value }
                        .map { (key, tokens) ->
                            DaySegment(
                                label = modelLabelOf(key),
                                color = colorByModelKey[key] ?: ColorOtherModels,
                                tokens = tokens,
                            )
                        },
                )
            }
            .toList()
    }
    val chartSelectedDay = chartDays.firstOrNull { it.date == selectedDay }
        ?: chartDays.lastOrNull { it.total > 0L }
        ?: chartDays.lastOrNull()

    val distribution = remember(filteredUsages, modelOwnerById, byProvider, pricing, colorByModelKey, colorKeyByModelKey) {
        filteredUsages
            .groupBy { (row, _) ->
                val owner = row.modelId?.let { modelOwnerById[it] }
                when {
                    owner == null -> "未知模型"
                    byProvider -> owner.providerName
                    else -> owner.displayName
                }
            }
            .map { (name, group) ->
                DistributionEntry(
                    name = name,
                    tokens = group.sumOf { it.second.total },
                    color = if (byProvider) {
                        null
                    } else {
                        group.firstOrNull()?.first?.let { row ->
                            colorByModelKey[colorKeyByModelKey[modelKeyOf(row)] ?: OTHER_MODELS_KEY]
                        }
                    },
                    // 组内任一有量记录查不到单价就不显示金额，避免拿部分费用冒充总价。
                    estimatedCost = estimateCost(group, pricing) { pricingKeyOf(it) },
                )
            }
            .sortedByDescending { it.tokens }
    }
    val distributionTotal = distribution.sumOf { it.tokens }

    // 单价设置区：列出全部记录里出现过的模型（不受时间范围影响），按用量排序。
    val pricingModels = remember(allRows, modelOwnerById) {
        allRows
            .filter { it.modelId != null }
            .groupBy { pricingKeyOf(it)!! }
            .map { (key, groupRows) ->
                val owner = groupRows.firstNotNullOfOrNull { row ->
                    row.modelId?.let { modelOwnerById[it] }
                }
                PricingModel(
                    pricingKey = key,
                    displayName = owner?.displayName ?: "未知模型",
                    subtitle = key,
                    tokens = groupRows.sumOf { it.usage().total },
                )
            }
            .sortedByDescending { it.tokens }
    }
    val noModelCount = allRows.count { it.modelId == null }
    val cumulativeTotal = remember(allRows) { allRows.sumOf { it.usage().total } }

    // 应用内余额卡片：复用悬浮窗同一套凭据存储与查询器，进入页面自动查已启用
    // 供应商，逐个更新结果；失败明示原因。悬浮窗保留不变。
    var balanceRefreshTick by remember { mutableIntStateOf(0) }
    var balanceStates by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // 只展示能查的供应商：已保存中转站凭据，或本身填了 API Key（内置供应商默认
    // 全部启用，不能全列出来逐个失败）。凭据要异步读，先按 API Key 占位再补齐。
    var balanceProviderIds by remember { mutableStateOf<List<String>?>(null) }
    val balanceProviders = providers.filter { provider ->
        provider.isEnabled && (balanceProviderIds?.contains(provider.id)
            ?: provider.apiKey.isNotBlank())
    }
    LaunchedEffect(providers.map { it.id to it.isEnabled }, balanceRefreshTick) {
        val store = BalanceCredentialStore(context.applicationContext)
        val candidates = providers.filter { it.isEnabled }
        val credentials = withContext(Dispatchers.IO) {
            candidates.associate { it.id to store.read(it.id) }
        }
        val targets = candidates.filter {
            credentials[it.id] != null || it.apiKey.isNotBlank()
        }
        balanceProviderIds = targets.map { it.id }
        if (targets.isEmpty()) {
            balanceStates = emptyMap()
            return@LaunchedEffect
        }
        balanceStates = targets.associate { it.id to "查询中…" }
        for (provider in targets) {
            val text = try {
                val credential = credentials[provider.id]
                when (val result = ProviderBalanceFetcher.fetch(
                    credential = credential,
                    fallbackBaseUrl = provider.baseUrl,
                    fallbackApiKey = provider.apiKey,
                )) {
                    is BalanceResult.Success -> result.detailText
                    is BalanceResult.Failure -> result.reason
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                "查询失败：${throwable.message ?: "未知错误"}"
            }
            balanceStates = balanceStates + (provider.id to text)
        }
    }

    ScaffoldPage(
        title = "Token 与性能监控",
        onBack = onBack,
        overlay = {
            GlassDialog(
                show = showBudgetDialog,
                backdrop = currentGlassOverlayBackdrop(),
                title = "设置日预算",
                summary = "单位：tok/天。今日消耗超过预算时会在本页标红提醒，填 0 表示不设预算。",
                onDismissRequest = { showBudgetDialog = false },
            ) {
                Column {
                    GlassTextField(
                        state = budgetInputState,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        label = "日预算（tok）",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    DialogActions(
                        confirmText = "保存",
                        cancelText = "取消",
                        onCancel = { showBudgetDialog = false },
                        onConfirm = {
                            val value = budgetInputState.text.toString().trim()
                                .toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                            dailyBudget = value
                            prefs.edit().putLong(KEY_DAILY_BUDGET, value).apply()
                            showBudgetDialog = false
                        },
                    )
                }
            }
        },
    ) {
        item(key = "token_range") {
            SegmentedControl(
                labels = TokenRange.entries.map { it.label },
                selectedIndex = TokenRange.entries.indexOf(range),
                onSelect = { range = TokenRange.entries[it] },
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(top = 4.dp, bottom = 12.dp),
            )
        }

        item(key = "token_balance") {
            SmallTitle("中转站余额")
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (rows == null && !loadFailed) {
                                    "今日 / 累计 token 统计中…"
                                } else {
                                    "今日 ${formatTokens(todayTotal)} tok · " +
                                        "累计 ${formatTokens(cumulativeTotal)} tok"
                                },
                                style = MiuixTheme.textStyles.body1,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "余额按「悬浮窗与余额」里保存的中转站配置查询，未配置时用供应商 API Key",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        TextButton(
                            text = "刷新余额",
                            onClick = { balanceRefreshTick++ },
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    if (balanceProviders.isEmpty()) {
                        Text(
                            text = "暂无已启用且填了 API Key 的供应商，无法查询余额。" +
                                "请先在「模型供应商」添加并启用，或到「悬浮窗与余额」配置中转站账号。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    } else {
                        balanceProviders.forEachIndexed { index, provider ->
                            if (index > 0) StatDivider()
                            val providerName = BuiltinProviders
                                .defaultNameRes(provider.id, provider.name)
                                ?.let { stringResource(it) } ?: provider.name
                            StatRow(
                                label = providerName,
                                value = balanceStates[provider.id]
                                    ?.takeIf { it.startsWith("余额") || it.startsWith("该 Key") }
                                    ?.substringBefore("（")
                                    ?: if (balanceStates[provider.id] == "查询中…") "查询中…" else "未知",
                                summary = balanceStates[provider.id] ?: "查询中…",
                            )
                        }
                    }
                }
            }
        }

        if (loadFailed) {
            item(key = "token_load_failed") {
                GlassCard(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
                        Text(
                            text = "统计失败",
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.error,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "读取用量记录时出错，这不代表没有用量。可以重新加载试试。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MiuixTheme.colorScheme.primary)
                                .clickable { reloadTrigger++ }
                                .padding(horizontal = 20.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "重新加载",
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onPrimary,
                            )
                        }
                    }
                }
            }
            return@ScaffoldPage
        }

        if (rows == null) {
            item(key = "token_loading") {
                Text(
                    text = "正在统计用量…",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                )
            }
            return@ScaffoldPage
        }

        item(key = "token_budget") {
            SmallTitle("今日消耗与日预算")
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    val overBudget = dailyBudget > 0L && todayTotal > dailyBudget
                    StatRow(
                        label = "今日消耗",
                        value = "${formatTokens(todayTotal)} tok",
                        summary = when {
                            dailyBudget <= 0L -> "未设置日预算"
                            overBudget -> "已超预算 ${formatTokens(todayTotal - dailyBudget)} tok" +
                                "（预算 ${formatTokens(dailyBudget)} tok）"
                            else -> "日预算 ${formatTokens(dailyBudget)} tok · " +
                                "已用 ${formatPercent(todayTotal.toDouble() / dailyBudget.toDouble())}"
                        },
                        valueColor = if (overBudget) MiuixTheme.colorScheme.error else null,
                    )
                    if (dailyBudget > 0L) {
                        Spacer(modifier = Modifier.height(10.dp))
                        ProgressBar(
                            fraction = (todayTotal.toFloat() / dailyBudget.toFloat()).coerceIn(0f, 1f),
                            color = if (overBudget) {
                                MiuixTheme.colorScheme.error
                            } else {
                                MiuixTheme.colorScheme.primary
                            },
                        )
                    }
                }
                ArrowPreference(
                    title = "设置预算",
                    summary = if (dailyBudget > 0L) {
                        "当前 ${formatTokens(dailyBudget)} tok/天"
                    } else {
                        "未设置"
                    },
                    onClick = {
                        budgetInputState.setTextAndPlaceCursorAtEnd(
                            if (dailyBudget > 0L) dailyBudget.toString() else "",
                        )
                        showBudgetDialog = true
                    },
                )
            }
        }

        // 空库也继续往下渲染：趋势卡骨架（图例+空柱+提示）照常显示，不提前返回。
        if (allRows.isEmpty()) {
            item(key = "token_empty") {
                GlassCard(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
                        Text(
                            text = "暂无用量记录",
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "发送对话后会自动入账，回来这里就能看到消耗、缓存命中率和输出速率。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }

        item(key = "token_totals") {
            SmallTitle("累计消耗（${range.label}）")
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    StatRow(
                        label = "累计总消耗",
                        value = "${formatTokens(totalInput + totalOutput)} tok",
                        summary = "入 ${formatExact(totalInput)} · 出 ${formatExact(totalOutput)}",
                    )
                    StatDivider()
                    StatRow(
                        label = "缓存命中率",
                        value = formatPercent(cacheHitRate),
                        summary = "已命中 ${formatExact(totalCached)} tok",
                    )
                    StatDivider()
                    StatRow(
                        label = "平均输出速率",
                        value = avgDecodeRate?.let { "${formatOneDecimal(it)} tok/s" } ?: "—",
                        summary = avgTtftMs?.let { "平均首字 ${formatOneDecimal(it)} ms" }
                            ?: "暂无解码耗时数据",
                    )
                    StatDivider()
                    StatRow(
                        label = "请求与步骤",
                        value = "$requestCount 次请求",
                        summary = "共 $stepCount 步",
                    )
                }
            }
        }

        item(key = "token_chart") {
            SmallTitle("每日用量趋势")
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    if (modelLegend.isEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            LegendDot(color = ColorUncachedInput, label = "未缓存输入")
                            LegendDot(color = ColorCachedInput, label = "缓存读取")
                            LegendDot(color = ColorOutput, label = "模型输出")
                        }
                    } else {
                        // 按模型分色图例：颜色与柱内堆叠段一一对应。
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            modelLegend.forEach { entry ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    LegendDot(color = entry.color, label = entry.label)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "${formatTokens(entry.tokens)} tok",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    DailyUsageChart(
                        days = chartDays,
                        selectedDate = chartSelectedDay?.date,
                        onSelect = { selectedDay = it },
                    )
                    if (chartSelectedDay != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${chartSelectedDay.date.monthValue}月${chartSelectedDay.date.dayOfMonth}日" +
                                " · 共 ${formatExact(chartSelectedDay.total)} tok" +
                                "（未缓存输入 ${formatExact(chartSelectedDay.uncachedInput)}" +
                                " · 缓存读取 ${formatExact(chartSelectedDay.cached)}" +
                                " · 输出 ${formatExact(chartSelectedDay.output)}）" +
                                if (chartSelectedDay.segments.isEmpty()) {
                                    ""
                                } else {
                                    "\n" + chartSelectedDay.segments.joinToString(" · ") { segment ->
                                        "${segment.label} ${formatExact(segment.tokens)}"
                                    }
                                },
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    if (undatedCount > 0) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "$undatedCount 条记录无日期，未计入趋势（已计入全部总量）",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    if (futureClampedCount > 0) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "$futureClampedCount 条记录日期在未来，已按今天计入趋势",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }

        item(key = "token_distribution") {
            SmallTitle("模型与供应商分布")
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    SegmentedControl(
                        labels = listOf("按模型", "按供应商"),
                        selectedIndex = if (byProvider) 1 else 0,
                        onSelect = { byProvider = it == 1 },
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (distribution.isEmpty() || distributionTotal <= 0L) {
                        Text(
                            text = "该时间范围内暂无记录",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    } else {
                        distribution.forEachIndexed { index, entry ->
                            val name = entry.name
                            val tokens = entry.tokens
                            if (index > 0) Spacer(modifier = Modifier.height(12.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (entry.color != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(entry.color),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = name,
                                        style = MiuixTheme.textStyles.body1,
                                        color = MiuixTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    // 查不到单价就不显示金额，不编造。
                                    if (entry.estimatedCost != null) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "估算费用 约 ${formatCost(entry.estimatedCost)}",
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${formatTokens(tokens)} tok · " +
                                        formatPercent(tokens.toDouble() / distributionTotal.toDouble()),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            ProgressBar(
                                fraction = (tokens.toFloat() / distributionTotal.toFloat())
                                    .coerceIn(0f, 1f),
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        item(key = "token_pricing") {
            SmallTitle("模型单价")
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        text = "每百万 token 价格（¥）。留空表示用内置价或未知，该模型不显示估算费用；" +
                            "缓存读取价留空时按输入价估算。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    if (pricingModels.isEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "暂无有记录的模型，有用量后可在这里设置单价。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    } else {
                        pricingModels.forEachIndexed { index, model ->
                            if (index > 0) StatDivider()
                            key(model.pricingKey) {
                                PricingRow(
                                    model = model,
                                    price = pricing[model.pricingKey],
                                    onSave = { newPrice ->
                                        val updated = pricing.toMutableMap()
                                        if (newPrice == null || newPrice.isEmpty) {
                                            updated.remove(model.pricingKey)
                                        } else {
                                            updated[model.pricingKey] = newPrice
                                        }
                                        pricing = updated
                                        savePricing(pricingPrefs, updated)
                                    },
                                )
                            }
                        }
                    }
                    if (noModelCount > 0) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "$noModelCount 条记录无模型信息，无法设置单价。",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
            FooterHint(
                text = "统计口径：消息不带时间，按所属会话的最后更新时间归日，老会话隔天续聊时" +
                    "历史用量会整体记到最新一天；归模型按每条消息实际使用的模型，旧消息才回退" +
                    "会话最近使用的模型。估算费用按上方单价计算，仅供参考。",
            )
        }
    }
}

/**
 * 按自定义单价估算一组记录的费用（¥）。任一有量记录查不到所需单价
 * （无模型、无该模型单价、或对应段单价留空）时返回 null，页面不显示金额；
 * 缓存读取价留空时按输入价估算。零量记录不要求单价。
 */
private fun estimateCost(
    group: List<Pair<TokenUsageRow, RowUsage>>,
    pricing: Map<String, ModelPrice>,
    pricingKeyOf: (TokenUsageRow) -> String?,
): Double? {
    var total = 0.0
    var anyPriced = false
    for ((row, usage) in group) {
        if (usage.total <= 0L) continue
        val price = pricingKeyOf(row)?.let { pricing[it] } ?: return null
        val inputPrice = price.input
        val outputPrice = price.output
        val cachedPrice = price.cached ?: price.input
        if (usage.uncachedInput > 0L && inputPrice == null) return null
        if (usage.cached > 0L && cachedPrice == null) return null
        if (usage.output > 0L && outputPrice == null) return null
        total += (usage.uncachedInput * (inputPrice ?: 0.0) +
            usage.cached * (cachedPrice ?: 0.0) +
            usage.output * (outputPrice ?: 0.0)) / 1_000_000.0
        anyPriced = true
    }
    return if (anyPriced) total else null
}

private fun loadPricing(prefs: android.content.SharedPreferences): Map<String, ModelPrice> {
    val raw = prefs.getString(KEY_PRICING_JSON, null) ?: return emptyMap()
    return runCatching {
        val root = JSONObject(raw)
        buildMap {
            val keys = root.keys()
            while (keys.hasNext()) {
                val modelId = keys.next()
                val obj = root.optJSONObject(modelId) ?: continue
                fun priceOf(field: String): Double? {
                    if (!obj.has(field) || obj.isNull(field)) return null
                    val value = obj.optDouble(field, Double.NaN)
                    return value.takeIf { it.isFinite() && it >= 0.0 }
                }
                val price = ModelPrice(
                    input = priceOf("input"),
                    output = priceOf("output"),
                    cached = priceOf("cached"),
                    currency = obj.optString("currency").ifBlank { "CNY" },
                )
                if (!price.isEmpty) put(modelId, price)
            }
        }
    }.getOrDefault(emptyMap())
}

private fun savePricing(
    prefs: android.content.SharedPreferences,
    pricing: Map<String, ModelPrice>,
) {
    val root = JSONObject()
    for ((modelId, price) in pricing) {
        if (price.isEmpty) continue
        val obj = JSONObject()
        price.input?.let { obj.put("input", it) }
        price.output?.let { obj.put("output", it) }
        price.cached?.let { obj.put("cached", it) }
        obj.put("currency", price.currency.ifBlank { "CNY" })
        root.put(modelId, obj)
    }
    prefs.edit().putString(KEY_PRICING_JSON, root.toString()).apply()
}

private fun formatCost(cost: Double): String = when {
    cost > 0.0 && cost < 0.01 -> "¥<0.01"
    else -> "¥" + String.format(Locale.US, "%,.2f", cost)
}

private fun formatPriceInput(value: Double?): String =
    value?.let { String.format(Locale.US, "%s", it.toBigDecimal().stripTrailingZeros().toPlainString()) }
        ?: ""

@Composable
private fun PricingRow(
    model: PricingModel,
    price: ModelPrice?,
    onSave: (ModelPrice?) -> Unit,
) {
    val inputState = remember(model.pricingKey, price) {
        TextFieldState(formatPriceInput(price?.input))
    }
    val outputState = remember(model.pricingKey, price) {
        TextFieldState(formatPriceInput(price?.output))
    }
    val cachedState = remember(model.pricingKey, price) {
        TextFieldState(formatPriceInput(price?.cached))
    }
    var savedHint by remember(model.pricingKey) { mutableStateOf(false) }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.displayName,
                    style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${model.subtitle} · 共 ${formatTokens(model.tokens)} tok",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MiuixTheme.colorScheme.primary)
                    .clickable {
                        fun parse(state: TextFieldState): Double? =
                            state.text.toString().trim().toDoubleOrNull()
                                ?.takeIf { it.isFinite() && it >= 0.0 }
                        val newPrice = ModelPrice(
                            input = parse(inputState),
                            output = parse(outputState),
                            cached = parse(cachedState),
                            currency = price?.currency ?: "CNY",
                        )
                        onSave(if (newPrice.isEmpty) null else newPrice)
                        savedHint = true
                    }
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (savedHint) "已保存" else "保存",
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onPrimary,
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassTextField(
                state = inputState,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = "输入价 ¥/百万",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            GlassTextField(
                state = outputState,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = "输出价 ¥/百万",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            GlassTextField(
                state = cachedState,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = "缓存价 ¥/百万",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .padding(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (selected) MiuixTheme.colorScheme.primary else Color.Transparent,
                    )
                    .clickable { onSelect(index) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) {
                        MiuixTheme.colorScheme.onPrimary
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                )
            }
        }
    }
}

@Composable
private fun StatRow(
    label: String,
    value: String,
    summary: String? = null,
    valueColor: Color? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurface,
            )
            if (summary != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = summary,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MiuixTheme.textStyles.title3,
            fontWeight = FontWeight.SemiBold,
            color = valueColor ?: MiuixTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun StatDivider() {
    Spacer(modifier = Modifier.height(10.dp))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MiuixTheme.colorScheme.dividerLine),
    )
    Spacer(modifier = Modifier.height(10.dp))
}

@Composable
private fun ProgressBar(fraction: Float, color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(50))
            .background(MiuixTheme.colorScheme.surfaceContainer),
    ) {
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(color),
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun DailyUsageChart(
    days: List<DayUsage>,
    selectedDate: LocalDate?,
    onSelect: (LocalDate) -> Unit,
) {
    val maxTotal = days.maxOfOrNull { it.total }?.coerceAtLeast(1L) ?: 1L
    val allZero = days.all { it.total <= 0L }
    // 柱区固定预留高度：全零/空库时也不塌缩，零日画淡色轨道占位。
    val barAreaHeight = 120.dp
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barAreaHeight),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                days.forEach { day ->
                    val selected = day.date == selectedDate
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (selected) {
                                    MiuixTheme.colorScheme.primary.copy(alpha = 0.10f)
                                } else {
                                    Color.Transparent
                                },
                            )
                            .clickable { onSelect(day.date) }
                            .padding(horizontal = 1.dp),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        // 单柱（如「今天」）限制最大宽度并居中，避免巨宽柱。
                        Box(
                            modifier = Modifier
                                .widthIn(max = 48.dp)
                                .fillMaxWidth()
                                .fillMaxHeight(),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            // 淡色轨道：零日也占位，柱区轮廓始终可见。
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                    .background(
                                        MiuixTheme.colorScheme.surfaceContainer
                                            .copy(alpha = 0.45f),
                                    ),
                            )
                            val fraction = day.total.toFloat() / maxTotal.toFloat()
                            val barHeight = if (day.total > 0L) {
                                (barAreaHeight * fraction).coerceAtLeast(3.dp)
                            } else {
                                // 零日 3dp 底柱，与轨道一起标出基线位置。
                                3.dp
                            }
                            // 按模型分色堆叠：每段一个模型（Column 中逆序排布，最大段在底部）；
                            // 无分段数据时回退未缓存/缓存/输出三色。
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(barHeight)
                                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
                            ) {
                                if (day.total <= 0L) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .fillMaxHeight()
                                            .background(
                                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                    .copy(alpha = 0.25f),
                                            ),
                                    )
                                } else if (day.segments.isNotEmpty()) {
                                    day.segments.asReversed().forEach { segment ->
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(segment.tokens.toFloat())
                                                .background(segment.color),
                                        )
                                    }
                                } else {
                                    if (day.output > 0L) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(day.output.toFloat())
                                                .background(ColorOutput),
                                        )
                                    }
                                    if (day.cached > 0L) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(day.cached.toFloat())
                                                .background(ColorCachedInput),
                                        )
                                    }
                                    if (day.uncachedInput > 0L) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(day.uncachedInput.toFloat())
                                                .background(ColorUncachedInput),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // 基线
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MiuixTheme.colorScheme.dividerLine),
            )
            if (allZero) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(50))
                        .background(MiuixTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "该时间范围内暂无用量",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            days.forEachIndexed { index, day ->
                val selected = day.date == selectedDate
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = chartDayLabel(days.size, index, day.date),
                        style = MiuixTheme.textStyles.footnote2,
                        color = if (selected) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
private fun chartDayLabel(dayCount: Int, index: Int, date: LocalDate): String = when {
    dayCount <= 7 -> "${date.monthValue}/${date.dayOfMonth}"
    index % 5 == 0 || index == dayCount - 1 -> date.dayOfMonth.toString()
    else -> ""
}

private fun formatTokens(value: Long): String = when {
    value >= 100_000_000L -> String.format(Locale.US, "%.2f 亿", value / 100_000_000.0)
    value >= 10_000L -> String.format(Locale.US, "%.1f 万", value / 10_000.0)
    else -> formatExact(value)
}

private fun formatExact(value: Long): String = String.format(Locale.US, "%,d", value)

private fun formatPercent(fraction: Double): String =
    String.format(Locale.US, "%.1f%%", fraction * 100.0)

private fun formatOneDecimal(value: Double): String =
    String.format(Locale.US, "%.1f", value)
