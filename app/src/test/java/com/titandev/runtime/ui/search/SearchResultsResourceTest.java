package com.titandev.runtime.ui.search;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Guards UI-06 resource/resource-copy contract: exact layout landmarks exist and no dummy
 * sample data from the design reference leaks into shipped resources or screen code.
 */
public class SearchResultsResourceTest {

    @Test
    public void layoutContainsRequiredUi06LandmarksAndNoSampleData() throws IOException {
        String layout = read("app/src/main/res/layout/activity_search_results.xml");
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/search/SearchResultsActivity.java");
        String model = read(
                "app/src/main/java/com/titandev/runtime/ui/search/SearchResultsModel.java");
        String strings = read("app/src/main/res/values/strings.xml");

        assertTrue(layout.contains("@+id/routeSummaryRow"));
        assertTrue(layout.contains("@+id/routeEditPanel"));
        assertTrue(layout.contains("@+id/offlineBanner"));
        assertTrue(layout.contains("@+id/activeSessionBanner"));
        assertTrue(layout.contains("@+id/liveInvitationCard"));
        assertTrue(layout.contains("@+id/trackLiveStep"));
        assertTrue(layout.contains("@+id/chipGroupTrackClass"));
        assertTrue(layout.contains("@+id/spinnerTrackBus"));
        assertTrue(layout.contains("@+id/btnVerifyAndTrack"));
        assertTrue(layout.contains("@+id/chipGroupFilterRoute"));
        assertTrue(layout.contains("@+id/chipGroupFilterOperator"));
        assertTrue(layout.contains("@+id/chipGroupFilterService"));
        assertTrue(layout.contains("@+id/chipGroupFilterBus"));
        assertTrue(layout.contains("@+id/chipGroupFilterEvidence"));
        assertTrue(layout.contains("@+id/noSavedBusState"));
        assertTrue(layout.contains("@+id/emptyResultsState"));
        assertTrue(layout.contains("@+id/errorRetryState"));
        assertTrue(layout.contains("layout=\"@layout/view_bottom_nav\""));

        assertTrue(strings.contains("Offline · Showing locally saved buses and journey timings on this device."));
        assertTrue(strings.contains("Already on a bus?"));
        assertTrue(strings.contains("Track live"));
        assertTrue(model.contains("Usually departs at"));
        assertTrue(model.contains("Usual departure not recorded"));
        assertTrue(model.contains("(overall pattern)"));
        assertTrue(model.contains("User-entered"));
        assertTrue("Approved friendly label must stay Next bus",
                strings.contains("<string name=\"search_results_next_bus\">Next bus</string>"));
        assertTrue(strings.contains("No saved buses for this route"));
        assertTrue(strings.contains("Manage buses in Routes"));
        assertTrue(strings.contains("Could not load saved buses"));

        String combined = layout + activity + model;
        String[] sampleData = {
                "Aluva", "Kothamangalam", "St. Mary", "Periyar", "03:28", "03:45",
                "KSRTC FP", "3 buses", "v2.4.0"
        };
        for (String sample : sampleData) {
            assertFalse("Design sample data must not be hardcoded: " + sample,
                    combined.contains(sample));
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
                    && Files.isRegularFile(candidate.resolve(
                    "app/src/main/res/values/strings.xml"))) {
                return candidate;
            }
        }
        return cwd;
    }
}
