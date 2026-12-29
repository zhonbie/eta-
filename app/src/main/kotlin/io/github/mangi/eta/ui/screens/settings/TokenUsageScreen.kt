package io.github.mangi.eta.ui.screens.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.db.TokenUsageRow
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val PREFS_NAME = "eta_token_usage"
private const val KEY_DAILY_BUDGET = "daily_budget_tokens"

/** 每日趋势图最多画多少根柱子（全部范围时只画最近这些天，总量仍按全部统计）。 */
private const val MAX_CHART_DAYS = 60

private val ColorUncachedInput = Color(0xFF4C8DFF)
private val ColorCachedInput = Color(0xFF2FB8A6)
private val ColorOutput = Color(0xFFFF9500)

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
) {
    val total: Long get() = uncachedInput + cached + output
}

/**
 * Token 与性能监控页。
 *
 * 数据近似说明：conversation_messages 没有时间戳与模型字段，归日用所属会话的
 * updated_at、归模型用会话最近使用的 model_id（见 TokenUsageRow）。老会话隔天
 * 续聊时，其历史用量会整体记到最新一天、最新模型名下；这是当前数据结构下的
 * 已知近似，页面底部也向用户明示。
 *
 * 口径：input_tokens 视为含缓存读取的总输入，未缓存输入 = input - cached；
 * 缓存命中率 = cached / input。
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
    LaunchedEffect(Unit) {
        rows = withContext(Dispatchers.IO) {
            runCatching {
                EtaDatabase.get(context.applicationContext).conversationDao().tokenUsageRows()
            }.getOrDefault(emptyList())
        }
    }

    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    var dailyBudget by remember { mutableLongStateOf(prefs.getLong(KEY_DAILY_BUDGET, 0L)) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    val budgetInputState = remember { TextFieldState("") }

    var range by remember { mutableStateOf(TokenRange.WEEK) }
    var byProvider by remember { mutableStateOf(false) }
    var selectedDay by remember(range) { mutableStateOf<LocalDate?>(null) }

    val today = remember { LocalDate.now() }
    val zone = remember { ZoneId.systemDefault() }
    val allRows = rows.orEmpty()

    // 每行配上近似归日；updated_at 缺失（老数据为 0）的行只计入「全部」总量，不进按日视图。
    val rowDays = remember(allRows, zone) {
        allRows.map { row ->
            val day = if (row.updatedAt > 0L) {
                Instant.ofEpochMilli(row.updatedAt).atZone(zone).toLocalDate()
            } else {
                null
            }
            row to day
        }
    }
    val rangeStart = range.days?.let { today.minusDays((it - 1).toLong()) }
    val filtered = remember(rowDays, rangeStart, today) {
        if (rangeStart == null) {
            rowDays
        } else {
            rowDays.filter { (_, day) -> day != null && !day.isBefore(rangeStart) && !day.isAfter(today) }
        }
    }
    val filteredRows = filtered.map { it.first }

    val todayTotal = remember(rowDays, today) {
        rowDays.filter { it.second == today }.sumOf { it.first.totalTokens() }
    }

    val totalInput = filteredRows.sumOf { (it.inputTokens ?: 0).toLong() }
    val totalOutput = filteredRows.sumOf { (it.outputTokens ?: 0).toLong() }
    val totalCached = filteredRows.sumOf { (it.cachedTokens ?: 0).toLong() }
    val cacheHitRate = if (totalInput > 0L) {
        (totalCached.toDouble() / totalInput.toDouble()).coerceIn(0.0, 1.0)
    } else {
        0.0
    }
    val requestCount = filteredRows.size
    val stepCount = filteredRows.sumOf { (it.stepCount ?: 0).toLong() }

    val decodeRows = filteredRows.filter { (it.decodeMs ?: 0L) > 0L && it.decodeTokens != null }
    val decodeTokensSum = decodeRows.sumOf { (it.decodeTokens ?: 0).toLong() }
    val decodeMsSum = decodeRows.sumOf { it.decodeMs ?: 0L }
    val avgDecodeRate = if (decodeMsSum > 0L) decodeTokensSum * 1000.0 / decodeMsSum else null
    val ttftRows = filteredRows.filter { (it.ttftMs ?: 0L) > 0L }
    val avgTtftMs = if (ttftRows.isNotEmpty()) {
        ttftRows.sumOf { it.ttftMs ?: 0L }.toDouble() / ttftRows.size
    } else {
        null
    }

    // 每日趋势：按日聚合三色堆叠，缺失日期补零柱。
    val chartDays = remember(filtered, rangeStart, today) {
        val byDay = filtered.mapNotNull { (row, day) -> day?.let { it to row } }
            .groupBy({ it.first }, { it.second })
        val start = when {
            rangeStart != null -> rangeStart
            byDay.isEmpty() -> today
            else -> maxOf(byDay.keys.minOrNull() ?: today, today.minusDays((MAX_CHART_DAYS - 1).toLong()))
        }
        generateSequence(start) { it.plusDays(1) }
            .takeWhile { !it.isAfter(today) }
            .map { date ->
                val dayRows = byDay[date].orEmpty()
                DayUsage(
                    date = date,
                    uncachedInput = dayRows.sumOf {
                        maxOf((it.inputTokens ?: 0) - (it.cachedTokens ?: 0), 0).toLong()
                    },
                    cached = dayRows.sumOf { (it.cachedTokens ?: 0).toLong() },
                    output = dayRows.sumOf { (it.outputTokens ?: 0).toLong() },
                )
            }
            .toList()
    }
    val chartSelectedDay = chartDays.firstOrNull { it.date == selectedDay }
        ?: chartDays.lastOrNull { it.total > 0L }
        ?: chartDays.lastOrNull()

    // 模型 / 供应商分布：按会话 model_id 匹配本地模型配置（含已停用的，历史用量照常归属）。
    val modelOwnerById = remember(providers) {
        providers.flatMap { provider ->
            provider.models.map { model -> model.id to (provider.name to model.displayName) }
        }.toMap()
    }
    val distribution = remember(filteredRows, modelOwnerById, byProvider) {
        filteredRows
            .groupBy { row ->
                val owner = row.modelId?.let { modelOwnerById[it] }
                when {
                    owner == null -> "未知模型"
                    byProvider -> owner.first
                    else -> owner.second
                }
            }
            .map { (name, groupRows) -> name to groupRows.sumOf { it.totalTokens() } }
            .sortedByDescending { it.second }
    }
    val distributionTotal = distribution.sumOf { it.second }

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
            Card(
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

        if (allRows.isEmpty()) {
            item(key = "token_empty") {
                Card(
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
            return@ScaffoldPage
        }

        item(key = "token_totals") {
            SmallTitle("累计消耗（${range.label}）")
            Card(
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
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        LegendDot(color = ColorUncachedInput, label = "未缓存输入")
                        LegendDot(color = ColorCachedInput, label = "缓存读取")
                        LegendDot(color = ColorOutput, label = "模型输出")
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
                                " · 输出 ${formatExact(chartSelectedDay.output)}）",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }

        item(key = "token_distribution") {
            SmallTitle("模型与供应商分布")
            Card(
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
                        distribution.forEachIndexed { index, (name, tokens) ->
                            if (index > 0) Spacer(modifier = Modifier.height(12.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = name,
                                    style = MiuixTheme.textStyles.body1,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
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
            FooterHint(
                text = "统计口径：消息本身不带时间与模型，按所属会话的最后更新时间归日、" +
                    "会话最近使用的模型归模型；老会话隔天续聊时，历史用量会整体记到最新一天。",
            )
        }
    }
}

private fun TokenUsageRow.totalTokens(): Long =
    (inputTokens ?: 0).toLong() + (outputTokens ?: 0).toLong()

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
    val barAreaHeight = 120.dp
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        days.forEachIndexed { index, day ->
            val selected = day.date == selectedDate
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (selected) {
                            MiuixTheme.colorScheme.primary.copy(alpha = 0.10f)
                        } else {
                            Color.Transparent
                        },
                    )
                    .clickable { onSelect(day.date) }
                    .padding(horizontal = 1.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                val fraction = day.total.toFloat() / maxTotal.toFloat()
                val barHeight = if (day.total > 0L) {
                    (barAreaHeight * fraction).coerceAtLeast(3.dp)
                } else {
                    0.dp
                }
                // 三色堆叠：自下而上未缓存输入 / 缓存读取 / 模型输出，Column 中逆序排布。
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(barHeight)
                        .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
                ) {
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
                Spacer(modifier = Modifier.height(4.dp))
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
