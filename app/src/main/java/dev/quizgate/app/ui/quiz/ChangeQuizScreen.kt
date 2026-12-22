package dev.quizgate.app.ui.quiz

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.quizgate.app.AppContainer
import dev.quizgate.app.quiz.QuizPurpose
import dev.quizgate.app.quiz.StartResult
import dev.quizgate.app.ui.common.PrimaryButton
import dev.quizgate.app.ui.common.containerViewModel
import dev.quizgate.app.ui.common.formatDuration
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface ChangeQuizUi {
    data object Loading : ChangeQuizUi
    data class Cooldown(val remainingMillis: Long) : ChangeQuizUi
    data class Message(val text: String) : ChangeQuizUi
    data class Running(val description: String, val practice: QuizPurpose.Practice? = null) : ChangeQuizUi
}

/** A quiz that guards a settings change. The change is saved with the session and applied on a pass. */
class ChangeQuizViewModel(private val c: AppContainer) : ViewModel() {
    val quiz = QuizController(c.quiz, viewModelScope)
    private val _ui = MutableStateFlow<ChangeQuizUi>(ChangeQuizUi.Loading)
    val ui: StateFlow<ChangeQuizUi> = _ui.asStateFlow()

    init {
        start()
    }

    /** Starts another practice quiz like the one just finished. */
    fun practiseAgain(p: QuizPurpose.Practice) {
        quiz.clear()
        _ui.value = ChangeQuizUi.Loading
        viewModelScope.launch {
            // Once every mistake is fixed, carry on with ordinary practice instead of a dead end.
            val noMistakesLeft = p.mistakesOnly && c.db.stats().observeMistakeCount().first() == 0
            c.quizRequest.value = if (noMistakesLeft) p.copy(mistakesOnly = false) else p
            start()
        }
    }

    private fun start() {
        viewModelScope.launch {
            c.decksReady.await()
            val request = c.quizRequest.value
            val result = if (request != null) {
                c.quiz.start(request, categoryId = null)
            } else {
                c.quiz.open()?.let { StartResult.Started(it, resumed = true) }
                    ?: StartResult.NotEnoughQuestions("There is no quiz to resume.")
            }
            c.quizRequest.value = null
            when (result) {
                is StartResult.Started -> {
                    val purpose = result.quiz.purpose
                    _ui.value = ChangeQuizUi.Running(
                        when (purpose) {
                            is QuizPurpose.Change -> purpose.change.description
                            is QuizPurpose.Unlock -> "Unlock ${c.apps.label(purpose.packageName)}"
                            is QuizPurpose.Practice -> when {
                                purpose.mistakesOnly -> "Reviewing mistakes"
                                purpose.categoryId == null -> "Mixed topics"
                                else -> c.db.categories().get(purpose.categoryId)?.name ?: "Practice"
                            }
                            null -> "Quiz"
                        },
                        practice = purpose as? QuizPurpose.Practice,
                    )
                    quiz.show(result.quiz)
                }
                is StartResult.InCooldown -> tickCooldown()
                is StartResult.NotEnoughQuestions -> _ui.value = ChangeQuizUi.Message(result.message)
            }
        }
    }

    private suspend fun tickCooldown() {
        while (viewModelScope.isActive) {
            val left = c.quiz.cooldownRemaining(c.settings.current())
            if (left <= 0) {
                _ui.value = ChangeQuizUi.Message("The cooldown is over. Go back and try the change again.")
                return
            }
            _ui.value = ChangeQuizUi.Cooldown(left)
            delay(500)
        }
    }

    /** Ticks the cooldown shown under a failed result. */
    val cooldown: StateFlow<Long> = MutableStateFlow(0L).also { flow ->
        viewModelScope.launch {
            while (isActive) {
                flow.value = c.quiz.cooldownRemaining(c.settings.current())
                delay(500)
            }
        }
    }
}

@Composable
fun ChangeQuizScreen(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val vm = containerViewModel { ChangeQuizViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val step by vm.quiz.step.collectAsStateWithLifecycle()
    val cooldown by vm.cooldown.collectAsStateWithLifecycle()
    when (val u = ui) {
        ChangeQuizUi.Loading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        is ChangeQuizUi.Cooldown -> Centered(modifier) {
            Text("Try again in", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatDuration(u.remainingMillis), style = MaterialTheme.typography.displaySmall)
            PrimaryButton("Back", onClick = onDone)
        }
        is ChangeQuizUi.Message -> Centered(modifier) {
            Text(u.text, style = MaterialTheme.typography.bodyLarge)
            PrimaryButton("Back", onClick = onDone)
        }
        is ChangeQuizUi.Running -> step?.let { s ->
            QuizFlow(
                step = s,
                onAnswer = vm.quiz::answer,
                onNext = vm.quiz::next,
                modifier = modifier,
                header = { Text(u.description, style = MaterialTheme.typography.titleSmall) },
                resultActions = { quiz ->
                    if (u.practice != null) {
                        PrimaryButton("Practise again", onClick = { vm.practiseAgain(u.practice) })
                        TextButton(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text("Done") }
                        return@QuizFlow
                    }
                    val note = if (quiz.passed) {
                        "Done: ${u.description.replaceFirstChar { it.lowercase() }}."
                    } else if (cooldown > 0) {
                        "Nothing changed. Try again in ${formatDuration(cooldown)}."
                    } else {
                        "Nothing changed."
                    }
                    Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PrimaryButton("Close", onClick = onDone)
                },
            )
        }
    }
}

@Composable
private fun Centered(modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}
