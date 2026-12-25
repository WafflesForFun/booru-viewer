package dev.booru.viewer.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.core.net.toUri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
import dev.booru.viewer.BuildConfig
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.booru.viewer.data.Settings
import dev.booru.viewer.domain.ApiType
import dev.booru.viewer.domain.BooruSource
import dev.booru.viewer.domain.Quality
import dev.booru.viewer.domain.credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
fun SettingsScreen(settings: Settings, update: ((Settings) -> Settings) -> Unit) {
    var confirmAge by remember { mutableStateOf(false) }
    // The whole width scrolls; the content stays a readable column in the middle of it.
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Show NSFW content", style = MaterialTheme.typography.titleMedium)
                Text("Off: only the safest rating is requested and shown.")
            }
            Switch(settings.nsfwEnabled, { on ->
                if (on) confirmAge = true else update { it.copy(nsfwEnabled = false) }
            })
        }

        Heading("Quality")
        Choices(Quality.entries, settings.quality, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { q ->
            update { it.copy(quality = q) }
        }
        Text("Low: previews. Medium: samples. Highest: originals (very large files use samples in the grid).")

        Heading("Source")
        for (source in settings.sources) {
            val available = settings.nsfwEnabled || !source.nsfwOnly
            val select = { update { it.copy(sourceId = source.id) } }
            Row(
                Modifier.fillMaxWidth().clickable(enabled = available, onClick = select),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(source.id == settings.source.id, select, enabled = available)
                Column(Modifier.weight(1f)) {
                    Text(source.name)
                    Text(
                        if (available) "${source.type.name.lowercase()} · ${source.base(settings.nsfwEnabled)}"
                        else "Adult site. Turn on NSFW to use it.",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                if (source in settings.customSources) {
                    TextButton({ update { it.copy(customSources = it.customSources - source) } }) { Text("Remove") }
                }
            }
            if (source.requiresAuth && available) {
                CredentialFields(source) { params -> update { it.withParams(source.id, params) } }
            }
        }
        val selected = settings.source
        if (!selected.requiresAuth) {
            KeyField(selected) { params -> update { it.withParams(selected.id, params) } }
        }
        AddSource { source -> update { it.copy(customSources = it.customSources + source, sourceId = source.id) } }

        Heading("Cache limits")
        Text("Images in memory (MB, applies after restart)")
        Choices(listOf(48, 96, 192), settings.memoryCacheMb, Int::toString) { v -> update { it.copy(memoryCacheMb = v) } }
        Text("Thumbnails on disk (MB, applies after restart)")
        Choices(listOf(128, 256, 512), settings.diskCacheMb, Int::toString) { v -> update { it.copy(diskCacheMb = v) } }
        Text("Viewer files on disk (MB)")
        Choices(listOf(256, 512, 1024), settings.originalsCacheMb, Int::toString) { v ->
            update { it.copy(originalsCacheMb = v) }
        }
        About()
    }
    }
    if (confirmAge) {
        AlertDialog(
            onDismissRequest = { confirmAge = false },
            title = { Text("Show adult content?") },
            text = { Text("Sites will return sensitive and explicit posts. Confirm that you are 18 or older.") },
            confirmButton = {
                TextButton({ confirmAge = false; update { it.copy(nsfwEnabled = true) } }) { Text("I am 18 or older") }
            },
            dismissButton = { TextButton({ confirmAge = false }) { Text("Cancel") } },
        )
    }
}

private const val SUPPORT_URL = "https://ko-fi.com/wafflesforfun"

@Composable
private fun About() {
    val context = LocalContext.current
    Heading("About / Support")
    Text("Booru Viewer ${BuildConfig.VERSION_NAME}")
    OutlinedButton({
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, SUPPORT_URL.toUri()))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "No browser found. Visit $SUPPORT_URL", Toast.LENGTH_LONG).show()
        }
    }) { Text("Support on Ko-fi") }
}

/** Custom sites carry their parameters; presets keep them in a separate map. */
private fun Settings.withParams(id: String, params: String): Settings =
    if (customSources.any { it.id == id }) {
        copy(customSources = customSources.map { if (it.id == id) it.copy(extraParams = params) else it })
    } else {
        copy(sourceParams = sourceParams + (id to params))
    }

@Composable
private fun CredentialFields(source: BooruSource, onSave: (String) -> Unit) {
    var key by rememberSaveable(source.id, source.extraParams) { mutableStateOf(source.param("api_key")) }
    var user by rememberSaveable(source.id, source.extraParams) { mutableStateOf(source.param("user_id")) }
    Column(Modifier.fillMaxWidth().padding(start = 48.dp, bottom = 8.dp)) {
        if (source.isMissingCredentials) {
            val site = (source.webUrl ?: source.baseUrl).removePrefix("https://").trimEnd('/')
            Text(
                "Requires sign-in: enter your API key and user ID from your account options on $site.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        OutlinedTextField(
            key, { key = it }, label = { Text("${source.name} API key") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            user, { user = it }, label = { Text("${source.name} user ID") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        val params = credentials(key, user)
        if (params != source.extraParams) TextButton({ onSave(params) }) { Text("Save ${source.name} sign-in") }
    }
}

@Composable
private fun Heading(text: String) {
    HorizontalDivider(Modifier.padding(vertical = 12.dp))
    Text(text, style = MaterialTheme.typography.titleMedium)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in options) FilterChip(option == selected, { onSelect(option) }, { Text(label(option)) })
    }
}

@Composable
private fun KeyField(source: BooruSource, onSave: (String) -> Unit) {
    var params by rememberSaveable(source.id) { mutableStateOf(source.extraParams) }
    OutlinedTextField(
        params, { params = it },
        label = { Text("API parameters for ${source.name}") },
        placeholder = { Text("api_key=…&user_id=…") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    if (params != source.extraParams) TextButton({ onSave(params.trim()) }) { Text("Save parameters") }
}

@Composable
private fun AddSource(onAdd: (BooruSource) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(ApiType.DANBOORU) }
    Heading("Add a site")
    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(url, { url = it }, label = { Text("Site address (https://…)") }, singleLine = true,
        modifier = Modifier.fillMaxWidth())
    Text("API style")
    Choices(ApiType.entries, type, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { type = it }
    val parsed = url.trim().let { if ("://" in it) it else "https://$it" }.toHttpUrlOrNull()
    val valid = name.isNotBlank() && url.isNotBlank() && parsed != null && parsed.isHttps && '.' in parsed.host
    Button(
        onClick = {
            onAdd(BooruSource("custom-${System.currentTimeMillis()}", name.trim(), type, parsed.toString()))
            name = ""
            url = ""
        },
        enabled = valid,
    ) { Text("Add site") }
}
