package com.titandev.runtime.ui.onboarding;

import android.content.Intent;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.databinding.ActivityWelcomeBinding;
import com.titandev.runtime.tracking.JourneyDetectionCoordinator;
import com.titandev.runtime.tracking.JourneyDetectionManager;

/**
 * First-run Welcome walkthrough matching the approved 5-step onboarding flow. Steps 1-4 are the
 * in-app walkthrough (saved routes/local departure evidence, live tracking, local history and the
 * optional automatic-suggestions opt-in). Step 5 is the standalone Privacy &amp; Terms consent
 * screen. No permissions are requested here: precise foreground location is only requested later
 * when the user starts a live trip, and optional automatic-suggestion permissions are only
 * requested later in Settings after explicit opt-in.
 */
public class WelcomeActivity extends AppCompatActivity {

    private static final String STATE_STEP = "welcome_step";
    private static final float SWIPE_THRESHOLD_DP = 40f;

    private ActivityWelcomeBinding binding;
    private AppPreferences prefs;
    private int currentStep;
    private float touchStartX;
    private float touchStartY;
    private boolean touchStartValid;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityWelcomeBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        prefs = new AppPreferences(this);

        currentStep = OnboardingSteps.clampIndex(
                savedInstanceState != null
                        ? savedInstanceState.getInt(STATE_STEP, 0)
                        : 0);

        applyWindowInsets();
        setupHeaderAndFooter();
        setupDots();
        setupAutoSuggestionSwitch();
        setupSwipeGesture();
        renderStep();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_STEP, currentStep);
    }

    private void applyWindowInsets() {
        final int base = getResources().getDimensionPixelSize(R.dimen.rt_screen_gutter);
        ViewCompat.setOnApplyWindowInsetsListener(binding.welcomeRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    base + systemBars.left,
                    base + systemBars.top,
                    base + systemBars.right,
                    base + systemBars.bottom);
            return insets;
        });
    }

    private void setupHeaderAndFooter() {
        binding.btnSkip.setOnClickListener(v -> {
            // Skip jumps to the final walkthrough step, which is the standalone consent screen.
            // Returning from consent then shows step 4 rather than the skipped step.
            setStep(OnboardingSteps.WALKTHROUGH_STEP_COUNT - 1);
            openConsent();
        });
        binding.btnBack.setOnClickListener(v -> {
            if (currentStep > 0) {
                setStep(currentStep - 1);
            }
        });
        binding.btnNext.setOnClickListener(v -> {
            if (currentStep < OnboardingSteps.WALKTHROUGH_STEP_COUNT - 1) {
                setStep(currentStep + 1);
            } else {
                openConsent();
            }
        });
    }

    private void setupDots() {
        FrameLayout[] dots = {
                binding.dot1, binding.dot2, binding.dot3, binding.dot4
        };
        for (int i = 0; i < dots.length; i++) {
            final int target = i;
            dots[i].setContentDescription(getString(R.string.onboarding_dot_cd_fmt, i + 1));
            dots[i].setOnClickListener(v -> setStep(target));
        }
        binding.dot5.setContentDescription(getString(R.string.onboarding_dot5_cd));
        binding.dot5.setOnClickListener(v -> openConsent());
    }

    private void setupAutoSuggestionSwitch() {
        boolean requested = prefs.isAutoDetectionOptInRequested();
        binding.switchAutoSuggestions.setChecked(requested);
        updateAutoSuggestionStatus(requested);
        binding.switchAutoSuggestions.setOnCheckedChangeListener((view, isChecked) ->
                saveAutoSuggestionOptIn(isChecked));
    }

    private void saveAutoSuggestionOptIn(boolean enabled) {
        if (enabled) {
            // Explicit opt-in only. No runtime/background permission is requested in Welcome;
            // Settings offers the permission flow the next time the user opens it.
            prefs.setAutoDetectionOptInRequested(true);
            if (JourneyDetectionManager.hasDetectionPermissions(this)) {
                JourneyDetectionManager.setFeatureEnabled(this, true);
                JourneyDetectionCoordinator.RegistrationState state =
                        JourneyDetectionManager.getRegistrationState(this);
                if (state == JourneyDetectionCoordinator.RegistrationState.ENABLED
                        || state == JourneyDetectionCoordinator.RegistrationState.PENDING) {
                    prefs.setAutoDetectionOptInRequested(false);
                }
            }
        } else {
            prefs.setAutoDetectionOptInRequested(false);
            if (prefs.isAutoDetectionEnabled()) {
                JourneyDetectionManager.setFeatureEnabled(this, false);
            }
        }
        updateAutoSuggestionStatus(enabled);
    }

    private void updateAutoSuggestionStatus(boolean enabled) {
        if (!enabled) {
            binding.tvAutoStatus.setText(R.string.onboarding_auto_off);
            return;
        }
        JourneyDetectionCoordinator.RegistrationState state =
                JourneyDetectionManager.getRegistrationState(this);
        if (state == JourneyDetectionCoordinator.RegistrationState.ENABLED) {
            binding.tvAutoStatus.setText(R.string.onboarding_auto_enabled);
        } else if (state == JourneyDetectionCoordinator.RegistrationState.PENDING) {
            binding.tvAutoStatus.setText(R.string.onboarding_auto_pending);
        } else if (state == JourneyDetectionCoordinator.RegistrationState.FAILED) {
            binding.tvAutoStatus.setText(R.string.onboarding_auto_unavailable);
        } else {
            binding.tvAutoStatus.setText(R.string.onboarding_auto_on);
        }
    }

    private void setupSwipeGesture() {
        final float threshold =
                SWIPE_THRESHOLD_DP * getResources().getDisplayMetrics().density;
        binding.welcomeScroll.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    touchStartX = event.getX();
                    touchStartY = event.getY();
                    touchStartValid = true;
                    break;
                case MotionEvent.ACTION_UP:
                    if (touchStartValid) {
                        float dx = event.getX() - touchStartX;
                        float dy = event.getY() - touchStartY;
                        if (Math.abs(dx) > threshold && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                            if (dx < 0f) {
                                if (currentStep < OnboardingSteps.WALKTHROUGH_STEP_COUNT - 1) {
                                    setStep(currentStep + 1);
                                } else {
                                    openConsent();
                                }
                            } else if (currentStep > 0) {
                                setStep(currentStep - 1);
                            }
                        }
                    }
                    touchStartValid = false;
                    break;
                case MotionEvent.ACTION_CANCEL:
                    touchStartValid = false;
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    private void setStep(int step) {
        int next = OnboardingSteps.clampIndex(step);
        if (next == currentStep) {
            return;
        }
        currentStep = next;
        renderStep();
    }

    private void renderStep() {
        OnboardingSteps.Step step = OnboardingSteps.at(currentStep);
        binding.ivStepIcon.setImageResource(step.iconRes);
        if (step.stepNumber == OnboardingSteps.TOTAL_STEP_COUNT - 1) {
            binding.tvStepLabel.setText(R.string.onboarding_step4_label);
        } else {
            binding.tvStepLabel.setText(getString(
                    R.string.onboarding_step_label_fmt, step.stepNumber));
        }
        binding.tvStepTitle.setText(step.titleRes);
        binding.tvStepBody.setText(step.bodyRes);

        boolean isExample = step.mode == OnboardingSteps.Mode.EXAMPLE;
        binding.boxExample.setVisibility(isExample ? View.VISIBLE : View.GONE);
        binding.boxPersonalize.setVisibility(isExample ? View.GONE : View.VISIBLE);
        if (isExample) {
            binding.tvExampleLeft.setText(step.exampleLeftRes);
            binding.tvExampleRight.setText(step.exampleRightRes);
        }

        binding.btnBack.setVisibility(currentStep == 0 ? View.INVISIBLE : View.VISIBLE);
        renderDots();
        binding.welcomeScroll.scrollTo(0, 0);
    }

    private void renderDots() {
        View[] indicators = {
                binding.dotIndicator1,
                binding.dotIndicator2,
                binding.dotIndicator3,
                binding.dotIndicator4,
                binding.dotIndicator5
        };
        FrameLayout[] dots = {
                binding.dot1, binding.dot2, binding.dot3, binding.dot4, binding.dot5
        };
        final float density = getResources().getDisplayMetrics().density;
        final int activeWidth = Math.round(16f * density);
        final int idleWidth = Math.round(6f * density);
        for (int i = 0; i < indicators.length; i++) {
            boolean selected = i < OnboardingSteps.WALKTHROUGH_STEP_COUNT
                    && i == currentStep;
            indicators[i].setSelected(selected);
            dots[i].setSelected(selected);
            ViewGroup.LayoutParams params = indicators[i].getLayoutParams();
            int targetWidth = selected ? activeWidth : idleWidth;
            if (params.width != targetWidth) {
                params.width = targetWidth;
                indicators[i].setLayoutParams(params);
            }
        }
    }

    private void openConsent() {
        startActivity(new Intent(this, ConsentActivity.class));
    }
}
