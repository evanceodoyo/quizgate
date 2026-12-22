package dev.lockfeed.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lockfeed.app.data.QuestionEntity
import dev.lockfeed.app.quiz.QuizItemView
import dev.lockfeed.app.ui.quiz.QuestionScreen
import dev.lockfeed.app.ui.theme.LockFeedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuizScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val question = QuestionEntity(
        id = "c.preprocessor.03", deckId = "c", categoryId = "c", topic = "Preprocessor", difficulty = 2,
        prompt = "What does this print?", code = "#define SQ(x) x * x\nprintf(\"%d\", SQ(1 + 2));",
        optionsJson = "[]", answerIndex = 3, explanation = "It expands to 1 + 2 * 1 + 2, which is 5.",
        tagsJson = "[]", source = "original",
    )

    @Test
    fun answeringRevealsVerdictAndExplanation() {
        var answered = -1
        var nexts = 0
        rule.setContent {
            LockFeedTheme {
                var chosen by remember { mutableStateOf<Int?>(null) }
                QuestionScreen(
                    item = QuizItemView(1, question, listOf("9", "6", "5", "3"), correctDisplay = 2, chosenDisplay = chosen),
                    total = 5,
                    revealed = chosen != null,
                    onAnswer = { answered = it; chosen = it },
                    onNext = { nexts++ },
                )
            }
        }
        rule.onNodeWithText("2 of 5").assertExists()
        rule.onNodeWithText("What does this print?").assertExists()
        rule.onNodeWithContentDescription("Code:", substring = true).assertExists()

        rule.onNodeWithContentDescription("Option A: 9").performClick()
        assertEquals(0, answered)
        rule.onNodeWithText("Wrong").assertExists()
        rule.onNodeWithText("It expands to 1 + 2 * 1 + 2, which is 5.").assertExists()
        rule.onNodeWithContentDescription("Option C: 5").assertIsNotEnabled()

        rule.onNodeWithText("Next").performScrollTo().performClick()
        assertEquals(1, nexts)
    }

    @Test
    fun rightAnswerShowsRight() {
        rule.setContent {
            LockFeedTheme {
                QuestionScreen(
                    item = QuizItemView(4, question, listOf("9", "6", "5", "3"), correctDisplay = 2, chosenDisplay = 2),
                    total = 5, revealed = true, onAnswer = {}, onNext = {},
                )
            }
        }
        rule.onNodeWithText("Right").assertExists()
        rule.onNodeWithText("See result").assertExists()
    }
}
