package dev.lockfeed.app.ui.quiz

import dev.lockfeed.app.quiz.QuizRepository
import dev.lockfeed.app.quiz.QuizView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the quiz screens show. */
sealed interface QuizStep {
    /** [position] is the question shown; [revealed] is true once it has been answered. */
    data class Question(val quiz: QuizView, val position: Int, val revealed: Boolean) : QuizStep
    data class Result(val quiz: QuizView) : QuizStep
}

/** Drives one quiz through its questions, explanations and result. Shared by the gate and settings. */
class QuizController(private val repo: QuizRepository, private val scope: CoroutineScope) {
    private val _step = MutableStateFlow<QuizStep?>(null)
    val step: StateFlow<QuizStep?> = _step.asStateFlow()
    private var busy = false

    fun show(quiz: QuizView) {
        _step.value = stepFor(quiz, revealedPosition = null)
    }

    fun clear() {
        _step.value = null
    }

    fun answer(displayIndex: Int) {
        val current = _step.value as? QuizStep.Question ?: return
        if (current.revealed || busy) return
        busy = true
        scope.launch {
            try {
                val result = repo.answer(current.quiz.session.id, current.position, displayIndex)
                _step.value = QuizStep.Question(result.quiz, current.position, revealed = true)
            } finally {
                busy = false
            }
        }
    }

    fun next() {
        _step.update { s ->
            if (s is QuizStep.Question) stepFor(s.quiz, revealedPosition = null) else s
        }
    }

    private fun stepFor(quiz: QuizView, revealedPosition: Int?): QuizStep {
        if (revealedPosition != null) return QuizStep.Question(quiz, revealedPosition, true)
        val next = quiz.firstUnanswered
        return if (next == null || quiz.finished) QuizStep.Result(quiz) else QuizStep.Question(quiz, next, false)
    }
}
