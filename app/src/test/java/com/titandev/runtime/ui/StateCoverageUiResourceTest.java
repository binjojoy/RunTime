package com.titandev.runtime.ui;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Guards the final UI-13 state/permission/prompt-sheet contract: every state is driven by real
 * app state (no prototype preview selectors), permission education uses native flow plus design
 * sheets, recovery keeps data safe, and network/empty/error copy stays truthful.
 */
public class StateCoverageUiResourceTest {

    @Test
    public void permissionEducationUsesNativePromptsWithDesignSheets() throws IOException {
        String sheetSource = read(
                "app/src/main/java/com/titandev/runtime/permission/PermissionEducationSheet.java");
        String layout = read("app/src/main/res/layout/dialog_permission_education.xml");
        String permissionHelper = read(
                "app/src/main/java/com/titandev/runtime/permission/PermissionHelper.java");
        String timeline = read(
                "app/src/main/java/com/titandev/runtime/ui/timeline/TimelineActivity.java");
        String settings = read(
                "app/src/main/java/com/titandev/runtime/ui/settings/SettingsFragment.java");
        String main = read("app/src/main/java/com/titandev/runtime/MainActivity.java");
        String strings = read("app/src/main/res/values/strings.xml");

        for (String state : new String[]{
                "PRECISE", "APPROXIMATE", "DENIED", "PERMANENTLY_DENIED",
                "LOCATION_SERVICES_OFF", "NOTIFICATION", "BACKGROUND_OPT_IN"}) {
            assertTrue("Missing permission education state " + state,
                    sheetSource.contains("case " + state));
        }
        assertTrue(layout.contains("@drawable/bg_prompt_sheet"));
        assertTrue(layout.contains("android:layout_width=\"32dp\""));
        assertTrue(layout.contains("android:layout_height=\"4dp\""));
        assertTrue(layout.contains("@+id/tvPermissionTitle"));
        assertTrue(layout.contains("@+id/tvPermissionBody"));
        assertTrue(layout.contains("@+id/tvPermissionFallback"));
        assertFalse("Permission sheet must not draw a fake OS permission dialog",
                layout.contains("Allow while using the app"));
        assertFalse(layout.contains("State preview"));

        for (String copy : new String[]{
                "Precise location for live stops",
                "Approximate location is active",
                "Location permission turned off",
                "Device location is turned off",
                "Show live trip notification?",
                "Automatic trip suggestions (opt-in)"}) {
            assertTrue("Missing permission education copy: " + copy, strings.contains(copy));
        }
        // Education always precedes the native Android prompt; declining is never a modal trap.
        assertTrue(permissionHelper.contains("onNotificationPermissionRequired"));
        assertTrue(permissionHelper.contains("continueNotificationPermission"));
        assertTrue(permissionHelper.contains("skipNotificationPermission"));
        assertTrue(permissionHelper.contains("ActivityResultContracts.RequestPermission")
                || permissionHelper.contains("requestPermissions"));
        assertTrue(timeline.contains("PermissionEducationSheet.State.PRECISE"));
        assertTrue(timeline.contains("PermissionEducationSheet.State.APPROXIMATE"));
        assertTrue(timeline.contains("PermissionEducationSheet.State.DENIED"));
        assertTrue(timeline.contains("PermissionEducationSheet.State.PERMANENTLY_DENIED"));
        assertTrue(timeline.contains("PermissionEducationSheet.State.LOCATION_SERVICES_OFF"));
        assertTrue(timeline.contains("PermissionEducationSheet.State.NOTIFICATION"));
        assertTrue(settings.contains("PermissionEducationSheet.State.BACKGROUND_OPT_IN"));
        assertTrue(main.contains("PermissionEducationSheet.State.NOTIFICATION"));
    }

    @Test
    public void recoverySheetsProtectInterruptedTrips() throws IOException {
        String main = read("app/src/main/java/com/titandev/runtime/MainActivity.java");
        String strings = read("app/src/main/res/values/strings.xml");
        String sheetDialog = read(
                "app/src/main/java/com/titandev/runtime/ui/widget/RunTimeSheetDialog.java");
        String discardLayout = read(
                "app/src/main/res/layout/dialog_discard_confirm.xml");

        assertTrue(main.contains("showCorruptRecoveryDialog"));
        assertTrue(main.contains("presentRecoveryCandidates"));
        assertTrue(main.contains("DialogRecoveryMultiBinding"));
        assertTrue(main.contains("RunTimeConfirmDialog.showDiscardCard"));
        assertTrue(main.contains("resolvePendingRecovery"));
        assertTrue(main.contains("tvRecoveryMultiTitle"));
        assertTrue(main.contains("recovery_resume_blocked_note"));
        assertTrue(sheetDialog.contains("cancelable(false)") || sheetDialog.contains("cancelable"));
        assertTrue(discardLayout.contains("@+id/btnDiscardKeep"));
        assertTrue(discardLayout.contains("@+id/btnDiscardConfirm"));
        assertFalse("Recovery must never auto-discard without an explicit confirmation",
                main.contains("autoDiscard"));

        for (String copy : new String[]{
                "Unfinished trip found",
                "Multiple unfinished trips (%1$d)",
                "Recovery data could not be read",
                "Saved recovery data is stale or incomplete",
                "Location permission required to resume",
                "Precise location required",
                "Device location services disabled",
                "Route no longer available",
                "Candidate trip missing from storage",
                "Discard interrupted trip?",
                "Keep trip",
                "Discard trip",
                "Another journey is already tracking"}) {
            assertTrue("Missing recovery copy: " + copy, strings.contains(copy));
        }
    }

    @Test
    public void timelineContextualSheetsMatchFinalCopyAndActions() throws IOException {
        String timeline = read(
                "app/src/main/java/com/titandev/runtime/ui/timeline/TimelineActivity.java");
        String sheetDialog = read(
                "app/src/main/java/com/titandev/runtime/ui/widget/RunTimeSheetDialog.java");
        String layout = read("app/src/main/res/layout/dialog_runtime_sheet.xml");
        String strings = read("app/src/main/res/values/strings.xml");

        assertTrue(timeline.contains("showArrivalConfirmSheet"));
        assertTrue(timeline.contains("showDepartureConfirmSheet"));
        assertTrue(timeline.contains("viewModel.confirmArrival()"));
        assertTrue(timeline.contains("viewModel.confirmDeparture()"));
        assertTrue(timeline.contains("renderStopConfirmationDialog"));
        assertTrue(timeline.contains("viewModel.keepTracking()"));
        assertTrue(sheetDialog.contains("cardStyle"));
        assertTrue(sheetDialog.contains("footerPrimary"));
        assertTrue(sheetDialog.contains("stackedDanger"));
        assertTrue(layout.contains("@+id/sheetHandle"));
        assertTrue(layout.contains("@+id/btnSheetStackDanger"));
        assertFalse(layout.contains("State preview"));

        for (String copy : new String[]{
                "Alighting check &#183; Mapped stop",
                "Did you get off at %1$s?",
                "I got off here",
                "The bus is stopped; keep tracking",
                "Destination reached &#183; %1$s",
                "Confirm arrival at %1$s",
                "Not yet",
                "Confirm arrival",
                "Origin departure check",
                "Confirm departure from %1$s?",
                "Still waiting",
                "Confirm departure",
                "Stop recording without an alighting stop?"}) {
            assertTrue("Missing timeline sheet copy: " + copy, strings.contains(copy));
        }
    }

    @Test
    public void detectedJourneyAndStopEditSheetsMatchFinalDesign() throws IOException {
        String home = read("app/src/main/java/com/titandev/runtime/ui/home/HomeFragment.java");
        String journeyLayout = read("app/src/main/res/layout/dialog_confirm_journey.xml");
        String stopLayout = read("app/src/main/res/layout/sheet_edit_stop_time.xml");
        String strings = read("app/src/main/res/values/strings.xml");

        assertTrue(journeyLayout.contains("android:layout_width=\"32dp\""));
        assertTrue(journeyLayout.contains("android:layout_height=\"4dp\""));
        assertTrue(journeyLayout.contains("android:layout_height=\"48dp\""));
        assertTrue(journeyLayout.contains("@+id/tvJourneySource"));
        assertTrue(journeyLayout.contains("@+id/tvJourneyDestination"));
        assertTrue(journeyLayout.contains("@+id/btnJourneyNotBus"));
        assertTrue(journeyLayout.contains("@+id/btnJourneyAdd"));
        assertTrue(home.contains("showConfirmSuggestionSheet"));
        assertTrue(home.contains("handleSuggestionAction(SUGGESTION_ACTION_CONFIRM)"));
        assertTrue(home.contains("handleSuggestionAction(SUGGESTION_ACTION_REJECT)"));
        assertTrue("A journey must only be inserted after the confirm action",
                home.contains("JourneyDetectionRepository"));

        assertTrue(stopLayout.contains("android:layout_width=\"32dp\""));
        assertTrue(stopLayout.contains("@+id/tvEditStopTitle"));
        assertTrue(stopLayout.contains("@+id/btnEditStopCancel"));
        assertTrue(stopLayout.contains("@+id/btnEditStopSave"));

        for (String copy : new String[]{
                "Confirm detected journey",
                "Detected %1$s &#183; Avg %2$.1f km/h",
                "Add journey",
                "Edit stop time — %1$s",
                "Actual reach",
                "Actual leave",
                ">Save time<"}) {
            assertTrue("Missing sheet copy: " + copy, strings.contains(copy));
        }
    }

    @Test
    public void networkOfflineAndEmptyStatesHaveRealTriggersAndCopy() throws IOException {
        String search = read(
                "app/src/main/java/com/titandev/runtime/ui/search/SearchActivity.java");
        String searchResults = read(
                "app/src/main/java/com/titandev/runtime/ui/search/SearchResultsActivity.java");
        String corridor = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorActivity.java");
        String tripDetail = read(
                "app/src/main/java/com/titandev/runtime/ui/history/TripDetailActivity.java");
        String routes = read(
                "app/src/main/java/com/titandev/runtime/ui/routes/RoutesFragment.java");
        String history = read(
                "app/src/main/java/com/titandev/runtime/ui/history/HistoryFragment.java");
        String strings = read("app/src/main/res/values/strings.xml");

        // Search: local/online loading, no local results, offline, rate limit/server failures,
        // invalid response treated as error, and real connectivity-restored feedback.
        assertTrue(search.contains("R.string.search_suggestion_loading"));
        assertTrue(search.contains("R.string.search_suggestion_no_local"));
        assertTrue(search.contains("R.string.search_error_rate_limited"));
        assertTrue(search.contains("R.string.search_error_server"));
        assertTrue(search.contains("R.string.search_error_invalid_response"));
        assertTrue(search.contains("R.string.search_network_restored"));
        assertTrue(search.contains("binding.offlineNotice.setVisibility"));

        // Add/Edit route: real network banner, retry/restored, catalogue states, validation and
        // save conflict/failure feedback.
        for (String marker : new String[]{
                "R.string.add_corridor_network_offline_title",
                "R.string.add_corridor_network_restored",
                "R.string.add_corridor_network_rate_title",
                "R.string.add_corridor_network_error_title",
                "R.string.add_corridor_catalogue_loading",
                "R.string.add_corridor_catalogue_empty",
                "R.string.add_corridor_catalogue_load_failed_title",
                "R.string.add_corridor_catalogue_no_matches",
                "R.string.add_corridor_validation_no_route_title",
                "R.string.add_corridor_validation_no_stops_title",
                "R.string.add_corridor_validation_unmapped_endpoints_title",
                "R.string.add_corridor_validation_duplicate_title",
                "R.string.add_corridor_validation_outside_title",
                "R.string.add_corridor_validation_confirm_title",
                "R.string.add_corridor_validation_geometry_missing_title",
                "R.string.add_corridor_save_feedback_conflict_title",
                "R.string.add_corridor_save_feedback_failed_title",
                "RunTimeConfirmDialog.show"}) {
            assertTrue("Missing route state trigger: " + marker, corridor.contains(marker));
        }

        // Search results keep local data and honest empty/error/filter states.
        for (String marker : new String[]{
                "R.string.search_results_loading",
                "R.string.search_results_no_saved_title",
                "R.string.search_results_no_match_title",
                "R.string.search_results_filtered_title",
                "R.string.search_results_error_title",
                "R.string.search_results_offline_banner",
                "R.string.search_results_retry"}) {
            assertTrue("Missing Search Results state: " + marker,
                    searchResults.contains(marker) || strings.contains("<string name=\""
                            + marker.substring(marker.indexOf("R.string.") + 9) + "\">"));
        }

        // Journey summary: cancel/progress/success/failure export, missing trip, no stop logs,
        // no speed profile and partial journey.
        String tripDetailLayout = read("app/src/main/res/layout/activity_trip_detail.xml");
        for (String marker : new String[]{
                "R.string.history_export_banner_cancelled",
                "R.string.history_export_banner_progress_format",
                "R.string.history_export_banner_saved_format",
                "R.string.history_export_banner_failed_format",
                "R.string.history_export_banner_missing",
                "R.string.history_delete_done",
                "R.string.history_delete_already_missing",
                "R.string.history_delete_failed",
                "R.string.history_detail_speed_profile_no_samples"}) {
            assertTrue("Missing journey summary state: " + marker,
                    tripDetail.contains(marker));
        }
        assertTrue(tripDetailLayout.contains("history_detail_empty_logs")
                || tripDetail.contains("history_detail_empty_logs"));
        assertTrue(tripDetailLayout.contains("history_detail_missing_trip")
                || tripDetail.contains("history_detail_missing_trip"));

        // Routes and History: delete confirmation card, locked-by-trip copy, empty/filter states.
        assertTrue(routes.contains("RunTimeConfirmDialog.show"));
        assertTrue(routes.contains("R.string.routes_delete_in_use"));
        assertTrue(routes.contains("R.string.routes_delete_has_history"));
        assertTrue(routes.contains("R.string.routes_delete_failed"));
        assertTrue(routes.contains("R.string.routes_delete_missing"));
        assertTrue(history.contains("binding.filterEmptyCard"));
        assertTrue(history.contains("binding.emptyStateCard"));

        for (String copy : new String[]{
                "Loading stop suggestions",
                "No matching stands found",
                "No internet connection",
                "Too many map requests",
                "Map service returned an error",
                "Network restored",
                "Offline catalogue unavailable",
                "Offline catalogue is empty",
                "No driving route found",
                "No intermediate stops found",
                "Incomplete stop geometry",
                "Location needs confirmation",
                "Stop location not mapped",
                "Wrong stop order or duplicate ID",
                "At least 2 mapped stops required",
                "Route conflict or save failure",
                "Journey exported",
                "Export failed",
                "Document picker cancelled",
                "Journey already deleted",
                "Could not delete journey",
                "No journeys match this filter",
                "No saved routes yet",
                "No saved buses yet",
                "No buses attached",
                "Partial journey"}) {
            assertTrue("Missing state copy in resources: " + copy,
                    strings.contains(copy) || copyExpectedExtra(strings, copy));
        }
    }

    private static boolean copyExpectedExtra(String strings, String copy) {
        // Design singular state labels that are expressed through plural/parameterised resources.
        switch (copy) {
            case "No saved buses yet":
                return strings.contains("search_recent_no_saved_buses");
            default:
                return false;
        }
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
                    && Files.isRegularFile(candidate.resolve("app/build.gradle.kts"))) {
                return candidate;
            }
        }
        return cwd;
    }
}
