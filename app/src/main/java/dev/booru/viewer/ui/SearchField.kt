package dev.booru.viewer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.booru.viewer.domain.ActiveWord
import dev.booru.viewer.domain.TagSuggestion
import dev.booru.viewer.domain.activeWord
import dev.booru.viewer.domain.insertTag
import kotlinx.coroutines.delay

/** Wide screens keep forms and lists readable instead of stretching them edge to edge. */
val MAX_CONTENT_WIDTH = 600.dp

private const val DEBOUNCE_MILLIS = 250L

class SearchState(
    val value: TextFieldValue,
    val word: ActiveWord?,
    val suggestions: List<TagSuggestion>,
)

/**
 * Text and suggestions for one search box. [lookup] is null where there is nothing to suggest.
 * A new keystroke restarts the effect, which cancels the request still in flight.
 */
class SearchController(
    private val set: (TextFieldValue) -> Unit,
    val state: SearchState,
    val dismiss: () -> Unit,
) {
    fun edit(value: TextFieldValue) = set(value)

    fun pick(tag: String) {
        val word = state.word ?: return
        val (text, cursor) = insertTag(state.value.text, word, tag)
        set(TextFieldValue(text, TextRange(cursor)))
    }
}

@Composable
fun rememberSearchController(
    initial: String,
    sourceKey: Any,
    lookup: (suspend (String) -> List<TagSuggestion>)?,
): SearchController {
    var value by rememberSaveable(initial, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
    }
    // The text that was submitted or dismissed; no suggestions until it changes.
    var closedFor by rememberSaveable(initial) { mutableStateOf<String?>(initial) }
    var found by remember { mutableStateOf<Pair<String, List<TagSuggestion>>?>(null) }
    val word = if (value.text == closedFor) null else activeWord(value.text, value.selection.end)
    val prefix = word?.prefix
    LaunchedEffect(prefix, sourceKey) {
        found = null
        if (prefix == null || lookup == null) return@LaunchedEffect
        delay(DEBOUNCE_MILLIS)
        found = prefix to lookup(prefix)
    }
    val suggestions = found?.takeIf { it.first == prefix }?.second.orEmpty()
    return SearchController(
        set = { value = it },
        state = SearchState(value, word, suggestions),
        dismiss = { closedFor = value.text },
    )
}

@Composable
fun SearchField(controller: SearchController, hint: String, onSearch: (String) -> Unit, onFocus: (Boolean) -> Unit) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun submit() {
        keyboard?.hide()
        controller.dismiss()
        onSearch(controller.state.value.text)
    }
    OutlinedTextField(
        value = controller.state.value,
        onValueChange = controller::edit,
        placeholder = { Text(hint) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); submit() }),
        modifier = Modifier.widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth().padding(8.dp)
            .onFocusChanged { onFocus(it.isFocused) }
            .onPreviewKeyEvent {
                // Physical Enter. Focus stays: clearing it in keyboard mode hands it straight back
                // to this field, which reopens the on-screen keyboard.
                if (it.key != Key.Enter && it.key != Key.NumPadEnter) return@onPreviewKeyEvent false
                if (it.type == KeyEventType.KeyUp) submit()
                true
            },
    )
}

/** Drawn over the grid, so the grid is not laid out again while typing. */
@Composable
fun Suggestions(controller: SearchController, modifier: Modifier = Modifier) {
    val suggestions = controller.state.suggestions
    if (suggestions.isEmpty()) return
    BackHandler { controller.dismiss() }
    Surface(
        modifier.widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth().padding(horizontal = 8.dp),
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
    ) {
        LazyColumn(Modifier.heightIn(max = 320.dp)) {
            items(suggestions, key = { it.name }) { tag ->
                Row(
                    Modifier.fillMaxWidth().clickable { controller.pick(tag.name) }.padding(16.dp, 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(tag.name, Modifier.weight(1f))
                    Text(compact(tag.count), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

private fun compact(count: Long) = when {
    count >= 1_000_000 -> "%.1fM".format(count / 1_000_000.0)
    count >= 1_000 -> "${count / 1_000}k"
    else -> count.toString()
}
