package com.titandev.runtime.ui.settings;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * UI-12 resource and wiring contract checks for Settings, Appearance, Developer diagnostics,
 * Privacy policy and Terms & conditions.
 */
public class SettingsUiResourceTest {

    @Test
    public void settingsScreenKeepsRealControlsAndHidesDeveloperOptionsUntilUnlocked()
            throws IOException {
        String layout = read("app/src/main/res/layout/fragment_settings.xml");
        String fragment = read(
                "app/src/main/java/com/titandev/runtime/ui/settings/SettingsFragment.java");

        assertTrue(layout.contains("@layout/view_top_bar_back"));
        assertTrue(layout.contains("@+id/settingsAppearanceCard"));
        assertTrue(layout.contains("@+id/switchTrafficAlerts"));
        assertTrue(layout.contains("@+id/switchHaltAlerts"));
        assertTrue(layout.contains("@+id/switchDetailedNotification"));
        assertTrue(layout.contains("@+id/switchAutoDetection"));
        assertTrue(layout.contains("@+id/rowVersionTap"));
        assertTrue(layout.contains("@+id/rowDevOptions"));
        assertTrue(layout.contains("@+id/btnDeleteDetectionData"));
        assertTrue(layout.contains("@+id/btnPrivacyDisclosure"));
        assertTrue(layout.contains("com.titandev.runtime.ui.widget.RunTimeSwitch"));
        assertFalse("Visible developer-mode switch must be replaced by 7-tap unlock",
                layout.contains("@+id/switchDevMode"));
        assertFalse("Advanced thresholds must move to developer diagnostics",
                layout.contains("@+id/inputStopRadius"));
        assertFalse("No prototype preview controls", layout.contains("Preview state"));

        assertTrue(fragment.contains("prefs.setThemeMode("));
        assertTrue(fragment.contains("prefs.setTrafficAlertsEnabled("));
        assertTrue(fragment.contains("prefs.setHaltAlertsEnabled("));
        assertTrue(fragment.contains("prefs.setDetailedTrackingNotificationEnabled("));
        assertTrue(fragment.contains("JourneyDetectionManager.setFeatureEnabled("));
        assertTrue(fragment.contains("BuildConfig.VERSION_NAME"));
        assertTrue(fragment.contains("versionTapCount >= 7"));
        assertTrue(fragment.contains("prefs.setDevModeEnabled(true)"));
        assertTrue(fragment.contains("new Intent(requireContext(), PrivacyPolicyActivity.class)"));
        assertTrue(fragment.contains("new Intent(requireContext(), DiagnosticsActivity.class)"));
        assertTrue(fragment.contains("RunTimeConfirmDialog.show("));
        assertTrue(fragment.contains("countRoutesSync()"));
        assertTrue(fragment.contains("countCompletedJourneysSync()"));
        assertFalse(fragment.contains("WebView"));
        assertFalse(fragment.contains("Firebase"));
        assertFalse(fragment.contains("2.4.0"));
    }

    @Test
    public void appearanceUsesOnlyLightDarkSystemAndPersistsThemeMode() throws IOException {
        String layout = read("app/src/main/res/layout/activity_appearance.xml");
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/settings/AppearanceActivity.java");
        String strings = read("app/src/main/res/values/strings.xml");

        assertTrue(layout.contains("@+id/rowModeLight"));
        assertTrue(layout.contains("@+id/rowModeDark"));
        assertTrue(layout.contains("@+id/rowModeSystem"));
        assertTrue(activity.contains("prefs.setThemeMode("));
        assertTrue(activity.contains("AppPreferences.THEME_LIGHT"));
        assertTrue(activity.contains("AppPreferences.THEME_DARK"));
        assertTrue(activity.contains("AppPreferences.THEME_SYSTEM"));
        assertTrue(activity.contains("getAllRoutesSync()"));
        assertFalse(activity.contains("WebView"));
        assertFalse("No extra palettes in appearance", strings.contains("Ocean")
                || strings.contains("Plum") || strings.contains("Terracotta"));
        assertTrue(read("app/src/main/java/com/titandev/runtime/ui/profile/ProfileActivity.java")
                .contains("AppearanceActivity.createIntent(this)"));
    }

    @Test
    public void developerDiagnosticsIsGatedAndUsesRealStateAndSimulationPaths()
            throws IOException {
        String layout = read("app/src/main/res/layout/activity_diagnostics.xml");
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/diagnostics/DiagnosticsActivity.java");

        assertTrue(layout.contains("@layout/view_top_bar_back"));
        assertTrue(layout.contains("@+id/spinnerSimRoute"));
        assertTrue(layout.contains("@+id/switchDevVerboseLogging"));
        assertTrue(layout.contains("@+id/inputStopRadius"));
        assertTrue(layout.contains("@+id/btnSensitivityLow"));
        assertTrue(layout.contains("@+id/btnSensitivityStandard"));
        assertTrue(layout.contains("@+id/btnSensitivityHigh"));
        assertTrue(layout.contains("@+id/inputOverpassUrl"));
        assertTrue(layout.contains("@+id/btnStartSimulation"));
        assertTrue(layout.contains("@+id/btnStopSimulationTrip"));
        assertTrue(layout.contains("@+id/btnDeleteSyntheticTrips"));
        assertTrue(layout.contains("@+id/tvDiagUpdated"));
        assertFalse("Prototype state triggers must not ship",
                layout.contains("data-sim-state"));
        assertFalse("Prototype preview selector must not ship",
                layout.contains("Preview state") || layout.contains("State preview"));

        assertTrue(activity.contains("prefs.isDevModeEnabled()"));
        assertTrue(activity.contains("finish();"));
        assertTrue(activity.contains("countMappedSync()"));
        assertTrue(activity.contains("countCompletedJourneysSync()"));
        assertTrue(activity.contains("countSyntheticDebugTripsSync()"));
        assertTrue(activity.contains("LiveTrackingService.buildSimulationIntent("));
        assertTrue(activity.contains("LiveTrackingService.buildStopWithoutAlightingIntent("));
        assertTrue(activity.contains("deleteSyntheticDebugTrips()"));
        assertTrue(activity.contains("prefs.setStopRadiusMeters("));
        assertTrue(activity.contains("prefs.setStationaryWarningSec("));
        assertTrue(activity.contains("prefs.setStopDetectionSensitivity("));
        assertTrue(activity.contains("prefs.setOverpassMirrorUrl("));
        assertTrue(activity.contains("prefs.setDevVerboseLogging("));
        assertFalse(activity.contains("WebView"));
        assertFalse(activity.contains("2.4.0"));
    }

    @Test
    public void privacyAndTermsAreTruthfulAndReachable() throws IOException {
        String strings = read("app/src/main/res/values/strings.xml");
        String manifest = read("app/src/main/AndroidManifest.xml");
        String privacyLayout = read("app/src/main/res/layout/activity_privacy_policy.xml");
        String privacyActivity = read(
                "app/src/main/java/com/titandev/runtime/ui/privacy/PrivacyPolicyActivity.java");
        String termsLayout = read("app/src/main/res/layout/activity_terms.xml");
        String termsActivity = read(
                "app/src/main/java/com/titandev/runtime/ui/privacy/TermsActivity.java");

        assertTrue(privacyLayout.contains("@layout/view_top_bar_back"));
        assertTrue(privacyLayout.contains("@string/privacy_section_data_body"));
        assertTrue(privacyLayout.contains("@string/privacy_section_location_body"));
        assertTrue(privacyLayout.contains("@string/privacy_section_osm_body"));
        assertTrue(privacyActivity.contains("binding.topBar.btnBack.setOnClickListener"));
        assertTrue(privacyActivity.contains("TermsActivity.class"));

        assertTrue(strings.contains("stored locally on your device"));
        assertTrue(strings.contains("no cloud account, remote sync, or analytics"));
        assertTrue(strings.contains("Precise foreground location is used only while you record a live trip"));
        assertTrue(strings.contains("activity recognition and optional background location"));
        assertTrue(strings.contains("external OpenStreetMap services (Nominatim, Overpass and OSRM)"));
        assertTrue(strings.contains("system file picker"));
        assertTrue(strings.contains("© OpenStreetMap contributors"));
        assertTrue(strings.contains("Open Database License (ODbL)"));
        assertFalse("Privacy copy must not claim the app never uses the network",
                strings.contains("never uses the network"));

        assertTrue(termsLayout.contains("@layout/view_top_bar_back"));
        assertTrue(termsLayout.contains("@string/terms_section_use_body"));
        assertTrue(termsLayout.contains("@string/terms_section_timing_body"));
        assertTrue(termsLayout.contains("@string/terms_section_map_body"));
        assertTrue(termsActivity.contains("binding.topBar.btnBack.setOnClickListener"));
        assertTrue(manifest.contains(".ui.privacy.TermsActivity"));
        assertTrue(manifest.contains(".ui.settings.AppearanceActivity"));
        assertFalse(termsActivity.contains("WebView"));
    }

    @Test
    public void appearanceUsesExactSageDarkPaletteNotPureBlack() throws IOException {
        String darkColors = read("app/src/main/res/values-night/colors.xml");
        assertTrue(darkColors.contains("#1D1A05"));
        assertFalse("Dark surface must not use pure black", darkColors.contains("#000000"));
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
