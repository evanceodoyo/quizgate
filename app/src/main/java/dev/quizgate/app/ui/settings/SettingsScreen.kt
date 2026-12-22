package dev.quizgate.app.ui.settings

import android.content.ClipData
import android.text.format.DateUtils
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Refresh
import dev.quizgate.app.feed.SyncResult
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.quizgate.app.AppContainer
import dev.quizgate.app.data.ChangeOutcome
import dev.quizgate.app.data.DeckEntity
import dev.quizgate.app.data.DeckImporter
import dev.quizgate.app.data.DeckJson
import dev.quizgate.app.data.Settings
import dev.quizgate.app.quiz.QuizEngine
import dev.quizgate.app.quiz.QuizSettings
import dev.quizgate.app.ui.common.GroupBlock
import dev.quizgate.app.ui.common.LeadingIcon
import dev.quizgate.app.ui.common.ListGroup
import dev.quizgate.app.ui.common.ListRow
import dev.quizgate.app.ui.common.RowDivider
import dev.quizgate.app.ui.common.SectionHeader
import dev.quizgate.app.ui.common.SegmentedChoice
import dev.quizgate.app.ui.common.SwitchRow
import dev.quizgate.app.ui.common.containerViewModel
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
    val feedAvailable = c.feed != null
    val feedBusy: StateFlow<Boolean> = c.feedBusy
    val lastSync: StateFlow<SyncResult?> = c.lastSync
    fun setUpdatesOn(on: Boolean) = viewModelScope.launch { c.setUpdatesOn(on) }
    fun checkNow() = viewModelScope.launch { c.checkForUpdates() }

    suspend fun requestImport(read: () -> ByteArray?): ChangeOutcome {
        val bytes = withContext(Dispatchers.IO) { runCatching(read).getOrNull() }
            ?: return ChangeOutcome.Refused("The file could not be read.")
        if (bytes.size >= DeckImporter.MAX_BYTES) return ChangeOutcome.Refused("The file is larger than 5 MB.")
        return c.rules.requestImport(bytes)
    }
}

@Composable
fun SettingsScreen(onOutcome: (ChangeOutcome) -> Unit, modifier: Modifier = Modifier) {
    val vm = containerViewModel { SettingsViewModel(it) }
    val settings = vm.settings.collectAsStateWithLifecycle().value ?: return
    val decks by vm.importedDecks.collectAsStateWithLifecycle()
    val feedBusy by vm.feedBusy.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var draft by remember { mutableStateOf(settings.quiz) }
    var custom by rememberSaveable { mutableStateOf(false) }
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

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        ListGroup(Modifier.padding(top = 8.dp)) {
            SwitchRow(
                title = "Protection",
                subtitle = if (settings.protectionOn) "Turning off needs a quiz" else "Locked apps open freely",
                checked = settings.protectionOn,
                onCheckedChange = { on -> scope.launch { onOutcome(vm.setProtection(on)) } },
                leading = { LeadingIcon(Icons.Outlined.Shield) },
            )
        }

        SectionHeader("Quiz")
        ListGroup {
            val preset = QuizEngine.presetName(QuizEngine.normalize(draft))
            GroupBlock {
                Label("Strictness")
                SegmentedChoice(
                    QuizEngine.PRESETS.map { it.first to it.first },
                    selected = { it == preset },
                    onSelect = { name -> QuizEngine.PRESETS.firstOrNull { it.first == name }?.let { draft = it.second } },
                )
                Text(
                    (if (preset == null) "Custom: " else "") + QuizEngine.describe(QuizEngine.normalize(draft)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            RowDivider(inset = 0.dp)
            ListRow(
                "Custom rules",
                trailing = {
                    Icon(if (custom) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null)
                },
                onClick = { custom = !custom },
                modifier = Modifier.semantics { stateDescription = if (custom) "Expanded" else "Collapsed" },
            )
            AnimatedVisibility(custom) {
            Column {
            RowDivider(inset = 16.dp)
            GroupBlock {
                Label("Questions per quiz")
                SegmentedChoice(
                    QuizEngine.QUESTION_COUNTS.map { it to "$it" },
                    selected = { it == draft.questionCount },
                    onSelect = { n -> draft = QuizEngine.normalize(draft.copy(questionCount = n, passMark = draft.passMark)) },
                )
            }
            RowDivider(inset = 16.dp)
            val range = QuizEngine.passMarkRange(draft.questionCount)
            ListRow(
                "Correct answers to pass",
                supporting = "${draft.passMark} of ${draft.questionCount}",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedIconButton(
                            onClick = { draft = draft.copy(passMark = draft.passMark - 1) },
                            enabled = draft.passMark > range.first,
                            modifier = Modifier.semantics { contentDescription = "Lower pass mark" },
                        ) { Icon(Icons.Filled.Remove, contentDescription = null) }
                        OutlinedIconButton(
                            onClick = { draft = draft.copy(passMark = draft.passMark + 1) },
                            enabled = draft.passMark < range.last,
                            modifier = Modifier.semantics { contentDescription = "Raise pass mark" },
                        ) { Icon(Icons.Filled.Add, contentDescription = null) }
                    }
                },
            )
            RowDivider(inset = 16.dp)
            GroupBlock {
                Label("Unlock length (min)")
                SegmentedChoice(
                    QuizEngine.UNLOCK_MINUTES.map { it to "$it" },
                    selected = { it == draft.unlockMinutes },
                    onSelect = { m -> draft = draft.copy(unlockMinutes = m) },
                )
            }
            RowDivider(inset = 16.dp)
            GroupBlock {
                Label("Wait after a failed quiz (min)")
                SegmentedChoice(
                    QuizEngine.COOLDOWN_MINUTES.map { it to if (it == 0) "Off" else "$it" },
                    selected = { it == draft.cooldownMinutes },
                    onSelect = { m -> draft = draft.copy(cooldownMinutes = m) },
                )
            }
            RowDivider(inset = 16.dp)
            GroupBlock {
                Label("Difficulties")
                SegmentedChoice(
                    listOf(1 to "Easy", 2 to "Medium", 3 to "Hard"),
                    selected = { it in draft.difficulties },
                    onSelect = { d ->
                        val next = if (d in draft.difficulties) draft.difficulties - d else draft.difficulties + d
                        if (next.isNotEmpty()) draft = draft.copy(difficulties = next)
                    },
                    multi = true,
                )
            }
            }
            }
            val changed = QuizEngine.normalize(draft) != settings.quiz
            val looser = QuizEngine.needsQuiz(settings.quiz, QuizEngine.normalize(draft))
            AnimatedVisibility(changed) {
                Column {
                    RowDivider(inset = 0.dp)
                    GroupBlock {
                        if (looser) {
                            Text(
                                "Easier rules need a quiz to save.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = { draft = settings.quiz }) { Text("Reset") }
                            Button(onClick = { scope.launch { onOutcome(vm.save(draft)) } }) {
                                Text(if (looser) "Take quiz" else "Save")
                            }
                        }
                    }
                }
            }
        }

        SectionHeader("Question decks")
        ListGroup {
            if (vm.feedAvailable) {
                SwitchRow(
                    title = "Download new questions",
                    subtitle = updateStatus(settings, feedBusy, lastSync),
                    checked = settings.updatesOn,
                    onCheckedChange = { vm.setUpdatesOn(it) },
                    leading = { LeadingIcon(Icons.Outlined.CloudDownload) },
                )
                if (settings.updatesOn) {
                    RowDivider()
                    ListRow(
                        "Check now",
                        leading = { LeadingIcon(Icons.Outlined.Refresh) },
                        onClick = { if (!feedBusy) vm.checkNow() },
                    )
                }
                RowDivider()
            }
            ListRow(
                "Import deck",
                supporting = "From a JSON file",
                leading = { LeadingIcon(Icons.Outlined.FileUpload) },
                onClick = { picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            )
            RowDivider()
            ListRow(
                "Copy AI prompt",
                supporting = "Ask any AI to write a deck",
                leading = { LeadingIcon(Icons.Outlined.ContentCopy) },
                onClick = {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm.setPrimaryClip(ClipData.newPlainText("QuizGate AI prompt", DeckJson.aiPrompt()))
                    Toast.makeText(context, "AI prompt copied", Toast.LENGTH_SHORT).show()
                },
            )
            decks.forEach { deck ->
                RowDivider()
                ListRow(
                    deck.id,
                    supporting = "Imported deck",
                    leading = { LeadingIcon(Icons.Outlined.Style) },
                    trailing = {
                        IconButton(onClick = { deckToDelete = deck.id }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Delete ${deck.id}")
                        }
                    },
                )
            }
        }

        SectionHeader("Permissions")
        PermissionPanel()
    }

    deckToDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { deckToDelete = null },
            title = { Text("Delete $id?") },
            text = { Text("Its questions and stats will be deleted.") },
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

private fun updateStatus(s: Settings, busy: Boolean, last: SyncResult?): String = when {
    busy -> "Checking…"
    !s.updatesOn -> "Off"
    s.lastUpdateCheck == null -> "Not checked yet"
    else -> buildString {
        append("Checked ")
        val age = System.currentTimeMillis() - s.lastUpdateCheck
        if (age < DateUtils.MINUTE_IN_MILLIS) append("just now") else append(DateUtils.getRelativeTimeSpanString(s.lastUpdateCheck, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
        if (last != null && last.newQuestions > 0) append(" · ${last.newQuestions} new")
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge)
}
