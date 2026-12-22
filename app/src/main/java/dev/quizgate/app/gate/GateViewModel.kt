package dev.quizgate.app.gate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.quizgate.app.AppContainer
import dev.quizgate.app.data.CategoryEntity
import dev.quizgate.app.data.GateEventEntity
import kotlinx.coroutines.Job
import dev.quizgate.app.quiz.QuizPurpose
import dev.quizgate.app.quiz.QuizSettings
import dev.quizgate.app.quiz.QuizView
import dev.quizgate.app.quiz.StartResult
import dev.quizgate.app.ui.quiz.QuizController
import dev.quizgate.app.ui.quiz.QuizStep
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class GateUi(
    val packageName: String = "",
    val appLabel: String = "",
    val categories: List<CategoryEntity> = emptyList(),
    /** Null means Mixed. */
    val selectedCategory: String? = null,
    /** The open quiz, if one is waiting to be resumed. */
    val openQuiz: QuizView? = null,
    val cooldownMillis: Long = 0,
    val emergencyAvailable: Boolean = false,
    val message: String? = null,
    val loading: Boolean = true,
    val quiz: QuizSettings = QuizSettings(),
    /** Times this app was blocked today, this one included. */
    val opensToday: Int = 0,
)

sealed interface GateEvent {
    /** Close the gate and reveal [packageName]. */
    data class Reveal(val packageName: String) : GateEvent
}

class GateViewModel(private val c: AppContainer) : ViewModel() {
    val quiz = QuizController(c.quiz, viewModelScope)
    private val _ui = MutableStateFlow(GateUi())
    val ui: StateFlow<GateUi> = _ui.asStateFlow()

    private val _events = MutableStateFlow<GateEvent?>(null)
    val events: StateFlow<GateEvent?> = _events.asStateFlow()

    val step: StateFlow<QuizStep?> = quiz.step

    init {
        viewModelScope.launch {
            c.decksReady.await()
            combine(c.db.categories().observeAll(), c.settings.settings) { cats, s -> cats.filter { it.enabled } to s }
                .collect { (cats, s) ->
                    _ui.update {
                        it.copy(
                            categories = cats,
                            quiz = s.quiz,
                            selectedCategory = it.selectedCategory?.takeIf { id -> cats.any { c -> c.id == id } },
                            cooldownMillis = c.quiz.cooldownRemaining(s),
                            emergencyAvailable = c.quiz.emergencyAvailable(s),
                        )
                    }
                }
        }
        // Tick the cooldown countdown.
        viewModelScope.launch {
            while (isActive) {
                delay(500)
                val s = c.settings.current()
                _ui.update { it.copy(cooldownMillis = c.quiz.cooldownRemaining(s)) }
            }
        }
    }

    private var opensJob: Job? = null

    fun setTarget(packageName: String) {
        val changed = packageName != _ui.value.packageName
        _ui.update { it.copy(packageName = packageName, appLabel = c.apps.label(packageName), message = null) }
        if (changed) {
            opensJob?.cancel()
            opensJob = viewModelScope.launch {
                c.db.events().observeSince(c.startOfToday())
                    .map { rows -> rows.filter { it.packageName == packageName && it.kind == GateEventEntity.SHOWN }.sumOf { it.count } }
                    .collect { n -> _ui.update { it.copy(opensToday = n) } }
            }
        }
        viewModelScope.launch {
            c.decksReady.await()
            val open = c.quiz.open()
            _ui.update { it.copy(openQuiz = open, loading = false) }
            // A quiz already on screen moves to the app now being opened.
            if (changed && quiz.step.value is QuizStep.Question) {
                (c.quiz.start(QuizPurpose.Unlock(packageName), null) as? StartResult.Started)?.let { quiz.show(it.quiz) }
            } else if (quiz.step.value is QuizStep.Result) {
                quiz.clear()
            }
        }
    }

    fun selectCategory(id: String?) = _ui.update { it.copy(selectedCategory = id) }

    fun start() {
        val ui = _ui.value
        viewModelScope.launch {
            when (val r = c.quiz.start(QuizPurpose.Unlock(ui.packageName), ui.selectedCategory)) {
                is StartResult.Started -> {
                    _ui.update { it.copy(openQuiz = null, message = null) }
                    quiz.show(r.quiz)
                }
                is StartResult.InCooldown -> _ui.update { it.copy(cooldownMillis = r.remainingMillis) }
                is StartResult.NotEnoughQuestions -> _ui.update { it.copy(message = r.message) }
            }
        }
    }

    fun openApp() {
        _events.value = GateEvent.Reveal(_ui.value.packageName)
    }

    fun backToStart() {
        quiz.clear()
        viewModelScope.launch { _ui.update { it.copy(openQuiz = c.quiz.open()) } }
    }

    fun emergencyUnlock() {
        val pkg = _ui.value.packageName
        viewModelScope.launch {
            if (c.quiz.emergencyUnlock(pkg)) {
                _events.value = GateEvent.Reveal(pkg)
            } else {
                _ui.update { it.copy(message = "The emergency unlock was already used today.") }
            }
        }
    }

    fun eventHandled() {
        _events.value = null
    }
}
