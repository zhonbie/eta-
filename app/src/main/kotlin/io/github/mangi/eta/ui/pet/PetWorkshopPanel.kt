package io.github.mangi.eta.ui.pet

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun PetWorkshopPanel(onInstalled: (ImportedPet) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember { context.getSharedPreferences("pet_workshop", Context.MODE_PRIVATE) }
    var origin by remember { mutableStateOf(preferences.getString("origin", "").orEmpty()) }
    var connectedOrigin by remember { mutableStateOf("") }
    var client by remember { mutableStateOf<PetWorkshopClient?>(null) }
    var entries by remember { mutableStateOf(emptyList<PetWorkshopEntry>()) }
    var query by remember { mutableStateOf("") }
    var page by remember(query, entries) { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    val language = LocalConfiguration.current.locales[0].toLanguageTag()

    fun load() {
        if (loading || installing != null) return
        if (origin.isBlank()) {
            preferences.edit().remove("origin").apply()
            client = null
            entries = emptyList()
            connectedOrigin = ""
            error = null
            return
        }
        loading = true
        error = null
        scope.launch {
            try {
                val nextClient = PetWorkshopClient(origin, language)
                val nextEntries = nextClient.catalog()
                client = nextClient
                connectedOrigin = nextClient.origin
                origin = nextClient.origin
                entries = nextEntries
                preferences.edit().putString("origin", nextClient.origin).apply()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: failure.javaClass.simpleName
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { if (origin.isNotBlank()) load() }

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.pet_port_workshop_hint), fontSize = 13.sp)
        PetInputField(origin, { origin = it }, stringResource(R.string.pet_port_workshop_address))
        BasicComponent(
            title = stringResource(if (loading) R.string.pet_port_loading else R.string.pet_port_connect_refresh),
            onClick = { load() },
        )
        error?.let { Text(it, fontSize = 13.sp) }
        if (entries.isNotEmpty()) {
            PetInputField(query, { query = it }, stringResource(R.string.pet_port_workshop_search))
        }
        val filtered = entries.filter { entry ->
            listOf(entry.title, entry.author, entry.category, entry.description).any { it.contains(query.trim(), ignoreCase = true) }
        }
        filtered.drop(page * 20).take(20).forEach { entry ->
            val currentClient = client
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                val bitmap by produceState<android.graphics.Bitmap?>(null, currentClient, entry.preview) {
                    value = try { currentClient?.preview(entry) } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) { null }
                }
                Box(modifier = Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(64.dp)) }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(entry.title, fontSize = 16.sp)
                    Text("${entry.author} · ${entry.version} · ${entry.license}", fontSize = 12.sp)
                }
            }
            BasicComponent(
                title = if (installing == entry.id) {
                    stringResource(R.string.pet_port_download_progress, (progress * 100).toInt())
                } else stringResource(R.string.pet_port_install),
                summary = entry.description.ifBlank { "${entry.size / 1024} KB" },
                onClick = {
                    if (installing == null && !loading && currentClient != null && connectedOrigin == origin.trimEnd('/')) {
                        installing = entry.id
                        progress = 0f
                        error = null
                        scope.launch {
                            try {
                                val pet = currentClient.install(context, entry) { fraction ->
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { progress = fraction }
                                }
                                onInstalled(pet)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                error = failure.message ?: failure.javaClass.simpleName
                            } finally { installing = null }
                        }
                    }
                },
            )
        }
        if (page > 0) BasicComponent(title = stringResource(R.string.pet_port_previous_page), onClick = { page-- })
        if ((page + 1) * 20 < filtered.size) BasicComponent(title = stringResource(R.string.pet_port_next_page), onClick = { page++ })
        if (connectedOrigin.isNotBlank() && filtered.isEmpty() && !loading) {
            Text(stringResource(R.string.pet_port_workshop_no_results), fontSize = 13.sp)
        }
    }
}

@Composable
internal fun PetInputField(value: String, onChange: (String) -> Unit, hint: String) {
    val color = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.onSurface
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(color = color, fontSize = 14.sp),
        modifier = Modifier.fillMaxWidth()
            .background(top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.surfaceContainer, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 14.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(hint, fontSize = 14.sp, color = color.copy(alpha = 0.55f))
                inner()
            }
        },
    )
}
