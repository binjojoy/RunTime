package com.titandev.runtime.ui.onboarding;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import com.titandev.runtime.R;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Pure navigation/content model for the first-run Welcome walkthrough. Steps 1-3 explain the
 * local-only core value (saved routes + departure evidence, live tracking, local history), step 4
 * is the optional opt-in for automatic suggestions, and step 5 is the standalone Privacy &amp;
 * Terms consent screen.
 */
public final class OnboardingSteps {

    public enum Mode {
        EXAMPLE,
        PERSONALIZE
    }

    public static final class Step {
        public final int stepNumber;
        @DrawableRes
        public final int iconRes;
        @StringRes
        public final int titleRes;
        @StringRes
        public final int bodyRes;
        @StringRes
        public final int exampleLeftRes;
        @StringRes
        public final int exampleRightRes;
        @NonNull
        public final Mode mode;

        Step(int stepNumber,
             @DrawableRes int iconRes,
             @StringRes int titleRes,
             @StringRes int bodyRes,
             @StringRes int exampleLeftRes,
             @StringRes int exampleRightRes,
             @NonNull Mode mode) {
            this.stepNumber = stepNumber;
            this.iconRes = iconRes;
            this.titleRes = titleRes;
            this.bodyRes = bodyRes;
            this.exampleLeftRes = exampleLeftRes;
            this.exampleRightRes = exampleRightRes;
            this.mode = mode;
        }
    }

    /** Number of in-app walkthrough pages before the standalone consent page. */
    public static final int WALKTHROUGH_STEP_COUNT = 4;
    /** Total steps in the approved welcome + consent flow (step 5 is ConsentActivity). */
    public static final int TOTAL_STEP_COUNT = 5;
    /** Zero-based index of the optional automatic-suggestions opt-in step. */
    public static final int AUTO_SUGGESTION_STEP_INDEX = 3;

    private static final List<Step> STEPS = Collections.unmodifiableList(Arrays.asList(
            new Step(
                    1,
                    R.drawable.ic_directions_bus_filled,
                    R.string.onboarding_step1_title,
                    R.string.onboarding_step1_body,
                    R.string.onboarding_step1_example_left,
                    R.string.onboarding_step1_example_right,
                    Mode.EXAMPLE),
            new Step(
                    2,
                    R.drawable.ic_schedule_filled,
                    R.string.onboarding_step2_title,
                    R.string.onboarding_step2_body,
                    R.string.onboarding_step2_example_left,
                    R.string.onboarding_step2_example_right,
                    Mode.EXAMPLE),
            new Step(
                    3,
                    R.drawable.ic_offline_pin_filled,
                    R.string.onboarding_step3_title,
                    R.string.onboarding_step3_body,
                    R.string.onboarding_step3_example_left,
                    R.string.onboarding_step3_example_right,
                    Mode.EXAMPLE),
            new Step(
                    4,
                    R.drawable.ic_tune_filled,
                    R.string.onboarding_step4_title,
                    R.string.onboarding_step4_body,
                    0,
                    0,
                    Mode.PERSONALIZE)));

    private OnboardingSteps() {
    }

    @NonNull
    public static List<Step> all() {
        return STEPS;
    }

    public static int clampIndex(int index) {
        if (index < 0) {
            return 0;
        }
        return Math.min(index, WALKTHROUGH_STEP_COUNT - 1);
    }

    @NonNull
    public static Step at(int index) {
        return STEPS.get(clampIndex(index));
    }
}
