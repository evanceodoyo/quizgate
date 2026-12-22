package dev.lockfeed.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.lockfeed.app.AppContainer
import dev.lockfeed.app.data.ChangeOutcome
import dev.lockfeed.app.data.DeckEntity
import dev.lockfeed.app.data.DeckImporter
import dev.lockfeed.app.data.DeckJson
import dev.lockfeed.app.data.Settings
import dev.lockfeed.app.quiz.QuizEngine
import dev.lockfeed.app.quiz.QuizSettings
import dev.lockfeed.app.ui.common.SectionCard
import dev.lockfeed.app.ui.common.SwitchRow
import dev.lockfeed.app.ui.common.containerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<Settings?> = c.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val importedDecks: StateFlow<List<DeckEntity>> = c.db.decks().observeImported()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun save(new: QuizSettings) = c.rules.updateQuizSettings(new)
    suspend fun setProtection(on: Boolean) = c.rules.setProtection(on)
    suspend fun deleteDeck(id: String) = c.rules.deleteDeck(id)

    suspend fun requestImport(read: () -> ByteArray?): ChangeOutcome {
        val bytes = withContext(Dispatchers.IO) { runCatching(read).getOrNull() }
            ?: return ChangeOutcome.Refused("The file could not be read.")
        if (bytes.size >= DeckImporter.MAX_BYTES) return ChangeOutcome.Refused("The file is larger than 5 MB.")
        return c.rules.requestImport(bytes)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onOutcome: (ChangeOutcome) -> Unit, modifier: Modifier = Modifier) {
    val vm = containerViewModel { SettingsViewModel(it) }
    val settings = vm.settings.collectAsStateWithLifecycle().value ?: return
    val decks by vm.importedDecks.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var draft by remember { mutableStateOf(settings.quiz) }
    LaunchedEffect(settings.quiz) { draft = settings.quiz }
    var deckToDelete by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            onOutcome(vm.requestImport {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    // Read at most a byte past the limit, so huge files are refused without loading them.
                    val buf = input.readNBytesCompat(DeckImporter.MAX_BYTES + 1)
                    buf
                }
            })
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionCard {
            SwitchRow(
                title = "Protection",
                subtitle = if (settings.protectionOn) "Turning it off needs a passed quiz" else "Locked apps open freely",
                checked = settings.protectionOn,
                onCheckedChange = { on -> scope.launch { onOutcome(vm.setProtection(on)) } },
            )
        }

        SectionCard {
            Heading("Quiz")
            Label("Questions per quiz")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuizEngine.QUESTION_COUNTS.forEach { n ->
                    Chip("$n", draft.questionCount == n) {
                        draft = QuizEngine.normalize(draft.copy(questionCount = n, passMark = draft.passMark))
                    }
                }
            }
            Label("Correct answers to pass")
            Row(verticalAlignment = Alignment.CenterVertically) {
                val range = QuizEngine.passMarkRange(draft.questionCount)
                FilledTonalIconButton(
                    onClick = { draft = draft.copy(passMark = draft.passMark - 1) },
                    enabled = draft.passMark > range.first,
                    modifier = Modifier.size(48.dp).semantics { contentDescription = "Lower pass mark" },
                ) { Text("−") }
                Text(
                    "${draft.passMark} of ${draft.questionCount}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                FilledTonalIconButton(
                    onClick = { draft = draft.copy(passMark = draft.passMark + 1) },
                    enabled = draft.passMark < range.last,
                    modifier = Modifier.size(48.dp).semantics { contentDescription = "Raise pass mark" },
                ) { Text("+") }
            }
            Label("Unlock length")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuizEngine.UNLOCK_MINUTES.forEach { m -> Chip("$m min", draft.unlockMinutes == m) { draft = draft.copy(unlockMinutes = m) } }
            }
            Label("Cooldown after a failed quiz")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuizEngine.COOLDOWN_MINUTES.forEach { m ->
                    Chip(if (m == 0) "None" else "$m min", draft.cooldownMinutes == m) { draft = draft.copy(cooldownMinutes = m) }
                }
            }
            Label("Difficulties")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1 to "Easy", 2 to "Medium", 3 to "Hard").forEach { (d, name) ->
                    Chip(name, d in draft.difficulties) {
                        val next = if (d in draft.difficulties) draft.difficulties - d else draft.difficulties + d
                        if (next.isNotEmpty()) draft = draft.copy(difficulties = next)
                    }
                }
            }
            val changed = QuizEngine.normalize(draft) != settings.quiz
            val looser = QuizEngine.needsQuiz(settings.quiz, QuizEngine.normalize(draft))
            if (changed) {
                Text(
                    if (looser) "These changes make quizzes easier, so saving needs a passed quiz."
                    else "These changes make the rules stricter and apply at once.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(
                    onClick = { scope.launch { onOutcome(vm.save(draft)) } },
                    enabled = changed,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(if (looser) "Save with a quiz" else "Save") }
                if (changed) {
                    TextButton(onClick = { draft = settings.quiz }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Reset") }
                }
            }
        }

        SectionCard {
            Heading("Decks")
            Text(
                "Add your own questions from a JSON file in the deck format. Importing needs a passed quiz. " +
                    "The AI prompt lets you write a deck with any assistant, while LockFeed stays offline.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(
                    onClick = { picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Import deck") }
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        cm.setPrimaryClip(ClipData.newPlainText("LockFeed AI prompt", DeckJson.aiPrompt()))
                        Toast.makeText(context, "AI prompt copied", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Copy AI prompt") }
            }
            if (decks.isNotEmpty()) {
                Label("Imported decks")
                decks.forEach { deck ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(deck.id, modifier = Modifier.weight(1f))
                        TextButton(onClick = { deckToDelete = deck.id }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Delete")
                        }
                    }
                }
            }
        }

        Heading("Permissions")
        PermissionPanel()
    }

    deckToDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { deckToDelete = null },
            title = { Text("Delete $id?") },
            text = { Text("Its questions and your stats for them are deleted. An empty category is removed.") },
            confirmButton = {
                TextButton(onClick = {
                    deckToDelete = null
                    scope.launch { onOutcome(vm.deleteDeck(id)) }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deckToDelete = null }) { Text("Cancel") } },
        )
    }
}

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    var total = 0
    while (total < max) {
        val n = read(buf, 0, minOf(buf.size, max - total))
        if (n < 0) break
        out.write(buf, 0, n)
        total += n
    }
    return out.toByteArray()
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(text) }, modifier = Modifier.heightIn(min = 48.dp))
}
