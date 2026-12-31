package com.titandev.runtime.ui.home;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Resource and wiring guards for truthful Home location semantics, privacy disclosure and
 * schedule/location independence.
 */
public class HomeLocationTruthfulnessResourceTest {

    @Test
    public void homeLocationCopyIsOptionalCurrentAreaNotNearbySchedules() throws IOException {
        String strings = read("app/src/main/res/values/strings.xml");
        assertTrue(strings.contains("name=\"home_location_show\""));
        assertTrue(strings.contains("name=\"home_location_locating\""));
        assertTrue(strings.contains("name=\"home_location_unavailable\""));
        assertTrue(strings.contains("name=\"home_location_off\""));
        assertFalse(strings.contains("nearby schedules"));
        assertFalse(strings.contains("nearby departures"));
        assertFalse(strings.contains("Foreground location is used only for nearby"));
        assertTrue(strings.contains(
                "Optional. Uses foreground location to show your current area on Home."));
        assertTrue(strings.contains(
                "Location permission is off. You can still add routes and schedules."));
        assertTrue(strings.contains(
                "Optional foreground location label on Home. Schedules do not need location."));
    }

    @Test
    public void homeLayoutKeepsLocationRowButHidesUnreachableLocationScheduleCard()
            throws IOException {
        String layout = read("app/src/main/res/layout/fragment_home.xml");
        String fragment = read(
                "app/src/main/java/com/titandev/runtime/ui/home/HomeFragment.java");
        assertTrue(layout.contains("android:id=\"@+id/locationRow\""));
        assertTrue(layout.contains("android:id=\"@+id/ivLocationIcon\""));
        assertTrue(layout.contains("android:id=\"@+id/tvLocationLabel\""));
        assertTrue(layout.contains("android:id=\"@+id/locationExplainCard\""));
        assertTrue(layout.contains("android:id=\"@+id/tvLocationExplain\""));
        assertTrue(layout.contains("android:id=\"@+id/btnLocationAllow\""));
        int cardStart = layout.indexOf("android:id=\"@+id/scheduleLocationCard\"");
        assertTrue(cardStart > 0);
        int cardEnd = layout.indexOf("</com.google.android.material.card.MaterialCardView>",
                cardStart);
        assertTrue(cardEnd > cardStart);
        assertTrue("Location schedule card must remain hidden and unused",
                layout.substring(cardStart, cardEnd).contains("android:visibility=\"gone\""));
        assertFalse(fragment.contains("scheduleLocationCard.setOnClickListener"));
        assertTrue(fragment.contains("binding.scheduleLocationCard.setVisibility(View.GONE)"));
    }

    @Test
    public void homeScheduleStateNeverDependsOnLocation() throws IOException {
        String fragment = read(
                "app/src/main/java/com/titandev/runtime/ui/home/HomeFragment.java");
        String renderSchedule = methodBody(fragment, "private void renderSchedule()");
        assertTrue(renderSchedule.contains(
                "HomePresentation.scheduleSectionState(content != null)"));
        assertFalse(renderSchedule.contains("isLocationReady"));
        assertFalse(renderSchedule.contains("hasForegroundLocationAccess"));
        assertFalse(renderSchedule.contains("LocationPolicy"));

        String presentation = read(
                "app/src/main/java/com/titandev/runtime/ui/home/HomePresentation.java");
        assertFalse(presentation.contains("LOCATION_NEEDED"));
        assertTrue(presentation.contains(
                "public static ScheduleSectionState scheduleSectionState(boolean hasScheduleCandidate)"));
        assertTrue(presentation.contains(
                "return hasScheduleCandidate ? ScheduleSectionState.CARD : ScheduleSectionState.EMPTY;"));
    }

    @Test
    public void homeUsesFreshValidatedOneShotForegroundFixOnly() throws IOException {
        String fragment = read(
                "app/src/main/java/com/titandev/runtime/ui/home/HomeFragment.java");
        String manifest = read("app/src/main/AndroidManifest.xml");
        assertTrue(fragment.contains("HomeLocationPolicy.validateFix("));
        assertTrue(fragment.contains("HomeLocationPolicy.isStillFresh("));
        assertTrue(fragment.contains("manager.getCurrentLocation(provider, signal"));
        assertTrue(fragment.contains("manager.requestSingleUpdate(provider, listener"));
        assertTrue(fragment.contains("manager.removeUpdates(listener)"));
        assertTrue(fragment.contains("locationCancellationSignal.cancel()"));
        assertTrue(fragment.contains("LOCATION_FIX_TIMEOUT_MS"));
        assertFalse("Home must not silently use a stale last-known fix",
                fragment.contains("getLastKnownLocation"));
        assertFalse("Home must not keep a continuous subscription",
                fragment.contains("requestLocationUpdates"));
        assertFalse("Home must not use background location collection",
                fragment.contains("FusedLocationProviderClient"));
        assertFalse("Home must not request background location",
                fragment.contains("ACCESS_BACKGROUND_LOCATION"));
        assertTrue(manifest.contains("ACCESS_BACKGROUND_LOCATION"));
        // Background permission stays declared only for the separately opt-in suggestion
        // feature; Home has no reference to it and the manifest permission set is unchanged.
    }

    @Test
    public void openingHomeOrResumingDoesNotStartLocationCollection() throws IOException {
        String fragment = read(
                "app/src/main/java/com/titandev/runtime/ui/home/HomeFragment.java");
        String onResume = methodBody(fragment, "public void onResume()");
        assertFalse(onResume.contains("requestFreshLocation"));
        assertFalse(onResume.contains("getCurrentLocation"));
        assertFalse(onResume.contains("requestSingleUpdate"));
        assertFalse(onResume.contains("getLastKnownLocation"));
        String onViewCreated = methodBody(
                fragment, "public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState)");
        assertFalse(onViewCreated.contains("requestFreshLocation"));
        assertFalse(onViewCreated.contains("getCurrentLocation"));
        assertFalse(onViewCreated.contains("requestSingleUpdate"));
        assertFalse(onViewCreated.contains("getLastKnownLocation"));
        String onPause = methodBody(fragment, "public void onPause()");
        assertTrue(onPause.contains("cancelActiveLocationRequest()"));
        String onDestroyView = methodBody(fragment, "public void onDestroyView()");
        assertTrue(onDestroyView.contains("cancelActiveLocationRequest()"));
        // Explicit one-shot request paths remain wired to user action and permission grant.
        String rowClick = methodBody(fragment, "private void handleLocationRowClick()");
        assertTrue(rowClick.contains("requestFreshLocation()"));
        String permissionResult = methodBody(
                fragment, "private void onLocationPermissionResult(@Nullable Map<String, Boolean> result)");
        assertTrue(permissionResult.contains("requestFreshLocation()"));
    }

    @Test
    public void privacyCopyDisclosesPlatformGeocoderAndNotificationBehaviorByApiLevel()
            throws IOException {
        String strings = read("app/src/main/res/values/strings.xml");
        assertFalse("Old inaccurate default-notifications wording must be removed",
                strings.contains(
                        "Optional notifications and automatic journey suggestions are off by default and controlled in Settings"));
        String privacy = stringValue(strings, "privacy_section_location_body");
        assertTrue(privacy.contains(
                "Precise foreground location is used only while you record a live trip you started."));
        assertTrue(privacy.contains("optional foreground-only current-area label"));
        assertTrue(privacy.contains("single fresh location fix"));
        assertTrue(privacy.contains("never gates schedules"));
        assertTrue(privacy.contains("Android platform Geocoder service"));
        assertTrue(privacy.contains("may send the coordinates to a network geocoder service"));
        assertTrue(privacy.contains("Android 13 and newer"));
        assertTrue(privacy.contains("optional notification permission"));
        assertTrue(privacy.contains("Android 12 and older"));
        assertTrue(privacy.contains("without a runtime permission prompt"));
        assertTrue(privacy.contains("Detailed ongoing notification setting"));
        assertTrue(privacy.contains("separate from notification permission and visibility"));
        assertTrue(privacy.contains("Automatic journey suggestions are off by default"));

        String settingsPrivacy = stringValue(strings, "settings_privacy_body");
        assertTrue(settingsPrivacy.contains("platform Geocoder service"));
        assertTrue(settingsPrivacy.contains("may use a network geocoder service"));
        assertTrue(settingsPrivacy.contains("Nominatim, Overpass and OSRM"));
    }

    @Test
    public void notificationDefaultsAndSettingsControlsRemainPreserved() throws IOException {
        String prefs = read(
                "app/src/main/java/com/titandev/runtime/data/local/AppPreferences.java");
        String settings = read(
                "app/src/main/java/com/titandev/runtime/ui/settings/SettingsFragment.java");
        assertTrue(prefs.contains("KEY_DETAILED_TRACKING_NOTIFICATION, true"));
        assertTrue(prefs.contains("KEY_AUTO_DETECTION_ENABLED, false"));
        assertTrue(settings.contains("binding.switchDetailedNotification.setChecked("
                + "prefs.isDetailedTrackingNotificationEnabled())"));
        assertTrue(settings.contains("prefs.setDetailedTrackingNotificationEnabled("));
        String manifest = read("app/src/main/AndroidManifest.xml");
        assertTrue(manifest.contains("POST_NOTIFICATIONS"));
        String permissionHelper = read(
                "app/src/main/java/com/titandev/runtime/permission/PermissionHelper.java");
        assertTrue(permissionHelper.contains("Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU"));
    }

    private static String methodBody(String source, String signature) {
        int signatureIndex = source.indexOf(signature);
        assertTrue("Missing signature: " + signature, signatureIndex >= 0);
        int bodyStart = source.indexOf('{', signatureIndex);
        assertTrue("Missing body for: " + signature, bodyStart >= 0);
        int depth = 0;
        for (int i = bodyStart; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(bodyStart, i + 1);
                }
            }
        }
        throw new AssertionError("Unclosed body for: " + signature);
    }

    private static String stringValue(String stringsXml, String name) {
        String marker = "<string name=\"" + name + "\">";
        int start = stringsXml.indexOf(marker);
        assertTrue("Missing string " + name, start >= 0);
        int contentStart = start + marker.length();
        int end = stringsXml.indexOf("</string>", contentStart);
        assertTrue("Unclosed string " + name, end > contentStart);
        return stringsXml.substring(contentStart, end);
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
