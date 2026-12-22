package dev.quizgate.app.ui.quiz

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.quizgate.app.quiz.QuizItemView
import dev.quizgate.app.quiz.QuizView
import dev.quizgate.app.ui.common.ListGroup
import dev.quizgate.app.ui.common.PrimaryButton
import dev.quizgate.app.ui.common.SectionHeader
import dev.quizgate.app.ui.theme.LocalFeedback
import dev.quizgate.app.ui.theme.categoryIcon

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
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .horizontalScroll(rememberScrollState())
            .padding(14.dp)
            .semantics { contentDescription = "Code: $code" },
    )
}

/** Right or wrong, with an icon and a word as well as colour. */
@Composable
fun Verdict(correct: Boolean, modifier: Modifier = Modifier) {
    val fb = LocalFeedback.current
    val color = if (correct) fb.rightStrong else fb.wrongStrong
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(if (correct) Icons.Outlined.CheckCircle else Icons.Outlined.Cancel, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(6.dp))
        Text(if (correct) "Right" else "Wrong", color = color, style = MaterialTheme.typography.titleSmall)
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
    items: List<QuizItemView> = emptyList(),
    /** The quiz ended with this answer, possibly before the last question. */
    finished: Boolean = false,
) {
    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { header?.invoke() }
                Text(
                    "${item.position + 1} of $total",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = "Question ${item.position + 1} of $total" },
                )
            }
            Spacer(Modifier.height(12.dp))
            val done = items.count { it.answered }.takeIf { items.isNotEmpty() } ?: (item.position + if (revealed) 1 else 0)
            LinearProgressIndicator(
                progress = { done / total.toFloat() },
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                drawStopIndicator = {},
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    categoryIcon(item.question.categoryId),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    "${item.question.topic} · ${difficultyName(item.question.difficulty)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(item.question.prompt, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            item.question.code?.let { CodeBlock(it) }
            Spacer(Modifier.height(4.dp))
            item.options.forEachIndexed { index, option ->
                OptionRow(
                    letter = LETTERS[index],
                    text = option,
                    revealed = revealed,
                    isChosen = item.chosenDisplay == index,
                    isCorrect = item.correctDisplay == index,
                    onClick = { onAnswer(index) },
                )
            }
            AnimatedVisibility(revealed, enter = fadeIn()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Verdict(item.correct)
                    Text(item.question.explanation, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (revealed) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PrimaryButton(
                if (finished || item.position + 1 == total) "See result" else "Next",
                onClick = onNext,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
private fun OptionRow(
    letter: String,
    text: String,
    revealed: Boolean,
    isChosen: Boolean,
    isCorrect: Boolean,
    onClick: () -> Unit,
) {
    val fb = LocalFeedback.current
    val scheme = MaterialTheme.colorScheme
    val marked = revealed && (isCorrect || isChosen)
    val bg by animateColorAsState(
        when {
            revealed && isCorrect -> fb.right
            revealed && isChosen -> fb.wrong
            else -> scheme.surfaceContainer
        },
        label = "optionBg",
    )
    val border = when {
        revealed && isCorrect -> fb.rightStrong
        revealed && isChosen -> fb.wrongStrong
        else -> scheme.outlineVariant
    }
    val state = when {
        !revealed -> null
        isCorrect && isChosen -> "Your answer, right"
        isCorrect -> "Right answer"
        isChosen -> "Your answer, wrong"
        else -> null
    }
    val shape = MaterialTheme.shapes.medium
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .clickable(enabled = !revealed, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Option $letter: $text"
                if (state != null) stateDescription = state
            }
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(
                    when {
                        revealed && isCorrect -> fb.rightStrong
                        revealed && isChosen -> fb.wrongStrong
                        else -> scheme.surfaceContainerHighest
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (marked) {
                Icon(
                    if (isCorrect) Icons.Filled.Check else Icons.Filled.Close,
                    contentDescription = null,
                    tint = scheme.surface,
                    modifier = Modifier.size(16.dp),
                )
            } else {
                Text(letter, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.size(12.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = when {
                revealed && isCorrect -> fb.onRight
                revealed && isChosen -> fb.onWrong
                revealed -> scheme.onSurfaceVariant
                else -> scheme.onSurface
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun ResultScreen(
    quiz: QuizView,
    modifier: Modifier = Modifier,
    title: String? = null,
    actions: @Composable () -> Unit,
) {
    val fb = LocalFeedback.current
    val answered = quiz.answeredItems
    val missed = answered.filter { !it.correct }
    val color = if (quiz.passed) fb.rightStrong else fb.wrongStrong
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 24.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(if (quiz.passed) fb.right else fb.wrong),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (quiz.passed) Icons.Filled.Check else Icons.Filled.Close,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                title ?: when {
                    quiz.isPractice -> if (missed.isEmpty()) "All right" else "Practice done"
                    quiz.passed -> "Passed"
                    else -> "Not passed"
                },
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                when {
                    quiz.isPractice || quiz.passed -> "${quiz.correctCount} of ${answered.size} right"
                    else -> "${answered.size - quiz.correctCount} wrong, ${quiz.items.size - quiz.session.passMark} allowed"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(20.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            actions()
        }
        if (missed.isNotEmpty()) {
            SectionHeader("Review")
            ListGroup {
                missed.forEachIndexed { i, item ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.question.prompt, style = MaterialTheme.typography.titleMedium)
                        item.question.code?.let { CodeBlock(it) }
                        item.chosenDisplay?.let { AnswerLine(false, "Your answer", item.options[it]) }
                        AnswerLine(true, "Right answer", item.options[item.correctDisplay])
                        Text(
                            item.question.explanation,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnswerLine(right: Boolean, label: String, value: String) {
    val fb = LocalFeedback.current
    Row(
        Modifier.semantics(mergeDescendants = true) { contentDescription = "$label: $value" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (right) Icons.Filled.Check else Icons.Filled.Close,
            contentDescription = null,
            tint = if (right) fb.rightStrong else fb.wrongStrong,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.size(8.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = if (right) FontWeight.Medium else FontWeight.Normal)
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
            QuestionScreen(
                item, step.quiz.items.size, step.revealed, onAnswer, onNext, modifier, header, step.quiz.items,
                finished = step.revealed && step.quiz.finished,
            )
        }
        is QuizStep.Result -> ResultScreen(step.quiz, modifier, resultTitle) { resultActions(step.quiz) }
    }
}

fun difficultyName(d: Int) = when (d) {
    1 -> "Easy"
    2 -> "Medium"
    else -> "Hard"
}
