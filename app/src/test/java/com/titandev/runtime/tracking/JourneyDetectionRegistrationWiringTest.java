package com.titandev.runtime.tracking;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Source/resource contract checks for visible automatic-suggestion registration failures.
 */
public class JourneyDetectionRegistrationWiringTest {

    @Test
    public void settingsDistinguishesPendingEnabledFailedAndUnavailableStates() throws IOException {
        String settings = read(
                "app/src/main/java/com/titandev/runtime/ui/settings/SettingsFragment.java");
        String strings = read("app/src/main/res/values/strings.xml");

        assertTrue(settings.contains("getRegistrationState("));
        assertTrue(settings.contains("getRegistrationFailureReason("));
        assertTrue(settings.contains("hasLocationRegistrationFailure("));
        assertTrue(settings.contains("settings_auto_detection_state_pending"));
        assertTrue(settings.contains("settings_auto_detection_state_unavailable_play_services"));
        assertTrue(settings.contains("settings_auto_detection_state_unavailable_registration"));
        assertTrue(settings.contains("settings_auto_detection_registration_failed_feedback"));
        assertTrue(settings.contains("settings_auto_detection_location_failed_feedback"));
        assertTrue(strings.contains("Google Play Services activity recognition"));
        assertTrue(strings.contains("Manual live tracking still works"));
        assertFalse(settings.contains("WebView"));
    }

    @Test
    public void receiverRequiresEnabledPreferenceValidRegistrationAndPermissions()
            throws IOException {
        String receiver = read(
                "app/src/main/java/com/titandev/runtime/tracking/JourneyDetectionReceiver.java");
        String manager = read(
                "app/src/main/java/com/titandev/runtime/tracking/JourneyDetectionManager.java");
        String adapter = read(
                "app/src/main/java/com/titandev/runtime/tracking/PlayServicesJourneyDetectionAdapter.java");

        assertTrue(receiver.contains("!prefs.isAutoDetectionEnabled()"));
        assertTrue(receiver.contains("!JourneyDetectionManager.hasDetectionPermissions(appContext)"));
        assertTrue(receiver.contains("!JourneyDetectionManager.isTransitionRegistrationValid(appContext)"));
        assertTrue(receiver.contains("JourneyDetectionEventPolicy.isTimeoutForSession("));
        assertTrue(manager.contains("setRegistrationAdapterForTesting("));
        assertTrue(adapter.contains("isGooglePlayServicesAvailable"));
        assertTrue(adapter.contains("JourneyDetectionRegistrationResult.playServicesUnavailable()"));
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
