package com.titandev.runtime.ui.profile;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Guards the UI-11 local Profile contract: final layout landmarks/geometry, exact copy/icons,
 * local persistence, live Room counts, real navigation destinations and no account/cloud feature.
 */
public class ProfileUiResourceTest {

    @Test
    public void profileLayoutMatchesFinalProfileDesignLandmarks() throws IOException {
        String layout = read("app/src/main/res/layout/activity_profile.xml");
        String[] ids = {
                "topBar", "cardIdentity", "tvProfileAvatar", "tvProfileName", "btnEditName",
                "tvProfileSubtitle", "tvRoutesStat", "tvJourneysStat", "tvRoutesStatLabel",
                "tvJourneysStatLabel", "tvProfileLocalNote", "tvProfileActionsLabel",
                "cardProfileActions", "rowSavedRoutes", "rowJourneyHistory", "rowAppearance",
                "rowSettings", "rowPrivacy", "tvRoutesRowSubtitle", "tvJourneysRowSubtitle"
        };
        for (String id : ids) {
            assertTrue("Missing profile landmark @" + id, layout.contains("@+id/" + id));
        }
        assertTrue(layout.contains("@layout/view_top_bar_back"));
        assertTrue(layout.contains("android:layout_width=\"48dp\"\n"
                + "                            android:layout_height=\"48dp\""));
        assertTrue(layout.contains("android:minHeight=\"64dp\""));
        assertTrue(layout.contains("@drawable/bg_profile_avatar"));
        assertTrue(layout.contains("@drawable/bg_profile_stat_tile"));
        assertTrue(layout.contains("app:cardCornerRadius=\"@dimen/rt_radius_card_featured\""));
        assertTrue(layout.contains("app:cardCornerRadius=\"@dimen/rt_radius_card\""));
        assertTrue(layout.contains("@string/profile_title"));
        assertTrue(layout.contains("@string/profile_stat_routes"));
        assertTrue(layout.contains("@string/profile_stat_journeys"));
        assertTrue(layout.contains("@string/profile_local_only_note"));
        assertTrue(layout.contains("@string/profile_section_preferences"));
        assertTrue(layout.contains("@string/profile_row_saved_routes"));
        assertTrue(layout.contains("@string/profile_row_journey_history"));
        assertTrue(layout.contains("@string/profile_row_appearance"));
        assertTrue(layout.contains("@string/profile_row_settings"));
        assertTrue(layout.contains("@string/profile_row_privacy"));

        String[] icons = {
                "@drawable/ic_alt_route", "@drawable/ic_history", "@drawable/ic_palette",
                "@drawable/ic_tune", "@drawable/ic_shield", "@drawable/ic_edit",
                "@drawable/ic_chevron_right"
        };
        for (String icon : icons) {
            assertTrue("Missing profile icon " + icon, layout.contains(icon));
        }
        assertTrue("Edit control has content description",
                layout.contains("android:id=\"@+id/btnEditName\""));
        assertTrue(layout.contains("android:contentDescription=\"@string/profile_edit_name_cd\""));
        assertTrue("Avatar is decorative and not announced",
                layout.contains("android:id=\"@+id/tvProfileAvatar\""));
        assertFalse(layout.contains("WebView"));
        assertFalse(layout.contains("firebase"));
        assertFalse(layout.contains("Firebase"));
    }

    @Test
    public void editNameDialogMatchesDesignAndLengthLimit() throws IOException {
        String dialog = read("app/src/main/res/layout/dialog_edit_display_name.xml");
        for (String id : new String[]{
                "editNameDialogRoot", "tvEditNameTitle", "tvEditNameBody",
                "etEditName", "btnEditNameCancel", "btnEditNameSave"}) {
            assertTrue("Missing edit dialog landmark @" + id, dialog.contains("@+id/" + id));
        }
        assertTrue(dialog.contains("android:maxLength=\"32\""));
        assertTrue(dialog.contains("@string/profile_edit_dialog_title"));
        assertTrue(dialog.contains("@string/profile_edit_dialog_body"));
        assertTrue(dialog.contains("@string/profile_edit_name_hint"));
        assertTrue(dialog.contains("@string/profile_edit_name_input_cd"));
        assertTrue(dialog.contains("@drawable/bg_profile_edit_dialog"));
        assertTrue(dialog.contains("@drawable/bg_profile_name_input"));
        assertTrue(dialog.contains("android:minHeight=\"48dp\""));
        assertTrue(dialog.contains("ScrollView"));
    }

    @Test
    public void stringsPreserveExactProfileCopyAndLocalOnlyWording() throws IOException {
        String strings = read("app/src/main/res/values/strings.xml");
        String[] expected = {
                "<string name=\"profile_title\">Your RunTime</string>",
                "<string name=\"profile_back_to_home\">Back to Home</string>",
                "<string name=\"profile_subtitle\">Local profile · On this device only</string>",
                "<string name=\"profile_stat_routes\">Saved routes</string>",
                "<string name=\"profile_stat_journeys\">Recorded journeys</string>",
                "<string name=\"profile_local_only_note\">Routes and journeys are stored on this device. No account or cloud sync.</string>",
                "<string name=\"profile_edit_name_cd\">Edit local display name</string>",
                "<string name=\"profile_section_preferences\">Preferences &amp; data</string>",
                "<string name=\"profile_row_saved_routes\">Saved routes</string>",
                "<string name=\"profile_row_journey_history\">Journey history</string>",
                "<string name=\"profile_row_appearance\">Appearance</string>",
                "<string name=\"profile_row_appearance_subtitle\">Light, Dark &amp; System theme</string>",
                "<string name=\"profile_row_settings\">Settings</string>",
                "<string name=\"profile_row_settings_subtitle\">Alerts, tracking &amp; local data</string>",
                "<string name=\"profile_row_privacy\">Privacy &amp; app information</string>",
                "<string name=\"profile_row_privacy_subtitle\">Local storage &amp; OpenStreetMap attribution</string>",
                "<string name=\"profile_no_saved_routes\">No saved routes yet</string>",
                "<string name=\"profile_no_recorded_journeys\">No recorded journeys yet</string>",
                "<string name=\"profile_edit_dialog_title\">Local display name</string>",
                "<string name=\"profile_edit_dialog_body\">Optional name stored only on this device. Leave blank to reset to Your RunTime.</string>",
                "<string name=\"profile_edit_save\">Save</string>",
                "<string name=\"profile_edit_cancel\">Cancel</string>"
        };
        for (String line : expected) {
            assertTrue("Missing exact copy: " + line, strings.contains(line));
        }
        assertTrue(strings.contains("<plurals name=\"profile_routes_count\">"));
        assertTrue(strings.contains("<plurals name=\"profile_journeys_count\">"));
    }

    @Test
    public void profileWiringUsesLocalPreferencesLiveCountsAndRealDestinations() throws IOException {
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/profile/ProfileActivity.java");
        assertTrue(activity.contains("app.getPreferences()"));
        assertTrue(activity.contains("observeRouteCount()"));
        assertTrue(activity.contains("observeCompletedJourneyCount()"));
        assertTrue(activity.contains("ProfileIdentity.getInitials(displayName)"));
        assertTrue(activity.contains("showEditNameDialog()"));
        assertTrue(activity.contains("prefs.setProfileDisplayName(entered)"));
        assertTrue(activity.contains("MainActivity.createTabIntent(this, R.id.nav_routes)"));
        assertTrue(activity.contains("MainActivity.createTabIntent(this, R.id.nav_history)"));
        assertTrue(activity.contains("SettingsActivity.createAppearanceIntent(this)"));
        assertTrue(activity.contains("new Intent(this, SettingsActivity.class)"));
        assertTrue(activity.contains("new Intent(this, PrivacyPolicyActivity.class)"));
        assertTrue(activity.contains("setContentDescription"));
        assertTrue(activity.contains("new TouchDelegate"));
        assertFalse(activity.contains("WebView"));
        assertFalse(activity.contains("Firebase"));
        assertFalse(activity.contains("http://"));
        assertFalse(activity.contains("https://"));

        String prefs = read(
                "app/src/main/java/com/titandev/runtime/data/local/AppPreferences.java");
        assertTrue(prefs.contains("KEY_PROFILE_DISPLAY_NAME = \"profile_display_name\""));
        assertTrue(prefs.contains("getProfileDisplayName()"));
        assertTrue(prefs.contains("setProfileDisplayName(String raw)"));
        assertTrue(prefs.contains("ProfileIdentity.normalizeDisplayName"));

        String routeDao = read(
                "app/src/main/java/com/titandev/runtime/data/local/dao/RouteDao.java");
        assertTrue(routeDao.contains("LiveData<Integer> observeRouteCount()"));
        String tripDao = read(
                "app/src/main/java/com/titandev/runtime/data/local/dao/TripDao.java");
        assertTrue(tripDao.contains("LiveData<Integer> observeCompletedJourneyCount()"));
        String normalizedTripDao = tripDao.replaceAll("\\s+", " ")
                .replace("\" + \"", "");
        assertTrue(normalizedTripDao.contains(
                "journeyStatus = 'COMPLETED' AND actualCompletionMillis IS NOT NULL "
                        + "AND isSyntheticDebugData = 0"));
    }

    @Test
    public void privacyDestinationAndAppearanceShortcutUseRealScreens() throws IOException {
        String manifest = read("app/src/main/AndroidManifest.xml");
        assertTrue(manifest.contains("com.titandev.runtime.ui.privacy.PrivacyPolicyActivity")
                || manifest.contains(".ui.privacy.PrivacyPolicyActivity"));
        assertTrue(manifest.contains(".ui.profile.ProfileActivity"));

        String settingsActivity = read(
                "app/src/main/java/com/titandev/runtime/ui/settings/SettingsActivity.java");
        assertTrue(settingsActivity.contains("createAppearanceIntent"));
        assertTrue(settingsActivity.contains("ARG_FOCUS_APPEARANCE"));

        String settingsLayout = read("app/src/main/res/layout/fragment_settings.xml");
        assertTrue(settingsLayout.contains("@+id/settingsScroll"));
        assertTrue(settingsLayout.contains("@+id/settingsAppearanceCard"));
        String settingsFragment = read(
                "app/src/main/java/com/titandev/runtime/ui/settings/SettingsFragment.java");
        assertTrue(settingsFragment.contains("focusAppearanceIfRequested"));
        assertTrue(settingsFragment.contains("settingsAppearanceCard"));

        String privacyLayout = read("app/src/main/res/layout/activity_privacy_policy.xml");
        assertTrue(privacyLayout.contains("@layout/view_top_bar_back"));
        assertTrue(privacyLayout.contains("@string/privacy_label_local_first"));
        assertTrue(privacyLayout.contains("@string/privacy_section_data_title"));
        assertTrue(privacyLayout.contains("@string/privacy_section_location_title"));
        assertTrue(privacyLayout.contains("@string/privacy_section_osm_title"));
        assertFalse(privacyLayout.contains("WebView"));

        String privacyActivity = read(
                "app/src/main/java/com/titandev/runtime/ui/privacy/PrivacyPolicyActivity.java");
        assertTrue(privacyActivity.contains("binding.topBar.btnBack.setOnClickListener"));
        assertTrue(privacyActivity.contains("privacy_title"));

        String strings = read("app/src/main/res/values/strings.xml");
        assertTrue(strings.contains(
                "<string name=\"privacy_section_data_body\">Saved routes, buses, stop timings, "
                        + "and journey history are stored locally on your device. RunTime does not "
                        + "use cloud accounts, remote sync, or analytics.</string>"));
        assertTrue(strings.contains(
                "<string name=\"privacy_section_location_body\">Precise foreground location is "
                        + "used only during active live trip tracking. Optional notifications and "
                        + "automatic journey suggestions are off by default and controlled "
                        + "separately in Settings.</string>"));
        assertTrue(strings.contains(
                "<string name=\"privacy_section_osm_body\">Stop and corridor map lookups use "
                        + "OpenStreetMap data (© OpenStreetMap contributors) when you search or "
                        + "load route corridors.</string>"));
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
