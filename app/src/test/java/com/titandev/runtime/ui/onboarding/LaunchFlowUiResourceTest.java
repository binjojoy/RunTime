package com.titandev.runtime.ui.onboarding;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Source/resource contract checks for the first-run launch flow: native splash, Welcome
 * walkthrough, standalone Privacy &amp; Terms consent gate, local-only persistence and safe
 * automatic-suggestions opt-in without requesting permissions during Welcome.
 */
public class LaunchFlowUiResourceTest {

    @Test
    public void welcomeScreenImplementsFinalDesignWalkthroughAndCopy() throws IOException {
        String layout = read("app/src/main/res/layout/activity_welcome.xml");
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/onboarding/WelcomeActivity.java");
        String steps = read(
                "app/src/main/java/com/titandev/runtime/ui/onboarding/OnboardingSteps.java");
        String onboardingStrings = onboardingStrings();

        for (String id : new String[]{
                "welcomeRoot", "ivBrandMark", "tvBrandName", "btnSkip", "welcomeScroll",
                "cardStep", "iconTile", "ivStepIcon", "tvStepLabel", "tvStepTitle",
                "tvStepBody", "boxExample", "tvExampleLeft", "tvExampleRight",
                "boxPersonalize", "switchAutoSuggestions", "dotsRow",
                "dot1", "dot2", "dot3", "dot4", "dot5",
                "btnBack", "btnNext", "tvNextLabel", "ivNextArrow"
        }) {
            assertTrue("Missing welcome landmark @" + id, layout.contains("@+id/" + id));
        }
        assertTrue(layout.contains("app:cardCornerRadius=\"@dimen/rt_radius_card_featured\""));
        assertTrue(layout.contains("@drawable/bg_onboarding_icon_tile"));
        assertTrue(layout.contains("@drawable/bg_onboarding_dot"));
        assertTrue(layout.contains("@drawable/bg_onboarding_primary_action"));
        assertTrue(layout.contains("com.titandev.runtime.ui.widget.RunTimeSwitch"));
        assertFalse("Consent is a standalone screen, not a duplicate box inside Welcome",
                layout.contains("@+id/cbConsent"));
        assertFalse("Prototype preview controls must never ship",
                layout.contains("State preview") || layout.contains("Preview state"));
        assertFalse("Welcome must not embed or reference a WebView", layout.contains("WebView"));

        assertTrue(activity.contains("EdgeToEdge.enable(this)"));
        assertTrue(activity.contains("WindowInsetsCompat"));
        assertTrue(activity.contains("OnboardingSteps.WALKTHROUGH_STEP_COUNT"));
        assertTrue(activity.contains("ConsentActivity.class"));
        assertTrue(activity.contains("binding.btnSkip.setOnClickListener"));
        assertTrue(activity.contains("binding.btnBack.setOnClickListener"));
        assertTrue(activity.contains("binding.btnNext.setOnClickListener"));
        assertTrue(activity.contains("binding.switchAutoSuggestions"));
        assertTrue(activity.contains("setOnCheckedChangeListener"));
        assertTrue(activity.contains("setupSwipeGesture"));
        assertTrue(activity.contains("setAutoDetectionOptInRequested"));
        assertFalse("Welcome must not request permissions directly",
                activity.contains("requestPermissions")
                        || activity.contains("registerForActivityResult")
                        || activity.contains("ActivityResultContracts")
                        || activity.contains("ACCESS_BACKGROUND_LOCATION")
                        || activity.contains("ACCESS_FINE_LOCATION")
                        || activity.contains("POST_NOTIFICATIONS"));
        assertFalse("Welcome must not touch the database or seed sample data",
                activity.contains("AppDatabase") || activity.contains("dao()"));
        assertFalse(activity.contains("WebView"));
        assertTrue(steps.contains("R.drawable.ic_directions_bus_filled"));
        assertTrue(steps.contains("R.drawable.ic_schedule_filled"));
        assertTrue(steps.contains("R.drawable.ic_offline_pin_filled"));
        assertTrue(steps.contains("R.drawable.ic_tune_filled"));
        assertTrue(steps.contains("AUTO_SUGGESTION_STEP_INDEX = 3"));

        assertTrue(onboardingStrings.contains("name=\"onboarding_step_label_fmt\">Step %1$d of 5<"));
        assertTrue(onboardingStrings.contains("Step 4 of 5"));
        assertTrue(onboardingStrings.contains("Save routes"));
        assertTrue(onboardingStrings.contains("local departure evidence"));
        assertTrue(onboardingStrings.contains("Track your journey live"));
        assertTrue(onboardingStrings.contains("Review your commute history"));
        assertTrue(onboardingStrings.contains("Everything stays on your device"));
        assertTrue(onboardingStrings.contains("Automatic journey suggestions"));
        assertTrue(onboardingStrings.contains("Off by default"));
        assertTrue(onboardingStrings.contains("No background location is requested during this walkthrough"));
        assertTrue(onboardingStrings.contains("permissions are requested only later in Settings"));
        assertTrue(onboardingStrings.contains("Local storage and permissions"));
        assertFalse("No design sample route/stop/bus/version data in onboarding copy",
                onboardingStrings.contains("Aluva")
                        || onboardingStrings.contains("Kothamangalam")
                        || onboardingStrings.contains("Mudickal")
                        || onboardingStrings.contains("A7501")
                        || onboardingStrings.contains("v2.4")
                        || onboardingStrings.contains("2.4.0"));
    }

    @Test
    public void consentScreenRequiresCheckedAgreementAndLinksToLegalScreens() throws IOException {
        String layout = read("app/src/main/res/layout/activity_consent_local_data.xml");
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/onboarding/ConsentActivity.java");
        String strings = onboardingStrings();
        String prefs = read(
                "app/src/main/java/com/titandev/runtime/data/local/AppPreferences.java");
        String manifest = read("app/src/main/AndroidManifest.xml");

        for (String id : new String[]{
                "consentRoot", "topBar", "consentScroll", "cardConsent", "consentIconTile",
                "ivConsentIcon", "tvFinalStep", "tvConsentHeading", "tvConsentBody",
                "rowPrivacyPolicy", "tvPrivacyRowTitle", "tvPrivacyRowSubtitle",
                "rowTermsConditions", "tvTermsRowTitle", "tvTermsRowSubtitle",
                "rowConsentCheck", "cbConsent", "tvConsentCheckLabel",
                "consentFooter", "tvConsentHint", "btnConsentContinue",
                "tvContinueLabel", "ivContinueArrow"
        }) {
            assertTrue("Missing consent landmark @" + id, layout.contains("@+id/" + id));
        }
        assertTrue(layout.contains("@layout/view_top_bar_back_wide"));
        assertTrue(layout.contains("@drawable/ic_verified_user_filled"));
        assertTrue(layout.contains("@drawable/ic_policy"));
        assertTrue(layout.contains("@drawable/ic_description"));
        assertTrue(layout.contains("@drawable/selector_rt_consent_checkbox"));
        assertTrue(layout.contains("app:cardCornerRadius=\"@dimen/rt_radius_card_featured\""));
        assertTrue("Continue button must start disabled until the agreement is checked",
                layout.contains("android:id=\"@+id/btnConsentContinue\"")
                        && layout.contains("android:enabled=\"false\""));
        assertFalse("Consent checkbox must start unchecked",
                layout.contains("android:checked=\"true\""));

        assertTrue(activity.contains("EdgeToEdge.enable(this)"));
        assertTrue(activity.contains("WindowInsetsCompat"));
        assertTrue(activity.contains("new Intent(this, PrivacyPolicyActivity.class)"));
        assertTrue(activity.contains("new Intent(this, TermsActivity.class)"));
        assertTrue(activity.contains("binding.cbConsent.setChecked(false)"));
        assertTrue(activity.contains("if (!binding.cbConsent.isChecked())"));
        assertTrue(activity.contains("prefs.setOnboardingAndConsentComplete()"));
        assertTrue(activity.contains("binding.btnConsentContinue.setEnabled(accepted)"));
        assertTrue(activity.contains("MainActivity.class"));
        assertTrue(activity.contains("FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK"));
        assertFalse(activity.contains("WebView"));
        assertFalse(activity.contains("Firebase"));
        assertFalse("Consent must not request runtime permissions",
                activity.contains("requestPermissions")
                        || activity.contains("registerForActivityResult"));

        assertTrue(strings.contains("name=\"consent_title\">Privacy &amp; terms<"));
        assertTrue(strings.contains("locally on this device"));
        assertTrue(strings.contains("No account is required"));
        assertTrue(strings.contains("I have reviewed and agree to the Privacy Policy and Terms and Conditions."));
        assertTrue(strings.contains("Accept the agreement above to continue."));
        assertTrue(strings.contains("Ready to open RunTime on this device."));
        assertTrue(strings.contains("Agree &amp; open RunTime"));

        assertTrue(prefs.contains("isPrivacyConsentAccepted()"));
        assertTrue(prefs.contains("setOnboardingAndConsentComplete()"));
        assertTrue(prefs.contains(".putBoolean(KEY_ONBOARDING_COMPLETE, true)"));
        assertTrue(prefs.contains(".putBoolean(KEY_PRIVACY_CONSENT_ACCEPTED, true)"));
        assertTrue(manifest.contains("android:name=\".ui.onboarding.WelcomeActivity\""));
        assertTrue(manifest.contains("android:name=\".ui.onboarding.ConsentActivity\""));
        assertTrue(manifest.contains("android:exported=\"false\""));
    }

    @Test
    public void launchFlowUsesNativeSplashAndRoutesFirstRunBeforeHome() throws IOException {
        String main = read("app/src/main/java/com/titandev/runtime/MainActivity.java");
        String manifest = read("app/src/main/AndroidManifest.xml");
        String themes = read("app/src/main/res/values/themes.xml");
        String prefs = read(
                "app/src/main/java/com/titandev/runtime/data/local/AppPreferences.java");

        assertTrue(main.contains("SplashScreen.installSplashScreen(this);"));
        assertTrue(main.contains("prefs = new AppPreferences(this);"));
        int onboardingCheck = main.indexOf("if (!prefs.isOnboardingComplete())");
        int welcomeStart = main.indexOf("startActivity(new Intent(this, WelcomeActivity.class));");
        int finish = main.indexOf("finish();", welcomeStart);
        int setUpContent = main.indexOf("setContentView(binding.getRoot());");
        assertTrue(onboardingCheck > 0);
        assertTrue(welcomeStart > onboardingCheck);
        assertTrue(finish > welcomeStart);
        assertTrue("First-run users must leave MainActivity before Home is inflated",
                setUpContent > finish);
        assertTrue("Returning users still reach Home and recovery checks",
                main.contains("checkPendingRecovery();"));
        assertFalse("Legacy onboarding dialog must be removed",
                main.contains("showOnboardingDialog")
                        || main.contains("onboarding_body")
                        || main.contains("onboarding_cta"));
        assertFalse("Splash must have no artificial delay",
                main.contains("postDelayed")
                        || main.contains("Thread.sleep")
                        || main.contains("SystemClock.sleep"));

        assertTrue(manifest.contains("@style/Theme.RunTime.Splash"));
        assertTrue(manifest.contains("android.intent.category.LAUNCHER"));
        assertTrue(themes.contains("<style name=\"Theme.RunTime.Splash\" parent=\"Theme.SplashScreen\">"));
        assertTrue(themes.contains("windowSplashScreenBackground"));
        assertTrue(themes.contains("windowSplashScreenAnimatedIcon"));
        assertTrue(themes.contains("postSplashScreenTheme"));
        assertTrue(prefs.contains("getBoolean(KEY_ONBOARDING_COMPLETE, false)"));

        String welcome = read(
                "app/src/main/java/com/titandev/runtime/ui/onboarding/WelcomeActivity.java");
        String consent = read(
                "app/src/main/java/com/titandev/runtime/ui/onboarding/ConsentActivity.java");
        assertFalse("Starting screens must not seed or query the database",
                welcome.contains("RunTimeApplication")
                        || consent.contains("RunTimeApplication")
                        || welcome.contains("AppDatabase")
                        || consent.contains("AppDatabase"));
    }

    @Test
    public void autoSuggestionsRemainOffByDefaultAndDeferPermissionsToSettings()
            throws IOException {
        String layout = read("app/src/main/res/layout/activity_welcome.xml");
        String welcome = read(
                "app/src/main/java/com/titandev/runtime/ui/onboarding/WelcomeActivity.java");
        String settings = read(
                "app/src/main/java/com/titandev/runtime/ui/settings/SettingsFragment.java");
        String prefs = read(
                "app/src/main/java/com/titandev/runtime/data/local/AppPreferences.java");
        String onboardingStrings = onboardingStrings();

        assertTrue(layout.contains("@+id/switchAutoSuggestions"));
        assertFalse("Automatic journey suggestions switch must default off",
                layout.contains("android:checked=\"true\""));
        assertTrue(onboardingStrings.contains("name=\"onboarding_auto_off\">Off by default"));
        assertTrue(onboardingStrings.contains("No background location is requested during this walkthrough"));
        assertTrue(prefs.contains("KEY_AUTO_DETECTION_ENABLED"));
        assertTrue(prefs.contains("isAutoDetectionOptInRequested()"));
        assertTrue(prefs.contains("setAutoDetectionOptInRequested("));
        assertTrue(welcome.contains("JourneyDetectionManager.hasDetectionPermissions(this)"));
        assertTrue(welcome.contains("JourneyDetectionManager.setFeatureEnabled(this, true)"));
        assertFalse("Welcome must not request background location permission",
                welcome.contains("ACCESS_BACKGROUND_LOCATION"));
        assertTrue(settings.contains("binding.getRoot().post(this::maybeOfferPendingAutoDetectionOptIn)"));
        assertTrue(settings.contains("maybeOfferPendingAutoDetectionOptIn()"));
        assertTrue(settings.contains("prefs.isAutoDetectionOptInRequested()"));
        assertTrue(settings.contains("prefs.setAutoDetectionOptInRequested(false)"));
        assertTrue(settings.contains("showEnableAutoDetectionDialog();"));
        assertTrue(settings.contains("JourneyDetectionManager.setFeatureEnabled(requireContext(), true)"));
    }

    private static String onboardingStrings() throws IOException {
        String full = read("app/src/main/res/values/strings.xml");
        StringBuilder result = new StringBuilder();
        for (String line : full.split("\\r?\\n")) {
            if (line.contains("name=\"onboarding_") || line.contains("name=\"consent_")) {
                result.append(line.trim()).append('\n');
            }
        }
        return result.toString();
    }

    private static String read(String relativePath) throws IOException {
        Path path = repoRoot().resolve(relativePath);
        assertTrue("Missing file: " + path, Files.isRegularFile(path));
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static Path repoRoot() {
        Path cwd = Paths.get(System.getProperty("user.dir"));
        Path[] candidates = {
                cwd,
                cwd.getParent(),
                cwd.getParent() == null ? null : cwd.getParent().getParent()
        };
        for (Path candidate : candidates) {
            if (candidate != null
                    && Files.isRegularFile(candidate.resolve(
                    "app/src/main/res/values/strings.xml"))) {
                return candidate;
            }
        }
        return cwd;
    }
}
