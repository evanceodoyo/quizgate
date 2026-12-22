package dev.quizgate.app.ui.learn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.quizgate.app.AppContainer
import dev.quizgate.app.data.CategoryEntity
import dev.quizgate.app.data.ChangeOutcome
import dev.quizgate.app.quiz.QuizPurpose
import dev.quizgate.app.ui.categories.CategoriesScreen
import dev.quizgate.app.ui.common.LeadingIcon
import dev.quizgate.app.ui.common.ListGroup
import dev.quizgate.app.ui.common.ListRow
import dev.quizgate.app.ui.common.RowDivider
import dev.quizgate.app.ui.common.SectionHeader
import dev.quizgate.app.ui.common.containerViewModel
import dev.quizgate.app.ui.theme.categoryIcon
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class LearnUi(
    val categories: List<CategoryEntity> = emptyList(),
    val mistakes: Int = 0,
    val seen: Int = 0,
    val total: Int = 0,
    val answers: Int = 0,
    val correct: Int = 0,
)

class LearnViewModel(c: AppContainer) : ViewModel() {
    val ui: StateFlow<LearnUi> = combine(
        c.db.categories().observeAll(),
        c.db.stats().observeMistakeCount(),
        c.db.questions().observeTopicStats(),
    ) { cats, mistakes, topics ->
        LearnUi(
            categories = cats,
            mistakes = mistakes,
            seen = topics.sumOf { it.seen },
            total = topics.sumOf { it.total },
            answers = topics.sumOf { it.answers },
            correct = topics.sumOf { it.correct },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LearnUi())
}

/** Practice, review, overall progress, and the topics quizzes draw from. */
@Composable
fun LearnScreen(onOutcome: (ChangeOutcome) -> Unit, onPractice: (QuizPurpose.Practice) -> Unit) {
    val vm = containerViewModel { LearnViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    CategoriesScreen(onOutcome, showHeader = false, top = {
        PracticeCard(ui, onPractice)
        SectionHeader("Topics")
        Text(
            "The lock screen quiz uses topics that are on.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp).padding(bottom = 4.dp),
        )
    })
}

@Composable
private fun PracticeCard(ui: LearnUi, onPractice: (QuizPurpose.Practice) -> Unit) {
    var topic by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by rememberSaveable { mutableStateOf(false) }
    val selected = ui.categories.firstOrNull { it.id == topic }
    ListGroup(Modifier.padding(top = 8.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Practice", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(selected?.let { categoryIcon(it.id) } ?: Icons.Outlined.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(selected?.name ?: "Mixed", maxLines = 1, modifier = Modifier.weight(1f))
                        Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose topic")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Mixed") },
                            leadingIcon = { Icon(Icons.Outlined.Shuffle, contentDescription = null) },
                            trailingIcon = { if (topic == null) Icon(Icons.Filled.Check, contentDescription = "Selected") },
                            onClick = { topic = null; menu = false },
                        )
                        ui.categories.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.name) },
                                leadingIcon = { Icon(categoryIcon(cat.id), contentDescription = null) },
                                trailingIcon = { if (cat.id == topic) Icon(Icons.Filled.Check, contentDescription = "Selected") },
                                onClick = { topic = cat.id; menu = false },
                            )
                        }
                    }
                }
                Button(onClick = { onPractice(QuizPurpose.Practice(topic)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Start") }
            }
            if (ui.total > 0) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { ui.seen.toFloat() / ui.total },
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        drawStopIndicator = {},
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "${ui.seen} of ${ui.total} questions seen" +
                            if (ui.answers > 0) " · ${ui.correct * 100 / ui.answers}% right" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (ui.mistakes > 0) {
            RowDivider(inset = 0.dp)
            ListRow(
                "Review ${ui.mistakes} ${if (ui.mistakes == 1) "mistake" else "mistakes"}",
                leading = { LeadingIcon(Icons.Outlined.Replay) },
                trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                onClick = { onPractice(QuizPurpose.Practice(mistakesOnly = true)) },
            )
        }
    }
}
