package io.github.mangi.eta.ui.pet

import android.widget.Toast
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.runtime.key
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.GlassCard
import io.github.mangi.eta.ui.components.ScaffoldPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Uses the bundled pet-theme skill to build and validate an importable archive. */
internal const val PET_MAKE_WITH_AI_PROMPT =
    "请使用 pet-theme 技能帮我制作一只白泽宠物。先根据我接下来描述的形象或提供的 GIF、表情包确认素材，" +
        "制作包含 pack.json 和 PNG/WebP 动画图集的宠物包，优先采用兼容 dsh-Go schema 1 的格式。" +
        "至少提供 idle 待机、thinking 思考、working 工作、attention 完成、error 失败、sleeping 休眠和点击互动动作，" +
        "为各帧设置合适的时长并保留透明背景。制作后调用技能中的校验工具检查包结构、图片、状态引用和大小限制，" +
        "用 present_file 发送最终 ZIP，说明宠物名称、动作和素材来源。我会在宠物设置中直接导入。"

/**
 * 宠物设置页：网格选择（内置 + 已导入 + 不显示 + 导入）、
 * 让 AI 做一只、创意工坊（本地已导入列表）、大小、安静模式。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PetSettingsScreen(
    onBack: () -> Unit,
    onMakePetWithAi: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val shareTitle = stringResource(R.string.pet_port_share)
    val scope = rememberCoroutineScope()
    val store = remember { PetPackStore(context) }
    val baize = remember(store) { store.get(PET_ID_BAIZE) }
    var importedPets by remember { mutableStateOf(store.list()) }
    var deleteTarget by remember { mutableStateOf<ImportedPet?>(null) }
    var workshopExpanded by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var previewExpanded by remember { mutableStateOf(true) }
    var previewRevision by remember { mutableStateOf(0) }
    var previewMood by remember { mutableStateOf(PetMood.Idle) }
    var previewAnimation by remember { mutableStateOf<String?>(null) }
    var exportTarget by remember { mutableStateOf<ImportedPet?>(null) }
    var sharing by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val target = exportTarget
        exportTarget = null
        if (uri != null && target != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { store.exportZip(target.id, it) }
                        ?: error("Unable to create the destination file")
                }
            }
            result.onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }
        }
    }

    fun share(pet: ImportedPet) {
        if (sharing) return
        sharing = true
        scope.launch {
            try {
                val output = withContext(Dispatchers.IO) {
                    val directory = File(context.cacheDir, "pet_shares").apply { mkdirs() }
                    directory.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000 }?.forEach { it.delete() }
                    File(directory, "pet-${pet.id.removePrefix(PetPackStore.IMPORTED_PREFIX)}.zip").also { file ->
                        file.outputStream().use { store.exportZip(pet.id, it) }
                    }
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", output)
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, shareTitle))
            } catch (failure: Exception) {
                Toast.makeText(context, failure.message, Toast.LENGTH_LONG).show()
            } finally { sharing = false }
        }
    }

    LaunchedEffect(Unit) { PetPrefs.init(context) }
    val settings = PetPrefs.settings

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null || importing) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: throw PetImportException("打不开这个文件")
                    input.use { store.importZip(it) }
                }
            }
            importing = false
            result.onSuccess { pet ->
                importedPets = store.list()
                PetPrefs.update(context) { it.copy(selectedId = pet.id) }
                Toast.makeText(
                    context,
                    resources.getString(R.string.pet_import_success, pet.name),
                    Toast.LENGTH_LONG,
                ).show()
            }.onFailure { error ->
                Toast.makeText(
                    context,
                    resources.getString(
                        R.string.pet_import_failed,
                        error.message ?: error.javaClass.simpleName,
                    ),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    fun select(petId: String) {
        PetPrefs.update(context) { it.copy(selectedId = petId) }
        previewMood = PetMood.Idle
        previewAnimation = null
    }
    val selectedImported = importedPets.firstOrNull { it.id == settings.selectedId }
    val selectedPack = if (settings.selectedId == PET_ID_BAIZE) baize else selectedImported
    val previewActions = selectedPack?.animations?.values?.toList().orEmpty()
    LaunchedEffect(settings.selectedId) {
        previewMood = PetMood.Idle
        previewAnimation = null
    }

    ScaffoldPage(title = stringResource(R.string.pet_title), onBack = onBack) {
        item(key = "pet_grid") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val cells = buildList<PetCell> {
                        BUILTIN_PET_IDS.forEach { add(PetCell.Builtin(it)) }
                        importedPets.forEach { add(PetCell.Imported(it)) }
                        add(PetCell.None)
                        add(PetCell.Import)
                    }
                    cells.chunked(3).forEach { rowCells ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            rowCells.forEach { cell ->
                                Box(modifier = Modifier.weight(1f)) {
                                    when (cell) {
                                        is PetCell.Builtin -> PetGridCell(
                                            name = stringResource(builtinPetNameRes(cell.petId)),
                                            selected = settings.selectedId == cell.petId,
                                            onClick = { select(cell.petId) },
                                        ) {
                                            PetFigure(
                                                petId = cell.petId,
                                                mood = PetMood.Idle,
                                                imported = baize.takeIf { cell.petId == PET_ID_BAIZE },
                                                playing = settings.selectedId == cell.petId,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f)
                                                    .padding(10.dp),
                                            )
                                        }
                                        is PetCell.Imported -> PetGridCell(
                                            name = cell.pet.name,
                                            selected = settings.selectedId == cell.pet.id,
                                            onClick = { select(cell.pet.id) },
                                            onLongClick = { deleteTarget = cell.pet },
                                        ) {
                                            PetFigure(
                                                petId = cell.pet.id,
                                                mood = PetMood.Idle,
                                                imported = cell.pet,
                                                playing = settings.selectedId == cell.pet.id,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f)
                                                    .padding(10.dp),
                                            )
                                        }
                                        PetCell.None -> PetGridCell(
                                            name = stringResource(R.string.pet_none),
                                            selected = settings.selectedId == PET_ID_NONE,
                                            onClick = { select(PET_ID_NONE) },
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f),
                                            )
                                        }
                                        PetCell.Import -> PetGridCell(
                                            name = stringResource(
                                                if (importing) {
                                                    R.string.pet_importing
                                                } else {
                                                    R.string.pet_import
                                                },
                                            ),
                                            selected = false,
                                            onClick = {
                                                if (!importing) {
                                                    importLauncher.launch(
                                                        arrayOf(
                                                            "application/zip",
                                                            "application/x-zip-compressed",
                                                            "application/octet-stream",
                                                        ),
                                                    )
                                                }
                                            },
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f),
                                            ) {
                                                Text(
                                                    text = "+",
                                                    fontSize = 34.sp,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            repeat(3 - rowCells.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        deleteTarget?.let { pet ->
            item(key = "pet_delete_confirm") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    BasicComponent(
                        title = stringResource(R.string.pet_delete_confirm, pet.name),
                        summary = stringResource(R.string.pet_delete_summary),
                        onClick = {
                            store.delete(pet.id)
                            if (settings.selectedId == pet.id) select(PET_ID_BAILONG)
                            importedPets = store.list()
                            deleteTarget = null
                        },
                    )
                    BasicComponent(
                        title = stringResource(R.string.pet_delete_cancel),
                        onClick = { deleteTarget = null },
                    )
                }
            }
        }

        if (settings.selectedId != PET_ID_NONE) {
            item(key = "pet_preview") {
                GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    ArrowPreference(
                        title = stringResource(R.string.pet_port_preview),
                        summary = stringResource(R.string.pet_port_preview_hint),
                        onClick = { previewExpanded = !previewExpanded },
                    )
                    AnimatedVisibility(previewExpanded) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            key(settings.selectedId, previewMood, previewAnimation, previewRevision) {
                                PetFigure(
                                    settings.selectedId, previewMood,
                                    Modifier.size(if (settings.selectedId == PET_ID_BAIZE) 232.dp else 160.dp),
                                    selectedPack, previewAnimation,
                                )
                            }
                            if (previewActions.isEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                PetMood.entries.forEach { mood ->
                                    Text(
                                        petMoodLabel(mood),
                                        fontSize = 13.sp,
                                        color = if (previewMood == mood && previewAnimation == null) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                                            previewMood = mood
                                            previewAnimation = null
                                            previewRevision++
                                        }.background(MiuixTheme.colorScheme.surfaceContainer).padding(10.dp),
                                    )
                                }
                            }
                        }
                    }
                    val credits = selectedPack?.let { listOfNotNull(it.author, it.license, it.source).filter(String::isNotBlank) }.orEmpty()
                    if (credits.isNotEmpty()) {
                        Text(credits.joinToString(" · "), fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                    selectedImported?.let { pet ->
                        BasicComponent(title = stringResource(R.string.pet_port_export), onClick = {
                            exportTarget = pet
                            exportLauncher.launch("${pet.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(50)}.zip")
                        })
                        BasicComponent(title = stringResource(R.string.pet_port_share), onClick = { share(pet) })
                    }
                }
            }
            if (previewExpanded && selectedPack != null) {
                previewActions.chunked(3).forEachIndexed { index, actions ->
                    item(key = "pet_actions:${selectedPack.id}:$index") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (action in actions) {
                                val selected = action.name == (previewAnimation ?: selectedPack.animationFor(previewMood)?.name)
                                Column(
                                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                        .background(MiuixTheme.colorScheme.surfaceContainer)
                                        .clickable { previewAnimation = action.name; previewRevision++ }
                                        .padding(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    PetFigure(
                                        petId = selectedPack.id, mood = PetMood.Idle, imported = selectedPack,
                                        animationName = action.name, playing = selected,
                                        playbackRevision = if (selected) previewRevision.toLong() else 0L,
                                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                    )
                                    Text(
                                        text = petActionLabel(action.name), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                        fontSize = 13.sp, textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        text = stringResource(R.string.pet_port_frame_count, action.frames.size),
                                        fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    )
                                }
                            }
                            repeat(3 - actions.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }

        item(key = "pet_import_hint") {
            Text(
                text = stringResource(R.string.pet_port_import_hint),
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        item(key = "pet_bailong_credit") {
            Text(
                text = stringResource(R.string.pet_bailong_credit),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        item(key = "pet_make_with_ai") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                ArrowPreference(
                    title = stringResource(R.string.pet_make_with_ai),
                    summary = stringResource(R.string.pet_make_with_ai_summary),
                    onClick = onMakePetWithAi,
                )
            }
        }

        item(key = "pet_workshop") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                ArrowPreference(
                    title = stringResource(R.string.pet_workshop),
                    summary = stringResource(R.string.pet_port_workshop_summary),
                    onClick = { workshopExpanded = !workshopExpanded },
                )
                AnimatedVisibility(visible = workshopExpanded) {
                    Column(modifier = Modifier.padding(bottom = 8.dp)) {
                        Text(
                            text = stringResource(R.string.pet_port_local_library),
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                        PetWorkshopPanel(onInstalled = { pet ->
                            importedPets = store.list()
                            select(pet.id)
                        })
                        if (importedPets.isEmpty()) {
                            Text(
                                text = stringResource(R.string.pet_workshop_empty),
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        } else {
                            importedPets.forEach { pet ->
                                BasicComponent(
                                    title = pet.name,
                                    summary = stringResource(
                                        R.string.pet_workshop_item_summary,
                                        pet.fps,
                                        pet.frames.values.sumOf { it.size },
                                    ),
                                    onClick = { select(pet.id) },
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "pet_size_quiet") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.pet_size),
                            fontSize = 16.sp,
                        )
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .clip(RoundedCornerShape(50))
                                .background(
                                    MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f),
                                )
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            listOf(
                                PetSizeMode.Small to R.string.pet_size_small,
                                PetSizeMode.Standard to R.string.pet_size_standard,
                                PetSizeMode.Large to R.string.pet_size_large,
                                PetSizeMode.Custom to R.string.pet_size_custom,
                            ).forEach { (mode, labelRes) ->
                                val selected = settings.sizeMode == mode
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (selected) {
                                                MiuixTheme.colorScheme.surface
                                            } else {
                                                MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0f)
                                            },
                                        )
                                        .clickable {
                                            PetPrefs.update(context) { it.copy(sizeMode = mode) }
                                        }
                                        .padding(horizontal = 9.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = stringResource(labelRes),
                                        fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                        color = MiuixTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                    AnimatedVisibility(visible = settings.sizeMode == PetSizeMode.Custom) {
                        Column {
                            Spacer(modifier = Modifier.height(8.dp))
                            var draft by remember(settings.customSizeDp) {
                                mutableStateOf(settings.customSizeDp.toFloat())
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Slider(
                                    value = draft,
                                    onValueChange = { draft = it },
                                    modifier = Modifier.weight(1f),
                                    valueRange = PET_MIN_SIZE_DP.toFloat()..PET_MAX_SIZE_DP.toFloat(),
                                    onValueChangeFinished = {
                                        PetPrefs.update(context) {
                                            it.copy(customSizeDp = draft.toInt())
                                        }
                                    },
                                )
                                Text(
                                    text = "${(draft / 84f * 100).toInt()}%",
                                    fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    modifier = Modifier.padding(start = 10.dp),
                                )
                            }
                        }
                    }
                }
                SwitchPreference(
                    title = stringResource(R.string.pet_quiet_mode),
                    summary = stringResource(R.string.pet_quiet_mode_summary),
                    checked = settings.quietMode,
                    onCheckedChange = { quiet ->
                        PetPrefs.update(context) { it.copy(quietMode = quiet) }
                    },
                )
            }
        }
        item(key = "pet_desktop_settings") {
            PetDesktopSettingsPanel()
        }
        item(key = "pet_bottom_spacer") {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

private sealed interface PetCell {
    data class Builtin(val petId: String) : PetCell
    data class Imported(val pet: ImportedPet) : PetCell
    data object None : PetCell
    data object Import : PetCell
}

private fun builtinPetNameRes(petId: String): Int = when (petId) {
    PET_ID_BAILONG -> R.string.pet_builtin_bailong
    PET_ID_BAIZE -> R.string.pet_builtin_baize
    else -> R.string.pet_builtin_bailong
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PetGridCell(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.45f))
                .border(
                    width = if (selected) 2.dp else 0.dp,
                    color = if (selected) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0f)
                    },
                    shape = RoundedCornerShape(20.dp),
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
        ) {
            content()
            // 脚下小台子（照参考图）
            Box(
                modifier = Modifier
                    .padding(bottom = 12.dp)
                    .size(width = 64.dp, height = 8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f)),
            )
        }
        Text(
            text = name,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            color = if (selected) {
                MiuixTheme.colorScheme.primary
            } else {
                MiuixTheme.colorScheme.onSurface
            },
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun petMoodLabel(mood: PetMood): String = stringResource(when (mood.name) {
    "Thinking" -> R.string.pet_port_mood_thinking
    "Tool" -> R.string.pet_port_mood_working
    "Done" -> R.string.pet_port_mood_done
    "Failed" -> R.string.pet_port_mood_failed
    "Tap" -> R.string.pet_port_mood_tap
    "Juggling" -> R.string.pet_port_mood_juggling
    "Sweeping" -> R.string.pet_port_mood_sweeping
    "Notification" -> R.string.pet_port_mood_notification
    "Carrying" -> R.string.pet_port_mood_carrying
    "Sleeping" -> R.string.pet_port_mood_sleeping
    "Waking" -> R.string.pet_port_mood_waking
    "Docked", "DockedLeft", "DockedRight" -> R.string.pet_port_mood_docked
    else -> R.string.pet_port_mood_idle
})

@Composable
private fun petActionLabel(name: String): String {
    val mood = when (name) {
        "idle" -> PetMood.Idle
        "thinking" -> PetMood.Thinking
        "tool", "working" -> PetMood.Tool
        "juggling" -> PetMood.Juggling
        "done", "attention" -> PetMood.Done
        "error", "failed" -> PetMood.Failed
        "tap" -> PetMood.Tap
        "notification" -> PetMood.Notification
        "sweeping" -> PetMood.Sweeping
        "carrying" -> PetMood.Carrying
        "sleep", "sleeping" -> PetMood.Sleeping
        "waking" -> PetMood.Waking
        "docked" -> PetMood.Docked
        else -> null
    }
    if (mood != null) return petMoodLabel(mood)
    val label = when (name) {
        "working2" -> R.string.pet_port_action_working2
        "juggling2" -> R.string.pet_port_action_juggling2
        "cheer2" -> R.string.pet_port_action_cheer
        "walk" -> R.string.pet_port_action_walk
        "gaze" -> R.string.pet_port_action_gaze
        "blink" -> R.string.pet_port_action_blink
        "stretch" -> R.string.pet_port_action_stretch
        "praise" -> R.string.pet_port_action_praise
        "tickle" -> R.string.pet_port_action_tickle
        "tickle2" -> R.string.pet_port_action_tickle2
        "annoyed" -> R.string.pet_port_action_annoyed
        "drag" -> R.string.pet_port_action_drag
        "flower" -> R.string.pet_port_action_flower
        "smile" -> R.string.pet_port_action_smile
        "yawn" -> R.string.pet_port_action_yawn
        "butterfly" -> R.string.pet_port_action_butterfly
        "hair" -> R.string.pet_port_action_hair
        else -> return name
    }
    return stringResource(label)
}
