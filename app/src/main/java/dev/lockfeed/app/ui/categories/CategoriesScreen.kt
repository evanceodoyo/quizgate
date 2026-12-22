package dev.lockfeed.app.ui.categories

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.lockfeed.app.AppContainer
import dev.lockfeed.app.data.CategoryEntity
import dev.lockfeed.app.data.ChangeOutcome
import dev.lockfeed.app.data.TopicStatsRow
import dev.lockfeed.app.ui.common.SwitchRow
import dev.lockfeed.app.ui.common.containerViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CategoryRow(
    val category: CategoryEntity,
    val total: Int,
    val seen: Int,
    val answers: Int,
    val correct: Int,
    val topics: List<TopicStatsRow>,
)

class CategoriesViewModel(private val c: AppContainer) : ViewModel() {
    val rows: StateFlow<List<CategoryRow>> =
        combine(c.db.categories().observeAll(), c.db.questions().observeTopicStats()) { cats, topics ->
            cats.map { cat ->
                val t = topics.filter { it.categoryId == cat.id }
                CategoryRow(cat, t.sumOf { it.total }, t.sumOf { it.seen }, t.sumOf { it.answers }, t.sumOf { it.correct }, t)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun setEnabled(id: String, enabled: Boolean) = c.rules.setCategoryEnabled(id, enabled)
}

private fun accuracy(correct: Int, answers: Int) = if (answers == 0) "no answers yet" else "${correct * 100 / answers}% right"

@Composable
fun CategoriesScreen(onOutcome: (ChangeOutcome) -> Unit, modifier: Modifier = Modifier) {
    val vm = containerViewModel { CategoriesViewModel(it) }
    val rows by vm.rows.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(setOf<String>()) }
    LazyColumn(modifier.fillMaxSize()) {
        item {
            Text(
                "Quizzes draw from the categories that are on. Keep at least one on.",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(rows, key = { it.category.id }) { row ->
            Column {
                SwitchRow(
                    title = row.category.name,
                    checked = row.category.enabled,
                    onCheckedChange = { on ->
                        scope.launch { onOutcome(vm.setEnabled(row.category.id, on)) }
                    },
                    subtitle = "${row.seen} of ${row.total} seen · ${accuracy(row.correct, row.answers)}",
                )
                val open = row.category.id in expanded
                Text(
                    if (open) "Hide topics" else "Show topics",
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) {
                            expanded = if (open) expanded - row.category.id else expanded + row.category.id
                        }
                        .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                )
                if (open) {
                    row.topics.forEach { t ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 32.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(t.topic, modifier = Modifier.weight(1f))
                            Text(
                                "${t.seen}/${t.total} · ${accuracy(t.correct, t.answers)}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

