package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.SecurityRepository
import com.example.ui.components.NewAccountTutorialSteps
import com.example.ui.components.SpotlightTutorialOverlay
import com.example.ui.components.TutorialTargetId
import com.example.ui.components.TutorialTargetRegistry
import com.example.ui.components.tutorialTarget
import com.example.ui.screens.FaqTutorialActivatorContent
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class NewAccountSpotlightTutorialTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun securityRepository_tracksPendingNewAccountAndPerUserCompletion() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val repo = SecurityRepository(context)

        repo.clearPendingNewAccountTutorial()
        assertNull(repo.getPendingNewAccountTutorialUsername())
        assertFalse(repo.hasCompletedDashboardTutorial("fresh_user"))

        repo.markPendingNewAccountTutorial("@Fresh_User ")
        assertEquals("fresh_user", repo.getPendingNewAccountTutorialUsername())
        assertFalse(repo.hasCompletedDashboardTutorial("fresh_user"))

        // Completion is isolated per user and clears pending trigger
        repo.markDashboardTutorialCompleted("fresh_user")
        assertTrue(repo.hasCompletedDashboardTutorial("FRESH_USER"))
        assertFalse(repo.hasCompletedDashboardTutorial("another_user"))
        assertNull(repo.getPendingNewAccountTutorialUsername())
    }

    @Test
    fun tutorialSteps_coverAllRequiredDashboardTargetsAndTopics() {
        val steps = NewAccountTutorialSteps.steps
        assertEquals(
            listOf(
                TutorialTargetId.BALANCE_VAULT,
                TutorialTargetId.DAILY_BONUS,
                TutorialTargetId.DEPOSIT_WITHDRAW,
                TutorialTargetId.YIELD_MARKET,
                TutorialTargetId.REWARD_MISSIONS,
                TutorialTargetId.NODE_SETTINGS,
                TutorialTargetId.SUPPORT_STREAM,
                TutorialTargetId.BOTTOM_NAV_BAR
            ),
            steps.map { it.targetId }
        )

        val yieldMarketStep = steps.first { it.targetId == TutorialTargetId.YIELD_MARKET }
        assertTrue(
            yieldMarketStep.title.contains("Buy", ignoreCase = true) ||
                yieldMarketStep.description.contains("Buy", ignoreCase = true)
        )
        assertTrue(yieldMarketStep.description.contains("profit", ignoreCase = true))

        val settingsStep = steps.first { it.targetId == TutorialTargetId.NODE_SETTINGS }
        assertTrue(settingsStep.description.contains("Withdrawal PIN", ignoreCase = true))
        assertTrue(settingsStep.description.contains("bank", ignoreCase = true))
    }

    @Test
    fun spotlightOverlay_requiresNextThroughEveryStepToFinishWithoutSkip() {
        val steps = NewAccountTutorialSteps.steps
        var completed = false

        composeTestRule.setContent {
            val registry = remember { TutorialTargetRegistry() }
            var currentStep by remember { mutableIntStateOf(0) }
            var isVisible by remember { mutableStateOf(true) }

            MyApplicationTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .size(300.dp, 120.dp)
                            .tutorialTarget(TutorialTargetId.BALANCE_VAULT, registry)
                    )
                    if (isVisible) {
                        SpotlightTutorialOverlay(
                            stepIndex = currentStep,
                            steps = steps,
                            registry = registry,
                            onNextStep = {
                                if (currentStep + 1 < steps.size) {
                                    currentStep += 1
                                } else {
                                    completed = true
                                    isVisible = false
                                }
                            }
                        )
                    }
                }
            }
        }

        // Verify no Skip option is shown
        composeTestRule.onNodeWithText("Skip", substring = true, ignoreCase = true)
            .assertDoesNotExist()

        for (stepIdx in steps.indices) {
            composeTestRule.onNodeWithTag("spotlight_tutorial_overlay").assertIsDisplayed()
            composeTestRule.onNodeWithTag("tutorial_step_counter")
                .assertTextContains("STEP ${stepIdx + 1} OF ${steps.size}")

            if (stepIdx < steps.lastIndex) {
                composeTestRule.onNodeWithText("Next").assertIsDisplayed()
            } else {
                composeTestRule.onNodeWithText("Finish & Start").assertIsDisplayed()
            }

            composeTestRule.onNodeWithTag("tutorial_next_button").performClick()
        }

        assertTrue("Expected tutorial completion callback after final step", completed)
        composeTestRule.onNodeWithTag("spotlight_tutorial_overlay").assertDoesNotExist()
    }

    @Test
    fun faqTutorialActivator_displaysStepOverviewAndTriggersTutorialForAnyUser() {
        var activatedCount = 0
        val steps = NewAccountTutorialSteps.steps

        composeTestRule.setContent {
            MyApplicationTheme {
                FaqTutorialActivatorContent(
                    onActivateTutorial = { activatedCount += 1 },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        composeTestRule.onNodeWithTag("faq_activate_tutorial_btn")
            .assertIsDisplayed()
            .assertTextContains("ACTIVATE INTERACTIVE TUTORIAL")

        composeTestRule.onNodeWithText("WHAT THIS WALKTHROUGH COVERS (${steps.size} STEPS)")
            .assertIsDisplayed()

        // Scroll through LazyColumn to ensure all 8 step titles render cleanly
        steps.forEachIndexed { idx, step ->
            composeTestRule.onNodeWithTag("faq_tutorial_activator_list")
                .performScrollToIndex(idx + 2)
            composeTestRule.onNodeWithText(step.title).assertIsDisplayed()
        }

        // Scroll back to header card and activate tutorial
        composeTestRule.onNodeWithTag("faq_tutorial_activator_list")
            .performScrollToIndex(0)
        composeTestRule.onNodeWithTag("faq_activate_tutorial_btn").performClick()

        assertEquals(1, activatedCount)
    }
}
