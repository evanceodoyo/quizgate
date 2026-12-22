package dev.lockfeed.app.ui.quiz

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.lockfeed.app.quiz.QuizItemView
import dev.lockfeed.app.quiz.QuizView
import dev.lockfeed.app.ui.theme.LocalFeedback

private val LETTERS = listOf("A", "B", "C", "D")

/** Code in a monospaced block that scrolls sideways and never wraps. */
@Composable
fun CodeBlock(code: String, modifier: Modifier = Modifier) {
    Text(
        text = code,
        fontFamily = FontFamily.Monospace,
        softWrap = false,
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
            .horizontalScroll(rememberScrollState())
            .padding(12.dp)
            .semantics { contentDescription = "Code: $code" },
    )
}

/** Right and wrong are shown with an icon and a word as well as colour. */
@Composable
fun Verdict(correct: Boolean, modifier: Modifier = Modifier) {
    val fb = LocalFeedback.current
    Row(
        modifier
            .background(if (correct) fb.right else fb.wrong, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (correct) Icons.Filled.CheckCircle else Icons.Filled.Close,
            contentDescription = null,
            tint = if (correct) fb.onRight else fb.onWrong,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.size(6.dp))
        Text(
            if (correct) "Right" else "Wrong",
            color = if (correct) fb.onRight else fb.onWrong,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun QuestionScreen(
    item: QuizItemView,
    total: Int,
    revealed: Boolean,
    onAnswer: (Int) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
) {
    val fb = LocalFeedback.current
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        header?.invoke()
        Text(
            "${item.position + 1} of $total",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.semantics { contentDescription = "Question ${item.position + 1} of $total" },
        )
        LinearProgressIndicator(
            progress = { (item.position + if (revealed) 1 else 0) / total.toFloat() },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "${item.question.topic} · ${difficultyName(item.question.difficulty)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(item.question.prompt, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        item.question.code?.let { CodeBlock(it) }

        item.options.forEachIndexed { index, option ->
            val isChosen = item.chosenDisplay == index
            val isCorrect = item.correctDisplay == index
            val (container, content) = when {
                revealed && isCorrect -> fb.right to fb.onRight
                revealed && isChosen -> fb.wrong to fb.onWrong
                else -> MaterialTheme.colorScheme.surface to MaterialTheme.colorScheme.onSurface
            }
            val state = when {
                !revealed -> null
                isCorrect && isChosen -> "Your answer, right"
                isCorrect -> "Right answer"
                isChosen -> "Your answer, wrong"
                else -> null
            }
            OutlinedButton(
                onClick = { onAnswer(index) },
                enabled = !revealed,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .semantics {
                        contentDescription = "Option ${LETTERS[index]}: $option"
                        if (state != null) stateDescription = state
                    },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = container,
                    contentColor = content,
                    disabledContainerColor = container,
                    disabledContentColor = content,
                ),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${LETTERS[index]}.", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.size(12.dp))
                    Text(option, modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
                    if (revealed && (isCorrect || isChosen)) {
                        Icon(
                            if (isCorrect) Icons.Filled.CheckCircle else Icons.Filled.Close,
                            contentDescription = null,
                        )
                    }
                }
            }
        }

        if (revealed) {
            Verdict(item.correct)
            Text(item.question.explanation, style = MaterialTheme.typography.bodyLarge)
            Button(
                onClick = onNext,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(if (item.position + 1 == total) "See result" else "Next") }
        }
    }
}

@Composable
fun ResultScreen(
    quiz: QuizView,
    modifier: Modifier = Modifier,
    title: String? = null,
    actions: @Composable () -> Unit,
) {
    val missed = quiz.items.filter { !it.correct }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            title ?: if (quiz.passed) "Passed" else "Not this time",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            "${quiz.correctCount} of ${quiz.items.size} right. You needed ${quiz.session.passMark}.",
            style = MaterialTheme.typography.titleMedium,
        )
        Verdict(quiz.passed)
        actions()
        if (missed.isNotEmpty()) {
            HorizontalDivider()
            Text("Review", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            missed.forEach { item ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.question.prompt, style = MaterialTheme.typography.titleMedium)
                    item.question.code?.let { CodeBlock(it) }
                    item.chosenDisplay?.let { Text("Your answer: ${item.options[it]}") }
                    Text("Right answer: ${item.options[item.correctDisplay]}", fontWeight = FontWeight.Bold)
                    Text(item.question.explanation, style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
        }
    }
}

/** Shows whichever step the controller is on. */
@Composable
fun QuizFlow(
    step: QuizStep,
    onAnswer: (Int) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    resultTitle: String? = null,
    resultActions: @Composable (QuizView) -> Unit,
) {
    when (step) {
        is QuizStep.Question -> {
            val item = step.quiz.items.first { it.position == step.position }
            QuestionScreen(item, step.quiz.items.size, step.revealed, onAnswer, onNext, modifier, header)
        }
        is QuizStep.Result -> ResultScreen(step.quiz, modifier, resultTitle) { resultActions(step.quiz) }
    }
}

fun difficultyName(d: Int) = when (d) {
    1 -> "Easy"
    2 -> "Medium"
    else -> "Hard"
}
