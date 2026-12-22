package dev.lockfeed.app.ui.quiz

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.lockfeed.app.AppContainer
import dev.lockfeed.app.quiz.QuizPurpose
import dev.lockfeed.app.quiz.StartResult
import dev.lockfeed.app.ui.common.containerViewModel
import dev.lockfeed.app.ui.common.formatDuration
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface ChangeQuizUi {
    data object Loading : ChangeQuizUi
    data class Cooldown(val remainingMillis: Long) : ChangeQuizUi
    data class Message(val text: String) : ChangeQuizUi
    data class Running(val description: String) : ChangeQuizUi
}

/** A quiz that guards a settings change. The change is saved with the session and applied on a pass. */
class ChangeQuizViewModel(private val c: AppContainer) : ViewModel() {
    val quiz = QuizController(c.quiz, viewModelScope)
    private val _ui = MutableStateFlow<ChangeQuizUi>(ChangeQuizUi.Loading)
    val ui: StateFlow<ChangeQuizUi> = _ui.asStateFlow()

    init {
        start()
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
                            null -> "Quiz"
                        }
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
        ChangeQuizUi.Loading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is ChangeQuizUi.Cooldown -> Centered(modifier) {
            Text("A quiz failed recently. Try again in", style = MaterialTheme.typography.titleMedium)
            Text(formatDuration(u.remainingMillis), style = MaterialTheme.typography.displayMedium)
            Button(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text("Back") }
        }
        is ChangeQuizUi.Message -> Centered(modifier) {
            Text(u.text)
            Button(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text("Back") }
        }
        is ChangeQuizUi.Running -> step?.let { s ->
            QuizFlow(
                step = s,
                onAnswer = vm.quiz::answer,
                onNext = vm.quiz::next,
                modifier = modifier,
                header = { Text(u.description, style = MaterialTheme.typography.titleSmall) },
                resultActions = { quiz ->
                    if (quiz.passed) {
                        Text("Done: ${u.description.replaceFirstChar { it.lowercase() }}.")
                    } else if (cooldown > 0) {
                        Text("Nothing changed. You can try again in ${formatDuration(cooldown)}.")
                    } else {
                        Text("Nothing changed.")
                    }
                    Button(onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Close") }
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
