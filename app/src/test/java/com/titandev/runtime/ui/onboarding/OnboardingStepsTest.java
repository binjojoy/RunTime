package com.titandev.runtime.ui.onboarding;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.titandev.runtime.R;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure-Java checks for the first-run walkthrough structure before the standalone consent screen.
 */
public class OnboardingStepsTest {

    @Test
    public void walkthroughHasFourStepsBeforeStandaloneConsentStepFive() {
        assertEquals(4, OnboardingSteps.WALKTHROUGH_STEP_COUNT);
        assertEquals(5, OnboardingSteps.TOTAL_STEP_COUNT);
        assertEquals(3, OnboardingSteps.AUTO_SUGGESTION_STEP_INDEX);

        List<OnboardingSteps.Step> steps = OnboardingSteps.all();
        assertEquals(4, steps.size());
        for (int i = 0; i < steps.size(); i++) {
            OnboardingSteps.Step step = steps.get(i);
            assertEquals(i + 1, step.stepNumber);
            assertNotEquals(0, step.iconRes);
            assertNotEquals(0, step.titleRes);
            assertNotEquals(0, step.bodyRes);
            if (i < 3) {
                assertEquals(OnboardingSteps.Mode.EXAMPLE, step.mode);
                assertNotEquals(0, step.exampleLeftRes);
                assertNotEquals(0, step.exampleRightRes);
            } else {
                assertEquals(OnboardingSteps.Mode.PERSONALIZE, step.mode);
            }
        }

        Set<Integer> icons = new HashSet<>();
        for (OnboardingSteps.Step step : steps) {
            assertTrue("Each onboarding step must use a distinct icon",
                    icons.add(step.iconRes));
        }
        assertEquals(OnboardingSteps.Mode.PERSONALIZE, OnboardingSteps.at(99).mode);
        assertEquals(1, OnboardingSteps.at(-5).stepNumber);
        assertEquals(4, OnboardingSteps.at(3).stepNumber);
        assertEquals(R.string.onboarding_step1_title, steps.get(0).titleRes);
        assertEquals(R.string.onboarding_step4_title, steps.get(3).titleRes);
    }
}
