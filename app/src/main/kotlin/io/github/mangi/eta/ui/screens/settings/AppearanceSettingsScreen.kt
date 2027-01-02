package io.github.mangi.eta.ui.screens.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.data.model.AppearanceAccentColor
import io.github.mangi.eta.data.model.AppearanceBackgroundMode
import io.github.mangi.eta.data.model.AppearanceLauncherIconStyle
import io.github.mangi.eta.data.model.SimpleModeModule
import io.github.mangi.eta.data.model.AppearancePaletteStyle
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.model.AppearanceThemeMode
import io.github.mangi.eta.data.model.MAX_APPEARANCE_CARD_ALPHA
import io.github.mangi.eta.data.model.MAX_APPEARANCE_DENSITY_SCALE
import io.github.mangi.eta.data.model.MIN_APPEARANCE_CARD_ALPHA
import io.github.mangi.eta.data.model.MIN_APPEARANCE_DENSITY_SCALE
import io.github.mangi.eta.data.model.normalizeAppearanceBackgroundScrimAlpha
import io.github.mangi.eta.data.model.normalizeAppearanceCardAlpha
import io.github.mangi.eta.data.model.normalizeAppearanceDensityScale
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.app.LocalResolvedDarkMode
import io.github.mangi.eta.ui.app.applyLauncherIconStyle
import io.github.mangi.eta.ui.app.rememberAppearanceThemeColors
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.clearChatBackgroundImage
import io.github.mangi.eta.ui.components.extractWallpaperAccentSeedArgb
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.importChatBackgroundImage
import io.github.mangi.eta.ui.components.importTerminalBackgroundImage
import io.github.mangi.eta.ui.components.clearTerminalBackgroundImage
import io.github.mangi.eta.ui.app.clearStartupAnimation
import io.github.mangi.eta.ui.app.importStartupAnimation
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val MIN_DENSITY_PERCENT = (MIN_APPEARANCE_DENSITY_SCALE * 100f)
private const val MAX_DENSITY_PERCENT = (MAX_APPEARANCE_DENSITY_SCALE * 100f)
private val DENSITY_KEY_POINTS = listOf(80f, 90f, 100f, 110f)
private const val MIN_CARD_ALPHA_PERCENT = (MIN_APPEARANCE_CARD_ALPHA * 100f)
private const val MAX_CARD_ALPHA_PERCENT = (MAX_APPEARANCE_CARD_ALPHA * 100f)
private val CARD_ALPHA_KEY_POINTS = listOf(20f, 50f, 75f, 100f)
private val DEFAULT_ILLUSTRATION_GRADIENT = listOf(Color(0xFF406EFF), Color(0xFF55B9FA))
private val PREVIEW_WIDE_MIN_WIDTH = 560.dp

private val SIMPLE_MODE_MODULE_LABELS: List<Pair<SimpleModeModule, String>> = listOf(
    SimpleModeModule.CODING_AGENTS to "编程代理",
    SimpleModeModule.CONNECTORS to "连接器与插件",
    SimpleModeModule.MCP_SERVERS to "MCP 服务器",
    SimpleModeModule.CHARACTERS to "角色",
    SimpleModeModule.SCHEDULED_TASKS to "定时任务",
    SimpleModeModule.SUBAGENTS to "子智能体",
    SimpleModeModule.SPACES to "空间",
    SimpleModeModule.COMFYUI to "ComfyUI",
    SimpleModeModule.IMAGE_GEN to "图像生成",
    SimpleModeModule.LINUX_ENVIRONMENT to "Linux 环境",
    SimpleModeModule.TOOLS to "工具列表",
    SimpleModeModule.WEB_TOOLS to "网络工具",
    SimpleModeModule.TOKEN_USAGE to "Token 与性能监控",
    SimpleModeModule.BALANCE to "中转站余额",
    SimpleModeModule.MEMORY to "记忆",
)

@Composable
internal fun AppearanceSettingsScreen(onBack: () -> Unit) {
    val appearance = LocalAppearanceSettings.current
    val isDark = LocalResolvedDarkMode.current
    val isBlurSupported = isRuntimeShaderSupported()
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    // 桌面图标切换失败时递增，强制下拉框按旧样式重建（回滚界面选中项）。
    var launcherIconResetKey by remember { mutableIntStateOf(0) }
    var launcherIconFailed by remember { mutableStateOf(false) }
    var launcherIconBusy by remember { mutableStateOf(false) }
    var showWorkGradientDialog by remember { mutableStateOf(false) }
    val workGradientStartState = rememberTextFieldState()
    val workGradientEndState = rememberTextFieldState()
    LaunchedEffect(appearance.workGradientStartArgb, appearance.workGradientEndArgb) {
        workGradientStartState.setTextAndPlaceCursorAtEnd("#%08X".format(appearance.workGradientStartArgb))
        workGradientEndState.setTextAndPlaceCursorAtEnd("#%08X".format(appearance.workGradientEndArgb))
    }

    var densityScaleDraft by remember {
        mutableFloatStateOf((appearance.densityScale * 100f).roundToInt().toFloat())
    }
    var showDensityScaleDialog by remember { mutableStateOf(false) }
    val densityScaleTextState = rememberTextFieldState()

    LaunchedEffect(appearance.densityScale) {
        densityScaleDraft = (appearance.densityScale * 100f).roundToInt().toFloat()
    }

    var cardAlphaDraft by remember {
        mutableFloatStateOf((appearance.cardAlpha * 100f).roundToInt().toFloat())
    }
    var showCardAlphaDialog by remember { mutableStateOf(false) }
    val cardAlphaTextState = rememberTextFieldState()

    LaunchedEffect(appearance.cardAlpha) {
        cardAlphaDraft = (appearance.cardAlpha * 100f).roundToInt().toFloat()
    }

    var backgroundScrimDraft by remember {
        mutableFloatStateOf((appearance.backgroundScrimAlpha * 100f).roundToInt().toFloat())
    }

    LaunchedEffect(appearance.backgroundScrimAlpha) {
        backgroundScrimDraft = (appearance.backgroundScrimAlpha * 100f).roundToInt().toFloat()
    }

    fun update(transform: (AppearanceSettings) -> AppearanceSettings) {
        coroutineScope.launch {
            AppearanceSettingsRepository.update(transform)
        }
    }

    fun commitDensityScale(percent: Float) {
        val clampedPercent = percent.roundToInt().coerceIn(
            MIN_DENSITY_PERCENT.roundToInt(),
            MAX_DENSITY_PERCENT.roundToInt(),
        )
        val normalizedScale = normalizeAppearanceDensityScale(clampedPercent / 100f)
        densityScaleDraft = (normalizedScale * 100f).roundToInt().toFloat()
        update { current -> current.copy(densityScale = normalizedScale) }
    }

    fun openDensityScaleDialog() {
        densityScaleTextState.setTextAndPlaceCursorAtEnd(densityScaleDraft.roundToInt().toString())
        showDensityScaleDialog = true
    }

    fun commitCardAlpha(percent: Float) {
        val clampedPercent = percent.roundToInt().coerceIn(
            MIN_CARD_ALPHA_PERCENT.roundToInt(),
            MAX_CARD_ALPHA_PERCENT.roundToInt(),
        )
        val normalizedAlpha = normalizeAppearanceCardAlpha(clampedPercent / 100f)
        cardAlphaDraft = (normalizedAlpha * 100f).roundToInt().toFloat()
        update { current -> current.copy(cardAlpha = normalizedAlpha) }
    }

    fun commitBackgroundScrim(percent: Float) {
        val normalized = normalizeAppearanceBackgroundScrimAlpha(
            percent.roundToInt().coerceIn(0, 50) / 100f,
        )
        backgroundScrimDraft = (normalized * 100f).roundToInt().toFloat()
        update { current -> current.copy(backgroundScrimAlpha = normalized) }
    }

    fun openCardAlphaDialog() {
        cardAlphaTextState.setTextAndPlaceCursorAtEnd(cardAlphaDraft.roundToInt().toString())
        showCardAlphaDialog = true
    }

    // 选中图片后复制到应用私有目录再存路径；复制/解码校验失败则保持原设置不变。
    val chatBackgroundPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val path = importChatBackgroundImage(context, uri)
                if (path != null) {
                    // 换图后后台重算壁纸主色种子并随路径一起落盘缓存，
                    // 跟随背景图取色开着时配色随即更新；提取失败种子置空保持原配色。
                    val seed = extractWallpaperAccentSeedArgb(path)
                    AppearanceSettingsRepository.update { current ->
                        current.copy(
                            chatBackgroundImagePath = path,
                            wallpaperAccentSeedArgb = seed,
                            backgroundMode = AppearanceBackgroundMode.CUSTOM,
                        )
                    }
                } else {
                    Toast.makeText(
                        context,
                        "壁纸导入失败，请换一张图片",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    fun clearChatBackground() {
        coroutineScope.launch {
            clearChatBackgroundImage(context)
            AppearanceSettingsRepository.update { current ->
                // 删除自定义背景图后回渐变背景（原默认），不自动切回默认图。
                current.copy(
                    chatBackgroundImagePath = null,
                    wallpaperAccentSeedArgb = null,
                    backgroundMode = AppearanceBackgroundMode.GRADIENT,
                )
            }
        }
    }

    var showTerminalWallpaperDialog by remember { mutableStateOf(false) }
    var terminalAlphaDraft by remember {
        mutableFloatStateOf((appearance.terminalBackgroundAlpha * 100f).roundToInt().toFloat())
    }
    LaunchedEffect(appearance.terminalBackgroundAlpha) {
        terminalAlphaDraft = (appearance.terminalBackgroundAlpha * 100f).roundToInt().toFloat()
    }
    val terminalWallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val path = importTerminalBackgroundImage(context, uri)
                if (path != null) {
                    AppearanceSettingsRepository.update { current ->
                        current.copy(terminalBackgroundImagePath = path, terminalWallpaperEnabled = true)
                    }
                } else {
                    Toast.makeText(context, "终端壁纸导入失败，请换一张图片", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    var showBackgroundModeDialog by remember { mutableStateOf(false) }
    var showStartupAnimationDialog by remember { mutableStateOf(false) }
    val startupAnimationPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val path = importStartupAnimation(context, uri)
                if (path != null) {
                    AppearanceSettingsRepository.update { current ->
                        current.copy(
                            startupAnimationCustomPath = path,
                            startupAnimationEnabled = true,
                        )
                    }
                } else {
                    Toast.makeText(
                        context,
                        "启动动画导入失败，请换一个视频（80MB 以内）",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    val paletteStyles = AppearancePaletteStyle.entries
    val paletteLabels = listOf(
        stringResource(R.string.appearance_palette_tonal_spot),
        stringResource(R.string.appearance_palette_neutral),
        stringResource(R.string.appearance_palette_vibrant),
        stringResource(R.string.appearance_palette_expressive),
        stringResource(R.string.appearance_palette_rainbow),
        stringResource(R.string.appearance_palette_fruit_salad),
        stringResource(R.string.appearance_palette_monochrome),
        stringResource(R.string.appearance_palette_fidelity),
        stringResource(R.string.appearance_palette_content),
        stringResource(R.string.appearance_palette_cmf),
    )
    val accentColors = AppearanceAccentColor.entries
    val accentLabels = listOf(
        stringResource(R.string.appearance_accent_system),
        stringResource(R.string.appearance_accent_blue),
        stringResource(R.string.appearance_accent_purple),
        stringResource(R.string.appearance_accent_pink),
        stringResource(R.string.appearance_accent_red),
        stringResource(R.string.appearance_accent_orange),
        stringResource(R.string.appearance_accent_yellow),
        stringResource(R.string.appearance_accent_green),
        stringResource(R.string.appearance_accent_teal),
    )

    ScaffoldPage(
        title = stringResource(R.string.appearance_title),
        onBack = onBack,
        overlay = {
            if (showWorkGradientDialog) {
                GlassDialog(
                    show = true,
                    backdrop = currentGlassOverlayBackdrop(),
                    title = "工作过程渐变颜色",
                    onDismissRequest = { showWorkGradientDialog = false },
                ) {
                    Text("思考、工具和子智能体时间线都会使用这组颜色。填写 #RRGGBB 或 #AARRGGBB。", Modifier.padding(16.dp))
                    GlassTextField(
                        state = workGradientStartState,
                        label = "起始颜色",
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    GlassTextField(
                        state = workGradientEndState,
                        label = "结束颜色",
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton("取消", onClick = { showWorkGradientDialog = false })
                        TextButton("保存", onClick = {
                            val start = parseAppearanceColor(workGradientStartState.text.toString())
                            val end = parseAppearanceColor(workGradientEndState.text.toString())
                            if (start == null || end == null) {
                                Toast.makeText(context, "颜色格式无效", Toast.LENGTH_SHORT).show()
                            } else {
                                update { it.copy(workGradientStartArgb = start, workGradientEndArgb = end) }
                                showWorkGradientDialog = false
                            }
                        })
                    }
                }
            }
            if (showBackgroundModeDialog) {
                GlassDialog(
                    show = true,
                    backdrop = currentGlassOverlayBackdrop(),
                    title = "全局背景",
                    onDismissRequest = { showBackgroundModeDialog = false },
                ) {
                    ArrowPreference(
                        title = "使用默认背景图",
                        summary = "内置图片",
                        onClick = {
                            update { current ->
                                current.copy(backgroundMode = AppearanceBackgroundMode.DEFAULT_IMAGE)
                            }
                            showBackgroundModeDialog = false
                        },
                    )
                    ArrowPreference(
                        title = "使用渐变背景",
                        summary = "浅蓝紫渐变",
                        onClick = {
                            update { current ->
                                current.copy(backgroundMode = AppearanceBackgroundMode.GRADIENT)
                            }
                            showBackgroundModeDialog = false
                        },
                    )
                    ArrowPreference(
                        title = "更换自定义图片",
                        onClick = {
                            showBackgroundModeDialog = false
                            chatBackgroundPicker.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly,
                                ),
                            )
                        },
                    )
                    if (!appearance.chatBackgroundImagePath.isNullOrBlank()) {
                        ArrowPreference(
                            title = "删除自定义图片",
                            summary = "删除后使用渐变背景",
                            onClick = {
                                showBackgroundModeDialog = false
                                clearChatBackground()
                            },
                        )
                    }
                }
            }
            if (showTerminalWallpaperDialog) {
                GlassDialog(
                    show = true,
                    backdrop = currentGlassOverlayBackdrop(),
                    title = "终端壁纸",
                    onDismissRequest = { showTerminalWallpaperDialog = false },
                ) {
                    ArrowPreference(
                        title = "使用默认背景图",
                        summary = "内置图片，SSH和本机终端都生效",
                        onClick = {
                            update { it.copy(terminalBackgroundImagePath = null, terminalWallpaperEnabled = true) }
                            showTerminalWallpaperDialog = false
                        },
                    )
                    ArrowPreference(
                        title = "更换自定义图片",
                        onClick = {
                            showTerminalWallpaperDialog = false
                            terminalWallpaperPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                    )
                    if (!appearance.terminalBackgroundImagePath.isNullOrBlank()) {
                        ArrowPreference(
                            title = "删除自定义图片",
                            summary = "删除后使用默认背景图",
                            onClick = {
                                showTerminalWallpaperDialog = false
                                coroutineScope.launch {
                                    clearTerminalBackgroundImage(context)
                                    AppearanceSettingsRepository.update {
                                        it.copy(terminalBackgroundImagePath = null)
                                    }
                                }
                            },
                        )
                    }
                }
            }
            if (showStartupAnimationDialog) {
                GlassDialog(
                    show = true,
                    backdrop = currentGlassOverlayBackdrop(),
                    title = "启动动画视频",
                    onDismissRequest = { showStartupAnimationDialog = false },
                ) {
                    ArrowPreference(
                        title = "更换自定义动画",
                        summary = "从相册/文件选一个视频，80MB 以内",
                        onClick = {
                            showStartupAnimationDialog = false
                            startupAnimationPicker.launch(arrayOf("video/*"))
                        },
                    )
                    ArrowPreference(
                        title = "恢复默认动画",
                        onClick = {
                            coroutineScope.launch {
                                clearStartupAnimation(context)
                                AppearanceSettingsRepository.update { current ->
                                    current.copy(startupAnimationCustomPath = null)
                                }
                            }
                            showStartupAnimationDialog = false
                        },
                    )
                    if (!appearance.startupAnimationCustomPath.isNullOrBlank()) {
                        ArrowPreference(
                            title = "删除自定义动画",
                            summary = "删除后恢复默认动画",
                            onClick = {
                                coroutineScope.launch {
                                    clearStartupAnimation(context)
                                    AppearanceSettingsRepository.update { current ->
                                        current.copy(startupAnimationCustomPath = null)
                                    }
                                }
                                showStartupAnimationDialog = false
                            },
                        )
                    }
                }
            }
            PercentInputDialog(
                show = showDensityScaleDialog,
                title = stringResource(R.string.appearance_density_scale),
                summary = stringResource(R.string.appearance_density_scale_summary),
                textState = densityScaleTextState,
                currentPercent = { densityScaleDraft },
                onDismiss = { showDensityScaleDialog = false },
                onConfirm = { percent ->
                    commitDensityScale(percent)
                    showDensityScaleDialog = false
                },
            )
            PercentInputDialog(
                show = showCardAlphaDialog,
                title = stringResource(R.string.appearance_card_alpha),
                summary = stringResource(R.string.appearance_card_alpha_summary),
                textState = cardAlphaTextState,
                currentPercent = { cardAlphaDraft },
                onDismiss = { showCardAlphaDialog = false },
                onConfirm = { percent ->
                    commitCardAlpha(percent)
                    showCardAlphaDialog = false
                },
            )
        },
    ) {
        item(key = "appearance_preview") {
            // 双栏设置右侧详情窗格在中等平板上可能窄于 560.dp，按实际容器宽度决定插画比例而非全局窗口宽度。
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isWideContainer = maxWidth >= PREVIEW_WIDE_MIN_WIDTH
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 12.dp)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ThemeModePreview(
                        title = stringResource(R.string.appearance_theme_light),
                        appearance = appearance,
                        dark = false,
                        wide = isWideContainer,
                        isSelected = !isDark,
                        onClick = { update { current -> current.copy(themeMode = AppearanceThemeMode.LIGHT) } },
                        modifier = Modifier.weight(1f),
                    )
                    ThemeModePreview(
                        title = stringResource(R.string.appearance_theme_dark),
                        appearance = appearance,
                        dark = true,
                        wide = isWideContainer,
                        isSelected = isDark,
                        onClick = { update { current -> current.copy(themeMode = AppearanceThemeMode.DARK) } },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        item(key = "appearance_color") {
            val backdrop = currentGlassOverlayBackdrop()
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = stringResource(R.string.appearance_theme_system),
                    checked = appearance.themeMode == AppearanceThemeMode.SYSTEM,
                    onCheckedChange = { followSystem ->
                        val nextMode = when {
                            followSystem -> AppearanceThemeMode.SYSTEM
                            isDark -> AppearanceThemeMode.DARK
                            else -> AppearanceThemeMode.LIGHT
                        }
                        update { current -> current.copy(themeMode = nextMode) }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.appearance_monet),
                    checked = appearance.monetEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(monetEnabled = enabled) }
                    },
                )
                // 强调色与 Monet 解耦：关 Monet 也能选强调色/色彩风格，种子色喂 miuix 配色；
                // Monet 开关只决定系统强调色是否跟随系统动态取色。
                GlassDropdownPreference(
                    title = stringResource(R.string.appearance_palette_style),
                    items = paletteLabels,
                    selectedIndex = appearance.paletteStyle.ordinal,
                    backdrop = backdrop,
                    onSelectedIndexChange = { index ->
                        paletteStyles.getOrNull(index)?.let { style ->
                            update { current -> current.copy(paletteStyle = style) }
                        }
                    },
                )
                GlassDropdownPreference(
                    title = stringResource(R.string.appearance_accent_color),
                    items = accentLabels,
                    selectedIndex = appearance.accentColor.ordinal,
                    backdrop = backdrop,
                    onSelectedIndexChange = { index ->
                        accentColors.getOrNull(index)?.let { accent ->
                            update { current -> current.copy(accentColor = accent) }
                        }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.appearance_wallpaper_accent),
                    summary = stringResource(R.string.appearance_wallpaper_accent_summary),
                    checked = appearance.wallpaperAccentEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(wallpaperAccentEnabled = enabled) }
                    },
                )
                if (appearance.wallpaperAccentEnabled &&
                    appearance.chatBackgroundImagePath.isNullOrBlank()
                ) {
                    Text(
                        text = stringResource(
                            R.string.appearance_wallpaper_accent_no_background,
                        ),
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                AnimatedVisibility(
                    visible = appearance.monetEnabled || appearance.hasCustomAccentSeed,
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                ) {
                    SwitchPreference(
                        title = stringResource(R.string.appearance_pure_black),
                        summary = stringResource(R.string.appearance_pure_black_summary),
                        checked = appearance.pureBlackEnabled,
                        onCheckedChange = { enabled ->
                            update { current -> current.copy(pureBlackEnabled = enabled) }
                        },
                    )
                }
            }
        }

        item(key = "appearance_interface") {
            SmallTitle(text = stringResource(R.string.appearance_group_interface))
            // 本卡透明度跟随滑杆草稿实时预览，松手后才持久化（commitCardAlpha）。
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
                cardAlphaOverride = cardAlphaDraft / 100f,
            ) {
                SwitchPreference(
                    title = stringResource(R.string.appearance_blur),
                    summary = stringResource(R.string.appearance_blur_summary),
                    checked = appearance.progressiveBlurEnabled && isBlurSupported,
                    enabled = isBlurSupported,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(progressiveBlurEnabled = enabled) }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.ssh_compact_history),
                    summary = stringResource(R.string.ssh_compact_history_summary),
                    checked = appearance.compactHistoryEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(compactHistoryEnabled = enabled) }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.appearance_glass_ui),
                    summary = stringResource(R.string.appearance_glass_ui_summary),
                    checked = appearance.glassUiEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(glassUiEnabled = enabled) }
                    },
                )
                ArrowPreference(
                    title = stringResource(R.string.appearance_chat_background),
                    summary = when (appearance.effectiveBackgroundMode) {
                        AppearanceBackgroundMode.DEFAULT_IMAGE -> "默认背景图"
                        AppearanceBackgroundMode.GRADIENT -> "渐变背景"
                        AppearanceBackgroundMode.CUSTOM -> "自定义图片"
                    },
                    onClick = { showBackgroundModeDialog = true },
                )
                ArrowPreference(
                    title = "工作过程渐变颜色",
                    summary = "思考、工具、子智能体和文件链接",
                    onClick = { showWorkGradientDialog = true },
                )
                SwitchPreference(
                    title = "终端壁纸",
                    summary = "SSH和本机终端背景图",
                    checked = appearance.terminalWallpaperEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(terminalWallpaperEnabled = enabled) }
                    },
                )
                ArrowPreference(
                    title = "终端壁纸图片",
                    summary = if (appearance.terminalBackgroundImagePath.isNullOrBlank()) "默认背景图" else "自定义图片",
                    onClick = { showTerminalWallpaperDialog = true },
                )
                ArrowPreference(
                    title = "终端壁纸不透明度",
                    summary = "越高壁纸越明显",
                    endActions = {
                        Text(
                            text = formatPercent(terminalAlphaDraft),
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    },
                    bottomAction = {
                        Slider(
                            value = terminalAlphaDraft.coerceIn(0f, 100f),
                            onValueChange = { terminalAlphaDraft = it },
                            modifier = Modifier.fillMaxWidth(),
                            valueRange = 0f..100f,
                            onValueChangeFinished = {
                                val v = terminalAlphaDraft.roundToInt().coerceIn(0, 100) / 100f
                                terminalAlphaDraft = (v * 100f).roundToInt().toFloat()
                                update { current -> current.copy(terminalBackgroundAlpha = v) }
                            },
                            showKeyPoints = true,
                            keyPoints = listOf(0f, 35f, 65f, 100f),
                            magnetThreshold = 0.01f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        )
                    },
                    onClick = {},
                )
                SwitchPreference(
                    title = "启动动画",
                    summary = if (appearance.startupAnimationCustomPath.isNullOrBlank()) {
                        "打开应用时播放默认动画，点任意处可跳过"
                    } else {
                        "打开应用时播放自定义动画，点任意处可跳过"
                    },
                    checked = appearance.startupAnimationEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(startupAnimationEnabled = enabled) }
                    },
                )
                ArrowPreference(
                    title = "启动动画视频",
                    summary = if (appearance.startupAnimationCustomPath.isNullOrBlank()) {
                        "默认动画"
                    } else {
                        "自定义动画"
                    },
                    onClick = { showStartupAnimationDialog = true },
                )
                ArrowPreference(
                    title = stringResource(R.string.appearance_card_alpha),
                    summary = stringResource(R.string.appearance_card_alpha_summary),
                    endActions = {
                        Text(
                            text = formatPercent(cardAlphaDraft),
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    },
                    bottomAction = {
                        // 拖动中更新草稿并实时预览本卡透明度，松手后再提交持久化。
                        Slider(
                            value = cardAlphaDraft.coerceIn(
                                MIN_CARD_ALPHA_PERCENT,
                                MAX_CARD_ALPHA_PERCENT,
                            ),
                            onValueChange = { value -> cardAlphaDraft = value },
                            modifier = Modifier.fillMaxWidth(),
                            valueRange = MIN_CARD_ALPHA_PERCENT..MAX_CARD_ALPHA_PERCENT,
                            onValueChangeFinished = { commitCardAlpha(cardAlphaDraft) },
                            showKeyPoints = true,
                            keyPoints = CARD_ALPHA_KEY_POINTS,
                            magnetThreshold = 0.01f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        )
                    },
                    onClick = ::openCardAlphaDialog,
                    holdDownState = showCardAlphaDialog,
                )
                ArrowPreference(
                    title = stringResource(R.string.appearance_background_scrim),
                    summary = stringResource(R.string.appearance_background_scrim_summary),
                    endActions = {
                        Text(
                            text = formatPercent(backgroundScrimDraft),
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    },
                    bottomAction = {
                        Slider(
                            value = backgroundScrimDraft.coerceIn(0f, 50f),
                            onValueChange = { value -> backgroundScrimDraft = value },
                            modifier = Modifier.fillMaxWidth(),
                            valueRange = 0f..50f,
                            onValueChangeFinished = { commitBackgroundScrim(backgroundScrimDraft) },
                            showKeyPoints = true,
                            keyPoints = listOf(0f, 10f, 25f, 50f),
                            magnetThreshold = 0.01f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        )
                    },
                    onClick = {},
                )
                ArrowPreference(
                    title = stringResource(R.string.appearance_density_scale),
                    summary = stringResource(R.string.appearance_density_scale_summary),
                    endActions = {
                        Text(
                            text = formatPercent(densityScaleDraft),
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    },
                    bottomAction = {
                        // 拖动中只更新页内草稿，松手后再提交持久化，避免滑动期间高频触发全局密度重组。
                        Slider(
                            value = densityScaleDraft.coerceIn(MIN_DENSITY_PERCENT, MAX_DENSITY_PERCENT),
                            onValueChange = { value -> densityScaleDraft = value },
                            modifier = Modifier.fillMaxWidth(),
                            valueRange = MIN_DENSITY_PERCENT..MAX_DENSITY_PERCENT,
                            onValueChangeFinished = { commitDensityScale(densityScaleDraft) },
                            showKeyPoints = true,
                            keyPoints = DENSITY_KEY_POINTS,
                            magnetThreshold = 0.01f,
                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                        )
                    },
                    onClick = ::openDensityScaleDialog,
                    holdDownState = showDensityScaleDialog,
                )
            }
        }

        item(key = "appearance_simple_mode") {
            SmallTitle(text = stringResource(R.string.appearance_simple_mode))
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = stringResource(R.string.appearance_simple_mode_enable),
                    summary = stringResource(R.string.appearance_simple_mode_summary),
                    checked = appearance.simpleModeEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(simpleModeEnabled = enabled) }
                    },
                )
                AnimatedVisibility(
                    visible = appearance.simpleModeEnabled,
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                ) {
                    Column {
                        Text(
                            text = stringResource(
                                R.string.appearance_simple_mode_hidden_modules,
                            ),
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                        // 勾选=简洁模式下隐藏该模块入口；只藏入口，不删数据、不停功能。
                        SIMPLE_MODE_MODULE_LABELS.forEach { (module, label) ->
                            SwitchPreference(
                                title = label,
                                checked = module in appearance.simpleModeHiddenModules,
                                onCheckedChange = { hidden ->
                                    update { current ->
                                        current.copy(
                                            simpleModeHiddenModules = if (hidden) {
                                                current.simpleModeHiddenModules + module
                                            } else {
                                                current.simpleModeHiddenModules - module
                                            },
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        item(key = "appearance_launcher_icon") {
            SmallTitle(text = stringResource(R.string.appearance_launcher_icon))
            val backdrop = currentGlassOverlayBackdrop()
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                key(appearance.launcherIconStyle, launcherIconResetKey) {
                    GlassDropdownPreference(
                        title = stringResource(R.string.appearance_launcher_icon),
                        items = listOf(
                            stringResource(R.string.appearance_launcher_icon_character),
                            stringResource(R.string.appearance_launcher_icon_nanan),
                            stringResource(R.string.appearance_launcher_icon_nanan_dark),
                            stringResource(R.string.appearance_launcher_icon_baize_text),
                            stringResource(R.string.appearance_launcher_icon_baize_calligraphy),
                        ),
                        selectedIndex = appearance.launcherIconStyle.ordinal,
                        backdrop = backdrop,
                        onSelectedIndexChange = { index ->
                            AppearanceLauncherIconStyle.entries.getOrNull(index)?.let { style ->
                                val previous = appearance.launcherIconStyle
                                if (style != previous && !launcherIconBusy) {
                                    launcherIconBusy = true
                                    launcherIconFailed = false
                                    // 先切图标、成功才落盘；任一步失败都回滚到旧样式，
                                    // 界面选中项也弹回旧样式，并提示可重试。
                                    val applied = applyLauncherIconStyle(context, style, previous)
                                    if (!applied) {
                                        launcherIconBusy = false
                                        launcherIconFailed = true
                                        launcherIconResetKey++
                                        Toast.makeText(
                                            context,
                                            R.string.appearance_launcher_icon_failed,
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    } else {
                                        coroutineScope.launch {
                                            try {
                                                AppearanceSettingsRepository.update { current ->
                                                    current.copy(launcherIconStyle = style)
                                                }
                                                Toast.makeText(
                                                    context,
                                                    R.string.appearance_launcher_icon_summary,
                                                    Toast.LENGTH_LONG,
                                                ).show()
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                applyLauncherIconStyle(context, previous, style)
                                                launcherIconFailed = true
                                                launcherIconResetKey++
                                                Toast.makeText(
                                                    context,
                                                    R.string.appearance_launcher_icon_failed,
                                                    Toast.LENGTH_LONG,
                                                ).show()
                                            } finally {
                                                launcherIconBusy = false
                                            }
                                        }
                                    }
                                }
                            }
                        },
                    )
                }
                if (launcherIconFailed) {
                    Text(
                        text = stringResource(R.string.appearance_launcher_icon_failed),
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        color = MiuixTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.appearance_launcher_icon_summary),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }

        item(key = "appearance_navigation") {
            SmallTitle(text = stringResource(R.string.appearance_group_navigation))
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = stringResource(R.string.appearance_swipe_dismiss),
                    summary = stringResource(R.string.appearance_swipe_dismiss_summary),
                    checked = appearance.swipeDismissEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(swipeDismissEnabled = enabled) }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.appearance_predictive_back),
                    summary = stringResource(R.string.appearance_predictive_back_summary),
                    checked = appearance.predictiveBackEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(predictiveBackEnabled = enabled) }
                    },
                )
            }
        }
    }
}

@Composable
private fun PercentInputDialog(
    show: Boolean,
    title: String,
    summary: String,
    textState: TextFieldState,
    currentPercent: () -> Float,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit,
) {
    GlassDialog(
        show = show,
        backdrop = currentGlassOverlayBackdrop(),
        title = title,
        summary = summary,
        onDismissRequest = onDismiss,
    ) {
        GlassTextField(
            state = textState,
            modifier = Modifier.fillMaxWidth(),
            inputTransformation = DigitsOnlyTransformation.maxLengthReject(3),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            trailingIcon = {
                Text(
                    text = "%",
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            },
        )
        Spacer(Modifier.height(12.dp))
        DialogActions(
            confirmText = stringResource(R.string.action_confirm),
            onCancel = onDismiss,
            onConfirm = {
                val percent = textState.text.toString().toIntOrNull()?.toFloat() ?: currentPercent()
                onConfirm(percent)
            },
        )
    }
}

@Composable
private fun ThemeModePreview(
    title: String,
    appearance: AppearanceSettings,
    dark: Boolean,
    wide: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MiuixTheme.colorScheme.primary
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) primaryColor else primaryColor.copy(alpha = 0f),
        animationSpec = tween(durationMillis = 180),
        label = "themePreviewBorder",
    )
    val labelColor by animateColorAsState(
        targetValue = if (isSelected) primaryColor else MiuixTheme.colorScheme.onSurfaceSecondary,
        animationSpec = tween(durationMillis = 180),
        label = "themePreviewLabel",
    )
    Card(
        modifier = modifier.semantics(mergeDescendants = true) {
            role = Role.RadioButton
            selected = isSelected
        },
        cornerRadius = 26.dp,
        insideMargin = PaddingValues(vertical = 6.dp),
        colors = CardDefaults.defaultColors(color = Color.Transparent),
        onClick = onClick,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .squircleBorder(
                    width = 3.dp,
                    color = borderColor,
                    cornerRadius = 26.dp,
                )
                .padding(6.dp),
        ) {
            val monetColors = if (appearance.monetEnabled || appearance.hasCustomAccentSeed) {
                rememberAppearanceThemeColors(appearance = appearance, isDark = dark)
            } else {
                null
            }
            ThemeModeIllustration(
                dark = dark,
                wide = wide,
                monetColors = monetColors,
            )
        }
        Text(
            text = title,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            color = labelColor,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ThemeModeIllustration(
    dark: Boolean,
    wide: Boolean,
    monetColors: Colors?,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(if (wide) 2f else 1f)
            .squircleClip(20.dp),
    ) {
        if (monetColors != null) {
            drawRect(color = monetColors.background)
        } else {
            drawRect(brush = Brush.verticalGradient(DEFAULT_ILLUSTRATION_GRADIENT))
        }
        val illustrationWidth = size.width * if (wide) 0.7f else 1f
        val start = (size.width - illustrationWidth) / 2f
        val unitX = illustrationWidth / 680f
        val unitY = size.height / 680f
        val cornerUnit = minOf(unitX, unitY)
        val defaultPanelColor = if (dark) Color.Black.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.2f)
        val defaultLineColor = if (dark) Color.White.copy(alpha = 0.35f) else Color(0xFF285ABC).copy(alpha = 0.6f)
        for (index in 0..1) {
            val top = 148f + 208f * index
            val containerColor = when {
                monetColors == null -> defaultPanelColor
                index == 0 -> monetColors.secondaryContainerVariant
                else -> monetColors.surfaceContainer
            }
            val contentColor = when {
                monetColors == null -> defaultLineColor
                index == 0 -> monetColors.onSecondaryContainerVariant
                else -> monetColors.onSurfaceContainer
            }
            drawRoundRect(
                color = containerColor,
                topLeft = Offset(start + 48f * unitX, top * unitY),
                size = Size(584f * unitX, 176f * unitY),
                cornerRadius = CornerRadius(44f * cornerUnit),
            )
            for ((offset, width) in listOf(52f to 460f, 100f to 312f)) {
                drawRoundRect(
                    color = contentColor,
                    topLeft = Offset(start + 112f * unitX, (top + offset) * unitY),
                    size = Size(width * unitX, 24f * unitY),
                    cornerRadius = CornerRadius(12f * cornerUnit),
                )
            }
        }
    }
}

private val DigitsOnlyTransformation = InputTransformation {
    if (!asCharSequence().all { it.isDigit() }) revertAllChanges()
}

private fun formatPercent(value: Float): String = "${value.roundToInt()}%"

private fun parseAppearanceColor(raw: String): Int? {
    val value = raw.trim().removePrefix("#")
    if (value.length != 6 && value.length != 8) return null
    if (!value.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
    return value.toLongOrNull(16)?.let { parsed ->
        (if (value.length == 6) parsed or 0xFF000000 else parsed).toInt()
    }
}
