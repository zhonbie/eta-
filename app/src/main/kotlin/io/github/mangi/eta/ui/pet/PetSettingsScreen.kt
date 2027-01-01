package io.github.mangi.eta.ui.pet

import android.widget.Toast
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

/** 让 AI 做宠物时预填到对话输入框的提示词（格式说明与 docs/design/pets.md 一致）。 */
internal const val PET_MAKE_WITH_AI_PROMPT =
    "帮我做一只白泽对话宠物，输出一个可导入的宠物包 zip。要求：\n" +
        "1. 先问我想做什么形象（或按我接下来发的 GIF / 表情包 / 主题来做）；\n" +
        "2. zip 根目录放 pack.json 和序列帧 PNG（透明底，建议 256x256）；\n" +
        "3. pack.json 格式：{\"name\":\"宠物名\",\"fps\":8,\"frames\":{" +
        "\"idle\":[\"idle_0.png\",\"idle_1.png\"],\"thinking\":[...],\"tool\":[...]," +
        "\"done\":[...],\"failed\":[...],\"tap\":[...]}}，只有 idle 是必填，其余状态没有就回退到 idle；\n" +
        "4. 每个状态 2~8 帧循环播放，fps 在 1~30 之间，整个 zip 不超过 10MB；\n" +
        "5. 做好后把 zip 文件发给我，我在 设置→内置功能→宠物→导入 里选它就能用。"

/**
 * 宠物设置页：网格选择（内置自绘 + 已导入 + 不显示 + 导入）、
 * 让 AI 做一只、创意工坊（本地已导入列表）、大小、安静模式。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PetSettingsScreen(
    onBack: () -> Unit,
    onMakePetWithAi: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { PetPackStore(context) }
    var importedPets by remember { mutableStateOf(store.list()) }
    var deleteTarget by remember { mutableStateOf<ImportedPet?>(null) }
    var workshopExpanded by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }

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
                    context.getString(R.string.pet_import_success, pet.name),
                    Toast.LENGTH_LONG,
                ).show()
            }.onFailure { error ->
                Toast.makeText(
                    context,
                    context.getString(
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

        item(key = "pet_import_hint") {
            Text(
                text = stringResource(R.string.pet_import_hint),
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
                    summary = stringResource(R.string.pet_workshop_summary),
                    onClick = { workshopExpanded = !workshopExpanded },
                )
                AnimatedVisibility(visible = workshopExpanded) {
                    Column(modifier = Modifier.padding(bottom = 8.dp)) {
                        Text(
                            text = stringResource(R.string.pet_workshop_hint),
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.pet_size),
                            fontSize = 16.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            modifier = Modifier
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
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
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
                                    text = "${draft.toInt()}dp",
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
    PET_ID_MOTUAN -> R.string.pet_builtin_motuan
    else -> R.string.pet_builtin_nanan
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
