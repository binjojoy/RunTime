package com.titandev.runtime.ui.history;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Guards the UI-10 Journey history and Journey Summary resource contract: layout landmarks,
 * exact design copy, no shipped prototype selectors and no hardcoded design sample data.
 */
public class HistoryUiResourceTest {

    @Test
    public void historyLayoutContainsRequiredUi10Landmarks() throws IOException {
        String layout = read("app/src/main/res/layout/fragment_history.xml");
        String[] ids = {
                "topBar", "historyFilterScroll", "chipGroupHistoryFilter",
                "chip_filter_all", "chip_filter_on_time", "chip_filter_delayed",
                "filterEmptyCard", "btnResetFilter",
                "emptyStateCard", "btnChooseRoute", "historyListScroll", "historyListCard", "rvTrips"
        };
        for (String id : ids) {
            assertTrue("Missing history landmark @" + id, layout.contains("@+id/" + id));
        }
        assertFalse("Aggregate summary container must not be shown on History",
                layout.contains("historySummaryCard"));
        assertFalse(layout.contains("@string/history_summary_trips"));
        assertFalse(layout.contains("@string/history_summary_moving"));
        assertFalse(layout.contains("@string/history_summary_avg_speed"));
        assertTrue(layout.contains("@layout/view_top_bar_root"));
        assertTrue(layout.contains("@string/history_filter_all_count"));
        assertTrue(layout.contains("@string/history_filter_on_time"));
        assertTrue(layout.contains("@string/history_filter_delayed"));
        assertTrue(layout.contains("@string/history_filter_empty_title"));
        assertTrue(layout.contains("@string/history_filter_reset"));
        assertTrue(layout.contains("@string/history_empty_title"));
        assertTrue(layout.contains("@string/history_empty_cta"));
        assertTrue(layout.contains("@drawable/bg_history_icon_tile"));

        String row = read("app/src/main/res/layout/item_trip_history.xml");
        for (String id : new String[]{
                "tvTripCorridor", "tvTripMeta", "tvTripStatus", "ivTripChevron"}) {
            assertTrue("Missing history row landmark @" + id, row.contains("@+id/" + id));
        }
        assertTrue("History rows sit inside the shared rounded list container",
                layout.contains("historyListCard"));
        assertFalse("History rows must not be individual cards",
                row.contains("MaterialCardView"));

        String fragmentSource = read(
                "app/src/main/java/com/titandev/runtime/ui/history/HistoryFragment.java");
        assertTrue(fragmentSource.contains(
                "RunTimeTypography.apply(binding.topBar.tvHeaderTitle,\n"
                        + "                R.font.dm_sans_medium, 22f, 28f, -0.018f, false)"));
        assertTrue(fragmentSource.contains(
                "RunTimeTypography.apply(binding.topBar.tvHeaderSubtitle,\n"
                        + "                R.font.ibm_plex_sans_regular, 12f, 16f, 0f, true)"));
        assertFalse(fragmentSource.contains("renderSummary"));
        assertFalse(fragmentSource.contains("historySummaryCard"));
        assertTrue(fragmentSource.contains("DividerItemDecoration"));
        assertTrue(fragmentSource.contains("R.drawable.bg_history_list_divider"));
        assertTrue(fragmentSource.contains("TripDetailActivity.createIntent"));

        String adapterSource = read(
                "app/src/main/java/com/titandev/runtime/ui/history/TripHistoryAdapter.java");
        assertTrue(adapterSource.contains(
                "RunTimeTypography.apply(binding.tvTripCorridor,\n"
                        + "                    R.font.dm_sans_medium, 15f, 20f, 0f, false)"));
        assertTrue(adapterSource.contains(
                "RunTimeTypography.apply(binding.tvTripMeta,\n"
                        + "                    R.font.ibm_plex_sans_regular, 12f, 16f, 0f, true)"));
        assertTrue(adapterSource.contains(
                "RunTimeTypography.apply(binding.tvTripStatus,\n"
                        + "                    R.font.dm_sans_medium, 12f, 16f, 0f, false)"));
    }

    @Test
    public void journeySummaryAndModalsContainRequiredUi10Landmarks() throws IOException {
        String summary = read("app/src/main/res/layout/activity_trip_detail.xml");
        String[] summaryIds = {
                "tripDetailRoot", "tripDetailScroll", "topBar", "tvDetailMissing",
                "detailContent", "feedbackBanner", "ivFeedbackIcon", "tvFeedbackText",
                "btnFeedbackClose", "tvDetailCorridor", "tvDetailMeta",
                "partialNoticeContainer", "tvDetailPartialNotice", "routeFallbackNotice",
                "tvDetailDurationHeadline", "tvDetailArrivalStatus", "detailBreakdownCard",
                "detailBreakdownBar", "viewBreakdownMoving", "viewBreakdownHalt",
                "viewBreakdownTraffic", "detailBreakdownValues", "tvDetailMovingValue",
                "tvDetailHaltValue", "tvDetailTrafficValue", "tvDetailBreakdownUnavailableMsg",
                "tvDetailAvgSpeedValue", "tvDetailMaxSpeedValue", "tvDetailTrafficDelayValue",
                "tvDetailUnexpectedHaltValue", "tvDetailStopWaitValue",
                "tvDetailDestinationArrivalValue", "detailSpeedProfileCard",
                "speedProfileChart", "tvSpeedProfileUnavailable",
                "tvStopLogHint", "stopLogCard", "rvStopLogs", "tvDetailEmptyLogs",
                "btnDetailExport", "btnDetailDelete", "bottomNav"
        };
        for (String id : summaryIds) {
            assertTrue("Missing summary landmark @" + id, summary.contains("@+id/" + id));
        }
        assertTrue(summary.contains("@layout/view_top_bar_back"));
        assertTrue(summary.contains("@string/history_detail_breakdown_heading"));
        assertTrue(summary.contains("@string/history_detail_metrics_heading"));
        assertTrue(summary.contains("@string/history_detail_speed_profile_title"));
        assertTrue(summary.contains("@string/history_detail_stop_log_hint"));
        assertTrue(summary.contains("@string/history_action_export"));
        assertTrue(summary.contains("@string/history_action_delete"));
        assertFalse("Journey Summary is a full page, not a bottom sheet",
                summary.contains("bg_bottom_sheet"));
        assertFalse("Estimated delay line must not be shown",
                summary.contains("tvDetailEstimatedDelay"));
        assertFalse("Speed-profile sample-count note must not be shown",
                summary.contains("tvSpeedProfileNote"));

        String activitySource = read(
                "app/src/main/java/com/titandev/runtime/ui/history/TripDetailActivity.java");
        assertTrue(activitySource.contains("class TripDetailActivity extends AppCompatActivity"));
        assertTrue(activitySource.contains("R.string.history_detail_title"));
        assertFalse(activitySource.contains("BottomSheetDialogFragment"));
        assertFalse(activitySource.contains("sheet_trip_detail"));

        String stopRow = read("app/src/main/res/layout/item_trip_stop_log.xml");
        for (String id : new String[]{
                "tvLogStopName", "tvLogTimes", "btnLogEdit"}) {
            assertTrue("Missing stop-log landmark @" + id, stopRow.contains("@+id/" + id));
        }
        assertFalse("Stop log rows must match the final UI without code tags",
                stopRow.contains("tvLogStopCode"));
        assertFalse("Stop log rows must match the final UI without segment/provenance lines",
                stopRow.contains("tvLogSegment"));

        String exportDialog = read("app/src/main/res/layout/dialog_history_export.xml");
        for (String id : new String[]{
                "tvExportFormatCsv", "tvExportFormatJson", "tvExportFormatTxt",
                "tvExportFormatZip", "btnExportCancel", "btnExportConfirm"}) {
            assertTrue("Missing export-dialog landmark @" + id,
                    exportDialog.contains("@+id/" + id));
        }
        assertTrue(exportDialog.contains("@string/history_export_dialog_title"));
        assertTrue(exportDialog.contains("@string/history_export_confirm"));

        String deleteDialog = read("app/src/main/res/layout/dialog_history_delete.xml");
        for (String id : new String[]{"btnDeleteKeep", "btnDeleteConfirm"}) {
            assertTrue("Missing delete-dialog landmark @" + id,
                    deleteDialog.contains("@+id/" + id));
        }
        assertTrue(deleteDialog.contains("@string/history_delete_dialog_title"));
        assertTrue(deleteDialog.contains("@string/history_delete_dialog_body"));
    }

    @Test
    public void stringsMatchFinalJourneyHistoryAndSummaryCopy() throws IOException {
        String strings = read("app/src/main/res/values/strings.xml");
        String[] required = {
                "<string name=\"history_title\">Journey history</string>",
                "<string name=\"history_header_summary_empty\">0 trips logged</string>",
                "<string name=\"history_empty_title\">No journeys logged yet</string>",
                "<string name=\"history_empty_cta\">Choose a route</string>",
                "<string name=\"history_filter_empty_title\">No journeys match this filter</string>",
                "<string name=\"history_filter_reset\">Show all journeys</string>",
                "<string name=\"history_status_late_format\">Delayed by %1$d min</string>",
                "<string name=\"history_status_early_format\">Arrived %1$d min early</string>",
                "<string name=\"history_status_destination_reached\">Destination reached</string>",
                "<string name=\"history_partial_journey\">Partial journey</string>",
                "<string name=\"history_detail_title\">Journey summary</string>",
                "<string name=\"history_detail_route_fallback_title\">Recorded trip (Saved route unavailable)</string>",
                "<string name=\"history_detail_bus_missing\">Bus details not recorded</string>",
                "<string name=\"history_detail_partial_notice_format\">Alighted at %1$s \u00b7 Planned destination: %2$s (not reached)</string>",
                "<string name=\"history_detail_breakdown_heading\">Trip time breakdown</string>",
                "<string name=\"history_detail_breakdown_halt\">Halt time</string>",
                "<string name=\"history_detail_breakdown_traffic\">Traffic delay</string>",
                "<string name=\"history_detail_metrics_heading\">Detailed metrics</string>",
                "<string name=\"history_detail_confirmed_traffic_delay\">Confirmed traffic delay</string>",
                "<string name=\"history_detail_waiting_at_stops\">Waiting at stops</string>",
                "<string name=\"history_detail_destination_arrival\">Destination arrival</string>",
                "<string name=\"history_detail_destination_not_applicable\">Not applicable</string>",
                "<string name=\"history_detail_speed_profile_title\">Speed profile (km/h)</string>",
                "<string name=\"history_detail_speed_profile_no_samples\">No speed samples were recorded for this journey.</string>",
                "<string name=\"history_detail_stop_logs\">Stop log</string>",
                "<string name=\"history_detail_stop_log_hint\">Tap a stop to edit</string>",
                "<string name=\"history_detail_empty_logs\">No stop timings were recorded for this journey.</string>",
                "<string name=\"history_action_export\">Export journey</string>",
                "<string name=\"history_action_delete\">Delete journey</string>",
                "<string name=\"history_export_dialog_title\">Export journey</string>",
                "<string name=\"history_export_dialog_body\">Saves locally via the Android file picker. Nothing is uploaded.</string>",
                "<string name=\"history_export_confirm\">Choose destination</string>",
                "<string name=\"history_delete_dialog_title\">Delete this journey?</string>",
                "<string name=\"history_delete_dialog_body\">Removes only this journey record. Saved routes, buses, and other history remain.</string>",
                "<string name=\"history_delete_keep\">Keep journey</string>",
                "<string name=\"history_delete_confirm\">Delete journey</string>"
        };
        for (String line : required) {
            assertTrue("Missing final UI-10 copy: " + line, strings.contains(line));
        }
        // Existing domain labels stay untouched for the shared arrival status contract.
        assertFalse(strings.contains("Late by %1$d min</string>"));
        assertFalse(strings.contains("Early by %1$d min</string>"));
    }

    @Test
    public void prototypeSelectorsAndDesignSamplesAreNotShippedInHistorySources() throws IOException {
        String summary = read("app/src/main/res/layout/activity_trip_detail.xml");
        String exportDialog = read("app/src/main/res/layout/dialog_history_export.xml");
        String historyLayout = read("app/src/main/res/layout/fragment_history.xml");
        String combinedLayouts = summary + exportDialog + historyLayout;
        assertFalse(combinedLayouts.contains("State preview"));
        assertFalse(combinedLayouts.contains("Preview state"));
        assertFalse(combinedLayouts.contains("Preview export outcome"));
        assertFalse(combinedLayouts.contains("summary-variant-select"));
        assertFalse(combinedLayouts.contains("export-outcome-select"));
        assertFalse(combinedLayouts.contains("history-state-preview"));

        String java = read("app/src/main/java/com/titandev/runtime/ui/history/HistoryFragment.java")
                + read("app/src/main/java/com/titandev/runtime/ui/history/TripHistoryAdapter.java")
                + read("app/src/main/java/com/titandev/runtime/ui/history/TripDetailActivity.java")
                + read("app/src/main/java/com/titandev/runtime/ui/history/TripStopLogAdapter.java")
                + read("app/src/main/java/com/titandev/runtime/ui/history/SpeedProfileView.java")
                + read("app/src/main/java/com/titandev/runtime/ui/history/HistoryFilter.java");
        String[] sampleData = {
                "Aluva", "Kothamangalam", "Perumbavoor", "Mudickal", "A7501",
                "6:20 am", "7:40 am", "KSRTC Fast Passenger", "34 km/h"
        };
        for (String sample : sampleData) {
            assertFalse("Design sample data must not be hardcoded: " + sample,
                    java.contains(sample));
        }
        assertFalse(java.contains("design_ref"));
        assertFalse(java.contains("WebView"));
        assertFalse(java.contains("androidx.compose"));
        assertFalse(java.contains("kotlin."));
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
